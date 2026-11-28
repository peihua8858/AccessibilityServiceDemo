package com.peihua.apkads;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

public final class AdRemovalEngine {
    private static final String ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android";
    private static final String PATCH_MARKER = "# apk-ad-remover:";
    private final ToolConfig config;
    private final String storePassword;
    private final String keyPassword;
    private final Consumer<String> logger;

    public AdRemovalEngine(ToolConfig config, String storePassword, String keyPassword, Consumer<String> logger) {
        this.config = config;
        this.storePassword = storePassword == null ? "" : storePassword;
        this.keyPassword = keyPassword == null ? "" : keyPassword;
        this.logger = logger;
    }

    public ScanResult scan(Path inputApk) throws IOException, InterruptedException {
        validateTool("apktool", config.apktoolJar);
        if (!Files.isRegularFile(inputApk)) {
            throw new IOException("请选择有效的 APK 文件");
        }
        Path decoded = Files.createTempDirectory("apk-ad-remover-");
        log("创建临时目录: " + decoded);
        runApktool(List.of("d", "-f", "-o", decoded.toString(), inputApk.toString()), null);
        try {
            return scanDecoded(inputApk, decoded);
        } catch (IOException | RuntimeException exception) {
            log("扫描失败，临时目录保留: " + decoded);
            throw exception;
        }
    }

    public PatchResult patchAndBuild(ScanResult scan) throws IOException, InterruptedException {
        if (scan == null || !Files.isDirectory(scan.decodedDirectory)) {
            throw new IOException("没有可用的扫描结果，请先扫描 APK");
        }
        validateTool("zipalign", config.zipalign);
        if (config.signApk) {
            validateTool("apksigner", config.apksignerJar);
            validateTool("签名密钥", config.keystore);
        }

        int components = disableAdComponents(scan);
        int methods = patchAdMethods(scan);
        log("补丁应用完成: 组件 " + components + " 个，方法 " + methods + " 个");

        Path outputDirectory = Path.of(config.outputDirectory).toAbsolutePath().normalize();
        Files.createDirectories(outputDirectory);
        if (config.backupOriginal) {
            Path backup = uniqueFile(outputDirectory, scan.inputApk.getFileName().toString(), "_original_backup", ".apk");
            Files.copy(scan.inputApk, backup, StandardCopyOption.REPLACE_EXISTING);
            log("原 APK 备份: " + backup);
        }

        Path work = scan.decodedDirectory;
        Path unsigned = work.resolve("unsigned.apk");
        Path aligned = work.resolve("aligned.apk");
        runApktool(List.of("b", work.toString(), "-o", unsigned.toString(), "--use-aapt2"), null);
        if (!Files.isRegularFile(unsigned)) {
            throw new IOException("apktool 未生成重建 APK");
        }

        run(List.of(config.zipalign, "-f", "-p", "4", unsigned.toString(), aligned.toString()), work);
        Path finalApk;
        if (config.signApk) {
            Path signed = work.resolve("signed.apk");
            List<String> signCommand = new ArrayList<>();
            signCommand.add(javaExecutable());
            signCommand.add("-jar");
            signCommand.add(config.apksignerJar);
            signCommand.add("sign");
            signCommand.add("--ks");
            signCommand.add(config.keystore);
            signCommand.add("--ks-key-alias");
            signCommand.add(config.keyAlias);
            signCommand.add("--ks-pass");
            signCommand.add("pass:" + storePassword);
            signCommand.add("--key-pass");
            signCommand.add("pass:" + keyPassword);
            signCommand.add("--v1-signing-enabled");
            signCommand.add("true");
            signCommand.add("--v2-signing-enabled");
            signCommand.add("true");
            signCommand.add("--v3-signing-enabled");
            signCommand.add("true");
            signCommand.add("--out");
            signCommand.add(signed.toString());
            signCommand.add(aligned.toString());
            runChecked(signCommand, work);
            runChecked(List.of(javaExecutable(), "-jar", config.apksignerJar, "verify", "--verbose", "--print-certs", signed.toString()), work);
            finalApk = signed;
        } else {
            finalApk = aligned;
            log("未启用签名，输出为未签名 APK");
        }

        Path outputApk = uniqueFile(outputDirectory, scan.inputApk.getFileName().toString(), "_noads", ".apk");
        Files.copy(finalApk, outputApk, StandardCopyOption.REPLACE_EXISTING);
        Path report = outputDirectory.resolve(stripExtension(outputApk.getFileName().toString()) + "_report.txt");
        writeReport(report, scan, components, methods, outputApk);
        log("输出 APK: " + outputApk);
        log("扫描报告: " + report);
        deleteRecursively(work);
        return new PatchResult(outputApk, report, components, methods);
    }

