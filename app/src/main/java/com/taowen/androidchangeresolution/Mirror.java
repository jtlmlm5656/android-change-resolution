package com.taowen.androidchangeresolution;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** The user owns the session marker. Removing it ends the independent DP worker. */
final class Mirror {
    static volatile String status = "已关闭 · 需要 Root";
    private static File dir;
    private static File flag;
    private static boolean starting;

    static synchronized void init(Context context) {
        if (dir != null) return;
        dir = context.getNoBackupFilesDir();
        File[] files = dir.listFiles((d, name) -> name.startsWith("dp-") && name.endsWith(".bin"));
        if (files == null) return;
        for (File file : files) {
            flag = file;
            if (running()) return;
        }
    }

    private static File report() { return new File(flag.getPath() + ".state"); }

    static synchronized boolean running() {
        if (flag == null) return false;
        if (starting) return true;
        File state = report();
        if (!flag.exists() || Math.abs(System.currentTimeMillis() - state.lastModified()) > 30000) {
            stop();
            return false;
        }
        try {
            String line = new String(Files.readAllBytes(state.toPath()), "UTF-8").trim();
            if (!line.isEmpty()) status = line;
        } catch (Exception ignored) { }
        return true;
    }

    static synchronized void stop() {
        if (flag == null) return;
        if (!flag.delete() && flag.exists()) {
            status = "停止失败，请断开外屏";
            return;
        }
        report().delete();
        flag = null;
        starting = false;
        status = "已关闭";
    }

    static synchronized void start(Context context) throws Exception {
        init(context);
        if (running()) return;
        StringBuilder code = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                context.getAssets().open("mirror/worker.sh"), "UTF-8"))) {
            String line;
            while ((line = in.readLine()) != null) code.append(line).append('\n');
        }
        File token = File.createTempFile("dp-", ".bin", dir);
        try (InputStream in = context.getAssets().open("mirror/kpad_draw")) {
            Files.copy(in, token.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        flag = token;
        Files.createFile(report().toPath());
        starting = true;
        status = "正在检查外屏…";
        String command = "nohup setsid /system/bin/sh -c " + RootShell.quote(code.toString())
                + " dp-mirror " + RootShell.quote(token.getAbsolutePath())
                + " </dev/null >/dev/null 2>&1 &";
        new Thread(() -> launch(token, command), "mirror-launch").start();
    }

    private static void launch(File token, String command) {
        try {
            new RootShell().require(command);
            for (int i = 0; i < 60; i++) {
                Thread.sleep(100);
                synchronized (Mirror.class) {
                    if (flag != token) return;
                    if (report().length() > 0) {
                        starting = false;
                        return;
                    }
                }
            }
        } catch (Exception ignored) { }
        synchronized (Mirror.class) {
            if (flag == token) {
                stop();
                status = "同步启动失败，请检查 Root 权限";
            }
        }
    }
}
