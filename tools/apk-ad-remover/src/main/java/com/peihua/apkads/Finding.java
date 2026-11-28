package com.peihua.apkads;

import java.nio.file.Path;
import java.util.Objects;

public final class Finding {
    public enum Severity {
        INFO,
        WARNING,
        HIGH
    }

    public enum Type {
        AD_SDK,
        AD_COMPONENT,
        AD_METHOD,
        POPUP
    }

    public enum PatchStrategy {
        NONE,
        DISABLE_COMPONENT,
        HIDE_AND_RETURN,
        RETURN_ONLY
    }

    public final Severity severity;
    public final Type type;
    public final String title;
    public final Path file;
    public final String detail;
    public final PatchStrategy patchStrategy;
    public final String target;

    private Finding(Builder builder) {
        severity = builder.severity;
        type = builder.type;
        title = builder.title;
        file = builder.file;
        detail = builder.detail;
        patchStrategy = builder.patchStrategy;
        target = builder.target;
    }

    public boolean isPatchable() {
        return patchStrategy != PatchStrategy.NONE;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private Severity severity = Severity.INFO;
        private Type type;
        private String title = "";
        private Path file;
        private String detail = "";
        private PatchStrategy patchStrategy = PatchStrategy.NONE;
        private String target = "";

        public Builder severity(Severity value) {
            severity = Objects.requireNonNull(value);
            return this;
        }

        public Builder type(Type value) {
            type = Objects.requireNonNull(value);
            return this;
        }

        public Builder title(String value) {
            title = value;
            return this;
        }

        public Builder file(Path value) {
            file = value;
            return this;
        }

        public Builder detail(String value) {
            detail = value;
            return this;
        }

        public Builder patchStrategy(PatchStrategy value) {
            patchStrategy = Objects.requireNonNull(value);
            return this;
        }

        public Builder target(String value) {
            target = value;
            return this;
        }

        public Finding build() {
            return new Finding(this);
        }
    }
}
