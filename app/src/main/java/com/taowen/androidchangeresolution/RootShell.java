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
            throw new IllegalStateException("显示命令失败（退出码=" + result.exitCode + "): " + output);
        }
        return output;
    }

    void ensureAvailable() throws Exception {
        Result result;
        try { result = run("id"); }
        catch (java.io.IOException e) { throw new IllegalStateException("无法启动 su，请在 Root 管理器中为有线投屏助手授权。", e); }
        if (result.exitCode != 0 || !result.output.contains("uid=0")) {
            throw new IllegalStateException("应用未获得 Root 权限。\n\n"
                    + "请打开 Magisk、KernelSU 或 APatch，"
                    + "为有线投屏助手授权。\n\n" + result.output.trim());
        }
    }

    void requireExternalDisplay(int id) throws Exception {
        if (id != 0) {
            for (String line : require("cmd display get-displays").split("\n")) {
                if (line.trim().startsWith("Display id " + id + ":") && line.contains("type EXTERNAL")) return;
            }
        }
        throw new IllegalStateException("所选屏幕并非已连接的物理外屏。");
    }

    void requireSingleExternalDisplay(int id) throws Exception {
        requireExternalDisplay(id);
        int count = 0;
        for (String line : require("cmd display get-displays").split("\n")) {
            if (line.trim().startsWith("Display id ") && line.contains("type EXTERNAL")) count++;
        }
        if (count != 1) throw new IllegalStateException("请只连接一个物理外屏。");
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
                        output.toString(StandardCharsets.UTF_8.name()) + (finished ? "" : "\n操作超时"));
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
