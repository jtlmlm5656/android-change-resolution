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

/** Regression coverage for temporary-property safety and vendor timing validation. */
public class DisplayControlTest {
    @Test public void formatsRefreshPeriodWithoutConfusingModeIndexWithSelector() {
        DrmMode mode = timing();
        assertEquals("1_1920x1080@8333333", mode.mediaTekConfig());
        mode.index = 0;
        mode.refresh = 60;
        assertEquals("0_1920x1080@16666667", mode.mediaTekConfig());
    }

    @Test public void refusesUnsupportedScanTypesAndInvalidTimings() {
        DrmMode mode = timing();
        mode.flags = 16;
        assertThrows(IllegalArgumentException.class, mode::mediaTekConfig);
        mode.flags = 32;
        assertFalse(mode.selectable());
        mode.flags = 0;
        mode.refresh = 0;
        assertFalse(mode.selectable());
    }

    @Test public void preservesDistinctTimingsWithSameResolutionAndRefresh() {
        DrmMode first = timing();
        DrmMode second = timing();
        assertTrue(first.sameTiming(second));
        second.clock++;
        assertFalse(first.sameTiming(second));
        second = timing();
        second.connectorName = "DP-2";
        assertFalse(first.sameTiming(second));
    }

    @Test public void allowsSuccessfulDiagnosticErrorCounters() throws Exception {
        RootShell root = new RootShell(command -> new RootShell.Result(0, "Result Error No: 0\nDisplay(1), active_config 0"));
        assertTrue(root.require("dumpsys SurfaceFlinger").contains("Display(1)"));
    }

    @Test public void rejectsShellErrorsAndInternalOrVirtualTargets() {
        RootShell root = new RootShell(command -> new RootShell.Result(0, "Error: unsupported mode"));
        assertThrows(IllegalStateException.class, () -> root.require("command"));
        FakeDevice device = new FakeDevice();
        RootShell shell = new RootShell(device);
        assertThrows(IllegalStateException.class, () -> shell.requireExternalDisplay(0));
        assertThrows(IllegalStateException.class, () -> shell.requireExternalDisplay(4));
    }

    @Test public void writesAndRestoresOnlyMemoryProperties() throws Exception {
        FakeDevice device = new FakeDevice();
        device.stored.put(MediaTekDisplayController.CONFIG, "original");
        MediaTekDisplayController controller = controller(device, diagnostics());
        assertEquals("1_1920x1080@8333333", controller.configure(3, timing()));
        assertEquals("ENABLE", device.memory.get(MediaTekDisplayController.STATE));
        controller.restore();
        assertEquals("original", device.memory.get(MediaTekDisplayController.CONFIG));
        assertFalse(device.memory.containsKey(MediaTekDisplayController.STATE));
        assertEquals(1, device.stored.size());
        assertEquals("original", device.stored.get(MediaTekDisplayController.CONFIG));
        assertTrue(device.writes.stream().allMatch(command -> command.contains(" -n ")));
        assertFalse(device.writes.stream().anyMatch(command -> command.contains(" -p ") || command.startsWith("setprop")));
    }

    @Test public void rollsBackBothValuesIncludingOriginallyAbsentProperties() throws Exception {
        FakeDevice device = new FakeDevice();
        device.failEnable = true;
        assertThrows(IllegalStateException.class, () -> controller(device, diagnostics()).configure(3, timing()));
        assertTrue(device.memory.isEmpty());
    }

    @Test public void restoringAlreadyAutomaticModeDoesNotDeleteMissingProperties() throws Exception {
        FakeDevice device = new FakeDevice();
        MediaTekDisplayController controller = controller(device, diagnostics());
        controller.restore();
        controller.restore();
        assertTrue(device.writes.isEmpty());
        assertTrue(device.memory.isEmpty());
    }

    @Test public void rollsBackExistingValuesInsteadOfClearingThem() throws Exception {
        FakeDevice device = new FakeDevice();
        device.memory.put(MediaTekDisplayController.CONFIG, "previous");
        device.memory.put(MediaTekDisplayController.STATE, "DISABLE");
        device.failEnable = true;
        assertThrows(IllegalStateException.class, () -> controller(device, diagnostics()).configure(3, timing()));
        assertEquals("previous", device.memory.get(MediaTekDisplayController.CONFIG));
        assertEquals("DISABLE", device.memory.get(MediaTekDisplayController.STATE));
    }

    @Test public void refusesChangedMonitorBeforeWritingProperties() {
        FakeDevice device = new FakeDevice();
        DisplayDiagnostics diagnostics = diagnostics();
        diagnostics.drmConnectors.get(0).modes.get(0).clock++;
        assertThrows(IllegalStateException.class, () -> controller(device, diagnostics).configure(3, timing()));
        assertTrue(device.writes.isEmpty());
    }

