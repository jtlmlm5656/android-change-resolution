package com.taowen.androidchangeresolution;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** The user owns the session marker. Removing it ends the independent DP worker. */
final class DpSession {
    static final DpSession MIRROR = new DpSession("dp-", "mirror", "kpad_draw");
    static final DpSession AUDIO = new DpSession("audio-", "audio", "route.dex");
    private final String prefix, folder, payload;

    private DpSession(String prefix, String folder, String payload) {
        this.prefix = prefix;
        this.folder = folder;
        this.payload = payload;
    }

    volatile String status = "已关闭 · 需要 Root";
    private File dir;
    private File flag;
    private boolean starting;

    synchronized void init(Context context) {
        if (dir != null) return;
        dir = context.getNoBackupFilesDir();
        File[] files = dir.listFiles((d, name) -> name.startsWith(prefix) && name.endsWith(".bin"));
        if (files == null) return;
        for (File file : files) {
            flag = file;
            if (running()) return;
        }
    }

    private File report() { return new File(flag.getPath() + ".state"); }

    synchronized boolean running() {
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

    synchronized void stop() {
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

    synchronized void start(Context context) throws Exception {
        init(context);
        if (running()) return;
        StringBuilder code = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                context.getAssets().open(folder + "/worker.sh"), "UTF-8"))) {
            String line;
            while ((line = in.readLine()) != null) code.append(line).append('\n');
        }
        File token = File.createTempFile(prefix, ".bin", dir);
        try (InputStream in = context.getAssets().open(folder + "/" + payload)) {
            Files.copy(in, token.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        flag = token;
        Files.createFile(report().toPath());
        starting = true;
        status = "正在检查外屏…";
        String command = "nohup setsid /system/bin/sh -c " + RootShell.quote(code.toString())
                +  " dp-" + folder + " " + RootShell.quote(token.getAbsolutePath())
                + " </dev/null >/dev/null 2>&1 &";
        new Thread(() -> launch(token, command), "mirror-launch").start();
    }

    private void launch(File token, String command) {
        try {
            new RootShell().require(command);
            for (int i = 0; i < 60; i++) {
                Thread.sleep(100);
                synchronized (this) {
                    if (flag != token) return;
                    if (report().length() > 0) {
                        starting = false;
                        return;
                    }
                }
            }
        } catch (Exception ignored) { }
        synchronized (this) {
            if (flag == token) {
                stop();
                status = "服务启动失败，请检查 Root 权限";
            }
        }
    }
}
