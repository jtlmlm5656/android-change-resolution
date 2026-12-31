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
    private LinearLayout deviceContainer;
    private final java.util.Set<Integer> expanded = new java.util.HashSet<>();
    private TextView statusView;
    private DisplayDiagnostics diagnostics = DisplayDiagnostics.notProbed();
    private DrmMode selected;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DpSession.MIRROR.init(this);
        DpSession.AUDIO.init(this);
        probe = new DisplayProbe(this, root);
        controller = new DisplayController(root, probe::readDrm);
        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        setContentView(createContentView());
        refreshDisplays("就绪");
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mirrorButton != null) {
            mirrorTick.run();
            if (DpSession.MIRROR.running()) startForegroundService(new android.content.Intent(this, MirrorService.class));
        }
        displayManager.registerDisplayListener(this, mainHandler);
    }

    @Override
    protected void onStop() {
        displayManager.unregisterDisplayListener(this);
        mainHandler.removeCallbacks(mirrorTick);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onDisplayAdded(int displayId) {
        refreshDisplays("已连接屏幕 " + displayId);
    }

    @Override
    public void onDisplayRemoved(int displayId) {
        selected = null;
        diagnostics = DisplayDiagnostics.notProbed();
        refreshDisplays("已断开屏幕 " + displayId);
    }

    @Override
    public void onDisplayChanged(int displayId) {
        refreshDisplays("屏幕已变化 " + displayId);
    }

    private Button audioButton;
    private TextView audioStatus;
    private Button mirrorButton;
    private TextView mirrorStatus;
    private final Runnable mirrorTick = new Runnable() {
        @Override public void run() {
            mirrorButton.setText(DpSession.MIRROR.running() ? "停止同步绘制窗口" : "同步第三方绘制窗口");
            mirrorStatus.setText(DpSession.MIRROR.status);
            audioButton.setText(DpSession.AUDIO.running() ? "恢复系统音频输出" : "使用平板扬声器");
            audioStatus.setText(DpSession.AUDIO.status);
            mainHandler.postDelayed(this, 500);
        }
    };

    private void beginMirror() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != 0
                && !getPreferences(0).getBoolean("askedNotification", false)) {
            getPreferences(0).edit().putBoolean("askedNotification", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 37);
            return;
        }
        runAction("正在申请 Root…", () -> postUi(() ->
                startForegroundService(new android.content.Intent(this, MirrorService.class))));
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == 37) beginMirror();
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

        Button refreshButton = compactButton("刷新");
        refreshButton.setOnClickListener(v -> refreshDisplays("已刷新"));
        header.addView(refreshButton);

        TextView credit = text("原作者 Tao Wen（@taowen）  ↗", 14, color(R.color.accent), true);
        credit.setMinHeight(dp(44));
        credit.setGravity(Gravity.CENTER_VERTICAL);
        credit.setOnClickListener(v -> {
            android.net.Uri url = android.net.Uri.parse("https://github.com/taowen/android-change-resolution");
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, url));
            } catch (android.content.ActivityNotFoundException e) {
                showMessage("原版项目", url.toString());
            }
        });
        root.addView(credit);
        root.addView(text("中文版与绘制同步适配  ·  jtlmlm5656", 13, color(R.color.text_secondary), false));
        statusView = text("", 13, color(R.color.text_secondary), false);
        statusView.setPadding(0, dp(8), 0, dp(12));
        root.addView(statusView);
        LinearLayout content = new LinearLayout(this);
        root.addView(content);
        displayContainer = column();
        LinearLayout side = column();
        content.addView(displayContainer);
        content.addView(side);
        content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            boolean wide = r - l >= dp(720);
            int orientation = wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL;
            if (content.getTag() != null && content.getOrientation() == orientation) return;
            content.setTag(true);
            content.setOrientation(orientation);
            int width = wide ? 0 : ViewGroup.LayoutParams.MATCH_PARENT;
            displayContainer.setLayoutParams(new LinearLayout.LayoutParams(width, -2, wide ? 3 : 0));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, -2, wide ? 2 : 0);
            params.setMarginStart(wide ? dp(16) : 0);
            side.setLayoutParams(params);
        });
        if ("yili".equals(android.os.Build.DEVICE)) {
            LinearLayout audio = card();
            side.addView(audio);
            audio.addView(text("投屏声音", 18, color(R.color.text_primary), true));
            audioStatus = text("", 14, color(R.color.text_secondary), false);
            audioStatus.setPadding(0, dp(8), 0, dp(8));
            audio.addView(audioStatus);
            audioButton = primaryButton("使用平板扬声器");
            audio.addView(audioButton);
            audioButton.setOnClickListener(v -> {
                if (DpSession.AUDIO.running()) {
                    DpSession.AUDIO.stop();
                    refreshDisplays("正在恢复系统音频输出");
                } else {
                    runAction("正在切换音频…", () -> {
                        DpSession.AUDIO.start(getApplicationContext());
                        postUi(() -> refreshDisplays("已启动投屏音频检查"));
                    });
                }
            });

            mirrorButton = primaryButton("同步第三方绘制窗口");
            mirrorStatus = text("", 14, color(R.color.text_secondary), false);
            LinearLayout mirror = card();
            side.addView(mirror);
            mirror.addView(text("绘制同步", 18, color(R.color.text_primary), true));
            mirrorStatus.setPadding(0, dp(8), 0, dp(8));
            mirror.addView(mirrorStatus);
            mirror.addView(mirrorButton);
            mirrorButton.setOnClickListener(v -> {
                if (DpSession.MIRROR.running()) {
                    DpSession.MIRROR.stop();
                    stopService(new android.content.Intent(this, MirrorService.class));
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("同步第三方绘制窗口？")
                        .setMessage("仅用于单个横向外屏的系统镜像。通知、悬浮窗等私人内容也可能投出。请先关闭其他绘制模块。划掉后台后 Root 同步仍会运行，外屏重连后自动恢复。通知消失时请重新打开本应用停止。重启设备后需重新开启。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("开启", (dialog, which) -> beginMirror()).show();
            });
        }

        deviceContainer = column();
        side.addView(deviceContainer);
        return scrollView;
    }

    private void refreshDisplays(String status) {
        Display[] displays = displayManager.getDisplays();
        statusView.setText(status + " · 屏幕数量 " + displays.length);
        displayContainer.removeAllViews();

        deviceContainer.removeAllViews();
        for (Display display : displays) {
            LinearLayout target = display.getDisplayId() == Display.DEFAULT_DISPLAY
                    ? deviceContainer : displayContainer;
            target.addView(createDisplayPanel(display));
        }
        if (displayContainer.getChildCount() == 0) {
            LinearLayout empty = card();
            empty.addView(pill("有线投屏  ·  DP"));
            TextView title = text("等待连接外屏", 24, color(R.color.text_primary), true);
            title.setPadding(0, dp(24), 0, dp(8));
            empty.addView(title);
            empty.addView(text("用 USB-C 转 DP 线连接显示器，并选择对应的输入源。连接后可在这里选择分辨率和刷新率。", 15, color(R.color.text_secondary), false));
            displayContainer.addView(empty);
        }
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card() {
        LinearLayout panel = column();
        panel.setPadding(dp(14), dp(12), dp(14), dp(14));
        panel.setBackground(panelBackground());

        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        panelParams.setMargins(0, 0, 0, dp(12));
        panel.setLayoutParams(panelParams);
        return panel;
    }

    private View createDisplayPanel(Display display) {
        int id = display.getDisplayId();
        boolean external = id != Display.DEFAULT_DISPLAY;
        LinearLayout panel = card();

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(titleRow);

        TextView name = text(display.getName(), 18, color(R.color.text_primary), true);
        titleRow.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView type = pill(external ? "外屏" : "内屏");
        titleRow.addView(type);

        Display.Mode current = display.getMode();
        TextView output = text(current.getPhysicalWidth() + " × " + current.getPhysicalHeight()
                + "   ·   " + formatRefresh(current.getRefreshRate()) + " Hz",
                external ? 23 : 16, color(R.color.accent), true);
        output.setPadding(0, dp(12), 0, dp(8));
        panel.addView(output);
        if (external) addModeControls(panel, display);

        LinearLayout details = column();
        Button more = compactButton(expanded.contains(id) ? "收起参数" : "查看屏幕参数");
        panel.addView(more);
        panel.addView(details);
        details.setVisibility(expanded.contains(id) ? View.VISIBLE : View.GONE);
        more.setOnClickListener(v -> {
            boolean open = expanded.add(id);
            if (!open) expanded.remove(id);
            details.setVisibility(open ? View.VISIBLE : View.GONE);
            more.setText(open ? "收起参数" : "查看屏幕参数");
        });
        addKeyValue(details, "模式", formatMode(current));
        addKeyValue(details, "屏幕编号", String.valueOf(display.getDisplayId()));
        addOptionalDisplayValue(details, "唯一标识", display, "getUniqueId");
        addOptionalDisplayValue(details, "地址", display, "getAddress");
        addKeyValue(details, "状态", stateName(display.getState()));
        addKeyValue(details, "旋转", rotationName(display.getRotation()));
        addKeyValue(details, "标志", flagsName(display.getFlags()));
        addOptionalDisplayValue(details, "所属应用", display, "getOwnerPackageName");
        addOptionalDisplayValue(details, "应用 UID", display, "getOwnerUid");
        addKeyValue(details, "有效", String.valueOf(display.isValid()));

        DisplayMetrics metrics = new DisplayMetrics();
        display.getRealMetrics(metrics);
        if (external) {
            addKeyValue(details, "尺寸",
                    metrics.widthPixels + "x" + metrics.heightPixels +
                            " px, densityDpi=" + metrics.densityDpi +
                            ", density=" + formatFloat(metrics.density));
        } else {
            addKeyValue(details, "密度",
                    "densityDpi=" + metrics.densityDpi +
                            ", density=" + formatFloat(metrics.density));
        }
        addKeyValue(details, "DPI",
                "xdpi=" + formatFloat(metrics.xdpi) + ", ydpi=" + formatFloat(metrics.ydpi));

        return panel;
    }

    private void addModeControls(LinearLayout panel, Display display) {
        addSectionLabel(panel, "外屏模式");
        addKeyValue(panel, "控制方式", "临时修改内存属性，重启设备后失效");
        Button load = primaryButton("读取显示器模式（Root）");
        load.setOnClickListener(v -> runAction("正在读取显示器模式…", () -> {
            root.requireSingleExternalDisplay(display.getDisplayId());
            DisplayDiagnostics fresh = probe.readDrm();
            postUi(() -> { diagnostics = fresh; selected = null; refreshDisplays("已读取显示器模式"); });
        }));
        panel.addView(load);
        if (diagnostics.probed) {
            addKeyValue(panel, "DRM", diagnostics.drmLine());
            try {
                DisplayController.Profile profile = DisplayController.Profile.detect(diagnostics);
                addKeyValue(panel, "固件接口", profile.label);
                addKeyValue(panel, "应用", profile.activation());
                DrmConnector connector = diagnostics.external();
                DrmMode active = connector.activeMode;
                addKeyValue(panel, "内核输出", active == null ? "不可用" : modeLabel(active));
                RadioGroup group = new RadioGroup(this);
                Map<Integer, DrmMode> choices = new HashMap<>();
                for (DrmMode mode : connector.modes) {
                    if (!mode.selectable()) continue;
                    RadioButton radio = new RadioButton(this);
                    radio.setId(View.generateViewId());
                    radio.setText(modeLabel(mode) + " · 时序 #" + mode.index);
                    radio.setTextColor(color(R.color.text_primary));
                    choices.put(radio.getId(), mode);
                    group.addView(radio);
                    if (mode.sameTiming(selected)) group.check(radio.getId());
                }
                group.setOnCheckedChangeListener((radios, checked) -> selected = choices.get(checked));
                panel.addView(group);
                Button configure = primaryButton("设置所选模式");
                configure.setOnClickListener(v -> {
                    DrmMode mode = selected;
                    if (mode == null) { showMessage("选择模式", "请先选择显示器时序。"); return; }
                    runAction("正在配置临时模式…", () -> {
                        android.content.SharedPreferences prefs = getPreferences(MODE_PRIVATE);
                        if (prefs.contains("originalProperties") && !profile.name().equals(prefs.getString("profile", ""))) {
                            throw new IllegalStateException("请先恢复原配置再更换固件接口。");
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
                            throw new IllegalStateException("保存快照失败，已还原属性。");
                        }
                        postUi(() -> showMessage("模式已配置", "尚未确认实际输出是否变更。\n\n"
                                + plan.profile.activation() + " 然后点击“验证实际输出”。"));
                    });
                });
                panel.addView(configure);
                if (profile.restartRequired) {
                    Button restart = primaryButton("重启显示服务");
                    restart.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("重启显示服务？")
                            .setMessage(profile.activation() + " 设备不会重启。")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("重启", (dialog, which) -> runAction("正在重启显示服务…", controller::restart)).show());
                    panel.addView(restart);
                }
            } catch (IllegalStateException e) { addKeyValue(panel, "不可用", e.getMessage()); }
        }
        Button verify = compactButton("验证实际输出");
        verify.setOnClickListener(v -> runAction("正在检查内核输出…", () -> {
            android.content.SharedPreferences prefs = getPreferences(MODE_PRIVATE);
            if (!prefs.contains("width")) throw new IllegalStateException("尚未配置模式。");
            DisplayDiagnostics fresh = probe.readDrm();
            if (!DisplayController.matchesOutput(fresh, prefs.getInt("width", 0), prefs.getInt("height", 0), prefs.getFloat("refresh", 0))) {
                throw new IllegalStateException("内核输出与所选时序不符，请应用配置后重试。");
            }
            postUi(() -> { diagnostics = fresh; refreshDisplays("内核输出已验证"); showMessage("输出已验证", modeLabel(fresh.external().activeMode)); });
        }));
        panel.addView(verify);
        Button restore = compactButton("还原初始模式");
        restore.setOnClickListener(v -> runAction("正在还原属性…", () -> {
            android.content.SharedPreferences prefs = getPreferences(MODE_PRIVATE);
            if (!prefs.contains("originalProperties")) throw new IllegalStateException("没有可还原的配置。");
            org.json.JSONObject snapshot = new org.json.JSONObject(prefs.getString("originalProperties", "{}"));
            Map<String, String> values = new HashMap<>();
            java.util.Iterator<String> keys = snapshot.keys();
            while (keys.hasNext()) { String key = keys.next(); values.put(key, snapshot.isNull(key) ? null : snapshot.getString(key)); }
            DisplayController.Profile profile = DisplayController.Profile.valueOf(prefs.getString("profile", ""));
            controller.restore(profile, values);
            if (!prefs.edit().remove("originalProperties").remove("profile").remove("width").remove("height").remove("refresh").commit()) {
                throw new IllegalStateException("已还原属性，但无法清除快照。");
            }
            postUi(() -> showMessage("已还原属性", profile.activation()));
        }));
        panel.addView(restore);
    }

    private String modeLabel(DrmMode mode) { return mode.width + "x" + mode.height + " @ " + mode.refresh + " Hz"; }
    private interface Action { void run() throws Exception; }
    private void runAction(String message, Action action) {
        setBusy(message);
        executor.execute(() -> {
            try { root.ensureAvailable(); action.run(); }
            catch (Exception e) { postUi(() -> showError("屏幕操作失败", e)); }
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
        button.setMinHeight(dp(48));
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color(R.color.accent)));
        button.setTextColor(Color.WHITE);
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
                .setPositiveButton("确定", null)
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