    @Test public void refusesMultipleExternalConnectorsBeforeWritingProperties() {
        FakeDevice device = new FakeDevice();
        DisplayDiagnostics diagnostics = diagnostics();
        diagnostics.drmConnectors.add(diagnostics.drmConnectors.get(0));
        assertThrows(IllegalStateException.class, () -> controller(device, diagnostics).configure(3, timing()));
        assertTrue(device.writes.isEmpty());
    }

    @Test public void refusesUnexpectedComposerTopologyBeforeWritingProperties() {
        FakeDevice device = new FakeDevice();
        device.dump += "\nDisplay(2), active_config 0";
        assertThrows(IllegalStateException.class, () -> controller(device, diagnostics()).configure(3, timing()));
        assertTrue(device.writes.isEmpty());
    }

    @Test public void refusesMissingResetpropWithoutPersistentFallback() {
        FakeDevice device = new FakeDevice();
        device.hasResetprop = false;
        assertThrows(IllegalStateException.class, () -> controller(device, diagnostics()).configure(3, timing()));
        assertTrue(device.writes.isEmpty());
    }

    @Test public void quotesShellArguments() {
        assertEquals("'a'\"'\"'b'", RootShell.quote("a'b"));
    }

    @Test public void qualcommPlanDoesNotRequireLegacyQtiClient() {
        DisplayDiagnostics diagnostics = diagnostics();
        diagnostics.available = false;
        diagnostics.qualcommModeOverride = true;
        diagnostics.drmConnectors.get(0).modes.get(0).selector = 10;
        assertEquals("1920:1080:120:10", QualcommDisplayController.createPlan(1920, 1080, 120, diagnostics).propertyValue);
    }

    @Test public void qualcommPlanRequiresFirmwareConsumer() {
        assertThrows(IllegalStateException.class,
                () -> QualcommDisplayController.createPlan(1920, 1080, 120, diagnostics()));
    }

    @Test public void qualcommWriteFailureRestoresOriginalProperty() {
        DisplayDiagnostics diagnostics = diagnostics();
        diagnostics.qualcommModeOverride = true;
        diagnostics.drmConnectors.get(0).modes.get(0).selector = 10;
        String[] property = {"1920:1080:60:9"};
        RootShell root = new RootShell(command -> {
            if (command.startsWith("getprop")) return new RootShell.Result(0, property[0]);
            if (command.contains("120:10")) {
                property[0] = "partially-applied";
                return new RootShell.Result(1, "failed to set property");
            }
            property[0] = "1920:1080:60:9";
            return new RootShell.Result(0, "");
        });
        assertThrows(IllegalStateException.class,
                () -> new QualcommDisplayController(root).configure(1920, 1080, 120, diagnostics));
        assertEquals("1920:1080:60:9", property[0]);
    }

    @Test public void qualcommRestoreVerifiesPropertyReadback() {
        RootShell root = new RootShell(command -> new RootShell.Result(0, command.startsWith("getprop") ? "wrong" : ""));
        assertThrows(IllegalStateException.class, () -> new QualcommDisplayController(root).restore(""));
    }

    @Test public void qualcommNeverUsesInternalOrVirtualModes() {
        DisplayDiagnostics diagnostics = diagnostics();
        diagnostics.qualcommModeOverride = true;
        diagnostics.drmConnectors.get(0).external = false;
        assertThrows(IllegalStateException.class,
                () -> QualcommDisplayController.createPlan(1920, 1080, 120, diagnostics));
    }

    @Test public void qualcommRejectsMultipleCardsWithExternalDisplays() {
        DisplayDiagnostics diagnostics = diagnostics();
        diagnostics.qualcommModeOverride = true;
        diagnostics.drmConnectors.get(0).card = "/dev/dri/card0";
        DrmConnector second = new DrmConnector();
        second.card = "/dev/dri/card1";
        second.connection = "connected";
        second.external = true;
        second.modes.add(timing());
        diagnostics.drmConnectors.add(second);
        assertThrows(IllegalStateException.class,
                () -> QualcommDisplayController.createPlan(1920, 1080, 120, diagnostics));
    }

    @Test public void qualcommAllowsValidZeroSyncSelectorAndPrefersPreferredTiming() {
        DisplayDiagnostics diagnostics = diagnostics();
        diagnostics.qualcommModeOverride = true;
        DrmMode preferred = timing();
        preferred.type = 8;
        preferred.index = 5;
        preferred.flags = 0;
        preferred.selector = 0;
        diagnostics.drmConnectors.get(0).modes.add(preferred);
        assertEquals("1920:1080:120:0", QualcommDisplayController.createPlan(1920, 1080, 120, diagnostics).propertyValue);
    }

