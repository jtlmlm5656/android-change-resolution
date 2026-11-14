package com.taowen.androidchangeresolution;

import android.content.Context;
import android.os.Build;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import static com.taowen.androidchangeresolution.RootShell.quote;

final class DisplayProbe {
    private static final String PROBE_ASSET = "native/arm64-v8a/display-probe";
    private static final String PROBE_FILE_NAME = "display-probe";
    private final Context context;
    private final RootShell root;

    DisplayProbe(Context context, RootShell root) {
        this.context = context.getApplicationContext();
        this.root = root;
    }

    DisplayDiagnostics readDrm() throws Exception {
        String path = ensureExecutable();
        String output = root.require("chmod 700 " + quote(path) + " && " + quote(path) + " drm");
        DisplayDiagnostics diagnostics = DisplayDiagnostics.fromJson(extractJsonObject(output), output, 0);
        if (!diagnostics.drmAvailable) {
            throw new IllegalStateException("DRM probe failed: " + diagnostics.drmLine());
        }
        return diagnostics;
    }

    DisplayDiagnostics readQualcomm() throws Exception {
        String probePath = ensureExecutable();
        String command = "chmod 700 " + quote(probePath)
                + " && LD_LIBRARY_PATH=/vendor/lib64:/system_ext/lib64 "
                + quote(probePath) + " diag external";
        RootShell.Result result = root.run(command);

        String json = extractJsonObject(result.output);
        DisplayDiagnostics diagnostics;
        if (json.isEmpty()) {
            diagnostics = readDrm();
            diagnostics.available = false;
            diagnostics.error = "Optional QTI probe failed (exit=" + result.exitCode
                    + "); DRM diagnostics remain available. " + trimForDisplay(result.output, 600);
        } else {
            diagnostics = DisplayDiagnostics.fromJson(json, result.output, result.exitCode);
        }
        diagnostics.extraDiagnostics = collectRootDisplayDiagnostics();
        return diagnostics;
    }

    private String ensureExecutable() throws Exception {
        boolean arm64 = false;
        for (String abi : Build.SUPPORTED_ABIS) {
            if ("arm64-v8a".equals(abi)) {
                arm64 = true;
                break;
            }
        }
        if (!arm64) {
            throw new IllegalStateException("This build only includes an arm64-v8a display probe.");
        }

        File dir = new File(context.getCodeCacheDir(), "native");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IllegalStateException("Failed to create " + dir);
        }
        File out = new File(dir, PROBE_FILE_NAME);
        try (InputStream in = context.getAssets().open(PROBE_ASSET);
             FileOutputStream fileOut = new FileOutputStream(out, false)) {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) >= 0) {
                fileOut.write(buffer, 0, n);
            }
        }
        if (!out.setExecutable(true, true)) {
            throw new IllegalStateException("Failed to mark display-probe executable");
        }
        out.setReadable(true, true);
        return out.getAbsolutePath();
    }

    private String collectRootDisplayDiagnostics() {
        String command = "printf 'property=" + QualcommDisplayController.MODE_OVERRIDE_PROP + "='"
                + "; getprop " + quote(QualcommDisplayController.MODE_OVERRIDE_PROP)
                + "; printf 'composerPid='"
                + "; pidof vendor.qti.hardware.display.composer-service 2>/dev/null"
                + " || pidof android.hardware.graphics.composer 2>/dev/null || true"
                + "; for d in /sys/class/drm/card*-DP-* /sys/class/drm/card*-HDMI-*; do"
                + " [ -e \"$d/status\" ] || continue;"
                + " name=${d##*/};"
                + " status=$(cat \"$d/status\" 2>/dev/null || true);"
                + " enabled=$(cat \"$d/enabled\" 2>/dev/null || true);"
                + " modes=$(tr '\\n' ',' < \"$d/modes\" 2>/dev/null | sed 's/,$//' || true);"
                + " printf '\\n%s status=%s enabled=%s modes=%s' \"$name\" \"$status\" \"$enabled\" \"$modes\";"
                + " done";
        try {
            RootShell.Result result = root.run(command);
            String value = result.output.trim();
            if (result.exitCode != 0) {
                value = "exit=" + result.exitCode + " " + value;
            }
            return trimForDisplay(value, 1600);
        } catch (Exception e) {
            return "extra diagnostics failed: " + e.getMessage();
        }
    }

    private String extractJsonObject(String output) {
        int start = output.indexOf('{');
        int end = output.lastIndexOf('}');
        if (start < 0 || end < start) {
            return "";
        }
        return output.substring(start, end + 1);
    }

    private static String trimForDisplay(String value, int limit) {
        return value.length() <= limit ? value : value.substring(0, limit) + " ... truncated";
    }
}
