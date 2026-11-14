package com.taowen.androidchangeresolution;

import android.view.Display;
import java.util.List;
import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmMode;
import com.taowen.androidchangeresolution.DisplayDiagnostics.QualcommConfig;
import static com.taowen.androidchangeresolution.RootShell.quote;

final class QualcommDisplayController {
    static final String MODE_OVERRIDE_PROP = "vendor.display.hdmi_cfg_idx";
    private final RootShell root;

    QualcommDisplayController(RootShell root) {
        this.root = root;
    }

    Plan configure(Display.Mode mode, DisplayDiagnostics diagnostics) throws Exception {
        Plan plan = createPlan(mode, diagnostics);
        root.require("setprop " + MODE_OVERRIDE_PROP + " " + quote(plan.propertyValue));
        if (!plan.propertyValue.equals(root.require("getprop " + MODE_OVERRIDE_PROP))) {
            throw new IllegalStateException("Qualcomm mode property verification failed.");
        }
        return plan;
    }

    private Plan createPlan(Display.Mode mode, DisplayDiagnostics diagnostics) {
        List<QualcommConfig> matches = diagnostics.matchingConfigs(mode);
        DrmMode drmMode = diagnostics.bestMatchingDrmMode(mode);
        if (drmMode == null || drmMode.selector <= 0) {
            throw new IllegalStateException(
                    "Could not derive Qualcomm mode selector from DRM connector modes.\n\n"
                            + "Probe status: " + diagnostics.statusLine() + "\n"
                            + "DRM: " + diagnostics.drmLine() + "\n"
                            + "Selected Android mode: " + modeSpec(mode));
        }

        int width = drmMode.width;
        int height = drmMode.height;
        int refresh = drmMode.refresh;
        int selector = drmMode.selector;
        if (!matches.isEmpty()) {
            QualcommConfig config = matches.get(0);
            if (config.width == width && config.height == height) {
                refresh = config.roundedRefresh;
            }
        }

        String propertyValue = width + ":" + height + ":" + refresh + ":"
                + selector;
        StringBuilder summary = new StringBuilder();
        summary.append("Selector: derived from DRM mode flags. ")
                .append(drmMode.diagnosticLabel());
        if (diagnostics.available) {
            summary.append("\nQTI: ").append(diagnostics.configCountLine())
                    .append(", ").append(diagnostics.activeConfigLine());
            if (matches.isEmpty()) {
                summary.append("\nQTI match: none for ").append(modeSpec(mode))
                        .append("; using Android mode dimensions.");
            } else {
                summary.append("\nQTI match: ");
                for (int i = 0; i < matches.size(); i++) {
                    if (i > 0) summary.append(", ");
                    summary.append("#").append(matches.get(i).index);
                }
                if (matches.size() > 1) {
                    summary.append(" (multiple configs share this size/refresh)");
                }
            }
        } else {
            summary.append("\nQTI probe unavailable: ")
                    .append(diagnostics.rawError());
        }
        return new Plan(propertyValue, summary.toString());
    }

    private static String modeSpec(Display.Mode mode) {
        return mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight() + "@" + Math.round(mode.getRefreshRate());
    }

    static final class Plan {
        final String propertyValue;
        final String diagnosticsSummary;
        Plan(String propertyValue, String diagnosticsSummary) {
            this.propertyValue = propertyValue;
            this.diagnosticsSummary = diagnosticsSummary;
        }
    }
}