    @Test public void verifiesKernelOutputRatherThanPropertyWrite() {
        DisplayDiagnostics diagnostics = diagnostics();
        AndroidDisplayController.Timing target = new AndroidDisplayController.Timing(1920, 1080, 120);
        assertFalse(AndroidDisplayController.matchesOutput(diagnostics, target));
        diagnostics.drmConnectors.get(0).activeMode = timing();
        assertTrue(AndroidDisplayController.matchesOutput(diagnostics, target));
        diagnostics.drmConnectors.get(0).activeMode.refresh = 60;
        assertFalse(AndroidDisplayController.matchesOutput(diagnostics, target));
    }

    @Test public void androidFallbackNeverWritesPersistentPreferences() throws Exception {
        List<String> commands = new ArrayList<>();
        RootShell root = new RootShell(command -> {
            commands.add(command);
            if (command.equals("cmd display help")) return new RootShell.Result(1, "set-user-preferred-display-mode WIDTH HEIGHT REFRESH DISPLAY_ID STORE_MODE");
            if (command.equals("cmd display get-displays")) return new RootShell.Result(0, "Display id 3: type EXTERNAL");
            return new RootShell.Result(0, "");
        });
        DisplayDiagnostics diagnostics = diagnostics();
        diagnostics.drmConnectors.get(0).activeMode = timing();
        new AndroidDisplayController(root, () -> diagnostics).apply(3,
                new AndroidDisplayController.Timing(1920, 1080, 120), new AndroidDisplayController.Timing(1920, 1080, 60));
        assertTrue(commands.contains("cmd display set-user-preferred-display-mode 1920 1080 120.0 3 false"));
        assertFalse(commands.stream().anyMatch(command -> command.contains("clear-user-preferred") || command.endsWith(" true")));
    }

    @Test public void androidFallbackRefusesFirmwareWithoutTransientModeSupport() {
        List<String> commands = new ArrayList<>();
        RootShell root = new RootShell(command -> {
            commands.add(command);
            return new RootShell.Result(0, command.endsWith("get-displays") ? "Display id 3: type EXTERNAL"
                    : "set-user-preferred-display-mode WIDTH HEIGHT REFRESH DISPLAY_ID");
        });
        assertThrows(IllegalStateException.class, () -> new AndroidDisplayController(root, DisplayControlTest::diagnostics)
                .apply(3, new AndroidDisplayController.Timing(1920, 1080, 120), new AndroidDisplayController.Timing(1920, 1080, 60)));
        assertFalse(commands.stream().anyMatch(command -> command.startsWith("cmd display set-user")));
    }

    @Test public void androidFallbackRestoresPreviousTemporaryModeOnFailure() {
        List<String> writes = new ArrayList<>();
        RootShell root = new RootShell(command -> {
            if (command.endsWith("get-displays")) return new RootShell.Result(0, "Display id 3: type EXTERNAL");
            if (command.endsWith("help")) return new RootShell.Result(0, "set-user-preferred-display-mode STORE_MODE");
            writes.add(command);
            return new RootShell.Result(command.contains("120.0") ? 1 : 0, "");
        });
        DisplayDiagnostics diagnostics = diagnostics();
        diagnostics.drmConnectors.get(0).activeMode = timing();
        diagnostics.drmConnectors.get(0).activeMode.refresh = 60;
        assertThrows(IllegalStateException.class, () -> new AndroidDisplayController(root, () -> diagnostics).apply(3,
                new AndroidDisplayController.Timing(1920, 1080, 120), new AndroidDisplayController.Timing(1920, 1080, 60)));
        assertEquals("cmd display set-user-preferred-display-mode 1920 1080 60.0 3 false", writes.get(1));
    }

    private static MediaTekDisplayController controller(FakeDevice device, DisplayDiagnostics diagnostics) {
        return new MediaTekDisplayController(new RootShell(device), () -> diagnostics);
    }

    private static DrmMode timing() {
        DrmMode mode = new DrmMode();
        mode.index = 1;
        mode.connectorName = "DP-1";
        mode.width = 1920;
        mode.height = 1080;
        mode.refresh = 120;
        mode.clock = 286000;
        mode.flags = 10;
        return mode;
    }

    private static DisplayDiagnostics diagnostics() {
        DisplayDiagnostics result = new DisplayDiagnostics();
        DrmConnector connector = new DrmConnector();
        connector.external = true;
        connector.connection = "connected";
        connector.modes.add(timing());
        result.drmConnectors.add(connector);
        return result;
    }

    private static final class FakeDevice implements RootShell.Runner {
        final Map<String, String> memory = new HashMap<>();
        final Map<String, String> stored = new HashMap<>();
        final List<String> writes = new ArrayList<>();
        String dump = "Result Error No: 0\nDisplay(1), active_config 0";
        boolean failEnable;
        boolean hasResetprop = true;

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
                    : new RootShell.Result(1, "resetprop: " + name + " not found");
        }

        private RootShell.Result ok(String output) { return new RootShell.Result(0, output); }
    }
}
