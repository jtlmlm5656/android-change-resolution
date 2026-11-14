package com.taowen.androidchangeresolution;

import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmConnector;
import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmMode;

/** MTK's single-external-display profile, verified on vivo X300 / MT6993. */
final class MediaTekDisplayController {
    static final String CONFIG = "persist.vendor.hwcomposer.boot_display_config.display_1";
    static final String STATE = "persist.vendor.hwcomposer.boot_display_config.state.display_1";

    interface Probe {
        DisplayDiagnostics read() throws Exception;
    }

    private final RootShell root;
    private final Probe probe;

    MediaTekDisplayController(RootShell root, Probe probe) {
        this.root = root;
        this.probe = probe;
    }

    String configure(int displayId, DrmMode mode) throws Exception {
        root.requireExternalDisplay(displayId);
        root.require("grep -aq 'persist.vendor.hwcomposer.boot_display_config.display_' "
                + "/vendor/lib64/hw/hwcomposer.mtk_common.so");
        String dump = root.require("dumpsys SurfaceFlinger");
        if (!dump.contains("Display(1), active_config") || dump.contains("Display(2), active_config")) {
            throw new IllegalStateException("Unsupported MediaTek composer display topology.");
        }
        DisplayDiagnostics fresh = probe.read();
        int connected = 0;
        boolean found = false;
        for (DrmConnector connector : fresh.drmConnectors) {
            if (!connector.connectedExternal()) continue;
            connected++;
            for (DrmMode candidate : connector.modes) {
                if (candidate.sameTiming(mode)) found = true;
            }
        }
        if (connected != 1 || !found) throw new IllegalStateException("Monitor timings changed. Load modes again.");
        String value = mode.mediaTekConfig();
        new MemoryProperties(root).writePair(CONFIG, value, STATE, "ENABLE");
        return value;
    }

    void restore() throws Exception {
        MemoryProperties properties = new MemoryProperties(root);
        String config = properties.readStored(CONFIG);
        String state = properties.readStored(STATE);
        properties.writePair(CONFIG, config, STATE, state);
    }

    void restart() throws Exception {
        if (!"running".equals(root.require("getprop init.svc.vendor.hwcomposer"))) {
            throw new IllegalStateException("MediaTek composer service is not running.");
        }
        root.require("setprop ctl.restart vendor.hwcomposer");
    }
}
