package com.peihua.apkads;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;

public final class DesktopApp extends JFrame {
    private final ToolConfig config = ToolConfig.load();
    private final DefaultTableModel tableModel = new DefaultTableModel(
        new Object[]{"级别", "类型", "标题", "文件", "补丁"}, 0
    ) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    private final JTextField inputField = new JTextField();
    private final JTextField outputField = new JTextField();
    private final JTextField apktoolField = new JTextField();
    private final JTextField zipalignField = new JTextField();
    private final JTextField apksignerField = new JTextField();
    private final JTextField keystoreField = new JTextField();
    private final JTextField aliasField = new JTextField();
    private final JPasswordField storePasswordField = new JPasswordField();
    private final JPasswordField keyPasswordField = new JPasswordField();
    private final JCheckBox signCheckBox = new JCheckBox("重建后签名", config.signApk);
    private final JCheckBox disableComponentsCheckBox = new JCheckBox("禁用识别到的广告组件（可能影响启动，谨慎开启）", config.disableAdComponents);
    private final JCheckBox hideViewsCheckBox = new JCheckBox("隐藏明显广告 View 并直接返回", config.hideAdViews);
    private final JCheckBox skipLoadsCheckBox = new JCheckBox("跳过明显广告加载方法", config.skipAdLoadMethods);
    private final JCheckBox backupCheckBox = new JCheckBox("在输出目录保留原 APK 备份", config.backupOriginal);
    private final JCheckBox removePopupsCheckBox = new JCheckBox("去除命中的弹窗触发方法", config.removePopups);
    private final JCheckBox hiseeNotificationCheckBox = new JCheckBox("内置：去除 Hisee X 首页“通知未开启”弹窗", config.customRules.removeHiseeNotificationPopup);
    private final JTextField flutterRuleField = new JTextField();
    private final JTextArea flutterInfoArea = new JTextArea();
    private final DefaultTableModel flutterRuleModel = new DefaultTableModel(
        new Object[]{"ABI", "地址", "原始字节", "补丁字节", "说明"}, 0
    ) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable flutterRuleTable = new JTable(flutterRuleModel);
    private final JCheckBox align16kCheckBox = new JCheckBox("按 16 KB 对齐重打包 (zipalign -P 16)", true);
    private final JCheckBox compatModeCheckBox = new JCheckBox("降级 targetSdkVersion 到 34（让 Android 16 走 16 KB 兼容模式）", false);
    private final JCheckBox drop32BitCheckBox = new JCheckBox("移除 armeabi-v7a（只保留 64 位）", false);
    private final JButton flutterInspectButton = new JButton("分析 Flutter APK");
    private final JButton flutterApplyButton = new JButton("应用 Flutter 补丁并打包");
    private final JButton flutterPresetButton = new JButton("载入预设...");
    private final JButton flutterSavePresetButton = new JButton("存为我的预设...");
    private final List<FlutterPatchRule> flutterRules = new ArrayList<>();
    private final JTextArea sdkPrefixesArea = new JTextArea(2, 20);
    private final JTextArea classNamesArea = new JTextArea(2, 20);
    private final JTextArea methodNamesArea = new JTextArea(2, 20);
    private final JTextArea popupClassNamesArea = new JTextArea(2, 20);
    private final JTextArea popupMethodNamesArea = new JTextArea(2, 20);
    private final JTextArea logArea = new JTextArea();
    private final JTable findingTable = new JTable(tableModel);
    private final JProgressBar progressBar = new JProgressBar();
    private final JLabel statusLabel = new JLabel("就绪");
    private final JButton scanButton = new JButton("扫描 APK");
    private final JButton startButton = new JButton("开始去广告并打包");
    private final JButton openFolderButton = new JButton("打开输出目录");

    private ScanResult currentScan;
    private Path lastOutputDirectory;
    private boolean busy;

