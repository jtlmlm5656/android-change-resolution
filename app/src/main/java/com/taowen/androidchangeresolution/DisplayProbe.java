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
        DisplayDiagnostics diagnostics = DisplayDiagnostics.fromJson(extractJsonObject(output));
        if (!diagnostics.drmAvailable) {
            throw new IllegalStateException("DRM probe failed: " + diagnostics.drmLine());
        }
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

    private String extractJsonObject(String output) {
        int start = output.indexOf('{');
        int end = output.lastIndexOf('}');
        if (start < 0 || end < start) {
            return "";
        }
        return output.substring(start, end + 1);
    }

}
