package com.taowen.androidchangeresolution;

import android.view.Display;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

final class DisplayDiagnostics {
    private static final double REFRESH_MATCH_TOLERANCE_HZ = 0.5d;
    boolean probed;
    boolean available;
    boolean qualcommModeOverride;
    final List<String> propertyConsumers = new ArrayList<>();
    String library = "";
    String error = "";
    String rawOutput = "";
    String extraDiagnostics = "";
    int commandExitCode = 0;

    final List<String> loadErrors = new ArrayList<>();
    final List<String> missingSymbols = new ArrayList<>();
    final Map<String, Boolean> symbols = new HashMap<>();
    final List<QualcommConfig> configs = new ArrayList<>();
    final List<DrmConnector> drmConnectors = new ArrayList<>();

    Boolean connected;
    int connectedErr = Integer.MIN_VALUE;
    Integer configCount;
    int configCountErr = Integer.MIN_VALUE;
    Integer activeConfig;
    int activeConfigErr = Integer.MIN_VALUE;
    boolean drmAvailable;
    String drmPath = "";
    String drmError = "";

    static DisplayDiagnostics notProbed() {
        DisplayDiagnostics diagnostics = new DisplayDiagnostics();
        diagnostics.probed = false;
        diagnostics.error = "not probed";
        return diagnostics;
    }

    static DisplayDiagnostics failed(String error) {
        DisplayDiagnostics diagnostics = new DisplayDiagnostics();
        diagnostics.probed = true;
        diagnostics.available = false;
        diagnostics.error = error == null ? "unknown error" : error;
        return diagnostics;
    }

