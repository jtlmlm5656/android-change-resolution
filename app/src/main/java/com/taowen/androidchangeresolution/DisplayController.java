package com.taowen.androidchangeresolution;

import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.Arrays;

/** One workflow for all supported firmware: validate, snapshot, update memory, verify, restore. */
final class DisplayController {
    interface Probe { DisplayDiagnostics read() throws Exception; }
    private final RootShell root;
    private final Probe probe;

    DisplayController(RootShell root, Probe probe) {
        this.root = root;
        this.probe = probe;
    }

    enum Profile {
        QUALCOMM("Qualcomm", false, "vendor.display.hdmi_cfg_idx", null),
        MEDIATEK("MediaTek", true, "persist.vendor.hwcomposer.boot_display_config.display_1",
                "persist.vendor.hwcomposer.boot_display_config.state.display_1");
        final String label;
        final boolean restartRequired;
        final String modeProperty;
        final String enableProperty;
        Profile(String label, boolean restartRequired, String modeProperty, String enableProperty) {
            this.label = label;
            this.restartRequired = restartRequired;
            this.modeProperty = modeProperty;
            this.enableProperty = enableProperty;
        }

        static Profile detect(DisplayDiagnostics diagnostics) {
            if (diagnostics.qualcommModeOverride == diagnostics.mediatekModeOverride) {
                throw new IllegalStateException("No unambiguous supported firmware property interface was detected.");
            }
            return diagnostics.qualcommModeOverride ? QUALCOMM : MEDIATEK;
        }

        Map<String, String> values(DrmMode mode) {
            if (!mode.selectable()) throw new IllegalArgumentException("Unsupported monitor timing.");
            Map<String, String> values = new LinkedHashMap<>();
            if (this == QUALCOMM) {
                values.put(modeProperty, mode.width + ":" + mode.height + ":"
                        + mode.refresh + ":" + (mode.flags & 0xf));
            } else {
                values.put(modeProperty, mode.mediaTekConfig());
                values.put(enableProperty, "ENABLE");
            }
            return values;
        }

        Set<String> keys() {
            return new HashSet<>(enableProperty == null ? Arrays.asList(modeProperty) : Arrays.asList(modeProperty, enableProperty));
        }

        String activation() {
            return restartRequired ? "Restart display service, unlock, and reopen the app. Android UI and apps may reload."
                    : "Replug the external display.";
        }
    }

    Plan configure(int displayId, DrmMode selected) throws Exception {
        root.requireSingleExternalDisplay(displayId);
        DisplayDiagnostics fresh = probe.read();
        Profile profile = Profile.detect(fresh);
        boolean found = false;
        for (DrmMode candidate : fresh.external().modes) if (candidate.sameTiming(selected)) found = true;
        if (!found) throw new IllegalStateException("Monitor timings changed. Load modes again.");
        if (profile.restartRequired) {
            String dump = root.require("dumpsys SurfaceFlinger");
            if (!dump.contains("Display(1), active_config") || dump.contains("Display(2), active_config")) {
                throw new IllegalStateException("Unsupported composer display topology.");
            }
        }
        Map<String, String> previous = new MemoryProperties(root).update(profile.values(selected));
        return new Plan(profile, previous);
    }

    void restore(Profile profile, Map<String, String> previous) throws Exception {
        // Only allow the keys belonging to this firmware profile, including absent values.
        if (!previous.keySet().equals(profile.keys())) {
            throw new IllegalArgumentException("Invalid saved property snapshot.");
        }
        new MemoryProperties(root).update(previous);
    }

    void restart() throws Exception {
        if (Profile.detect(probe.read()) != Profile.MEDIATEK
                || !"running".equals(root.require("getprop init.svc.vendor.hwcomposer"))) {
            throw new IllegalStateException("No supported display-service restart is available.");
        }
        root.require("setprop ctl.restart vendor.hwcomposer");
    }

    static boolean matchesOutput(DisplayDiagnostics diagnostics, int width, int height, float refresh) {
        DrmMode active = diagnostics.external().activeMode;
        return active != null && active.matches(width, height, refresh);
    }

    static final class Plan {
        final Profile profile;
        final Map<String, String> previous;
        Plan(Profile profile, Map<String, String> previous) { this.profile = profile; this.previous = previous; }
    }
}
