package com.peihua.apkads;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ScanResult {
    public final Path inputApk;
    public final Path decodedDirectory;
    public final String packageName;
    public final String versionName;
    public final String versionCode;
    public final List<Finding> findings = new ArrayList<>();
    public final Map<String, Integer> sdkFileCounts = new LinkedHashMap<>();

    private ScanResult(Path inputApk, Path decodedDirectory, String packageName, String versionName, String versionCode) {
        this.inputApk = inputApk;
        this.decodedDirectory = decodedDirectory;
        this.packageName = packageName;
        this.versionName = versionName;
        this.versionCode = versionCode;
    }

    public static Builder builder(Path inputApk, Path decodedDirectory) {
        return new Builder(inputApk, decodedDirectory);
    }

    public int patchableCount() {
        return (int) findings.stream().filter(Finding::isPatchable).count();
    }

    public static final class Builder {
        private final Path inputApk;
        private final Path decodedDirectory;
        private String packageName = "";
        private String versionName = "";
        private String versionCode = "";

        private Builder(Path inputApk, Path decodedDirectory) {
            this.inputApk = inputApk;
            this.decodedDirectory = decodedDirectory;
        }

        public Builder packageName(String value) {
            packageName = value;
            return this;
        }

        public Builder versionName(String value) {
            versionName = value;
            return this;
        }

        public Builder versionCode(String value) {
            versionCode = value;
            return this;
        }

        public ScanResult build() {
            return new ScanResult(inputApk, decodedDirectory, packageName, versionName, versionCode);
        }
    }
}