    static DisplayDiagnostics fromJson(String json, String rawOutput, int exitCode) throws Exception {
        JSONObject root = new JSONObject(json);
        DisplayDiagnostics diagnostics = new DisplayDiagnostics();
        diagnostics.probed = true;
        JSONObject client = root.optJSONObject("create");
        diagnostics.available = root.optBoolean("qtiAvailable", client != null
                && client.optInt("err", -1) == 0 && client.optBoolean("client", false));
        JSONObject capabilities = root.optJSONObject("capabilities");
        if (capabilities != null) {
            diagnostics.qualcommModeOverride = capabilities.optBoolean("qualcommModeOverride", false);
            readStringArray(capabilities.optJSONArray("propertyConsumers"), diagnostics.propertyConsumers);
        }
        diagnostics.library = root.optString("library", "");
        diagnostics.error = root.optString("error", "");
        diagnostics.rawOutput = rawOutput == null ? "" : rawOutput;
        diagnostics.commandExitCode = exitCode;

        readStringArray(root.optJSONArray("loadErrors"), diagnostics.loadErrors);
        readStringArray(root.optJSONArray("missingSymbols"), diagnostics.missingSymbols);

        JSONObject symbolsObject = root.optJSONObject("symbols");
        if (symbolsObject != null) {
            JSONArray names = symbolsObject.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String name = names.optString(i, "");
                    if (!name.isEmpty()) {
                        diagnostics.symbols.put(name, symbolsObject.optBoolean(name, false));
                    }
                }
            }
        }

        JSONObject connectedObject = root.optJSONObject("connected");
        if (connectedObject != null) {
            diagnostics.connectedErr = connectedObject.optInt("err", Integer.MIN_VALUE);
            diagnostics.connected = connectedObject.optBoolean("value", false);
        }

        JSONObject countObject = root.optJSONObject("configCount");
        if (countObject != null) {
            diagnostics.configCountErr = countObject.optInt("err", Integer.MIN_VALUE);
            diagnostics.configCount = countObject.optInt("value", 0);
        }

        JSONObject activeObject = root.optJSONObject("activeConfig");
        if (activeObject != null) {
            diagnostics.activeConfigErr = activeObject.optInt("err", Integer.MIN_VALUE);
            diagnostics.activeConfig = activeObject.optInt("value", -1);
        }

        JSONArray configsArray = root.optJSONArray("configs");
        if (configsArray != null) {
            for (int i = 0; i < configsArray.length(); i++) {
                JSONObject configObject = configsArray.optJSONObject(i);
                if (configObject != null) {
                    diagnostics.configs.add(QualcommConfig.fromJson(configObject));
                }
            }
        }

        JSONObject drmObject = root.optJSONObject("drm");
        if (drmObject != null) {
            diagnostics.drmAvailable = drmObject.optBoolean("ok", false);
            diagnostics.drmPath = drmObject.optString("path", "");
            diagnostics.drmError = drmObject.optString("error", "");
            readConnectors(drmObject, diagnostics);
            JSONArray cards = drmObject.optJSONArray("cards");
            if (cards != null) {
                for (int i = 0; i < cards.length(); i++) {
                    JSONObject card = cards.optJSONObject(i);
                    if (card != null && card.optBoolean("ok", false)) readConnectors(card, diagnostics);
                }
            }
        }
        return diagnostics;
    }

    private static void readConnectors(JSONObject drm, DisplayDiagnostics diagnostics) {
        JSONArray connectors = drm.optJSONArray("connectors");
        if (connectors == null) return;
        for (int i = 0; i < connectors.length(); i++) {
            JSONObject connector = connectors.optJSONObject(i);
            if (connector != null) diagnostics.drmConnectors.add(DrmConnector.fromJson(connector));
        }
    }

    private static void readStringArray(JSONArray array, List<String> out) {
        if (array == null) return;
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, "");
            if (!value.isEmpty()) out.add(value);
        }
    }

    List<QualcommConfig> matchingConfigs(Display.Mode mode) {
        List<QualcommConfig> matches = new ArrayList<>();
        if (mode == null) return matches;
        int roundedRefresh = Math.round(mode.getRefreshRate());
        for (QualcommConfig config : configs) {
            if (config.err == 0
                    && config.width == mode.getPhysicalWidth()
                    && config.height == mode.getPhysicalHeight()
                    && (Math.abs(config.refresh - mode.getRefreshRate()) <= REFRESH_MATCH_TOLERANCE_HZ
                    || config.roundedRefresh == roundedRefresh)) {
                matches.add(config);
            }
        }
        return matches;
    }

    DrmMode bestMatchingDrmMode(int width, int height, float refresh) {
        List<DrmMode> candidates = new ArrayList<>();
        int connected = 0;
        for (DrmConnector connector : drmConnectors) {
            if (!connector.connectedExternal()) continue;
            connected++;
            for (DrmMode mode : connector.modes) {
                if (mode.matches(width, height, refresh)) candidates.add(mode);
            }
        }
        if (connected != 1) {
            throw new IllegalStateException("The global Qualcomm override requires exactly one connected external connector.");
        }
        candidates.sort(Comparator
                .comparingDouble((DrmMode mode) -> Math.abs(mode.refresh - refresh))
                .thenComparingInt(mode -> (mode.type & 8) != 0 ? 0 : 1)
                .thenComparingInt(mode -> mode.index));
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    String statusLine() {
        if (!probed) return "not probed";
        if (available) {
            return "available"
                    + (commandExitCode == 0 ? "" : " (exit=" + commandExitCode + ")");
        }
        String reason = rawError();
        if (reason.isEmpty()) reason = "unavailable";
        return reason;
    }

    String connectedLine() {
        if (connected == null) return "unknown";
        return connected + errSuffix(connectedErr);
    }

    String configCountLine() {
        if (configCount == null) return "unknown";
        return configCount + errSuffix(configCountErr);
    }

    String activeConfigLine() {
        if (activeConfig == null) return "unknown";
        return "#" + activeConfig + errSuffix(activeConfigErr);
    }

    String symbolLine() {
        if (symbols.isEmpty()) return "unknown";
        int ok = 0;
        for (Boolean value : symbols.values()) {
            if (Boolean.TRUE.equals(value)) ok++;
        }
        return ok + "/" + symbols.size() + " present";
    }

    String drmLine() {
        if (!drmAvailable) {
            return emptyStatic(drmError, "unavailable");
        }
        int connectedExternal = 0;
        int modeCount = 0;
        for (DrmConnector connector : drmConnectors) {
            if (connector.connectedExternal()) {
                connectedExternal++;
                modeCount += connector.modes.size();
            }
        }
        return emptyStatic(drmPath, "/dev/dri/card0")
                + " connectedExternal=" + connectedExternal
                + " modes=" + modeCount;
    }

    String rawError() {
        if (error != null && !error.trim().isEmpty()) return error.trim();
        if (!missingSymbols.isEmpty()) return missingSymbols.get(0);
        if (!loadErrors.isEmpty()) return loadErrors.get(0);
        return "";
    }

    private String errSuffix(int err) {
        if (err == Integer.MIN_VALUE || err == 0) return "";
        return " err=" + err;
    }

    private static String emptyStatic(String value, String fallback) {
        if (value == null || value.trim().isEmpty()) return fallback;
        return value;
    }

    static final class QualcommConfig {
        int index;
        int err;
        int width;
        int height;
        double refresh;
        int roundedRefresh;
        long vsyncPeriodNs;
        double xdpi;
        double ydpi;
        int panelType;
        boolean yuv;
        boolean active;
        Integer switchErr;
        Boolean switchSupported;

        static QualcommConfig fromJson(JSONObject object) {
            QualcommConfig config = new QualcommConfig();
            config.index = object.optInt("index", -1);
            config.err = object.optInt("err", Integer.MIN_VALUE);
            config.width = object.optInt("width", 0);
            config.height = object.optInt("height", 0);
            config.refresh = object.optDouble("refresh", 0.0d);
            config.roundedRefresh = object.optInt("roundedRefresh", (int) Math.round(config.refresh));
            config.vsyncPeriodNs = object.optLong("vsyncPeriodNs", 0L);
            config.xdpi = object.optDouble("xdpi", 0.0d);
            config.ydpi = object.optDouble("ydpi", 0.0d);
            config.panelType = object.optInt("panelType", 0);
            config.yuv = object.optBoolean("isYuv", false);
            config.active = object.optBoolean("active", false);
            JSONObject switchObject = object.optJSONObject("switchFromActive");
            if (switchObject != null) {
                config.switchErr = switchObject.optInt("err", Integer.MIN_VALUE);
                config.switchSupported = switchObject.optBoolean("supported", false);
            }
            return config;
        }

        String format(Display.Mode current) {
            StringBuilder out = new StringBuilder();
            out.append("#").append(index);
            if (err != 0) {
                out.append(" err=").append(err);
                return out.toString();
            }
            out.append("  ")
                    .append(width).append("x").append(height)
                    .append(" @ ").append(String.format(Locale.US, "%.2f", refresh)).append(" Hz");
            if (active) out.append(" active");
            if (current != null
                    && width == current.getPhysicalWidth()
                    && height == current.getPhysicalHeight()
                    && Math.abs(refresh - current.getRefreshRate()) <= REFRESH_MATCH_TOLERANCE_HZ) {
                out.append(" Android-current");
            }
            if (switchSupported != null) {
                out.append(" switch=").append(switchSupported);
                if (switchErr != null && switchErr != 0) out.append(" err=").append(switchErr);
            }
            out.append(" vsync=").append(vsyncPeriodNs).append("ns")
                    .append(" dpi=").append(String.format(Locale.US, "%.1f", xdpi))
                    .append("x").append(String.format(Locale.US, "%.1f", ydpi))
                    .append(" panel=").append(panelType)
                    .append(" yuv=").append(yuv);
            return out.toString();
        }
    }

    static final class DrmConnector {
        int id;
        String name = "";
        String card = "";
        int type;
        int typeId;
        String connection = "";
        boolean external;
        int encoder;
        String error = "";
        DrmMode activeMode;
        final List<DrmMode> modes = new ArrayList<>();

        static DrmConnector fromJson(JSONObject object) {
            DrmConnector connector = new DrmConnector();
            connector.id = object.optInt("id", -1);
            connector.card = object.optString("card", "");
            connector.name = object.optString("name", "");
            connector.type = object.optInt("type", 0);
            connector.typeId = object.optInt("typeId", 0);
            connector.connection = object.optString("connection", "");
            connector.external = object.optBoolean("external", false);
            connector.encoder = object.optInt("encoder", 0);
            connector.error = object.optString("err", "");
            JSONObject active = object.optJSONObject("activeMode");
            if (active != null) connector.activeMode = DrmMode.fromJson(active);
            JSONArray modesArray = object.optJSONArray("modes");
            if (modesArray != null) {
                for (int i = 0; i < modesArray.length(); i++) {
                    JSONObject modeObject = modesArray.optJSONObject(i);
                    if (modeObject != null) {
                        DrmMode mode = DrmMode.fromJson(modeObject);
                        mode.connectorName = connector.name;
                        mode.card = connector.card;
                        connector.modes.add(mode);
                    }
                }
            }
            return connector;
        }

        boolean connected() {
            return "connected".equals(connection);
        }

        boolean connectedExternal() {
            return connected() && external;
        }

        String format() {
            StringBuilder out = new StringBuilder();
            out.append(card).append("/").append(empty(name, "connector#" + id))
                    .append(" ").append(connection)
                    .append(" type=").append(type)
                    .append(":").append(typeId)
                    .append(" encoder=").append(encoder)
                    .append(" modes=").append(modes.size());
            if (!error.isEmpty()) out.append(" err=").append(error);
            return out.toString();
        }

        private static String empty(String value, String fallback) {
            if (value == null || value.trim().isEmpty()) return fallback;
            return value;
        }
    }

    static final class DrmMode {
        int index;
        String connectorName = "";
        String card = "";
        String name = "";
        int width;
        int height;
        int refresh;
        int clock;
        int flags;
        int type;
        int selector;

        static DrmMode fromJson(JSONObject object) {
            DrmMode mode = new DrmMode();
            mode.index = object.optInt("index", -1);
            mode.name = object.optString("name", "");
            mode.width = object.optInt("width", 0);
            mode.height = object.optInt("height", 0);
            mode.refresh = object.optInt("refresh", 0);
            mode.clock = object.optInt("clock", 0);
            mode.flags = object.optInt("flags", 0);
            mode.type = object.optInt("type", 0);
            mode.selector = object.optInt("selector", mode.flags & 0xf);
            return mode;
        }

        boolean matches(Display.Mode mode) {
            return mode != null && matches(mode.getPhysicalWidth(), mode.getPhysicalHeight(), mode.getRefreshRate());
        }

        boolean matches(int width, int height, float refresh) {
            return this.width == width && this.height == height
                    && Math.abs(this.refresh - refresh) <= REFRESH_MATCH_TOLERANCE_HZ;
        }

        boolean selectable() {
            return index >= 0 && width > 0 && height > 0 && refresh > 0 && clock > 0
                    && (flags & (16 | 32)) == 0;
        }

        boolean sameTiming(DrmMode other) {
            return other != null && index == other.index && width == other.width
                    && height == other.height && refresh == other.refresh
                    && clock == other.clock && flags == other.flags
                    && connectorName.equals(other.connectorName) && card.equals(other.card);
        }

        String mediaTekConfig() {
            if (!selectable()) throw new IllegalArgumentException("Unsupported monitor timing.");
            return index + "_" + width + "x" + height + "@" + Math.round(1000000000d / refresh);
        }

        String format(Display.Mode current) {
            StringBuilder out = new StringBuilder();
            out.append(connectorName)
                    .append("[")
                    .append(index)
                    .append("] ")
                    .append(width)
                    .append("x")
                    .append(height)
                    .append(" @ ")
                    .append(refresh)
                    .append(" Hz");
            if (current != null && matches(current)) out.append(" Android-current");
            out.append(" flags=0x")
                    .append(Integer.toHexString(flags))
                    .append(" type=0x")
                    .append(Integer.toHexString(type))
                    .append(" selector=")
                    .append(selector)
                    .append(" clock=")
                    .append(clock);
            if (!name.isEmpty()) {
                out.append(" name=").append(name);
            }
            return out.toString();
        }

        String diagnosticLabel() {
            return connectorName + "[" + index + "]"
                    + " type=0x" + Integer.toHexString(type)
                    + " flags=0x" + Integer.toHexString(flags)
                    + " selector=" + selector;
        }
    }

}
