package com.taowen.androidchangeresolution;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmConnector;
import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmMode;
import com.taowen.androidchangeresolution.DisplayDiagnostics.QualcommConfig;

public class MainActivity extends Activity implements DisplayManager.DisplayListener {

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Map<Integer, Display.Mode> selectedModes = new HashMap<>();
    private final Map<Integer, Integer> selectedDrmModes = new HashMap<>();

    private final RootShell root = new RootShell();
    private DisplayProbe probe;
    private MediaTekDisplayController mediaTek;
    private final QualcommDisplayController qualcomm = new QualcommDisplayController(root);

    private DisplayManager displayManager;
    private LinearLayout displayContainer;
    private TextView statusView;
    private DisplayDiagnostics qualcommDiagnostics = DisplayDiagnostics.notProbed();
    private DisplayDiagnostics mediaTekDiagnostics = DisplayDiagnostics.notProbed();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        probe = new DisplayProbe(this, root);
        mediaTek = new MediaTekDisplayController(root, probe::readDrm);
        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        setContentView(createContentView());
        refreshDisplays("Ready");
    }

    @Override
    protected void onStart() {
        super.onStart();
        displayManager.registerDisplayListener(this, mainHandler);
    }

    @Override
    protected void onStop() {
        displayManager.unregisterDisplayListener(this);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onDisplayAdded(int displayId) {
        refreshDisplays("Display added: " + displayId);
    }

    @Override
    public void onDisplayRemoved(int displayId) {
        selectedModes.remove(displayId);
        selectedDrmModes.remove(displayId);
        mediaTekDiagnostics = DisplayDiagnostics.notProbed();
        refreshDisplays("Display removed: " + displayId);
    }

    @Override
    public void onDisplayChanged(int displayId) {
        refreshDisplays("Display changed: " + displayId);
    }

    private View createContentView() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setBackgroundColor(color(R.color.app_background));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(20));
        scrollView.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = text("Change Resolution", 22, color(R.color.text_primary), true);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button refreshButton = compactButton("Refresh");
        refreshButton.setOnClickListener(v -> refreshDisplays("Refreshed"));
        header.addView(refreshButton);

        statusView = text("", 13, color(R.color.text_secondary), false);
        statusView.setPadding(0, dp(8), 0, dp(12));
        root.addView(statusView);

        displayContainer = new LinearLayout(this);
        displayContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(displayContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        return scrollView;
    }

    private void refreshDisplays(String status) {
        Display[] displays = displayManager.getDisplays();
        statusView.setText(status + " · displays=" + displays.length);
        displayContainer.removeAllViews();

        for (Display display : displays) {
            ensureSelectedMode(display);
            displayContainer.addView(createDisplayPanel(display));
        }
    }

    private void ensureSelectedMode(Display display) {
        Display.Mode selected = selectedModes.get(display.getDisplayId());
        if (selected == null || !containsMode(display.getSupportedModes(), selected)) {
            selectedModes.put(display.getDisplayId(), display.getMode());
        }
    }

    private View createDisplayPanel(Display display) {
        boolean external = display.getDisplayId() != Display.DEFAULT_DISPLAY;

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(12), dp(14), dp(14));
        panel.setBackground(panelBackground());

        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        panelParams.setMargins(0, 0, 0, dp(12));
        panel.setLayoutParams(panelParams);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(titleRow);

        TextView name = text(display.getName(), 18, color(R.color.text_primary), true);
        titleRow.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView type = pill(external ? "External" : "Default");
        titleRow.addView(type);

        addKeyValue(panel, "Display ID", String.valueOf(display.getDisplayId()));
        addOptionalDisplayValue(panel, "Unique ID", display, "getUniqueId");
        addOptionalDisplayValue(panel, "Address", display, "getAddress");
        addKeyValue(panel, "State", stateName(display.getState()));
        addKeyValue(panel, "Rotation", rotationName(display.getRotation()));
        addKeyValue(panel, "Flags", flagsName(display.getFlags()));
        addOptionalDisplayValue(panel, "Owner package", display, "getOwnerPackageName");
        addOptionalDisplayValue(panel, "Owner uid", display, "getOwnerUid");
        addKeyValue(panel, "Valid", String.valueOf(display.isValid()));

        DisplayMetrics metrics = new DisplayMetrics();
        display.getRealMetrics(metrics);
        if (external) {
            addKeyValue(panel, "Metrics",
                    metrics.widthPixels + "x" + metrics.heightPixels +
                            " px, densityDpi=" + metrics.densityDpi +
                            ", density=" + formatFloat(metrics.density));
        } else {
            addKeyValue(panel, "Density",
                    "densityDpi=" + metrics.densityDpi +
                            ", density=" + formatFloat(metrics.density));
        }
        addKeyValue(panel, "DPI",
                "xdpi=" + formatFloat(metrics.xdpi) + ", ydpi=" + formatFloat(metrics.ydpi));

        if (!external) {
            return panel;
        }

        Display.Mode current = display.getMode();
        addSectionLabel(panel, "Current mode");
        addKeyValue(panel, "Mode", formatMode(current));

        if (isMediaTekDevice()) {
            addMediaTekControls(panel, display);
            return panel;
        }

        addDisplayDiagnostics(panel, current);

        addSectionLabel(panel, "Supported modes");
        RadioGroup modeGroup = new RadioGroup(this);
        modeGroup.setOrientation(RadioGroup.VERTICAL);
        modeGroup.setPadding(0, dp(2), 0, dp(8));
        panel.addView(modeGroup);

        Map<Integer, Display.Mode> radioModes = new HashMap<>();
        Display.Mode selected = selectedModes.get(display.getDisplayId());
        List<Display.Mode> modes = sortedModes(display.getSupportedModes());
        for (Display.Mode mode : modes) {
            RadioButton radio = new RadioButton(this);
            int radioId = View.generateViewId();
            radio.setId(radioId);
            radio.setText(formatMode(mode) + (sameModeId(mode, current) ? "  current" : ""));
            radio.setTextColor(color(R.color.text_primary));
            radio.setTextSize(14);
            radio.setPadding(0, dp(2), 0, dp(2));
            radioModes.put(radioId, mode);
            modeGroup.addView(radio);
            if (sameModeId(mode, selected)) {
                modeGroup.check(radioId);
            }
        }

        modeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            Display.Mode mode = radioModes.get(checkedId);
            if (mode != null) {
                selectedModes.put(display.getDisplayId(), mode);
            }
        });

        Button applyButton = primaryButton("Set selected mode");
        applyButton.setOnClickListener(v -> {
            Display.Mode mode = selectedModes.get(display.getDisplayId());
            if (mode == null) {
                showMessage("No mode selected", "Select one display mode first.");
                return;
            }
            beginForceMode(display, mode);
        });
        panel.addView(applyButton);
        Button verify = compactButton("Verify active output");
        verify.setOnClickListener(v -> executor.execute(() -> {
            try {
                root.ensureAvailable();
                DisplayDiagnostics diagnostics = probe.readDrm();
                android.content.SharedPreferences pending = getPreferences(MODE_PRIVATE);
                if (!pending.contains("pendingWidth")) throw new IllegalStateException("No pending mode request to verify.");
                AndroidDisplayController.Timing target = new AndroidDisplayController.Timing(
                        pending.getInt("pendingWidth", 0), pending.getInt("pendingHeight", 0), pending.getFloat("pendingRefresh", 0));
                if (!AndroidDisplayController.matchesOutput(diagnostics, target)) {
                    throw new IllegalStateException("Kernel output does not match the requested mode yet. Replug the external display and retry.");
                }
                postUi(() -> {
                    qualcommDiagnostics = diagnostics;
                    refreshDisplays("Kernel output verified");
                    showMessage("Output verified", target.width + "x" + target.height + " @ " + target.refresh + " Hz");
                });
            } catch (Exception e) {
                postUi(() -> showError("Output verification failed", e));
            }
        }));
        panel.addView(verify);
        Button restore = compactButton("Restore original display mode");
        restore.setOnClickListener(v -> executor.execute(() -> {
            try {
                root.ensureAvailable();
                android.content.SharedPreferences preferences = getPreferences(MODE_PRIVATE);
                if (!preferences.contains("previousOverride")) {
                    throw new IllegalStateException("No saved property override to restore.");
                }
                qualcomm.restore(preferences.getString("previousOverride", ""));
                preferences.edit().remove("previousOverride").remove("pendingWidth")
                        .remove("pendingHeight").remove("pendingRefresh").apply();
                postUi(() -> showMessage("Original preference restored", "Replug the external display to apply the original mode selection."));
            } catch (Exception e) {
                postUi(() -> showError("Restore failed", e));
            }
        }));
        panel.addView(restore);

        return panel;
    }

    private void addDisplayDiagnostics(LinearLayout panel, Display.Mode current) {
        addSectionLabel(panel, "Display control capabilities");
        addKeyValue(panel, "Mode backend", !qualcommDiagnostics.probed ? "Probe firmware capabilities first"
                : qualcommDiagnostics.qualcommModeOverride ? "Qualcomm property override (replug to apply)"
                : "Android transient preferred mode (if supported)");
        addKeyValue(panel, "Probe", qualcommDiagnostics.statusLine());
        if (qualcommDiagnostics.probed) {
            addKeyValue(panel, "DRM", qualcommDiagnostics.drmLine());
            for (DrmConnector connector : qualcommDiagnostics.drmConnectors) {
                addKeyValue(panel, "DRM connector", connector.format());
                if (connector.connectedExternal()) {
                    for (DrmMode mode : connector.modes) {
                        addKeyValue(panel, "DRM mode", mode.format(current));
                    }
                }
            }
        }
        if (qualcommDiagnostics.available) {
            addKeyValue(panel, "Library", emptyFallback(qualcommDiagnostics.library, "unknown"));
            addKeyValue(panel, "External connected", qualcommDiagnostics.connectedLine());
            addKeyValue(panel, "Active config", qualcommDiagnostics.activeConfigLine());
            addKeyValue(panel, "Config count", qualcommDiagnostics.configCountLine());
            addKeyValue(panel, "Symbols", qualcommDiagnostics.symbolLine());
            if (!qualcommDiagnostics.missingSymbols.isEmpty()) {
                addKeyValue(panel, "Missing symbols", joinLimited(qualcommDiagnostics.missingSymbols, 3));
            }
            if (!qualcommDiagnostics.extraDiagnostics.isEmpty()) {
                addKeyValue(panel, "System",
                        trimForDisplay(qualcommDiagnostics.extraDiagnostics.replace("\n", " | "), 700));
            }
            for (QualcommConfig config : qualcommDiagnostics.configs) {
                addKeyValue(panel, "QTI config", config.format(current));
            }
        } else if (qualcommDiagnostics.probed && !qualcommDiagnostics.rawError().isEmpty()) {
            addKeyValue(panel, "Unavailable", qualcommDiagnostics.rawError());
        }

        Button probeButton = primaryButton("Probe display capabilities");
        probeButton.setOnClickListener(v -> beginQualcommProbe());
        panel.addView(probeButton);
    }

    private void beginQualcommProbe() {
        setBusy("Requesting root for display diagnostics...");
        executor.execute(() -> {
            try {
                root.ensureAvailable();
                DisplayDiagnostics diagnostics = probe.readQualcomm();
                postUi(() -> {
                    qualcommDiagnostics = diagnostics;
                    refreshDisplays("Display diagnostics updated");
                });
            } catch (Exception e) {
                DisplayDiagnostics diagnostics = DisplayDiagnostics.failed(e.getMessage());
                postUi(() -> {
                    qualcommDiagnostics = diagnostics;
                    refreshDisplays("Display diagnostics failed");
                    showError("Display diagnostics failed", e);
                });
            }
        });
    }

    private void beginForceMode(Display display, Display.Mode mode) {
        if (display.getDisplayId() == Display.DEFAULT_DISPLAY) {
            showMessage("Unsupported target", "Only external displays are handled by this build.");
            return;
        }

        setBusy("Requesting root...");
        executor.execute(() -> {
            try {
                root.ensureAvailable();
                root.requireSingleExternalDisplay(display.getDisplayId());
                DisplayDiagnostics diagnostics = probe.readDrm();
                if (diagnostics.qualcommModeOverride) {
                    applyQualcommModeOverride(display, mode, diagnostics);
                } else {
                    Display.Mode previous = display.getMode();
                    new AndroidDisplayController(root, probe::readDrm).apply(display.getDisplayId(),
                            new AndroidDisplayController.Timing(mode.getPhysicalWidth(), mode.getPhysicalHeight(), mode.getRefreshRate()),
                            new AndroidDisplayController.Timing(previous.getPhysicalWidth(), previous.getPhysicalHeight(), previous.getRefreshRate()));
                    postUi(() -> {
                        qualcommDiagnostics = diagnostics;
                        refreshDisplays("Kernel output verified: " + modeSpec(mode));
                    });
                }
            } catch (Exception e) {
                postUi(() -> showError("Mode override failed", e));
            }
        });
    }

    private boolean isMediaTekDevice() {
        String soc = Build.VERSION.SDK_INT >= 31 ? Build.SOC_MANUFACTURER : "";
        return (soc + " " + Build.HARDWARE).toLowerCase(Locale.ROOT).contains("mediatek")
                || Build.HARDWARE.toLowerCase(Locale.ROOT).startsWith("mt");
    }

    private void addMediaTekControls(LinearLayout panel, Display display) {
        addSectionLabel(panel, "MediaTek external display");
        addKeyValue(panel, "Backend", "Temporary memory properties · resets on phone reboot");
        addKeyValue(panel, "Apply", "Requires restarting the display service. Android UI and apps may reload.");
        addKeyValue(panel, "Probe", mediaTekDiagnostics.probed ? mediaTekDiagnostics.drmLine() : "Not probed");
        Button loadModes = primaryButton("Load monitor modes (root)");
        loadModes.setOnClickListener(v -> {
            setBusy("Reading MediaTek DRM modes...");
            executor.execute(() -> {
                try {
                    root.ensureAvailable();
                    root.requireExternalDisplay(display.getDisplayId());
                    DisplayDiagnostics diagnostics = probe.readDrm();
                    postUi(() -> {
                        mediaTekDiagnostics = diagnostics;
                        selectedDrmModes.remove(display.getDisplayId());
                        refreshDisplays("Monitor modes loaded");
                    });
                } catch (Exception e) {
                    postUi(() -> showError("Monitor probe failed", e));
                }
            });
        });
        panel.addView(loadModes);
        List<DrmMode> modes = new ArrayList<>();
        for (DrmConnector connector : mediaTekDiagnostics.drmConnectors) {
            if (connector.connectedExternal()) {
                modes.addAll(connector.modes);
                addKeyValue(panel, "Kernel output", connector.activeMode == null ? "Unavailable"
                        : connector.activeMode.width + "x" + connector.activeMode.height + " @ "
                        + connector.activeMode.refresh + " Hz · " + connector.activeMode.clock + " kHz");
            }
        }
        RadioGroup group = new RadioGroup(this);
        Map<Integer, DrmMode> choices = new HashMap<>();
        for (DrmMode mode : modes) {
            // Interlaced / doublescan modes need different period handling.
            if (!mode.selectable()) continue;
            RadioButton radio = new RadioButton(this);
            radio.setId(View.generateViewId());
            radio.setText(mode.width + "x" + mode.height + " @ " + mode.refresh
                    + " Hz · timing #" + mode.index);
            radio.setTextColor(color(R.color.text_primary));
            choices.put(radio.getId(), mode);
            group.addView(radio);
            if (Integer.valueOf(mode.index).equals(selectedDrmModes.get(display.getDisplayId()))) {
                group.check(radio.getId());
            }
        }
        group.setOnCheckedChangeListener((radios, checkedId) -> {
            DrmMode selected = choices.get(checkedId);
            if (selected != null) selectedDrmModes.put(display.getDisplayId(), selected.index);
        });
        panel.addView(group);
        Button configure = primaryButton("Configure selected monitor mode");
        configure.setEnabled(!choices.isEmpty());
        configure.setOnClickListener(v -> {
            DrmMode mode = choices.get(group.getCheckedRadioButtonId());
            if (mode == null) {
                showMessage("Select a mode", "Choose a monitor timing first.");
                return;
            }
            setBusy("Configuring temporary MediaTek mode...");
            executor.execute(() -> {
                try {
                    root.ensureAvailable();
                    String value = mediaTek.configure(display.getDisplayId(), mode);
                    postUi(() -> {
                        refreshDisplays("Configured " + value + " · restart display service to apply");
                        showMessage("Temporary mode configured", "The active mode has not changed yet.\n\n"
                                + "Tap Restart display service to apply. Android UI and apps may reload. "
                                + "After unlocking, reopen this app and check Current mode.");
                    });
                } catch (Exception e) {
                    postUi(() -> showError("MediaTek configuration failed", e));
                }
            });
        });
        panel.addView(configure);
        Button restore = compactButton("Restore automatic monitor mode");
        restore.setOnClickListener(v -> executor.execute(() -> {
            try {
                root.ensureAvailable();
                mediaTek.restore();
                postUi(() -> refreshDisplays("Original boot preference restored in memory · restart display service"));
            } catch (Exception e) {
                postUi(() -> showError("Restore failed", e));
            }
        }));
        panel.addView(restore);
        Button restart = primaryButton("Restart display service");
        restart.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Restart display service?")
                .setMessage("Android UI and running apps may reload. Unlock your phone and reopen this app "
                        + "to verify Current mode. No phone reboot or system file changes are required.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Restart", (dialog, which) -> executor.execute(() -> {
                    try {
                        root.ensureAvailable();
                        mediaTek.restart();
                    } catch (Exception e) {
                        postUi(() -> showError("Restart failed", e));
                    }
                })).show());
        panel.addView(restart);
    }

    private void applyQualcommModeOverride(Display display, Display.Mode mode, DisplayDiagnostics diagnostics) throws Exception {
        QualcommDisplayController.Plan plan = qualcomm.configure(mode, diagnostics);
        String propertyValue = plan.propertyValue;
        if (!getPreferences(MODE_PRIVATE).contains("previousOverride")) {
            getPreferences(MODE_PRIVATE).edit().putString("previousOverride", plan.previousValue).apply();
        }
        getPreferences(MODE_PRIVATE).edit().putInt("pendingWidth", mode.getPhysicalWidth())
                .putInt("pendingHeight", mode.getPhysicalHeight()).putFloat("pendingRefresh", mode.getRefreshRate()).apply();

        postUi(() -> {
            qualcommDiagnostics = diagnostics;
            refreshDisplays("Configured " + modeSpec(mode));
            showMessage("Mode override configured",
                    "Set " + QualcommDisplayController.MODE_OVERRIDE_PROP + "=" + propertyValue
                            + " for display " + display.getDisplayId() + ".\n\n"
                            + plan.diagnosticsSummary + "\n\n"
                            + "Property configured; active output has not been verified. Replug Type-C, then tap Verify active output.");
        });
    }

    private List<Display.Mode> sortedModes(Display.Mode[] modes) {
        List<Display.Mode> out = new ArrayList<>();
        Collections.addAll(out, modes);
        out.sort(Comparator
                .comparingInt(Display.Mode::getPhysicalWidth).reversed()
                .thenComparing(Comparator.comparingInt(Display.Mode::getPhysicalHeight).reversed())
                .thenComparing(Comparator.comparingDouble(Display.Mode::getRefreshRate).reversed())
                .thenComparingInt(Display.Mode::getModeId));
        return out;
    }

    private boolean containsMode(Display.Mode[] modes, Display.Mode target) {
        for (Display.Mode mode : modes) {
            if (sameModeId(mode, target)) return true;
        }
        return false;
    }

    private boolean sameModeId(Display.Mode a, Display.Mode b) {
        return a != null && b != null && a.getModeId() == b.getModeId();
    }

    private String formatMode(Display.Mode mode) {
        return "#" + mode.getModeId()
                + "  " + mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight()
                + " @ " + formatRefresh(mode.getRefreshRate()) + " Hz";
    }

    private String modeSpec(Display.Mode mode) {
        return mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight()
                + "@" + Math.round(mode.getRefreshRate());
    }

    private String formatRefresh(float refresh) {
        int rounded = Math.round(refresh);
        if (Math.abs(refresh - rounded) < 0.01f) {
            return String.valueOf(rounded);
        }
        return String.format(Locale.US, "%.2f", refresh);
    }

    private String formatFloat(float value) {
        return String.format(Locale.US, "%.2f", value);
    }

    private String emptyFallback(String value, String fallback) {
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }
        return value;
    }

    private String joinLimited(List<String> values, int maxCount) {
        if (values.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        int count = Math.min(values.size(), maxCount);
        for (int i = 0; i < count; i++) {
            if (i > 0) out.append("; ");
            out.append(values.get(i));
        }
        if (values.size() > count) {
            out.append("; +").append(values.size() - count).append(" more");
        }
        return trimForDisplay(out.toString(), 600);
    }

    private String trimForDisplay(String value, int maxChars) {
        if (value == null) return "";
        String clean = value.trim();
        if (clean.length() <= maxChars) return clean;
        return clean.substring(0, Math.max(0, maxChars - 16)) + " ... truncated";
    }

    private String stateName(int state) {
        switch (state) {
            case Display.STATE_OFF:
                return "OFF";
            case Display.STATE_ON:
                return "ON";
            case Display.STATE_DOZE:
                return "DOZE";
            case Display.STATE_DOZE_SUSPEND:
                return "DOZE_SUSPEND";
            case Display.STATE_VR:
                return "VR";
            case Display.STATE_ON_SUSPEND:
                return "ON_SUSPEND";
            case Display.STATE_UNKNOWN:
            default:
                return "UNKNOWN(" + state + ")";
        }
    }

    private String rotationName(int rotation) {
        switch (rotation) {
            case Surface.ROTATION_0:
                return "0";
            case Surface.ROTATION_90:
                return "90";
            case Surface.ROTATION_180:
                return "180";
            case Surface.ROTATION_270:
                return "270";
            default:
                return String.valueOf(rotation);
        }
    }

    private String flagsName(int flags) {
        List<String> names = new ArrayList<>();
        if ((flags & Display.FLAG_SUPPORTS_PROTECTED_BUFFERS) != 0) names.add("PROTECTED");
        if ((flags & Display.FLAG_SECURE) != 0) names.add("SECURE");
        if ((flags & Display.FLAG_PRIVATE) != 0) names.add("PRIVATE");
        if ((flags & Display.FLAG_PRESENTATION) != 0) names.add("PRESENTATION");
        if ((flags & Display.FLAG_ROUND) != 0) names.add("ROUND");
        if (names.isEmpty()) names.add("none");
        return String.join(", ", names) + " (0x" + Integer.toHexString(flags) + ")";
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setIncludeFontPadding(true);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private TextView pill(String value) {
        TextView view = text(value, 12, color(R.color.accent), true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(8), dp(4), dp(8), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.TRANSPARENT);
        bg.setStroke(dp(1), color(R.color.accent));
        bg.setCornerRadius(dp(8));
        view.setBackground(bg);
        return view;
    }

    private Button compactButton(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setMinHeight(dp(36));
        button.setMinimumHeight(dp(36));
        button.setPadding(dp(12), 0, dp(12), 0);
        return button;
    }

    private Button primaryButton(String value) {
        Button button = compactButton(value);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(6), 0, 0);
        button.setLayoutParams(params);
        return button;
    }

    private void addSectionLabel(LinearLayout parent, String value) {
        TextView label = text(value, 14, color(R.color.text_primary), true);
        label.setPadding(0, dp(12), 0, dp(4));
        parent.addView(label);
    }

    private void addKeyValue(LinearLayout parent, String key, String value) {
        TextView row = text(key + ": " + value, 13, color(R.color.text_secondary), false);
        row.setPadding(0, dp(2), 0, dp(2));
        parent.addView(row);
    }

    private void addOptionalDisplayValue(LinearLayout parent, String key, Display display, String methodName) {
        try {
            Method method = Display.class.getDeclaredMethod(methodName);
            method.setAccessible(true);
            Object value = method.invoke(display);
            if (value != null) {
                addKeyValue(parent, key, String.valueOf(value));
            }
        } catch (Exception ignored) {
        }
    }

    private GradientDrawable panelBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color(R.color.panel_background));
        bg.setStroke(dp(1), color(R.color.panel_border));
        bg.setCornerRadius(dp(8));
        return bg;
    }

    private void postUi(Runnable action) {
        mainHandler.post(() -> {
            if (!isFinishing() && !isDestroyed()) action.run();
        });
    }

    private void setBusy(String message) {
        statusView.setText(message);
    }

    private void showMessage(String title, String message) {
        statusView.setText(title);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    private void showError(String title, Exception e) {
        showError(title, e, "");
    }

    private void showError(String title, Exception e, String suffix) {
        String message = e.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = e.getClass().getSimpleName();
        }
        showMessage(title, message + suffix);
    }

    private int color(int resId) {
        return getResources().getColor(resId, getTheme());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

}
