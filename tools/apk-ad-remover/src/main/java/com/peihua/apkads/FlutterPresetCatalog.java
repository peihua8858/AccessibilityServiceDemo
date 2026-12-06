package com.peihua.apkads;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Patch presets for Flutter AOT payloads.
 *
 * <p>Bundled presets are shipped inside the tool ({@code /rules/presets.properties}
 * indexes them); user presets live in {@code ~/.apk-ad-remover/presets}. A preset
 * is a plain rule file, so any app analysed with the same tooling can be added
 * without touching the code.
 */
public final class FlutterPresetCatalog {
    public record Preset(String title, String source) {
        public boolean bundled() {
            return source.startsWith("/");
        }
    }

    private FlutterPresetCatalog() {
    }

    public static List<Preset> list() {
        List<Preset> presets = new ArrayList<>();
        Properties index = new Properties();
        try (InputStream input = FlutterPresetCatalog.class.getResourceAsStream("/rules/presets.properties")) {
            if (input != null) {
                index.load(new java.io.InputStreamReader(input, StandardCharsets.UTF_8));
            }
        } catch (IOException ignored) {
        }
        int count = 1;
        while (index.containsKey("preset." + count + ".file")) {
            String file = index.getProperty("preset." + count + ".file").trim();
            String title = index.getProperty("preset." + count + ".title", file).trim();
            presets.add(new Preset(title, "/rules/" + file));
            count++;
        }
        try (Stream<Path> files = Files.list(userPresetDirectory())) {
            files.filter(path -> path.getFileName().toString().endsWith(".properties"))
                .sorted()
                .forEach(path -> presets.add(new Preset(FlutterPatchRule.titleOf(path), path.toString())));
        } catch (IOException ignored) {
        }
        return presets;
    }

    public static List<FlutterPatchRule> load(Preset preset) throws IOException {
        if (!preset.bundled()) {
            return FlutterPatchRule.loadFile(Path.of(preset.source()));
        }
        try (InputStream input = FlutterPresetCatalog.class.getResourceAsStream(preset.source())) {
            if (input == null) {
                throw new IOException("预设文件缺失: " + preset.source());
            }
            Properties properties = new Properties();
            properties.load(new java.io.InputStreamReader(input, StandardCharsets.UTF_8));
            return FlutterPatchRule.fromProperties(properties);
        }
    }

    public static Path saveUserPreset(String title, List<FlutterPatchRule> rules) throws IOException {
        Path directory = userPresetDirectory();
        Files.createDirectories(directory);
        String fileName = title.replaceAll("[^\\p{IsHan}a-zA-Z0-9_-]+", "_");
        if (fileName.isBlank()) {
            fileName = "preset";
        }
        Path file = directory.resolve(fileName + ".properties");
        FlutterPatchRule.saveFile(file, rules, title);
        return file;
    }

    public static Path userPresetDirectory() {
        return Path.of(System.getProperty("user.home"), ".apk-ad-remover", "presets");
    }
}
