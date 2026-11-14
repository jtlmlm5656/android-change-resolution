package com.taowen.androidchangeresolution;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Runs bounded root commands. Call only from the display worker thread. */
final class RootShell {
    interface Runner {
        Result run(String command) throws Exception;
    }

    private final Runner runner;

    RootShell() {
        this(RootShell::execute);
    }

    RootShell(Runner runner) {
        this.runner = runner;
    }

    Result run(String command) throws Exception {
        return runner.run(command);
    }

    String require(String command) throws Exception {
        Result result = run(command);
        String output = result.output.trim();
        // Android shell commands can report an error with a successful exit code.
        // Match error lines, not diagnostics such as "Result Error No: 0".
        if (result.exitCode != 0 || output.matches("(?is)^(error\\b|exception\\b|unknown command\\b).*")) {
            throw new IllegalStateException("Display command failed (exit=" + result.exitCode + "): " + output);
        }
        return output;
    }

    void ensureAvailable() throws Exception {
        Result result = run("id");
        if (result.exitCode != 0 || !result.output.contains("uid=0")) {
            throw new IllegalStateException("Root was not granted to this app.\n\n"
                    + "Open your root manager (Magisk / KernelSU / APatch) and allow "
                    + "superuser access for Change Resolution.\n\n" + result.output.trim());
        }
    }

    void requireExternalDisplay(int id) throws Exception {
        if (id != 0) {
            for (String line : require("cmd display get-displays").split("\n")) {
                if (line.trim().startsWith("Display id " + id + ":") && line.contains("type EXTERNAL")) return;
            }
        }
        throw new IllegalStateException("The selected display is not a connected physical external display.");
    }

    void requireSingleExternalDisplay(int id) throws Exception {
        requireExternalDisplay(id);
        int count = 0;
        for (String line : require("cmd display get-displays").split("\n")) {
            if (line.trim().startsWith("Display id ") && line.contains("type EXTERNAL")) count++;
        }
        if (count != 1) throw new IllegalStateException("Mode control requires exactly one physical external display.");
    }

    static String quote(String value) {
        return "'" + value.replace("'", "'\"'\"'") + "'";
    }

    private static Result execute(String command) throws Exception {
        Process process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        InputStream input = process.getInputStream();
        Thread reader = new Thread(() -> {
            try (InputStream in = input) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    synchronized (output) {
                        output.write(buffer, 0, count);
                    }
                }
            } catch (java.io.IOException ignored) {
                // Closing the stream after a timeout or cancellation ends this reader.
            }
        }, "root-output-reader");
        reader.setDaemon(true);
        reader.start();
        try {
            boolean finished = process.waitFor(30, TimeUnit.SECONDS);
            if (!finished) process.destroyForcibly();
            reader.join(1000);
            synchronized (output) {
                return new Result(finished ? process.exitValue() : 124,
                        output.toString(StandardCharsets.UTF_8.name()) + (finished ? "" : "\nTimed out"));
            }
        } finally {
            process.destroyForcibly();
            input.close();
        }
    }

    static final class Result {
        final int exitCode;
        final String output;

        Result(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
        }
    }
}
