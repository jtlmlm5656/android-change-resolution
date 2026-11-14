package com.taowen.androidchangeresolution;

import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmConnector;
import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmMode;

/** Chip-independent Android mode control, only when the shell supports transient preferences. */
final class AndroidDisplayController {
    private final RootShell root;
    private final MediaTekDisplayController.Probe probe;

    AndroidDisplayController(RootShell root, MediaTekDisplayController.Probe probe) {
        this.root = root;
        this.probe = probe;
    }

    void apply(int id, Timing requested, Timing previous) throws Exception {
        root.requireExternalDisplay(id);
        String help = root.run("cmd display help").output;
        if (!help.contains("set-user-preferred-display-mode") || !help.contains("STORE_MODE")) {
            throw new IllegalStateException("This firmware exposes no supported temporary mode-control interface. "
                    + "No persistent-preference fallback is used.");
        }
        try {
            root.require(requested.command(id));
            if (!awaitMode(requested, 8000)) {
                throw new IllegalStateException("Android ignored the mode request or the kernel output did not change.");
            }
        } catch (Exception failure) {
            try {
                root.require(previous.command(id));
                if (!awaitMode(previous, 3000)) throw new IllegalStateException("Kernel output did not return to the previous mode.");
            } catch (Exception rollback) {
                failure.addSuppressed(rollback);
                throw new IllegalStateException(failure.getMessage() + " Restoration also failed: " + rollback.getMessage(), failure);
            }
            throw new IllegalStateException(failure.getMessage() + " Previous temporary mode restored.", failure);
        }
    }

    private boolean awaitMode(Timing requested, long timeout) throws Exception {
        long deadline = System.nanoTime() + timeout * 1000000L;
        do {
            if (matchesOutput(probe.read(), requested)) return true;
            Thread.sleep(250);
        } while (System.nanoTime() < deadline);
        return false;
    }

    static boolean matchesOutput(DisplayDiagnostics diagnostics, Timing requested) {
        int connected = 0;
        boolean matched = false;
        for (DrmConnector connector : diagnostics.drmConnectors) {
            if (!connector.connectedExternal()) continue;
            connected++;
            DrmMode active = connector.activeMode;
            matched = active != null && active.matches(requested.width, requested.height, requested.refresh);
        }
        return connected == 1 && matched;
    }

    static final class Timing {
        final int width;
        final int height;
        final float refresh;

        Timing(int width, int height, float refresh) {
            if (width <= 0 || height <= 0 || !Float.isFinite(refresh) || refresh <= 0) {
                throw new IllegalArgumentException("Invalid display timing.");
            }
            this.width = width;
            this.height = height;
            this.refresh = refresh;
        }

        String command(int id) {
            return "cmd display set-user-preferred-display-mode " + width + " " + height + " "
                    + Float.toString(refresh) + " " + id + " false";
        }
    }
}
