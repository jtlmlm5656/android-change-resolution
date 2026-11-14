package com.taowen.androidchangeresolution;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmConnector;
import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmMode;

public class MainActivity extends Activity implements DisplayManager.DisplayListener {

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final RootShell root = new RootShell();
    private DisplayProbe probe;
    private DisplayController controller;
    private DisplayManager displayManager;
    private LinearLayout displayContainer;
    private TextView statusView;
    private DisplayDiagnostics diagnostics = DisplayDiagnostics.notProbed();
    private DrmMode selected;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        probe = new DisplayProbe(this, root);
        controller = new DisplayController(root, probe::readDrm);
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
        selected = null;
        diagnostics = DisplayDiagnostics.notProbed();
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

        TextView title = text(getString(R.string.app_name), 22, color(R.color.text_primary), true);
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
            displayContainer.addView(createDisplayPanel(display));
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

        addModeControls(panel, display);
        return panel;
    }

    private void addModeControls(LinearLayout panel, Display display) {
        addSectionLabel(panel, "External display mode");
        addKeyValue(panel, "Control", "Temporary memory properties · cleared by phone reboot");
        Button load = primaryButton("Load monitor modes (root)");
        load.setOnClickListener(v -> runAction("Loading monitor modes...", () -> {
            root.requireSingleExternalDisplay(display.getDisplayId());
            DisplayDiagnostics fresh = probe.readDrm();
            postUi(() -> { diagnostics = fresh; selected = null; refreshDisplays("Monitor modes loaded"); });
        }));
        panel.addView(load);
        if (diagnostics.probed) {
            addKeyValue(panel, "DRM", diagnostics.drmLine());
            try {
                DisplayController.Profile profile = DisplayController.Profile.detect(diagnostics);
                addKeyValue(panel, "Firmware interface", profile.label);
                addKeyValue(panel, "Apply", profile.activation());
                DrmConnector connector = diagnostics.external();
                DrmMode active = connector.activeMode;
                addKeyValue(panel, "Kernel output", active == null ? "Unavailable" : modeLabel(active));
                RadioGroup group = new RadioGroup(this);
                Map<Integer, DrmMode> choices = new HashMap<>();
                for (DrmMode mode : connector.modes) {
                    if (!mode.selectable()) continue;
                    RadioButton radio = new RadioButton(this);
                    radio.setId(View.generateViewId());
                    radio.setText(modeLabel(mode) + " · timing #" + mode.index);
                    radio.setTextColor(color(R.color.text_primary));
                    choices.put(radio.getId(), mode);
                    group.addView(radio);
                    if (mode.sameTiming(selected)) group.check(radio.getId());
                }
                group.setOnCheckedChangeListener((radios, checked) -> selected = choices.get(checked));
                panel.addView(group);
                Button configure = primaryButton("Configure selected mode");
                configure.setOnClickListener(v -> {
                    DrmMode mode = selected;
                    if (mode == null) { showMessage("Select a mode", "Choose a monitor timing first."); return; }
                    runAction("Configuring temporary mode...", () -> {
                        android.content.SharedPreferences prefs = getPreferences(MODE_PRIVATE);
                        if (prefs.contains("originalProperties") && !profile.name().equals(prefs.getString("profile", ""))) {
                            throw new IllegalStateException("Restore the saved configuration before changing firmware interfaces.");
                        }
                        DisplayController.Plan plan = controller.configure(display.getDisplayId(), mode);
                        android.content.SharedPreferences.Editor editor = prefs.edit();
                        if (!prefs.contains("originalProperties")) {
                            org.json.JSONObject snapshot = new org.json.JSONObject();
                            for (Map.Entry<String, String> entry : plan.previous.entrySet()) {
                                snapshot.put(entry.getKey(), entry.getValue() == null ? org.json.JSONObject.NULL : entry.getValue());
                            }
                            editor.putString("originalProperties", snapshot.toString()).putString("profile", plan.profile.name());
                        }
                        if (!editor.putInt("width", mode.width).putInt("height", mode.height)
                                .putFloat("refresh", mode.refresh).commit()) {
                            controller.restore(plan.profile, plan.previous);
                            throw new IllegalStateException("Could not save the restore snapshot; previous properties restored.");
                        }
                        postUi(() -> showMessage("Mode configured", "Active output has not changed or been verified yet.\n\n"
                                + plan.profile.activation() + " Then tap Verify active output."));
                    });
                });
                panel.addView(configure);
                if (profile.restartRequired) {
                    Button restart = primaryButton("Restart display service");
                    restart.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Restart display service?")
                            .setMessage(profile.activation() + " The phone will not reboot.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Restart", (dialog, which) -> runAction("Restarting display service...", controller::restart)).show());
                    panel.addView(restart);
                }
            } catch (IllegalStateException e) { addKeyValue(panel, "Unavailable", e.getMessage()); }
        }
        Button verify = compactButton("Verify active output");
        verify.setOnClickListener(v -> runAction("Checking kernel output...", () -> {
            android.content.SharedPreferences prefs = getPreferences(MODE_PRIVATE);
            if (!prefs.contains("width")) throw new IllegalStateException("No configured mode to verify.");
            DisplayDiagnostics fresh = probe.readDrm();
            if (!DisplayController.matchesOutput(fresh, prefs.getInt("width", 0), prefs.getInt("height", 0), prefs.getFloat("refresh", 0))) {
                throw new IllegalStateException("Kernel output does not match the requested timing. Apply the configuration and retry.");
            }
            postUi(() -> { diagnostics = fresh; refreshDisplays("Kernel output verified"); showMessage("Output verified", modeLabel(fresh.external().activeMode)); });
        }));
        panel.addView(verify);
        Button restore = compactButton("Restore original mode");
        restore.setOnClickListener(v -> runAction("Restoring original properties...", () -> {
            android.content.SharedPreferences prefs = getPreferences(MODE_PRIVATE);
            if (!prefs.contains("originalProperties")) throw new IllegalStateException("No saved mode configuration to restore.");
            org.json.JSONObject snapshot = new org.json.JSONObject(prefs.getString("originalProperties", "{}"));
            Map<String, String> values = new HashMap<>();
            java.util.Iterator<String> keys = snapshot.keys();
            while (keys.hasNext()) { String key = keys.next(); values.put(key, snapshot.isNull(key) ? null : snapshot.getString(key)); }
            DisplayController.Profile profile = DisplayController.Profile.valueOf(prefs.getString("profile", ""));
            controller.restore(profile, values);
            if (!prefs.edit().remove("originalProperties").remove("profile").remove("width").remove("height").remove("refresh").commit()) {
                throw new IllegalStateException("Properties restored, but saved restore state could not be cleared.");
            }
            postUi(() -> showMessage("Original properties restored", profile.activation()));
        }));
        panel.addView(restore);
    }

    private String modeLabel(DrmMode mode) { return mode.width + "x" + mode.height + " @ " + mode.refresh + " Hz"; }
    private interface Action { void run() throws Exception; }
    private void runAction(String message, Action action) {
        setBusy(message);
        executor.execute(() -> {
            try { root.ensureAvailable(); action.run(); }
            catch (Exception e) { postUi(() -> showError("Display operation failed", e)); }
        });
    }

    private String formatMode(Display.Mode mode) {
        return "#" + mode.getModeId()
                + "  " + mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight()
                + " @ " + formatRefresh(mode.getRefreshRate()) + " Hz";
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
