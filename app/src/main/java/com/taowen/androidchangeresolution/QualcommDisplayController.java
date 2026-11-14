package com.taowen.androidchangeresolution;

import android.view.Display;
import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmMode;
import static com.taowen.androidchangeresolution.RootShell.quote;

final class QualcommDisplayController {
    static final String MODE_OVERRIDE_PROP = "vendor.display.hdmi_cfg_idx";
    private final RootShell root;

    QualcommDisplayController(RootShell root) {
        this.root = root;
    }

    Plan configure(Display.Mode mode, DisplayDiagnostics diagnostics) throws Exception {
        return configure(mode.getPhysicalWidth(), mode.getPhysicalHeight(), mode.getRefreshRate(), diagnostics);
    }

    Plan configure(int width, int height, float refresh, DisplayDiagnostics diagnostics) throws Exception {
        Plan plan = createPlan(width, height, refresh, diagnostics);
        plan.previousValue = root.require("getprop " + MODE_OVERRIDE_PROP);
        try {
            restore(plan.propertyValue);
        } catch (Exception failure) {
            try {
                restore(plan.previousValue);
            } catch (Exception rollback) {
                failure.addSuppressed(rollback);
                throw new IllegalStateException("Qualcomm property update and restoration failed.", failure);
            }
            throw failure;
        }
        return plan;
    }

    void restore(String value) throws Exception {
        root.require("setprop " + MODE_OVERRIDE_PROP + " " + quote(value));
        if (!value.equals(root.require("getprop " + MODE_OVERRIDE_PROP))) {
            throw new IllegalStateException("Qualcomm mode property verification failed.");
        }
    }

    static Plan createPlan(int requestedWidth, int requestedHeight, float requestedRefresh,
                           DisplayDiagnostics diagnostics) {
        if (!diagnostics.qualcommModeOverride) {
            throw new IllegalStateException("No Qualcomm mode-override consumer was detected on this firmware.");
        }
        DrmMode drmMode = diagnostics.bestMatchingDrmMode(requestedWidth, requestedHeight, requestedRefresh);
        if (drmMode == null || !drmMode.selectable()) {
            throw new IllegalStateException("No matching progressive external DRM timing. Load display diagnostics again.");
        }
        int width = drmMode.width;
        int height = drmMode.height;
        int refresh = drmMode.refresh;
        int selector = drmMode.selector;
        String propertyValue = width + ":" + height + ":" + refresh + ":"
                + selector;
        StringBuilder summary = new StringBuilder();
        summary.append("Selector: derived from DRM mode flags. ")
                .append(drmMode.diagnosticLabel());
        summary.append("\nFirmware consumer: ").append(String.join(", ", diagnostics.propertyConsumers));
        return new Plan(propertyValue, summary.toString());
    }

    static final class Plan {
        final String propertyValue;
        final String diagnosticsSummary;
        String previousValue;
        Plan(String propertyValue, String diagnosticsSummary) {
            this.propertyValue = propertyValue;
            this.diagnosticsSummary = diagnosticsSummary;
        }
    }
}
