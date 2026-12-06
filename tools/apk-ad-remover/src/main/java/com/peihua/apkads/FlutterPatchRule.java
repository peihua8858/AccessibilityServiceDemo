package com.peihua.apkads;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * A single binary patch inside a Flutter AOT payload (libapp.so).
 *
 * <p>Offsets are virtual addresses inside the ELF image; the engine converts
 * them to file offsets. The expected bytes are verified before patching so a
 * rule can never silently corrupt a payload built from a different app.
 */
public final class FlutterPatchRule {
    public final String abi;
    public final long vaddr;
    public final byte[] expected;
    public final byte[] patch;
    public final String note;

    public FlutterPatchRule(String abi, long vaddr, byte[] expected, byte[] patch, String note) {
        this.abi = abi;
        this.vaddr = vaddr;
        this.expected = expected;
        this.patch = patch;
        this.note = note == null ? "" : note;
    }

    public String describe() {
        return String.format("%-12s 0x%08x  %s -> %s  %s",
            abi, vaddr, hex(expected), hex(patch), note);
    }

    public static String hex(byte[] data) {
        StringBuilder builder = new StringBuilder(data.length * 2);
        for (byte value : data) {
            builder.append(String.format("%02x", value));
        }
        return builder.toString();
    }

    public static byte[] parseHex(String text) {
        String cleaned = text.replaceAll("[^0-9a-fA-F]", "");
        if (cleaned.isEmpty() || cleaned.length() % 2 != 0) {
            throw new IllegalArgumentException("十六进制字节长度非法: " + text);
        }
        byte[] data = new byte[cleaned.length() / 2];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) Integer.parseInt(cleaned.substring(i * 2, i * 2 + 2), 16);
        }
        return data;
    }

    public static List<FlutterPatchRule> loadFile(Path file) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
        }
        return fromProperties(properties);
    }

    public static List<FlutterPatchRule> fromProperties(Properties properties) {
        List<FlutterPatchRule> rules = new ArrayList<>();
        int index = 1;
        while (properties.containsKey("rule." + index + ".abi")) {
            String abi = properties.getProperty("rule." + index + ".abi").trim();
            String offset = properties.getProperty("rule." + index + ".offset", "0").trim();
            String expected = properties.getProperty("rule." + index + ".expected", "").trim();
            String patch = properties.getProperty("rule." + index + ".patch", "").trim();
            String note = properties.getProperty("rule." + index + ".note", "").trim();
            long vaddr = offset.startsWith("0x") || offset.startsWith("0X")
                ? Long.parseLong(offset.substring(2).trim(), 16)
                : Long.parseLong(offset);
            rules.add(new FlutterPatchRule(abi, vaddr, parseHex(expected), parseHex(patch), note));
            index++;
        }
        return rules;
    }

    public static void saveFile(Path file, List<FlutterPatchRule> rules) throws IOException {
        saveFile(file, rules, null);
    }

    public static void saveFile(Path file, List<FlutterPatchRule> rules, String title) throws IOException {
        Properties properties = new Properties();
        if (title != null && !title.isBlank()) {
            properties.setProperty("title", title);
        }
        for (int i = 0; i < rules.size(); i++) {
            FlutterPatchRule rule = rules.get(i);
            String prefix = "rule." + (i + 1) + ".";
            properties.setProperty(prefix + "abi", rule.abi);
            properties.setProperty(prefix + "offset", String.format("0x%x", rule.vaddr));
            properties.setProperty(prefix + "expected", hex(rule.expected));
            properties.setProperty(prefix + "patch", hex(rule.patch));
            properties.setProperty(prefix + "note", rule.note);
        }
        try (OutputStream output = Files.newOutputStream(file)) {
            properties.store(new java.io.OutputStreamWriter(output, java.nio.charset.StandardCharsets.UTF_8),
                "Flutter AOT patch rules");
        }
    }

    public static String titleOf(Path file) {
        try (InputStream input = Files.newInputStream(file)) {
            Properties properties = new Properties();
            properties.load(new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
            String title = properties.getProperty("title");
            if (title != null && !title.isBlank()) {
                return title.trim();
            }
        } catch (IOException ignored) {
        }
        return file.getFileName().toString().replaceAll("\\.properties$", "");
    }
}