    private ScanResult scanDecoded(Path inputApk, Path decoded) throws IOException {
        Path manifest = decoded.resolve("AndroidManifest.xml");
        if (!Files.isRegularFile(manifest)) {
            throw new IOException("解码结果缺少 AndroidManifest.xml");
        }
        Document document = parseXml(manifest);
        Element root = document.getDocumentElement();
        String packageName = root.getAttribute("package");
        String versionName = root.getAttributeNS(ANDROID_NAMESPACE, "versionName");
        String versionCode = root.getAttributeNS(ANDROID_NAMESPACE, "versionCode");
        if (versionName.isBlank() || versionCode.isBlank()) {
            Map<String, String> versionInfo = readVersionInfo(decoded.resolve("apktool.yml"));
            if (versionName.isBlank()) {
                versionName = versionInfo.getOrDefault("versionName", "");
            }
            if (versionCode.isBlank()) {
                versionCode = versionInfo.getOrDefault("versionCode", "");
            }
        }
        ScanResult result = ScanResult.builder(inputApk, decoded)
            .packageName(packageName)
            .versionName(versionName)
            .versionCode(versionCode)
            .build();

        List<Path> smaliFiles = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(decoded)) {
            paths.filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().endsWith(".smali"))
                .filter(path -> isSmaliPath(path, decoded))
                .sorted()
                .forEach(smaliFiles::add);
        }
        Map<String, SmaliClass> classes = new HashMap<>();
        for (Path file : smaliFiles) {
            SmaliClass smaliClass = readClassMetadata(file);
            if (smaliClass != null) {
                classes.put(smaliClass.descriptor, smaliClass);
            }
        }

        scanManifest(document, packageName, result);
        Map<String, Integer> sdkCounts = new HashMap<>();
        for (Path file : smaliFiles) {
            SmaliClass smaliClass = classes.get(readClassDescriptor(file));
            String content = Files.readString(file);
            String sdk = matchedSdk(content);
            if (sdk != null) {
                sdkCounts.merge(sdk, 1, Integer::sum);
            }
            if (smaliClass == null || matchedSdk(smaliClass.descriptor + ";") != null) {
                continue;
            }
            scanMethods(file, smaliClass, classes, content, result);
        }
        sdkCounts.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .forEach(entry -> {
                result.sdkFileCounts.put(entry.getKey(), entry.getValue());
                result.findings.add(Finding.builder()
                    .type(Finding.Type.AD_SDK)
                    .severity(Finding.Severity.INFO)
                    .title("发现广告 SDK: " + entry.getKey())
                    .detail("在 " + entry.getValue() + " 个 smali 文件中发现引用")
                    .build());
            });
        result.findings.sort(Comparator.comparing((Finding finding) -> finding.severity).reversed());
        log("扫描完成: " + packageName + " " + versionName + " (" + versionCode + ")");
        log("发现 " + result.findings.size() + " 项特征，其中可应用补丁 " + result.patchableCount() + " 项");
        return result;
    }

    private void scanManifest(Document document, String packageName, ScanResult result) {
        NodeList components = document.getElementsByTagName("*");
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < components.getLength(); index++) {
            Node node = components.item(index);
            if (!(node instanceof Element element)) {
                continue;
            }
            String tag = element.getTagName();
            if (!tag.equals("activity") && !tag.equals("activity-alias") && !tag.equals("service")
                && !tag.equals("receiver") && !tag.equals("provider")) {
                continue;
            }
            String name = element.getAttributeNS(ANDROID_NAMESPACE, "name");
            if (name.isBlank() || "false".equalsIgnoreCase(element.getAttributeNS(ANDROID_NAMESPACE, "enabled"))) {
                continue;
            }
            String resolved = resolveClassName(packageName, name);
            String descriptor = "L" + resolved.replace('.', '/') + ";";
            boolean knownSdk = matchedSdk(descriptor) != null;
            if (!knownSdk && !AdSdkRules.isAdComponent(resolved)) {
                continue;
            }
            if (!seen.add(tag + ":" + resolved)) {
                continue;
            }
            result.findings.add(Finding.builder()
                .type(Finding.Type.AD_COMPONENT)
                .severity(Finding.Severity.WARNING)
                .title("广告组件: " + resolved)
                .file(Path.of("AndroidManifest.xml"))
                .detail(tag + "，可通过禁用组件降低广告初始化")
                .patchStrategy(Finding.PatchStrategy.DISABLE_COMPONENT)
                .target(resolved)
                .build());
        }
    }

    private void scanMethods(Path file, SmaliClass smaliClass, Map<String, SmaliClass> classes, String content, ScanResult result) {
        List<String> lines = content.lines().toList();
        boolean viewSubclass = isViewSubclass(smaliClass.descriptor, classes, new HashSet<>());
        boolean adViewClass = AdSdkRules.isAdViewClass(smaliClass.descriptor);
        int index = 0;
        while (index < lines.size()) {
            String trimmed = lines.get(index).trim();
            if (!trimmed.startsWith(".method ")) {
                index++;
                continue;
            }
            String methodDeclaration = trimmed;
            int end = index + 1;
            while (end < lines.size() && !lines.get(end).trim().equals(".end method")) {
                end++;
            }
            if (end >= lines.size()) {
                break;
            }
            List<String> methodLines = lines.subList(index, Math.min(end + 1, lines.size()));
            boolean alreadyPatched = methodLines.stream().anyMatch(line -> line.contains(PATCH_MARKER))
                || isStructurallyPatched(methodLines);
            String methodName = methodName(methodDeclaration);
            boolean popup = config.removePopups && (
                config.customRules.isHiseeNotificationPopup(smaliClass.descriptor, methodName)
                    || config.customRules.matchesPopupMethod(methodName)
                    || methodShowsCustomPopup(methodLines)
            );
            boolean customRule = config.customRules.matchesClass(smaliClass.descriptor)
                || config.customRules.matchesMethod(methodName);
            boolean candidate = popup || customRule
                || isPatchCandidate(methodDeclaration, smaliClass.descriptor, viewSubclass, adViewClass);
            if (!alreadyPatched && candidate && isVoidPatchableDeclaration(methodDeclaration)) {
                Finding.PatchStrategy strategy = popup || !viewSubclass
                    ? Finding.PatchStrategy.RETURN_ONLY
                    : Finding.PatchStrategy.HIDE_AND_RETURN;
                String title = popup
                    ? "弹窗触发方法: " + simpleName(smaliClass.descriptor) + "." + methodName
                    : "广告方法: " + simpleName(smaliClass.descriptor) + "." + methodName;
                String detail;
                if (popup) {
                    detail = config.customRules.isHiseeNotificationPopup(smaliClass.descriptor, methodName)
                        ? "Hisee X 通知未开启弹窗入口，可直接返回"
                        : "命中自定义弹窗类名或方法名规则，可直接返回";
                } else if (customRule) {
                    detail = "命中自定义类名或方法名规则，可直接返回";
                } else {
                    detail = strategy == Finding.PatchStrategy.HIDE_AND_RETURN
                        ? "View 子类中的明显广告方法，可隐藏控件并直接返回"
                        : "明显广告加载方法，可直接返回";
                }
                result.findings.add(Finding.builder()
                    .type(popup ? Finding.Type.POPUP : Finding.Type.AD_METHOD)
                    .severity(Finding.Severity.WARNING)
                    .title(title)
                    .file(file)
                    .detail(detail)
                    .patchStrategy(strategy)
                    .target(methodDeclaration)
                    .build());
            }
            index = end + 1;
        }
    }

    private boolean methodShowsCustomPopup(List<String> methodLines) {
        boolean createsConfiguredPopup = false;
        for (String line : methodLines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("new-instance")) {
                int comma = trimmed.indexOf(',');
                if (comma >= 0 && config.customRules.matchesPopupClass(trimmed.substring(comma + 1).trim())) {
                    createsConfiguredPopup = true;
                }
            }
            if (createsConfiguredPopup
                && trimmed.startsWith("invoke-")
                && (trimmed.contains(";->show(")
                    || trimmed.contains(";->showAtLocation(")
                    || trimmed.contains(";->showAsDropDown("))) {
                return true;
            }
        }
        return false;
    }

    private boolean isStructurallyPatched(List<String> methodLines) {
        boolean inAnnotation = false;
        boolean inParam = false;
        String firstInstruction = "";
        for (String line : methodLines) {
            String trimmed = line.trim();
            if (trimmed.startsWith(".annotation")) {
                inAnnotation = true;
                continue;
            }
            if (inAnnotation) {
                if (trimmed.startsWith(".end annotation")) {
                    inAnnotation = false;
                }
                continue;
            }
            if (trimmed.startsWith(".param")) {
                inParam = true;
                continue;
            }
            if (inParam) {
                if (trimmed.startsWith(".end param")) {
                    inParam = false;
                }
                continue;
            }
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(".") || trimmed.startsWith(":")) {
                continue;
            }
            if (firstInstruction.isEmpty()) {
                firstInstruction = trimmed;
            }
        }
        if (firstInstruction.equals("return-void")) {
            return true;
        }
        return firstInstruction.startsWith("const/16 v0, 0x8")
            && methodLines.stream().anyMatch(line -> line.contains("Landroid/view/View;->setVisibility(I)V"));
    }

    private boolean isVoidPatchableDeclaration(String declaration) {
        String lower = declaration.toLowerCase();
        return !lower.contains(" static ")
            && !lower.contains(" abstract ")
            && !lower.contains(" native ")
            && !lower.contains(" synthetic ")
            && !lower.contains(" bridge ")
            && declaration.endsWith(")V")
            && !declaration.contains("<init>")
            && !declaration.contains("<clinit>");
    }

    private boolean isPatchCandidate(String declaration, String classDescriptor, boolean viewSubclass, boolean adViewClass) {
        if (!isVoidPatchableDeclaration(declaration)) {
            return false;
        }
        String methodName = methodName(declaration);
        if (AdSdkRules.isStrongAdMethod(classDescriptor, methodName)) {
            return true;
        }
        if (!adViewClass) {
            return false;
        }
        return AdSdkRules.isAdViewMethod(methodName);
    }

    private int disableAdComponents(ScanResult scan) throws IOException {
        if (!config.disableAdComponents) {
            return 0;
        }
        Set<String> targets = new LinkedHashSet<>();
        for (Finding finding : scan.findings) {
            if (finding.patchStrategy == Finding.PatchStrategy.DISABLE_COMPONENT) {
                targets.add(finding.target);
            }
        }
        if (targets.isEmpty()) {
            return 0;
        }
        Path manifest = scan.decodedDirectory.resolve("AndroidManifest.xml");
        Document document = parseXml(manifest);
        NodeList nodes = document.getElementsByTagName("*");
        int changed = 0;
        for (int index = 0; index < nodes.getLength(); index++) {
            Node node = nodes.item(index);
            if (!(node instanceof Element element)) {
                continue;
            }
            String tag = element.getTagName();
            if (!tag.equals("activity") && !tag.equals("activity-alias") && !tag.equals("service")
                && !tag.equals("receiver") && !tag.equals("provider")) {
                continue;
            }
            String name = element.getAttributeNS(ANDROID_NAMESPACE, "name");
            String resolved = resolveClassName(scan.packageName, name);
            if (!targets.contains(resolved)) {
                continue;
            }
            element.setAttributeNS(ANDROID_NAMESPACE, "android:enabled", "false");
            element.setAttributeNS(ANDROID_NAMESPACE, "android:exported", "false");
            changed++;
        }
        if (changed > 0) {
            writeXml(document, manifest);
        }
        return changed;
    }

    private int patchAdMethods(ScanResult scan) throws IOException {
        Map<Path, List<Finding>> byFile = new HashMap<>();
        for (Finding finding : scan.findings) {
            if (finding.file == null || finding.type != Finding.Type.AD_METHOD && finding.type != Finding.Type.POPUP) {
                continue;
            }
            if (finding.type == Finding.Type.POPUP && !config.removePopups) {
                continue;
            }
            if (finding.type == Finding.Type.AD_METHOD
                && finding.patchStrategy == Finding.PatchStrategy.HIDE_AND_RETURN && !config.hideAdViews) {
                continue;
            }
            if (finding.type == Finding.Type.AD_METHOD
                && finding.patchStrategy == Finding.PatchStrategy.RETURN_ONLY && !config.skipAdLoadMethods) {
                continue;
            }
            byFile.computeIfAbsent(finding.file, ignored -> new ArrayList<>()).add(finding);
        }
        int changed = 0;
        for (Map.Entry<Path, List<Finding>> entry : byFile.entrySet()) {
            changed += patchSmaliFile(entry.getKey(), entry.getValue());
        }
        return changed;
    }

    private int patchSmaliFile(Path file, List<Finding> findings) throws IOException {
        List<String> lines = Files.readAllLines(file);
        int changed = 0;
        for (Finding finding : findings) {
            for (int index = 0; index < lines.size(); index++) {
                if (!lines.get(index).trim().equals(finding.target)) {
                    continue;
                }
                int end = index + 1;
                while (end < lines.size() && !lines.get(end).trim().equals(".end method")) {
                    end++;
                }
                if (end >= lines.size()) {
                    continue;
                }
                boolean alreadyPatched = lines.subList(index, Math.min(end + 1, lines.size())).stream()
                    .anyMatch(line -> line.contains(PATCH_MARKER));
                if (alreadyPatched) {
                    break;
                }
                if (finding.patchStrategy == Finding.PatchStrategy.HIDE_AND_RETURN) {
                    ensureLocalRegister(lines, index, finding.target);
                }
                int insertion = findInsertionPoint(lines, index + 1, end);
                List<String> patch = new ArrayList<>();
                if (finding.patchStrategy == Finding.PatchStrategy.HIDE_AND_RETURN) {
                    patch.add(PATCH_MARKER + " hide ad view");
                    patch.add("const/16 v0, 0x8");
                    patch.add("invoke-virtual {p0, v0}, Landroid/view/View;->setVisibility(I)V");
                    patch.add("return-void");
                } else {
                    patch.add(PATCH_MARKER + (finding.type == Finding.Type.POPUP ? " skip popup method" : " skip ad method"));
                    patch.add("return-void");
                }
                lines.addAll(insertion, patch);
                changed++;
                break;
            }
        }
        if (changed > 0) {
            Files.write(file, lines);
        }
        return changed;
    }

    private int findInsertionPoint(List<String> lines, int start, int end) {
        boolean inAnnotation = false;
        boolean inParam = false;
        for (int index = start; index < end; index++) {
            String trimmed = lines.get(index).trim();
            if (trimmed.startsWith(".annotation")) {
                inAnnotation = true;
                continue;
            }
            if (inAnnotation) {
                if (trimmed.startsWith(".end annotation")) {
                    inAnnotation = false;
                }
                continue;
            }
            if (trimmed.startsWith(".param")) {
                inParam = true;
                continue;
            }
            if (inParam) {
                if (trimmed.startsWith(".end param")) {
                    inParam = false;
                }
                continue;
            }
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(".")
                || trimmed.startsWith(":")) {
                continue;
            }
            return index;
        }
        return end;
    }

    private void ensureLocalRegister(List<String> lines, int methodStart, String declaration) {
        for (int index = methodStart + 1; index < lines.size(); index++) {
            String trimmed = lines.get(index).trim();
            if (trimmed.equals(".end method")) {
                break;
            }
            if (trimmed.startsWith(".locals ")) {
                int count = parseInt(trimmed.substring(".locals ".length()).trim());
                if (count == 0) {
                    lines.set(index, "    .locals 1");
                }
                return;
            }
            if (trimmed.startsWith(".registers ")) {
                int registers = parseInt(trimmed.substring(".registers ".length()).trim());
                int parameters = parameterRegisterCount(declaration);
                if (registers <= parameters) {
                    lines.set(index, "    .locals 1");
                }
                return;
            }
        }
        lines.add(methodStart + 1, "    .locals 1");
    }

    private int parameterRegisterCount(String declaration) {
        int parenthesis = declaration.indexOf('(');
        int end = declaration.indexOf(')', parenthesis);
        if (parenthesis < 0 || end < 0) {
            return 1;
        }
        int count = declaration.toLowerCase().contains(" static ") ? 0 : 1;
        String parameters = declaration.substring(parenthesis + 1, end);
        int index = 0;
        while (index < parameters.length()) {
            char type = parameters.charAt(index);
            while (index < parameters.length() && parameters.charAt(index) == '[') {
                index++;
            }
            if (index >= parameters.length()) {
                break;
            }
            type = parameters.charAt(index);
            if (type == 'J' || type == 'D') {
                count += 2;
            } else {
                count++;
            }
            if (type == 'L') {
                int semicolon = parameters.indexOf(';', index);
                index = semicolon < 0 ? parameters.length() : semicolon + 1;
            } else {
                index++;
            }
        }
        return count;
    }

    private boolean isViewSubclass(String descriptor, Map<String, SmaliClass> classes, Set<String> visited) {
        if (descriptor == null || !visited.add(descriptor)) {
            return false;
        }
        if (descriptor.startsWith("Landroid/view/View;") || descriptor.startsWith("Landroid/widget/")) {
            return true;
        }
        SmaliClass smaliClass = classes.get(descriptor);
        return smaliClass != null && isViewSubclass(smaliClass.superDescriptor, classes, visited);
    }

    private SmaliClass readClassMetadata(Path file) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            String descriptor = null;
            String superDescriptor = null;
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.startsWith(".class ")) {
                    descriptor = trimmed.substring(trimmed.lastIndexOf(' ') + 1);
                } else if (trimmed.startsWith(".super ")) {
                    superDescriptor = trimmed.substring(".super ".length()).trim();
                    break;
                }
            }
            if (descriptor == null) {
                return null;
            }
            return new SmaliClass(descriptor, superDescriptor, file);
        }
    }

    private String readClassDescriptor(Path file) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.startsWith(".class ")) {
                    return trimmed.substring(trimmed.lastIndexOf(' ') + 1);
                }
            }
        }
        return "";
    }

    private Map<String, String> readVersionInfo(Path file) throws IOException {
        Map<String, String> values = new HashMap<>();
        if (!Files.isRegularFile(file)) {
            return values;
        }
        boolean inVersionInfo = false;
        for (String line : Files.readAllLines(file)) {
            String trimmed = line.trim();
            if (trimmed.equals("versionInfo:")) {
                inVersionInfo = true;
                continue;
            }
            if (inVersionInfo && !line.startsWith(" ")) {
                break;
            }
            if (!inVersionInfo || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.startsWith("versionCode:")) {
                values.put("versionCode", unquote(trimmed.substring("versionCode:".length()).trim()));
            } else if (trimmed.startsWith("versionName:")) {
                values.put("versionName", unquote(trimmed.substring("versionName:".length()).trim()));
            }
        }
        return values;
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && ((value.startsWith("'") && value.endsWith("'")) || (value.startsWith("\"") && value.endsWith("\"")))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private Document parseXml(Path file) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder().parse(file.toFile());
        } catch (Exception exception) {
            throw new IOException("无法解析 XML: " + file, exception);
        }
    }

    private void writeXml(Document document, Path file) throws IOException {
        try {
            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.transform(new DOMSource(document), new StreamResult(file.toFile()));
        } catch (Exception exception) {
            throw new IOException("无法写入 XML: " + file, exception);
        }
    }

    private void writeReport(Path report, ScanResult scan, int components, int methods, Path outputApk) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("APK Ad Remover 报告");
        lines.add("输入: " + scan.inputApk);
        lines.add("包名: " + scan.packageName);
        lines.add("版本: " + scan.versionName + " (" + scan.versionCode + ")");
        lines.add("输出: " + outputApk);
        lines.add("禁用组件: " + components);
        lines.add("修改方法: " + methods);
        lines.add("");
        lines.add("注意: 自动补丁可能影响应用稳定性，请先在测试设备安装验证。");
        lines.add("");
        for (Finding finding : scan.findings) {
            lines.add("[" + finding.severity + "] " + finding.title);
            if (finding.file != null) {
                lines.add("  文件: " + finding.file);
            }
            lines.add("  说明: " + finding.detail);
            lines.add("  补丁: " + finding.patchStrategy);
        }
        Files.write(report, lines);
    }

    private String matchedSdk(String text) {
        String builtIn = AdSdkRules.matchedSdk(text);
        return builtIn != null ? builtIn : config.customRules.matchedSdk(text);
    }

    private void runApktool(List<String> arguments, Path workingDirectory) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(javaExecutable());
        command.add("-jar");
        command.add(config.apktoolJar);
        command.addAll(arguments);
        runChecked(command, workingDirectory);
    }

    private void runChecked(List<String> command, Path workingDirectory) throws IOException, InterruptedException {
        int exitCode = ProcessRunner.run(command, workingDirectory, this::log);
        if (exitCode != 0) {
            throw new IOException("命令执行失败，退出码 " + exitCode);
        }
    }

    private void run(List<String> command, Path workingDirectory) throws IOException, InterruptedException {
        int exitCode = ProcessRunner.run(command, workingDirectory, this::log);
        if (exitCode != 0) {
            throw new IOException("命令执行失败，退出码 " + exitCode);
        }
    }

    private void validateTool(String name, String path) throws IOException {
        if (path == null || path.isBlank() || !Files.isRegularFile(Path.of(path))) {
            throw new IOException(name + " 路径无效: " + path);
        }
    }

    private void log(String message) {
        logger.accept(message);
    }

    private static String javaExecutable() {
        String executable = System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable).toString();
    }

    private static boolean isSmaliPath(Path path, Path root) {
        Path parent = path.getParent();
        while (parent != null && !parent.equals(root)) {
            String name = parent.getFileName().toString();
            if (name.startsWith("smali")) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    private static String resolveClassName(String packageName, String name) {
        if (name.startsWith(".")) {
            return packageName + name;
        }
        if (name.indexOf('.') < 0) {
            return packageName + "." + name;
        }
        return name;
    }

    private static String simpleName(String descriptor) {
        String value = descriptor.substring(1, descriptor.length() - 1);
        int slash = value.lastIndexOf('/');
        return slash < 0 ? value : value.substring(slash + 1);
    }

    private static String methodName(String declaration) {
        int parenthesis = declaration.indexOf('(');
        String before = declaration.substring(0, parenthesis);
        return before.substring(before.lastIndexOf(' ') + 1);
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private static Path uniqueFile(Path directory, String inputName, String suffix, String extension) {
        String base = stripExtension(inputName);
        Path candidate = directory.resolve(base + suffix + extension);
        int counter = 1;
        while (Files.exists(candidate)) {
            candidate = directory.resolve(base + suffix + "_" + counter++ + extension);
        }
        return candidate;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(path)) {
            for (Path item : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(item);
            }
        }
    }

    private record SmaliClass(String descriptor, String superDescriptor, Path file) {
    }

    public static final class PatchResult {
        public final Path outputApk;
        public final Path report;
        public final int components;
        public final int methods;

        private PatchResult(Path outputApk, Path report, int components, int methods) {
            this.outputApk = outputApk;
            this.report = report;
            this.components = components;
            this.methods = methods;
        }
    }
}
