package com.peihua.apkads;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Handles Flutter (Dart AOT) packages: patches the {@code libapp.so} payload
 * with binary rules, keeps the rest of the APK byte for byte, aligns the
 * archive for 16 KB page devices and re-signs the result.
 */
public final class FlutterAotEngine {
    private static final String LIBAPP = "libapp.so";
    private static final String LIBFLUTTER = "libflutter.so";

    private FlutterAotEngine() {
    }

    public static final class Info {
        public boolean flutter;
        public final List<String> abis = new ArrayList<>();
        public final Map<String, String> alignmentIssues = new LinkedHashMap<>();
        public final Map<String, String> abiSizes = new LinkedHashMap<>();
        public int targetSdkVersion = -1;
        public String targetSdkNote = "";
    }

    public static Info inspect(Path apk) throws IOException {
        Info info = new Info();
        try (ZipFile zip = new ZipFile(apk.toFile())) {
            for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
                String name = entry.getName();
                if (name.endsWith("/" + LIBAPP) && name.startsWith("lib/")) {
                    info.flutter = true;
                    String abi = name.substring(4, name.length() - LIBAPP.length() - 1);
                    if (!info.abis.contains(abi)) {
                        info.abis.add(abi);
                    }
                    byte[] payload = readEntry(zip, entry);
                    info.abiSizes.put(abi, String.valueOf(payload.length));
                    String problem = ElfInspector.alignmentProblem(payload);
                    if (problem != null) {
                        info.alignmentIssues.put(name + " (" + abi + ")", problem);
                    }
                } else if (name.endsWith("/" + LIBFLUTTER) && name.startsWith("lib/")) {
                    info.flutter = true;
                } else if (name.equals("AndroidManifest.xml")) {
                    byte[] manifest = readEntry(zip, entry);
                    if (AndroidManifestPatch.isBinaryManifest(manifest)) {
                        info.targetSdkVersion = AndroidManifestPatch.readTargetSdkVersion(manifest);
                    }
                }
            }
        }
        return info;
    }

    public static Path process(Path inputApk, Path outputApk, List<FlutterPatchRule> rules, ToolConfig config,
                               boolean align16Kb, Integer targetSdkOverride, boolean drop32BitAbi,
                               String storePassword, String keyPassword, Consumer<String> log)
        throws IOException, InterruptedException {
        Path work = Files.createTempDirectory("apk-ad-remover-flutter-");
        try {
            Path unsigned = work.resolve("unsigned.apk");
            int applied = writePatchedApk(inputApk, unsigned, rules, targetSdkOverride, drop32BitAbi, log);
            log.accept("已应用补丁 " + applied + " 处");

            Path result = unsigned;
            if (align16Kb) {
                Path aligned = work.resolve("aligned.apk");
                ProcessRunner.runChecked(
                    List.of(config.zipalign, "-f", "-P", "16", "4", unsigned.toString(), aligned.toString()),
                    work, log::accept);
                log.accept("已按 16 KB 对齐重打包");
                result = aligned;
            }
            if (config.signApk) {
                Path signed = work.resolve("signed.apk");
                List<String> command = new ArrayList<>(List.of(
                    javaExecutable(), "-jar", config.apksignerJar, "sign",
                    "--ks", config.keystore,
                    "--ks-key-alias", config.keyAlias,
                    "--ks-pass", "pass:" + storePassword,
                    "--key-pass", "pass:" + keyPassword,
                    "--v1-signing-enabled", "true",
                    "--v2-signing-enabled", "true",
                    "--v3-signing-enabled", "true",
                    "--out", signed.toString(), result.toString()));
                ProcessRunner.runChecked(command, work, log::accept);
                ProcessRunner.runChecked(
                    List.of(javaExecutable(), "-jar", config.apksignerJar, "verify", "--verbose", signed.toString()),
                    work, log::accept);
                result = signed;
            }
            Files.createDirectories(outputApk.toAbsolutePath().getParent());
            Files.copy(result, outputApk, StandardCopyOption.REPLACE_EXISTING);
            log.accept("输出: " + outputApk);
            return outputApk;
        } finally {
            deleteRecursively(work);
        }
    }

    private static int writePatchedApk(Path inputApk, Path outputApk, List<FlutterPatchRule> rules,
                                       Integer targetSdkOverride, boolean drop32BitAbi, Consumer<String> log)
        throws IOException {
        int applied = 0;
        try (ZipFile zip = new ZipFile(inputApk.toFile());
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(outputApk))) {
            for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
                String name = entry.getName();
                if (entry.isDirectory()) {
                    out.putNextEntry(new ZipEntry(name));
                    out.closeEntry();
                    continue;
                }
                if (drop32BitAbi && name.startsWith("lib/armeabi-v7a/")) {
                    log.accept("移除 32 位库: " + name);
                    continue;
                }
                byte[] data = readEntry(zip, entry);
                if (name.endsWith("/" + LIBAPP) && name.startsWith("lib/")) {
                    String abi = name.substring(4, name.length() - LIBAPP.length() - 1);
                    List<FlutterPatchRule> abiRules = rules.stream().filter(rule -> rule.abi.equals(abi)).toList();
                    if (!abiRules.isEmpty()) {
                        data = applyRules(data, abiRules, abi, log);
                        applied += abiRules.size();
                    }
                } else if (name.equals("AndroidManifest.xml") && targetSdkOverride != null
                    && AndroidManifestPatch.isBinaryManifest(data)) {
                    if (AndroidManifestPatch.setTargetSdkVersion(data, targetSdkOverride)) {
                        log.accept("targetSdkVersion 已改为 " + targetSdkOverride);
                    } else {
                        log.accept("未找到 targetSdkVersion，跳过");
                    }
                }
                writeEntry(out, entry, data);
            }
        }
        return applied;
    }

    static byte[] applyRules(byte[] payload, List<FlutterPatchRule> rules, String abi, Consumer<String> log) {
        byte[] data = payload.clone();
        for (FlutterPatchRule rule : rules) {
            long offset = ElfInspector.fileOffsetForVaddr(data, rule.vaddr);
            int span = Math.max(rule.expected.length, rule.patch.length);
            if (offset < 0 || offset + span > data.length) {
                throw new IllegalArgumentException(
                    String.format("%s: 地址 0x%x 不在文件映射范围内", rule.abi, rule.vaddr));
            }
            for (int i = 0; i < rule.expected.length; i++) {
                if (data[(int) offset + i] != rule.expected[i]) {
                    throw new IllegalArgumentException(String.format(
                        "%s: 0x%x 处字节不匹配，期望 %s 实际 %s（规则: %s）",
                        rule.abi, rule.vaddr,
                        FlutterPatchRule.hex(rule.expected),
                        FlutterPatchRule.hex(slice(data, (int) offset, rule.expected.length)),
                        rule.note));
                }
            }
            System.arraycopy(rule.patch, 0, data, (int) offset, rule.patch.length);
            log.accept(String.format("已补丁 %s 0x%08x  %s", rule.abi, rule.vaddr, rule.note));
        }
        return data;
    }

    private static byte[] slice(byte[] data, int offset, int length) {
        byte[] result = new byte[length];
        System.arraycopy(data, offset, result, 0, length);
        return result;
    }

    private static byte[] readEntry(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream input = zip.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }

    private static void writeEntry(ZipOutputStream out, ZipEntry source, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(source.getName());
        if (source.getTime() >= 0) {
            entry.setTime(source.getTime());
        }
        if (source.getMethod() == ZipEntry.STORED) {
            CRC32 crc = new CRC32();
            crc.update(data);
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(data.length);
            entry.setCompressedSize(data.length);
            entry.setCrc(crc.getValue());
        } else {
            entry.setMethod(ZipEntry.DEFLATED);
        }
        out.putNextEntry(entry);
        out.write(data);
        out.closeEntry();
    }

    private static String javaExecutable() {
        return Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
    }

    private static void deleteRecursively(Path path) {
        try (var walk = Files.walk(path)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(item -> {
                try {
                    Files.deleteIfExists(item);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
