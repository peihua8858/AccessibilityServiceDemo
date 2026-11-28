package com.peihua.apkads;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

public final class CustomRules {
    public final List<String> sdkPrefixes = new ArrayList<>();
    public final List<String> classNames = new ArrayList<>();
    public final List<String> methodNames = new ArrayList<>();
    public final List<String> popupClassNames = new ArrayList<>();
    public final List<String> popupMethodNames = new ArrayList<>();
    public boolean removeHiseeNotificationPopup = true;

    public static CustomRules fromProperties(Properties properties) {
        CustomRules rules = new CustomRules();
        rules.sdkPrefixes.addAll(parseList(properties.getProperty("sdkPrefixes", "")));
        rules.classNames.addAll(parseList(properties.getProperty("classNames", "")));
        rules.methodNames.addAll(parseList(properties.getProperty("methodNames", "")));
        rules.popupClassNames.addAll(parseList(properties.getProperty("popupClassNames", "")));
        rules.popupMethodNames.addAll(parseList(properties.getProperty("popupMethodNames", "")));
        rules.removeHiseeNotificationPopup = Boolean.parseBoolean(
            properties.getProperty("removeHiseeNotificationPopup", "true")
        );
        return rules;
    }

    public void toProperties(Properties properties) {
        properties.setProperty("sdkPrefixes", String.join("\n", sdkPrefixes));
        properties.setProperty("classNames", String.join("\n", classNames));
        properties.setProperty("methodNames", String.join("\n", methodNames));
        properties.setProperty("popupClassNames", String.join("\n", popupClassNames));
        properties.setProperty("popupMethodNames", String.join("\n", popupMethodNames));
        properties.setProperty("removeHiseeNotificationPopup", Boolean.toString(removeHiseeNotificationPopup));
    }

    public static CustomRules loadFile(Path file) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        }
        return fromProperties(properties);
    }

    public void saveFile(Path file) throws IOException {
        Properties properties = new Properties();
        toProperties(properties);
        try (OutputStream output = Files.newOutputStream(file)) {
            properties.store(output, "APK Ad Remover custom rules");
        }
    }

    public String matchedSdk(String text) {
        for (String prefix : sdkPrefixes) {
            String normalized = normalizeSdkPrefix(prefix);
            if (normalized.isEmpty()) {
                continue;
            }
            String descriptorPrefix = "L" + normalized.replace('.', '/') + "/";
            if (text.contains(descriptorPrefix) || text.contains(normalized)) {
                return normalized;
            }
        }
        return null;
    }

    public boolean matchesClass(String descriptor) {
        return matchesAny(classNames, descriptor);
    }

    public boolean matchesMethod(String methodName) {
        return matchesAny(methodNames, methodName);
    }

    public boolean matchesPopupClass(String descriptor) {
        return matchesAny(popupClassNames, descriptor);
    }

    public boolean matchesPopupMethod(String methodName) {
        return matchesAny(popupMethodNames, methodName);
    }

    public boolean isHiseeNotificationPopup(String classDescriptor, String methodName) {
        return removeHiseeNotificationPopup
            && classDescriptor.equals("Lcom/hk/hiseexp/fragment/HomeFragment;")
            && methodName.equals("hasOpenNotice");
    }

    public static List<String> parseList(String value) {
        List<String> result = new ArrayList<>();
        if (value == null) {
            return result;
        }
        for (String item : value.split("[\\r\\n,，;；]+")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty() && !result.contains(trimmed)) {
                result.add(trimmed);
            }
        }
        return result;
    }

    public static String normalizeSdkPrefix(String value) {
        String normalized = value.trim().replace('/', '.');
        if (normalized.startsWith("L")) {
            normalized = normalized.substring(1);
        }
        if (normalized.endsWith(".*")) {
            normalized = normalized.substring(0, normalized.length() - 2);
        }
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static boolean matchesAny(List<String> patterns, String value) {
        String descriptor = value == null ? "" : value;
        String className = descriptor.startsWith("L") && descriptor.endsWith(";")
            ? descriptor.substring(1, descriptor.length() - 1).replace('/', '.')
            : descriptor;
        String simpleName = className.substring(className.lastIndexOf('.') + 1);
        for (String rawPattern : patterns) {
            String pattern = rawPattern.trim();
            if (pattern.isEmpty()) {
                continue;
            }
            if (pattern.startsWith("contains:")) {
                String fragment = pattern.substring("contains:".length()).trim();
                if (!fragment.isEmpty() && className.toLowerCase().contains(fragment.toLowerCase())) {
                    return true;
                }
                continue;
            }
            String normalizedPattern = pattern.replace('/', '.');
            if (normalizedPattern.startsWith("L") && normalizedPattern.endsWith(";")) {
                normalizedPattern = normalizedPattern.substring(1, normalizedPattern.length() - 1).replace('/', '.');
            }
            if (normalizedPattern.contains("*")) {
                if (globMatches(normalizedPattern, className) || globMatches(normalizedPattern, simpleName)) {
                    return true;
                }
            } else if (normalizedPattern.equals(className) || normalizedPattern.equals(simpleName)) {
                return true;
            }
        }
        return false;
    }

    private static boolean globMatches(String glob, String value) {
        StringBuilder regex = new StringBuilder("^");
        for (int index = 0; index < glob.length(); index++) {
            char character = glob.charAt(index);
            if (character == '*') {
                regex.append(".*");
            } else {
                regex.append(Pattern.quote(String.valueOf(character)));
            }
        }
        regex.append("$");
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE).matcher(value).matches();
    }
}