    public DesktopApp() {
        super("APK Ad Remover - APK 去广告工具");
        java.net.URL icon = DesktopApp.class.getResource("/ApkAdRemover.png");
        if (icon != null) {
            setIconImage(new ImageIcon(icon).getImage());
        }
        setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        setSize(1080, 780);
        setMinimumSize(new Dimension(900, 650));
        setLocationRelativeTo(null);
        buildUi();
        loadConfigIntoFields();
        appendLog("工具已启动。先选择 APK 并扫描，确认报告后再执行修改。");
        appendLog("自动补丁存在兼容性风险，建议先安装到测试设备验证。");
        updateButtons();
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        SwingUtilities.invokeLater(() -> new DesktopApp().setVisible(true));
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 12, 12, 12));
        root.add(buildMainPanel(), BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        JScrollPane tableScroll = new JScrollPane(findingTable);
        tableScroll.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        tabs.addTab("扫描报告", tableScroll);
        tabs.addTab("工具与签名", buildSettingsPanel());
        tabs.addTab("自定义规则与弹窗", buildCustomRulesPanel());
        tabs.addTab("Flutter AOT", buildFlutterPanel());
        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        tabs.addTab("运行日志", new JScrollPane(logArea));
        root.add(tabs, BorderLayout.CENTER);

        progressBar.setStringPainted(true);
        progressBar.setVisible(false);
        JPanel statusPanel = new JPanel(new BorderLayout(8, 0));
        statusPanel.add(statusLabel, BorderLayout.CENTER);
        statusPanel.add(progressBar, BorderLayout.EAST);
        statusPanel.add(openFolderButton, BorderLayout.WEST);
        root.add(statusPanel, BorderLayout.SOUTH);
        setContentPane(root);

        inputField.getDocument().addDocumentListener(new SimpleDocumentListener(this::invalidateScan));
        scanButton.addActionListener(event -> scanApk());
        startButton.addActionListener(event -> startPatch());
        openFolderButton.addActionListener(event -> openOutputDirectory());
    }

    private JPanel buildMainPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder("APK 与输出"));
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(5, 5, 5, 5);
        constraints.fill = GridBagConstraints.HORIZONTAL;

        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.weightx = 0;
        panel.add(new JLabel("输入 APK:"), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(inputField, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        panel.add(button("选择...", event -> chooseApkFile()), constraints);

        constraints.gridy = 1;
        constraints.gridx = 0;
        panel.add(new JLabel("输出目录:"), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(outputField, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        panel.add(button("选择...", event -> chooseDirectory(outputField)), constraints);

        constraints.gridy = 2;
        constraints.gridx = 1;
        constraints.gridwidth = 2;
        constraints.anchor = GridBagConstraints.EAST;
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.add(scanButton);
        actions.add(startButton);
        panel.add(actions, constraints);
        return panel;
    }

    private JScrollPane buildSettingsPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(5, 5, 5, 5);
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.WEST;

        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.gridwidth = 3;
        panel.add(new JLabel("工具路径（优先使用内置 dependencies，环境变量可覆盖）"), constraints);
        apktoolField.setToolTipText("环境变量: APKTOOL_JAR");
        zipalignField.setToolTipText("环境变量: ZIPALIGN");
        apksignerField.setToolTipText("环境变量: APKSIGNER_JAR");
        addPathRow(panel, constraints, 1, "apktool JAR:", apktoolField, true);
        addPathRow(panel, constraints, 2, "zipalign:", zipalignField, true);
        addPathRow(panel, constraints, 3, "apksigner JAR:", apksignerField, true);

        constraints.gridy = 4;
        constraints.gridwidth = 3;
        panel.add(new JLabel("补丁选项"), constraints);
        constraints.gridy = 5;
        panel.add(hideViewsCheckBox, constraints);
        constraints.gridy = 6;
        panel.add(skipLoadsCheckBox, constraints);
        constraints.gridy = 7;
        panel.add(disableComponentsCheckBox, constraints);
        constraints.gridy = 8;
        panel.add(backupCheckBox, constraints);

        constraints.gridy = 9;
        panel.add(new JLabel("签名设置"), constraints);
        constraints.gridy = 10;
        panel.add(signCheckBox, constraints);
        addPathRow(panel, constraints, 11, "Keystore:", keystoreField, true);
        constraints.gridx = 0;
        constraints.gridy = 12;
        panel.add(new JLabel("Alias:"), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(aliasField, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        panel.add(new JLabel(), constraints);

        constraints.gridy = 13;
        constraints.gridx = 0;
        panel.add(new JLabel("Store 密码:"), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(storePasswordField, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        panel.add(new JLabel(), constraints);

        constraints.gridy = 14;
        constraints.gridx = 0;
        panel.add(new JLabel("Key 密码:"), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(keyPasswordField, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        panel.add(new JLabel(), constraints);

        constraints.gridy = 15;
        constraints.gridwidth = 3;
        panel.add(new JLabel("项目测试密钥已默认填入 testkey，密码不会保存。禁用广告组件前请确认应用不依赖该组件完成启动。"), constraints);
        return new JScrollPane(panel);
    }

    private JScrollPane buildCustomRulesPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(5, 5, 5, 5);
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.NORTHWEST;

        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.gridwidth = 2;
        panel.add(new JLabel("每行一条；也可用逗号、分号分隔。类名支持完整名、简单名、contains:片段 和 * 通配符。"), constraints);
        constraints.gridy = 1;
        panel.add(new JLabel("类名规则会尝试让该类的 void 方法直接返回；方法名规则会作用于所有匹配类，请先扫描确认，避免误伤。"), constraints);

        addRuleArea(panel, constraints, 2, "SDK 前缀:", sdkPrefixesArea, "例如 com.example.ads、Lcom/vendor/sdk/");
        addRuleArea(panel, constraints, 3, "广告类名:", classNamesArea, "例如 com.example.ads.Banner、contains:adview、*AdView");
        addRuleArea(panel, constraints, 4, "广告方法名:", methodNamesArea, "例如 loadAd、showRewardAd");
        addRuleArea(panel, constraints, 5, "弹窗类名:", popupClassNamesArea, "例如 com.example.NotifyDialog；方法内 new-instance 后调用 show 时命中");
        addRuleArea(panel, constraints, 6, "弹窗触发方法名:", popupMethodNamesArea, "例如 checkNotification、showNotice");

        constraints.gridx = 0;
        constraints.gridy = 7;
        constraints.gridwidth = 2;
        panel.add(removePopupsCheckBox, constraints);
        constraints.gridy = 8;
        panel.add(hiseeNotificationCheckBox, constraints);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.add(button("导入规则...", event -> importRules()));
        buttons.add(button("导出规则...", event -> exportRules()));
        constraints.gridy = 9;
        panel.add(buttons, constraints);

        JTextArea[] areas = {sdkPrefixesArea, classNamesArea, methodNamesArea, popupClassNamesArea, popupMethodNamesArea};
        for (JTextArea area : areas) {
            area.setLineWrap(true);
            area.getDocument().addDocumentListener(new SimpleDocumentListener(this::invalidateScan));
        }
        removePopupsCheckBox.addActionListener(event -> invalidateScan());
        hiseeNotificationCheckBox.addActionListener(event -> invalidateScan());
        return new JScrollPane(panel);
    }

    private JScrollPane buildFlutterPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(5, 5, 5, 5);
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.NORTHWEST;

        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.gridwidth = 4;
        panel.add(new JLabel("Flutter (Dart AOT) 模式：按规则直接改写 libapp.so，用于去广告和去掉强制登录。"), constraints);

        constraints.gridy = 1;
        constraints.gridwidth = 1;
        constraints.weightx = 0;
        panel.add(new JLabel("规则文件:"), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(flutterRuleField, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        panel.add(button("选择...", event -> chooseFlutterRuleFile()), constraints);
        constraints.gridx = 3;
        panel.add(button("导出...", event -> exportFlutterRules()), constraints);

        constraints.gridx = 0;
        constraints.gridy = 2;
        constraints.gridwidth = 4;
        JScrollPane ruleScroll = new JScrollPane(flutterRuleTable);
        ruleScroll.setPreferredSize(new Dimension(900, 220));
        panel.add(ruleScroll, constraints);

        constraints.gridx = 0;
        constraints.gridy = 3;
        constraints.gridwidth = 4;
        JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        options.add(align16kCheckBox);
        options.add(compatModeCheckBox);
        options.add(drop32BitCheckBox);
        panel.add(options, constraints);

        constraints.gridy = 4;
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.add(flutterInspectButton);
        actions.add(flutterApplyButton);
        actions.add(flutterPresetButton);
        actions.add(flutterSavePresetButton);
        panel.add(actions, constraints);

        flutterInfoArea.setEditable(false);
        flutterInfoArea.setLineWrap(true);
        flutterInfoArea.setWrapStyleWord(true);
        flutterInfoArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        constraints.gridy = 5;
        JScrollPane infoScroll = new JScrollPane(flutterInfoArea);
        infoScroll.setPreferredSize(new Dimension(900, 180));
        panel.add(infoScroll, constraints);

        flutterInspectButton.addActionListener(event -> inspectFlutterApk());
        flutterApplyButton.addActionListener(event -> applyFlutterPatches());
        flutterPresetButton.addActionListener(event -> loadFlutterPreset());
        flutterSavePresetButton.addActionListener(event -> saveFlutterPreset());
        return new JScrollPane(panel);
    }

    private void chooseFlutterRuleFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("选择 Flutter 补丁规则");
        chooser.setFileFilter(new FileNameExtensionFilter("规则文件 (*.properties)", "properties"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path file = chooser.getSelectedFile().toPath();
        try {
            applyFlutterRules(FlutterPatchRule.loadFile(file));
            flutterRuleField.setText(file.toString());
            appendLog("已载入 Flutter 规则: " + file);
        } catch (Exception exception) {
            showError("载入规则失败", exception);
        }
    }

    private void exportFlutterRules() {
        if (flutterRules.isEmpty()) {
            JOptionPane.showMessageDialog(this, "当前没有可导出的规则", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导出 Flutter 补丁规则");
        chooser.setFileFilter(new FileNameExtensionFilter("规则文件 (*.properties)", "properties"));
        chooser.setSelectedFile(new File("flutter-aot-rules.properties"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path file = chooser.getSelectedFile().toPath();
        if (!file.getFileName().toString().toLowerCase().endsWith(".properties")) {
            file = file.resolveSibling(file.getFileName() + ".properties");
        }
        try {
            FlutterPatchRule.saveFile(file, flutterRules);
            appendLog("已导出 Flutter 规则: " + file);
        } catch (Exception exception) {
            showError("导出规则失败", exception);
        }
    }

    private void loadFlutterPreset() {
        List<FlutterPresetCatalog.Preset> presets = FlutterPresetCatalog.list();
        if (presets.isEmpty()) {
            showError("载入预设失败", new IOException("没有可用预设"));
            return;
        }
        String[] titles = presets.stream().map(FlutterPresetCatalog.Preset::title).toArray(String[]::new);
        int choice = JOptionPane.showOptionDialog(this, "选择要载入的补丁预设:", "载入预设",
            JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, titles, titles[0]);
        if (choice < 0) {
            return;
        }
        FlutterPresetCatalog.Preset preset = presets.get(choice);
        try {
            applyFlutterRules(FlutterPresetCatalog.load(preset));
            flutterRuleField.setText("预设：" + preset.title());
            appendLog("已载入预设: " + preset.title());
        } catch (Exception exception) {
            showError("载入预设失败", exception);
        }
    }

    private void saveFlutterPreset() {
        if (flutterRules.isEmpty()) {
            showError("保存预设失败", new IllegalStateException("当前没有规则可保存"));
            return;
        }
        String title = JOptionPane.showInputDialog(this, "预设名称（例如 App 名称 + 版本）:");
        if (title == null || title.isBlank()) {
            return;
        }
        try {
            Path file = FlutterPresetCatalog.saveUserPreset(title.trim(), flutterRules);
            flutterRuleField.setText("我的预设：" + title.trim());
            appendLog("已保存预设: " + file);
        } catch (Exception exception) {
            showError("保存预设失败", exception);
        }
    }

    private void applyFlutterRules(List<FlutterPatchRule> rules) {
        flutterRules.clear();
        flutterRules.addAll(rules);
        flutterRuleModel.setRowCount(0);
        for (FlutterPatchRule rule : rules) {
            flutterRuleModel.addRow(new Object[]{
                rule.abi,
                String.format("0x%08x", rule.vaddr),
                FlutterPatchRule.hex(rule.expected),
                FlutterPatchRule.hex(rule.patch),
                rule.note
            });
        }
    }

    private void inspectFlutterApk() {
        Path input = validateInput();
        if (input == null) {
            return;
        }
        setBusy(true, "正在分析 Flutter APK...");
        SwingWorker<FlutterAotEngine.Info, Void> worker = new SwingWorker<>() {
            @Override
            protected FlutterAotEngine.Info doInBackground() throws Exception {
                return FlutterAotEngine.inspect(input);
            }

            @Override
            protected void done() {
                try {
                    FlutterAotEngine.Info info = get();
                    StringBuilder text = new StringBuilder();
                    text.append("Flutter 应用: ").append(info.flutter ? "是" : "否").append('\n');
                    text.append("ABI: ").append(info.abis).append('\n');
                    text.append("libapp.so 大小: ").append(info.abiSizes).append('\n');
                    text.append("targetSdkVersion: ").append(info.targetSdkVersion).append('\n');
                    if (info.alignmentIssues.isEmpty()) {
                        text.append("16 KB 对齐: 全部通过\n");
                    } else {
                        text.append("16 KB 对齐: 以下库未对齐（需要厂商重新编译，补丁无法修复）\n");
                        info.alignmentIssues.forEach((key, value) -> text.append("  - ").append(key)
                            .append(" -> ").append(value).append('\n'));
                    }
                    flutterInfoArea.setText(text.toString());
                    statusLabel.setText(info.flutter ? "已识别 Flutter APK" : "未检测到 libapp.so，不是 Flutter 应用");
                    appendLog(text.toString().trim());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    showError("分析被中断", exception);
                } catch (ExecutionException exception) {
                    showError("分析失败", exception.getCause());
                } finally {
                    setBusy(false, "就绪");
                }
            }
        };
        worker.execute();
    }

    private void applyFlutterPatches() {
        Path input = validateInput();
        if (input == null) {
            return;
        }
        if (flutterRules.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先载入补丁规则（可点“载入内置预设”）", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!validateBuildSettings()) {
            return;
        }
        syncConfigFromFields();
        config.save();
        Path outputDirectory = Path.of(config.outputDirectory).toAbsolutePath().normalize();
        String baseName = input.getFileName().toString().replaceAll("\\.apk$", "");
        Path output = outputDirectory.resolve(baseName + "_flutter_patched.apk");
        Integer targetSdk = compatModeCheckBox.isSelected() ? Integer.valueOf(34) : null;
        setBusy(true, "正在改写 libapp.so 并重新打包...");
        SwingWorker<Path, Void> worker = new SwingWorker<>() {
            @Override
            protected Path doInBackground() throws Exception {
                return FlutterAotEngine.process(input, output, flutterRules, config,
                    align16kCheckBox.isSelected(), targetSdk, drop32BitCheckBox.isSelected(),
                    new String(storePasswordField.getPassword()), new String(keyPasswordField.getPassword()),
                    DesktopApp.this::appendLog);
            }

            @Override
            protected void done() {
                try {
                    Path result = get();
                    statusLabel.setText("已生成: " + result);
                    appendLog("完成: " + result);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    showError("打包被中断", exception);
                } catch (ExecutionException exception) {
                    showError("打包失败", exception.getCause());
                } finally {
                    setBusy(false, "就绪");
                }
            }
        };
        worker.execute();
    }

    private void addRuleArea(JPanel panel, GridBagConstraints constraints, int row, String label, JTextArea area, String example) {
        constraints.gridx = 0;
        constraints.gridy = row;
        constraints.weightx = 0;
        constraints.gridwidth = 1;
        panel.add(new JLabel(label), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.BOTH;
        area.setToolTipText(example);
        panel.add(new JScrollPane(area), constraints);
        constraints.fill = GridBagConstraints.HORIZONTAL;
    }

    private void importRules() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导入自定义规则");
        chooser.setFileFilter(new FileNameExtensionFilter("规则文件 (*.properties)", "properties"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            CustomRules rules = CustomRules.loadFile(chooser.getSelectedFile().toPath());
            sdkPrefixesArea.setText(String.join("\n", rules.sdkPrefixes));
            classNamesArea.setText(String.join("\n", rules.classNames));
            methodNamesArea.setText(String.join("\n", rules.methodNames));
            popupClassNamesArea.setText(String.join("\n", rules.popupClassNames));
            popupMethodNamesArea.setText(String.join("\n", rules.popupMethodNames));
            hiseeNotificationCheckBox.setSelected(rules.removeHiseeNotificationPopup);
            syncConfigFromFields();
            config.save();
            invalidateScan();
            appendLog("已导入规则: " + chooser.getSelectedFile());
        } catch (Exception exception) {
            showError("导入规则失败", exception);
        }
    }

    private void exportRules() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导出自定义规则");
        chooser.setFileFilter(new FileNameExtensionFilter("规则文件 (*.properties)", "properties"));
        chooser.setSelectedFile(new File("apk-ad-remover-rules.properties"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path file = chooser.getSelectedFile().toPath();
        if (!file.getFileName().toString().toLowerCase().endsWith(".properties")) {
            file = file.resolveSibling(file.getFileName() + ".properties");
        }
        try {
            syncConfigFromFields();
            config.customRules.saveFile(file);
            appendLog("已导出规则: " + file);
        } catch (Exception exception) {
            showError("导出规则失败", exception);
        }
    }

    private void addPathRow(JPanel panel, GridBagConstraints constraints, int row, String label, JTextField field, boolean browse) {
        constraints.gridx = 0;
        constraints.gridy = row;
        constraints.weightx = 0;
        constraints.gridwidth = 1;
        panel.add(new JLabel(label), constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        panel.add(field, constraints);
        constraints.gridx = 2;
        constraints.weightx = 0;
        panel.add(browse ? button("选择...", event -> chooseFile(field, label, false)) : new JLabel(), constraints);
    }

    private void chooseApkFile() {
        chooseFile(inputField, "选择 APK", true);
    }

    private void chooseFile(JTextField target, String title, boolean apkOnly) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        if (apkOnly) {
            chooser.setFileFilter(new FileNameExtensionFilter("Android APK (*.apk)", "apk"));
        }
        String current = target.getText().trim();
        if (!current.isBlank()) {
            File file = new File(current);
            if (file.getParentFile() != null) {
                chooser.setCurrentDirectory(file.getParentFile());
            }
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            target.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void chooseDirectory(JTextField target) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("选择输出目录");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        String current = target.getText().trim();
        if (!current.isBlank()) {
            File file = new File(current);
            if (file.isDirectory()) {
                chooser.setCurrentDirectory(file);
            }
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            target.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void scanApk() {
        Path input = validateInput();
        if (input == null) {
            return;
        }
        syncConfigFromFields();
        config.save();
        currentScan = null;
        tableModel.setRowCount(0);
        logArea.setText("");
        setBusy(true, "正在扫描 APK...");
        SwingWorker<ScanResult, Void> worker = new SwingWorker<>() {
            @Override
            protected ScanResult doInBackground() throws Exception {
                AdRemovalEngine engine = new AdRemovalEngine(
                    config,
                    new String(storePasswordField.getPassword()),
                    new String(keyPasswordField.getPassword()),
                    DesktopApp.this::appendLog
                );
                return engine.scan(input);
            }

            @Override
            protected void done() {
                try {
                    currentScan = get();
                    populateTable(currentScan);
                    statusLabel.setText("扫描完成: " + currentScan.packageName + " " + currentScan.versionName
                        + "，可应用补丁 " + currentScan.patchableCount() + " 项");
                    if (currentScan.patchableCount() == 0) {
                        appendLog("未发现可自动处理的广告方法或组件。可以查看报告，或手动分析后添加规则。");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    showError("扫描被中断", exception);
                } catch (ExecutionException exception) {
                    showError("扫描失败", exception.getCause());
                } finally {
                    setBusy(false, "就绪");
                }
            }
        };
        worker.execute();
    }

    private void startPatch() {
        if (currentScan == null) {
            JOptionPane.showMessageDialog(this, "请先扫描 APK", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (currentScan.patchableCount() == 0) {
            JOptionPane.showMessageDialog(this, "没有可自动处理的广告特征", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!validateBuildSettings()) {
            return;
        }
        syncConfigFromFields();
        config.save();
        setBusy(true, "正在修改、重建并签名...");
        SwingWorker<AdRemovalEngine.PatchResult, Void> worker = new SwingWorker<>() {
            @Override
            protected AdRemovalEngine.PatchResult doInBackground() throws Exception {
                AdRemovalEngine engine = new AdRemovalEngine(
                    config,
                    new String(storePasswordField.getPassword()),
                    new String(keyPasswordField.getPassword()),
                    DesktopApp.this::appendLog
                );
                return engine.patchAndBuild(currentScan);
            }

            @Override
            protected void done() {
                try {
                    AdRemovalEngine.PatchResult result = get();
                    lastOutputDirectory = result.outputApk.getParent();
                    statusLabel.setText("完成: " + result.outputApk.getFileName());
                    appendLog("处理完成，禁用组件 " + result.components + " 个，修改方法 " + result.methods + " 个。");
                    JOptionPane.showMessageDialog(DesktopApp.this,
                        "输出 APK:\n" + result.outputApk + "\n\n报告:\n" + result.report,
                        "处理完成",
                        JOptionPane.INFORMATION_MESSAGE);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    showError("处理被中断", exception);
                } catch (ExecutionException exception) {
                    showError("处理失败", exception.getCause());
                } finally {
                    setBusy(false, "就绪");
                }
            }
        };
        worker.execute();
    }

    private Path validateInput() {
        String value = inputField.getText().trim();
        if (value.isBlank() || !Files.isRegularFile(Path.of(value))) {
            JOptionPane.showMessageDialog(this, "请选择有效的 APK 文件", "参数错误", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return Path.of(value).toAbsolutePath().normalize();
    }

    private boolean validateBuildSettings() {
        if (outputField.getText().trim().isBlank()) {
            JOptionPane.showMessageDialog(this, "请选择输出目录", "参数错误", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (signCheckBox.isSelected()) {
            if (!Files.isRegularFile(Path.of(keystoreField.getText().trim()))) {
                JOptionPane.showMessageDialog(this, "签名密钥不存在", "参数错误", JOptionPane.WARNING_MESSAGE);
                return false;
            }
            if (aliasField.getText().trim().isBlank()) {
                JOptionPane.showMessageDialog(this, "请填写签名 Alias", "参数错误", JOptionPane.WARNING_MESSAGE);
                return false;
            }
        }
        return true;
    }

    private void populateTable(ScanResult scan) {
        tableModel.setRowCount(0);
        for (Finding finding : scan.findings) {
            tableModel.addRow(new Object[]{
                severityText(finding.severity),
                typeText(finding.type),
                finding.title,
                finding.file == null ? "" : finding.file.getFileName().toString(),
                patchText(finding.patchStrategy)
            });
        }
    }

    private void invalidateScan() {
        if (busy) {
            return;
        }
        currentScan = null;
        tableModel.setRowCount(0);
        statusLabel.setText("就绪");
        updateButtons();
    }

    private void syncConfigFromFields() {
        config.apktoolJar = apktoolField.getText().trim();
        config.zipalign = zipalignField.getText().trim();
        config.apksignerJar = apksignerField.getText().trim();
        config.outputDirectory = outputField.getText().trim();
        config.keystore = keystoreField.getText().trim();
        config.keyAlias = aliasField.getText().trim();
        config.signApk = signCheckBox.isSelected();
        config.disableAdComponents = disableComponentsCheckBox.isSelected();
        config.hideAdViews = hideViewsCheckBox.isSelected();
        config.skipAdLoadMethods = skipLoadsCheckBox.isSelected();
        config.backupOriginal = backupCheckBox.isSelected();
        config.removePopups = removePopupsCheckBox.isSelected();
        config.customRules.removeHiseeNotificationPopup = hiseeNotificationCheckBox.isSelected();
        config.customRules.sdkPrefixes.clear();
        config.customRules.sdkPrefixes.addAll(CustomRules.parseList(sdkPrefixesArea.getText()));
        config.customRules.classNames.clear();
        config.customRules.classNames.addAll(CustomRules.parseList(classNamesArea.getText()));
        config.customRules.methodNames.clear();
        config.customRules.methodNames.addAll(CustomRules.parseList(methodNamesArea.getText()));
        config.customRules.popupClassNames.clear();
        config.customRules.popupClassNames.addAll(CustomRules.parseList(popupClassNamesArea.getText()));
        config.customRules.popupMethodNames.clear();
        config.customRules.popupMethodNames.addAll(CustomRules.parseList(popupMethodNamesArea.getText()));
    }

    private void loadConfigIntoFields() {
        inputField.setText("");
        outputField.setText(config.outputDirectory);
        apktoolField.setText(config.apktoolJar);
        zipalignField.setText(config.zipalign);
        apksignerField.setText(config.apksignerJar);
        keystoreField.setText(config.keystore);
        aliasField.setText(config.keyAlias);
        removePopupsCheckBox.setSelected(config.removePopups);
        hiseeNotificationCheckBox.setSelected(config.customRules.removeHiseeNotificationPopup);
        sdkPrefixesArea.setText(String.join("\n", config.customRules.sdkPrefixes));
        classNamesArea.setText(String.join("\n", config.customRules.classNames));
        methodNamesArea.setText(String.join("\n", config.customRules.methodNames));
        popupClassNamesArea.setText(String.join("\n", config.customRules.popupClassNames));
        popupMethodNamesArea.setText(String.join("\n", config.customRules.popupMethodNames));
        Path projectKeystore = Path.of("D:\\WorkSpace\\Android\\AccessibilityServiceDemo\\keystores\\KeyStores")
            .toAbsolutePath()
            .normalize();
        Path selectedKeystore = Path.of(keystoreField.getText().trim()).toAbsolutePath().normalize();
        if (selectedKeystore.equals(projectKeystore) && aliasField.getText().trim().equals("testkey")) {
            storePasswordField.setText("testkey");
            keyPasswordField.setText("testkey");
        }
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        scanButton.setEnabled(!value);
        startButton.setEnabled(!value && currentScan != null && currentScan.patchableCount() > 0);
        inputField.setEnabled(!value);
        progressBar.setVisible(value);
        progressBar.setIndeterminate(value);
        statusLabel.setText(message);
        updateButtons();
    }

    private void updateButtons() {
        startButton.setEnabled(!busy && currentScan != null && currentScan.patchableCount() > 0);
        openFolderButton.setEnabled(!busy && (lastOutputDirectory != null || !outputField.getText().trim().isBlank()));
    }

    private void openOutputDirectory() {
        try {
            Path directory = lastOutputDirectory != null
                ? lastOutputDirectory
                : Path.of(outputField.getText().trim()).toAbsolutePath();
            if (!Files.isDirectory(directory)) {
                JOptionPane.showMessageDialog(this, "输出目录不存在", "提示", JOptionPane.WARNING_MESSAGE);
                return;
            }
            Desktop.getDesktop().open(directory.toFile());
        } catch (Exception exception) {
            showError("无法打开输出目录", exception);
        }
    }

    private void appendLog(String message) {
        SwingUtilities.invokeLater(() -> {
            String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
            logArea.append("[" + time + "] " + message + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private void showError(String title, Throwable error) {
        String message = error == null ? "未知错误" : error.getMessage();
        appendLog(title + ": " + message);
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.ERROR_MESSAGE);
    }

    private static JButton button(String text, java.awt.event.ActionListener listener) {
        JButton button = new JButton(text);
        button.addActionListener(listener);
        return button;
    }

    private static String severityText(Finding.Severity severity) {
        return switch (severity) {
            case INFO -> "信息";
            case WARNING -> "警告";
            case HIGH -> "高风险";
        };
    }

    private static String typeText(Finding.Type type) {
        return switch (type) {
            case AD_SDK -> "广告 SDK";
            case AD_COMPONENT -> "广告组件";
            case AD_METHOD -> "广告方法";
            case POPUP -> "弹窗";
        };
    }

    private static String patchText(Finding.PatchStrategy strategy) {
        return switch (strategy) {
            case NONE -> "仅报告";
            case DISABLE_COMPONENT -> "禁用组件";
            case HIDE_AND_RETURN -> "隐藏并返回";
            case RETURN_ONLY -> "直接返回";
        };
    }

    private static final class SimpleDocumentListener implements javax.swing.event.DocumentListener {
        private final Runnable changed;

        private SimpleDocumentListener(Runnable changed) {
            this.changed = changed;
        }

        @Override
        public void insertUpdate(javax.swing.event.DocumentEvent event) {
            changed.run();
        }

        @Override
        public void removeUpdate(javax.swing.event.DocumentEvent event) {
            changed.run();
        }

        @Override
        public void changedUpdate(javax.swing.event.DocumentEvent event) {
            changed.run();
        }
    }
}
