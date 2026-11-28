package com.peihua.apkads;

import java.util.List;

final class AdSdkRules {
    static final List<String> SDK_PREFIXES = List.of(
        "Lcom/google/android/gms/ads/",
        "Lcom/kwad/sdk/",
        "Lcom/qq/e/ads/",
        "Lcom/qq/e/ads",
        "Lcom/bytedance/sdk/openadsdk/",
        "Lcom/baidu/mobads/",
        "Lcom/inmobi/",
        "Lcom/mbridge/msdk/",
        "Lcom/facebook/ads/",
        "Lcom/applovin/",
        "Lcom/unity3d/ads/",
        "Lcom/vungle/",
        "Lcom/anythink/",
        "Lcom/tapjoy/",
        "Lcom/ironsource/",
        "Lcom/huawei/hms/ads/",
        "Lcom/miui/zeus/misdk/",
        "Lcom/tencent/gdt/",
        "Lcom/sigmob/",
        "Lcom/mintegral/",
        "Lcom/pangle/",
        "Lcom/youdao/sdk/"
    );

    private AdSdkRules() {
    }

    static String matchedSdk(String text) {
        for (String prefix : SDK_PREFIXES) {
            if (text.contains(prefix)) {
                return prefix.substring(1, prefix.length() - 1).replace('/', '.');
            }
        }
        return null;
    }

    static boolean isAdComponent(String className) {
        String value = className.toLowerCase();
        return value.contains("adactivity")
            || value.contains("adservice")
            || value.contains("adprovider")
            || value.contains("adreceiver")
            || value.contains("splashad")
            || value.contains("rewardvideo")
            || value.contains("interstitial")
            || value.contains("bannerad")
            || value.contains("nativead")
            || value.contains("fullscreenvideoad")
            || value.contains("adxactivity")
            || value.contains("adxservice");
    }

    static boolean isAdViewClass(String className) {
        String value = className.toLowerCase();
        return value.contains("banner")
            || value.contains("adview")
            || value.contains("adcontainer")
            || value.contains("nativeadview")
            || value.contains("adlayout")
            || value.contains("adwidget")
            || value.contains("adbanner");
    }

    static boolean isStrongAdMethod(String className, String methodName) {
        String[] words = splitCamelCase(methodName);
        boolean startsWithAdAction = words.length > 0 && isAdAction(words[0]);
        boolean hasAdToken = java.util.Arrays.stream(words)
            .anyMatch(word -> word.equalsIgnoreCase("ad") || word.equalsIgnoreCase("ads") || word.equalsIgnoreCase("adx"));
        if (startsWithAdAction && hasAdToken) {
            return true;
        }
        if (methodName.equalsIgnoreCase("setAdData") || methodName.equalsIgnoreCase("loadExpressAd")) {
            return true;
        }
        String type = className.toLowerCase();
        return type.contains("splash")
            && (methodName.equalsIgnoreCase("loadAd") || methodName.equalsIgnoreCase("showAd") || methodName.equalsIgnoreCase("requestAd"));
    }

    static boolean isAdViewMethod(String methodName) {
        String[] words = splitCamelCase(methodName);
        if (words.length == 0 || !isAdAction(words[0])) {
            return methodName.equalsIgnoreCase("setData");
        }
        return java.util.Arrays.stream(words)
            .anyMatch(word -> word.equalsIgnoreCase("ad") || word.equalsIgnoreCase("ads") || word.equalsIgnoreCase("adx"));
    }

    private static boolean isAdAction(String word) {
        return word.equalsIgnoreCase("load")
            || word.equalsIgnoreCase("show")
            || word.equalsIgnoreCase("request")
            || word.equalsIgnoreCase("refresh")
            || word.equalsIgnoreCase("bind")
            || word.equalsIgnoreCase("preload");
    }

    private static String[] splitCamelCase(String value) {
        return value.split("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])");
    }
}
