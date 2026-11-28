package com.peihua.apkads;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

final class ProcessRunner {
    private ProcessRunner() {
    }

    static int run(List<String> command, Path workingDirectory, Consumer<String> logger) throws IOException, InterruptedException {
        logger.accept("> " + String.join(" ", redact(command)));
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workingDirectory != null) {
            builder.directory(workingDirectory.toFile());
        }
        builder.redirectErrorStream(true);
        Process process = builder.start();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), Charset.defaultCharset()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                logger.accept(line);
            }
        }
        return process.waitFor();
    }

    static void runChecked(List<String> command, Path workingDirectory, Consumer<String> logger) throws IOException, InterruptedException {
        int exitCode = run(command, workingDirectory, logger);
        if (exitCode != 0) {
            throw new IOException("命令执行失败，退出码 " + exitCode + ": " + String.join(" ", redact(command)));
        }
    }

    private static List<String> redact(List<String> command) {
        return command.stream().map(ProcessRunner::redact).toList();
    }

    private static String redact(String value) {
        String lower = value.toLowerCase();
        if (lower.startsWith("pass:")) {
            return "pass:***";
        }
        return value;
    }
}
