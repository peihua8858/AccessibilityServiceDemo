package com.peihua.apkads;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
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
    }

    private void loadConfigIntoFields() {
        inputField.setText("");
        outputField.setText(config.outputDirectory);
        apktoolField.setText(config.apktoolJar);
        zipalignField.setText(config.zipalign);
        apksignerField.setText(config.apksignerJar);
        keystoreField.setText(config.keystore);
        aliasField.setText(config.keyAlias);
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
