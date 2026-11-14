package com.taowen.androidchangeresolution;

import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmConnector;
import com.taowen.androidchangeresolution.DisplayDiagnostics.DrmMode;
import org.junit.Test;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.junit.Assert.*;

public class DisplayControlTest {
    static final String QTI = "vendor.display.hdmi_cfg_idx";
    static final String MTK_CONFIG = "persist.vendor.hwcomposer.boot_display_config.display_1";
    static final String MTK_STATE = "persist.vendor.hwcomposer.boot_display_config.state.display_1";

    @Test public void profilesDifferOnlyInPropertyEncodingAndActivation() {
        DrmMode mode = timing();
        mode.flags = 0x80000a;
        assertEquals("1920:1080:120:10", DisplayController.Profile.QUALCOMM.values(mode).get(QTI));
        assertEquals("1_1920x1080@8333333", DisplayController.Profile.MEDIATEK.values(mode).get(MTK_CONFIG));
        assertFalse(DisplayController.Profile.QUALCOMM.restartRequired);
        assertTrue(DisplayController.Profile.MEDIATEK.restartRequired);
    }

    @Test public void detectionUsesFirmwareEvidenceAndRejectsAmbiguity() {
        DisplayDiagnostics d = diagnostics(false);
        assertEquals(DisplayController.Profile.QUALCOMM, DisplayController.Profile.detect(d));
        d.mediatekModeOverride = true;
        assertThrows(IllegalStateException.class, () -> DisplayController.Profile.detect(d));
        d.qualcommModeOverride = false;
        assertEquals(DisplayController.Profile.MEDIATEK, DisplayController.Profile.detect(d));
        d.mediatekModeOverride = false;
        assertThrows(IllegalStateException.class, () -> DisplayController.Profile.detect(d));
    }

    @Test public void bothProfilesUseSameMemoryTransactionAndRestoreAbsentKeys() throws Exception {
        for (boolean mtk : new boolean[]{false, true}) {
            FakeDevice device = new FakeDevice();
            device.quietMissing = !mtk;
            DisplayController controller = controller(device, diagnostics(mtk));
            DisplayController.Plan plan = controller.configure(3, timing());
            assertFalse(device.memory.isEmpty());
            controller.restore(plan.profile, plan.previous);
            assertTrue(device.memory.isEmpty());
            assertTrue(device.writes.stream().allMatch(command -> command.contains(" -n ")));
            assertTrue(device.stored.isEmpty());
        }
    }

    @Test public void restoresOriginalMemoryValuesInsteadOfReadingPersistentStorage() throws Exception {
        FakeDevice device = new FakeDevice();
        device.memory.put(QTI, "original-runtime-value");
        device.stored.put(QTI, "different-stored-value");
        DisplayController controller = controller(device, diagnostics(false));
        DisplayController.Plan plan = controller.configure(3, timing());
        controller.restore(plan.profile, plan.previous);
        assertEquals("original-runtime-value", device.memory.get(QTI));
        assertEquals("different-stored-value", device.stored.get(QTI));
    }

    @Test public void sharedTransactionRollsBackAllKeysOnFailure() {
        FakeDevice device = new FakeDevice();
        device.failEnable = true;
        assertThrows(IllegalStateException.class, () -> controller(device, diagnostics(true)).configure(3, timing()));
        assertTrue(device.memory.isEmpty());
    }

    @Test public void emptyOriginalValueRemainsPresentAfterRestore() throws Exception {
        FakeDevice device = new FakeDevice();
        device.memory.put(QTI, "");
        DisplayController controller = controller(device, diagnostics(false));
        DisplayController.Plan plan = controller.configure(3, timing());
        controller.restore(plan.profile, plan.previous);
        assertTrue(device.memory.containsKey(QTI));
        assertEquals("", device.memory.get(QTI));
    }

    @Test public void sharedRollbackPreservesExistingValues() {
        FakeDevice device = new FakeDevice();
        device.memory.put(MTK_CONFIG, "previous");
        device.memory.put(MTK_STATE, "DISABLE");
        device.failEnable = true;
        assertThrows(IllegalStateException.class, () -> controller(device, diagnostics(true)).configure(3, timing()));
        assertEquals("previous", device.memory.get(MTK_CONFIG));
        assertEquals("DISABLE", device.memory.get(MTK_STATE));
    }

    @Test public void refusesChangedTimingsBeforePropertyWrites() {
        FakeDevice device = new FakeDevice();
        DisplayDiagnostics d = diagnostics(false);
        d.external().modes.get(0).clock++;
        assertThrows(IllegalStateException.class, () -> controller(device, d).configure(3, timing()));
        assertTrue(device.writes.isEmpty());
    }

    @Test public void refusesMultipleExternalCards() {
        DisplayDiagnostics d = diagnostics(false);
        d.drmConnectors.add(d.drmConnectors.get(0));
        assertThrows(IllegalStateException.class, d::external);
    }

    @Test public void excludesVirtualAndInternalConnectors() {
        DisplayDiagnostics d = diagnostics(false);
        d.drmConnectors.get(0).external = false;
        assertThrows(IllegalStateException.class, d::external);
    }

