package com.peihua.apkads;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class ToolConfig {
    public String apktoolJar;
    public String zipalign;
    public String apksignerJar;
    public String outputDirectory;
    public String keystore;
    public String keyAlias;
    public CustomRules customRules = new CustomRules();
    public boolean signApk = true;
    public boolean disableAdComponents;
    public boolean hideAdViews = true;
    public boolean skipAdLoadMethods = true;
    public boolean removePopups = true;
    public boolean backupOriginal;

    public static ToolConfig load() {
        ToolConfig config = new ToolConfig();
        config.applyDefaults();
        Path file = configFile();
        if (!Files.isRegularFile(file)) {
            config.applyEnvironmentOverrides();
            return config;
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        } catch (IOException ignored) {
            return config;
        }
        config.apktoolJar = configuredPath(
            properties.getProperty("apktoolJar"),
            config.apktoolJar,
            "D:\\data\\hisee_mod\\apktool_2.11.1.jar"
        );
        config.zipalign = configuredPath(
            properties.getProperty("zipalign"),
            config.zipalign,
            "D:\\WorkSpace\\android-sdk\\build-tools\\35.0.0\\zipalign.exe"
        );
        config.apksignerJar = configuredPath(
            properties.getProperty("apksignerJar"),
            config.apksignerJar,
            "D:\\WorkSpace\\android-sdk\\build-tools\\35.0.0\\lib\\apksigner.jar"
        );
        config.outputDirectory = properties.getProperty("outputDirectory", config.outputDirectory);
        config.keystore = properties.getProperty("keystore", config.keystore);
        config.keyAlias = properties.getProperty("keyAlias", config.keyAlias);
        config.signApk = Boolean.parseBoolean(properties.getProperty("signApk", "true"));
        config.disableAdComponents = Boolean.parseBoolean(properties.getProperty("disableAdComponents", "false"));
        config.hideAdViews = Boolean.parseBoolean(properties.getProperty("hideAdViews", "true"));
        config.skipAdLoadMethods = Boolean.parseBoolean(properties.getProperty("skipAdLoadMethods", "true"));
        config.removePopups = Boolean.parseBoolean(properties.getProperty("removePopups", "true"));
        config.backupOriginal = Boolean.parseBoolean(properties.getProperty("backupOriginal", "false"));
        config.customRules = CustomRules.fromProperties(properties);
        config.applyEnvironmentOverrides();
        return config;
    }

    public void save() {
        Properties properties = new Properties();
        properties.setProperty("apktoolJar", value(apktoolJar));
        properties.setProperty("zipalign", value(zipalign));
        properties.setProperty("apksignerJar", value(apksignerJar));
        properties.setProperty("outputDirectory", value(outputDirectory));
        properties.setProperty("keystore", value(keystore));
        properties.setProperty("keyAlias", value(keyAlias));
        properties.setProperty("signApk", Boolean.toString(signApk));
        properties.setProperty("disableAdComponents", Boolean.toString(disableAdComponents));
        properties.setProperty("hideAdViews", Boolean.toString(hideAdViews));
        properties.setProperty("skipAdLoadMethods", Boolean.toString(skipAdLoadMethods));
        properties.setProperty("removePopups", Boolean.toString(removePopups));
        properties.setProperty("backupOriginal", Boolean.toString(backupOriginal));
        customRules.toProperties(properties);
        Path file = configFile();
        try {
            Files.createDirectories(file.getParent());
            try (OutputStream output = Files.newOutputStream(file)) {
                properties.store(output, "APK Ad Remover settings");
            }
        } catch (IOException ignored) {
        }
    }

    private void applyDefaults() {
        Path applicationDirectory = applicationDirectory();
        Path bundled = applicationDirectory.resolve("dependencies");
        Path local = Path.of("dependencies").toAbsolutePath().normalize();
        Path projectTools = Path.of("tools", "apk-ad-remover", "dependencies").toAbsolutePath().normalize();
        Path androidSdk = Path.of(System.getenv().getOrDefault("ANDROID_HOME", "D:\\WorkSpace\\android-sdk"));
        Path buildTools = androidSdk.resolve("build-tools").resolve("35.0.0");
        Path project = Path.of("D:\\WorkSpace\\Android\\AccessibilityServiceDemo");
        apktoolJar = firstExisting(
            bundled.resolve("apktool.jar"),
            local.resolve("apktool.jar"),
            projectTools.resolve("apktool.jar"),
            Path.of("D:\\data\\hisee_mod\\apktool_2.11.1.jar")
        );
        zipalign = firstExisting(
            bundled.resolve("zipalign.exe"),
            local.resolve("zipalign.exe"),
            projectTools.resolve("zipalign.exe"),
            buildTools.resolve("zipalign.exe")
        );
        apksignerJar = firstExisting(
            bundled.resolve("apksigner.jar"),
            local.resolve("apksigner.jar"),
            projectTools.resolve("apksigner.jar"),
            buildTools.resolve("lib").resolve("apksigner.jar")
        );
        outputDirectory = Path.of(System.getProperty("user.home"), "Downloads").toString();
        keystore = project.resolve("keystores").resolve("KeyStores").toString();
        keyAlias = "testkey";
    }

    private void applyEnvironmentOverrides() {
        apktoolJar = environmentPath("APKTOOL_JAR", apktoolJar);
        zipalign = environmentPath("ZIPALIGN", zipalign);
        apksignerJar = environmentPath("APKSIGNER_JAR", apksignerJar);
    }

    private static String environmentPath(String name, String fallback) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        Path path = Path.of(value).toAbsolutePath().normalize();
        return Files.isRegularFile(path) ? path.toString() : fallback;
    }

    private static String configuredPath(String configured, String fallback, String legacyDefault) {
        if (configured == null || configured.isBlank()) {
            return fallback;
        }
        Path path = Path.of(configured).toAbsolutePath().normalize();
        if (path.toString().equalsIgnoreCase(Path.of(legacyDefault).toAbsolutePath().normalize().toString())) {
            return fallback;
        }
        return Files.isRegularFile(path) ? path.toString() : fallback;
    }

    private static String firstExisting(Path... candidates) {
        Path fallback = candidates[candidates.length - 1];
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate.toAbsolutePath().normalize().toString();
            }
        }
        return fallback.toAbsolutePath().normalize().toString();
    }

    private static Path applicationDirectory() {
        try {
            Path location = Path.of(ToolConfig.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toAbsolutePath()
                .normalize();
            return location.getParent();
        } catch (Exception exception) {
            return Path.of("").toAbsolutePath().normalize();
        }
    }

    private static Path configFile() {
        return Path.of(System.getProperty("user.home"), ".apk-ad-remover", "config.properties");
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }
}
