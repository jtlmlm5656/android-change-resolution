package com.taowen.androidchangeresolution;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

final class DisplayDiagnostics {
    private static final double REFRESH_MATCH_TOLERANCE_HZ = 0.5d;
    boolean probed;
    boolean drmAvailable;
    boolean qualcommModeOverride;
    boolean mediatekModeOverride;
    String drmPath = "";
    String drmError = "";
    final List<DrmConnector> drmConnectors = new ArrayList<>();

    static DisplayDiagnostics notProbed() { return new DisplayDiagnostics(); }

    static DisplayDiagnostics fromJson(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        DisplayDiagnostics result = new DisplayDiagnostics();
        result.probed = true;
        JSONObject capabilities = root.optJSONObject("capabilities");
        if (capabilities != null) {
            result.qualcommModeOverride = capabilities.optBoolean("qualcommModeOverride");
            result.mediatekModeOverride = capabilities.optBoolean("mediatekModeOverride");
        }
        JSONObject drm = root.getJSONObject("drm");
        result.drmAvailable = drm.optBoolean("ok");
        result.drmPath = drm.optString("path");
        result.drmError = drm.optString("error");
        JSONArray cards = drm.optJSONArray("cards");
        if (cards != null) for (int i = 0; i < cards.length(); i++) {
            JSONObject card = cards.optJSONObject(i);
            if (card == null || !card.optBoolean("ok")) continue;
            JSONArray connectors = card.optJSONArray("connectors");
            if (connectors != null) for (int j = 0; j < connectors.length(); j++) {
                result.drmConnectors.add(DrmConnector.fromJson(connectors.getJSONObject(j)));
            }
        }
        return result;
    }

    DrmConnector external() {
        DrmConnector result = null;
        for (DrmConnector connector : drmConnectors) {
            if (!connector.connectedExternal()) continue;
            if (result != null) throw new IllegalStateException("Exactly one physical external connector is required.");
            result = connector;
        }
        if (result == null) throw new IllegalStateException("No physical external connector is connected.");
        return result;
    }

    String drmLine() { return drmAvailable ? drmPath : drmError; }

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
            return mode;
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

    }
}