    @Test public void refusesUnknownRestoreKeysBeforeRootWrites() {
        FakeDevice device = new FakeDevice();
        Map<String, String> invalid = new HashMap<>();
        invalid.put("persist.other.setting", "1");
        assertThrows(IllegalArgumentException.class,
                () -> controller(device, diagnostics(false)).restore(DisplayController.Profile.QUALCOMM, invalid));
        assertTrue(device.writes.isEmpty());
    }

    @Test public void refusesMissingResetpropWithoutFallback() {
        FakeDevice device = new FakeDevice();
        device.hasResetprop = false;
        assertThrows(IllegalStateException.class, () -> controller(device, diagnostics(false)).configure(3, timing()));
        assertTrue(device.writes.isEmpty());
    }

    @Test public void verifiesKernelOutputNotPropertyReadback() {
        DisplayDiagnostics d = diagnostics(false);
        assertFalse(DisplayController.matchesOutput(d, 1920, 1080, 120));
        d.external().activeMode = timing();
        assertTrue(DisplayController.matchesOutput(d, 1920, 1080, 120));
        d.external().activeMode.refresh = 60;
        assertFalse(DisplayController.matchesOutput(d, 1920, 1080, 120));
    }

    @Test public void invalidScanModesAndCardIdentityAreChecked() {
        DrmMode mode = timing();
        mode.flags = 16;
        DrmMode invalid = mode;
        assertThrows(IllegalArgumentException.class, () -> DisplayController.Profile.QUALCOMM.values(invalid));
        DrmMode other = timing();
        mode = timing();
        other.card = "/dev/dri/card1";
        assertFalse(mode.sameTiming(other));
    }

    @Test public void successfulErrorCountersAreNotShellFailures() throws Exception {
        RootShell root = new RootShell(command -> new RootShell.Result(0, "Result Error No: 0"));
        assertEquals("Result Error No: 0", root.require("dumpsys SurfaceFlinger"));
    }

    @Test public void restoringAlreadyAbsentKeysIsIdempotent() throws Exception {
        FakeDevice device = new FakeDevice();
        Map<String, String> values = new HashMap<>();
        values.put(QTI, null);
        DisplayController controller = controller(device, diagnostics(false));
        controller.restore(DisplayController.Profile.QUALCOMM, values);
        controller.restore(DisplayController.Profile.QUALCOMM, values);
        assertTrue(device.writes.isEmpty());
    }

    private static DisplayController controller(FakeDevice device, DisplayDiagnostics d) {
        return new DisplayController(new RootShell(device), () -> d);
    }

    private static DrmMode timing() {
        DrmMode mode = new DrmMode();
        mode.index = 1; mode.connectorName = "DP-1"; mode.card = "/dev/dri/card0";
        mode.width = 1920; mode.height = 1080; mode.refresh = 120; mode.clock = 286000; mode.flags = 10;
        return mode;
    }

    private static DisplayDiagnostics diagnostics(boolean mtk) {
        DisplayDiagnostics result = new DisplayDiagnostics();
        result.qualcommModeOverride = !mtk;
        result.mediatekModeOverride = mtk;
        DrmConnector connector = new DrmConnector();
        connector.external = true; connector.connection = "connected";
        connector.modes.add(timing()); result.drmConnectors.add(connector);
        return result;
    }

    private static final class FakeDevice implements RootShell.Runner {
        final Map<String, String> memory = new HashMap<>();
        final Map<String, String> stored = new HashMap<>();
        final List<String> writes = new ArrayList<>();
        String dump = "Result Error No: 0\nDisplay(1), active_config 0";
        boolean failEnable;
        boolean hasResetprop = true;
        boolean quietMissing;

        @Override public RootShell.Result run(String command) {
            if (command.equals("cmd display get-displays")) {
                return ok("Display id 0: type INTERNAL\nDisplay id 3: type EXTERNAL\nDisplay id 4: type VIRTUAL");
            }
            if (command.equals("dumpsys SurfaceFlinger")) return ok(dump);
            if (command.startsWith("grep -aq ")) return ok("");
            if (command.equals("command -v resetprop || true")) return ok(hasResetprop ? "/fake/resetprop" : "");
            List<String> args = new ArrayList<>();
            Matcher tokens = Pattern.compile("'([^']*)'|(\\S+)").matcher(command);
            while (tokens.find()) args.add(tokens.group(1) != null ? tokens.group(1) : tokens.group(2));
            if (!args.get(0).equals("/fake/resetprop")) throw new AssertionError("Unexpected command: " + command);
            if (args.get(1).equals("-n")) {
                writes.add(command);
                if (args.get(2).equals("--delete")) memory.remove(args.get(3));
                else {
                    if (failEnable && args.get(3).equals("ENABLE")) {
                        failEnable = false;
                        return new RootShell.Result(1, "injected failure");
                    }
                    memory.put(args.get(2), args.get(3));
                }
                return ok("");
            }
            Map<String, String> values = args.get(1).equals("-P") ? stored : memory;
            String name = args.get(args.size() - 1);
            return values.containsKey(name) ? ok(values.get(name))
                    : new RootShell.Result(1, quietMissing ? "" : "resetprop: " + name + " not found");
        }

        private RootShell.Result ok(String output) { return new RootShell.Result(0, output); }
    }
}
