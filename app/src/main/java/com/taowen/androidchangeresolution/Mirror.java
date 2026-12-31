package com.taowen.androidchangeresolution;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** One opt-in session per app process. The root worker watches both the file and PID. */
final class Mirror {
    static volatile String status = "已关闭 · 需要 Root";
    private static volatile File session;

    static boolean running() { return session != null; }

    static synchronized void stop() {
        if (session != null) {
            status = session.delete() ? "正在停止…" : "停止失败，请断开外屏";
        }
    }

    static synchronized void start(Context context) throws Exception {
        if (running()) return;
        StringBuilder code = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                context.getAssets().open("mirror/worker.sh"), "UTF-8"))) {
            String line;
            while ((line = in.readLine()) != null) code.append(line).append('\n');
        }
        File flag = File.createTempFile("mirror", ".bin", context.getCodeCacheDir());
        try (InputStream in = context.getAssets().open("mirror/kpad_draw")) {
            Files.copy(in, flag.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        String command = "owner=" + android.os.Process.myPid() + "; flag="
                + RootShell.quote(flag.getAbsolutePath()) + "\n" + code;
        session = flag;
        status = "正在检查外屏…";
        new Thread(() -> supervise(flag, command), "mirror").start();
    }

    private static void supervise(File flag, String command) {
        try {
            Process process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = in.readLine()) != null) status = line;
            }
            if (process.waitFor() != 0) status = "启动失败，请检查 Root 权限和系统兼容性";
        } catch (Exception e) {
            status = "同步失败，请检查 Root 权限";
        } finally {
            synchronized (Mirror.class) {
                if (!flag.exists()) status = "已关闭";
                flag.delete();
                session = null;
            }
        }
    }
}
