# Android Change Resolution

Android display diagnostics app with root-only external-display mode control for Qualcomm and MediaTek display stacks.

Most of the app works without root. It uses Android public display APIs to list connected displays, display parameters, supported `Display.Mode` entries, and the currently active mode. Root is requested only for mode control and optional diagnostics.

## MediaTek / vivo X300

The MT6993 vivo display stack exposes only its chosen external timing to Android, even when the monitor advertises more DRM modes. The MediaTek panel therefore loads connector timings with a root-only DRM probe rather than using Android's single-entry mode list.

On compatible single-external-display MediaTek composers, the temporary configuration format is:

```text
persist.vendor.hwcomposer.boot_display_config.display_1=<DRM-index>_<width>x<height>@<vsync-period-ns>
persist.vendor.hwcomposer.boot_display_config.state.display_1=ENABLE
```

Despite these property names, this app writes them **only with `resetprop -n`**, bypassing the property service and persistent storage. KernelSU or Magisk's `resetprop` is required. There is no `setprop` fallback for these persistent properties, no system-file patching, and no boot-time module. A phone reboot discards the in-memory override.

1. Connect the external monitor and tap **Load monitor modes (root)**.
2. Select a DRM timing and tap **Configure selected monitor mode**. The app rechecks the monitor timing and composer topology before updating memory properties.
3. Tap **Restart display service**, after reviewing the disruption warning. On X300, the composer reads this configuration when creating the display object; replugging alone does not reload it. Restarting `vendor.hwcomposer` also reloads Android UI and may stop running apps. The phone is not rebooted.
4. Unlock the phone, reopen the app, and check the active mode. Also confirm the monitor's input information; configuring a property alone is not evidence of a successful physical mode switch.

**Restore automatic monitor mode** reads the original persistent-property values with `resetprop -P` and restores those values in memory, without writing persistent storage. Restart the display service again to apply the restored configuration. Existing stored vendor preferences, if any, are preserved.

This backend checks the MediaTek vendor-library property format, the single-external-display topology, and the connected monitor's DRM mode list. Compatibility with every MediaTek device is not guaranteed. Interlaced and doublescan timings are excluded.

Device validation (2026-11-14): vivo V2509A / MT6993 with a Type-C portable monitor switched from 1920x1080@60 to 1920x1080@120 (DRM timing #1, 286000 kHz), then back to automatic 1920x1080@60 (141750 kHz). Both kernel CRTC readback and the monitor's input menu confirmed the refresh rates. No persistent-property values were created. The probe also reports the active kernel CRTC timing alongside Android's mode.

Outside the MediaTek profile, backend selection uses firmware capabilities rather than manufacturer, model, or Qualcomm chip-name checks. The probe looks for the Qualcomm override property in installed composer/SDM binaries. If that interface is absent, the app can use Android's preferred-mode command only when the firmware explicitly supports non-persistent `STORE_MODE=false` requests. Unsupported stacks retain diagnostics and receive a clear error; the app does not fall back to persistent display settings.

## Features

- List Android displays from `DisplayManager`.
- Show display id, name, state, rotation, flags, metrics, density, DPI, and active mode.
- Hide internal-panel resolution choices; internal displays are diagnostic-only.
- List supported modes for external displays.
- Optionally probe Qualcomm composer configs through a root-only native helper.
- Let the user choose an external-display mode and write Qualcomm's mode override property.
- Prompt the user to replug Type-C so Qualcomm composer applies the selected mode during hotplug initialization.
- Load full DRM monitor timings and configure a temporary MediaTek override, with explicit service restart and restoration controls.

## Qualcomm Mode Override

The app uses this vendor property:

```sh
vendor.display.hdmi_cfg_idx=<width>:<height>:<refresh>:<selector>
```

Example:

```sh
su -c 'setprop vendor.display.hdmi_cfg_idx 1920:1080:120:10'
```

The fourth field is a Qualcomm SDM mode selector, not a config id. The app derives it from the matching connected DRM connector mode's low flag bits. On the tested monitor, `DP-1 1920x1080@120` reports `flags=0x80000a`, so the app writes `1920:1080:120:10`.

On the tested OnePlus 8T and Lenovo Y700 TB321FU / SM8650 display stacks, this property causes composer to initialize the external Type-C display at the selected mode after the cable is replugged. Android still sees the full supported mode list; this does not fake or filter EDID. A successful property write means only that a mode is configured. After replugging, **Verify active output** compares the pending request against the kernel's external CRTC timing. Multiple external displays are rejected because this Qualcomm property is global.

**Restore original display mode** restores the property value captured before the first app override; replug to apply it. Property update failures also attempt to restore the previous value. All Qualcomm property writes are runtime-only; no system files or persistent settings are changed.

## Qualcomm Diagnostics

Normal display information comes from Android public APIs and does not require root.

When root is granted, the app also extracts and runs an arm64 native probe from the APK. The probe starts as a separate root process and attempts to `dlopen` Qualcomm displayconfig libraries:

- `libdisplayconfig.qti.so`
- `/vendor/lib64/libdisplayconfig.qti.so`
- `/system_ext/lib64/libdisplayconfig.system.qti.so`
- `/system_ext/lib64/libdisplayconfig.qti.so`

All Qualcomm calls are optional and tolerant of device differences. Missing libraries, missing mangled symbols, service errors, or unexpected ABI behavior are reported in the UI as diagnostics. A library loading successfully does not imply that its client service is available. On Y700, the legacy QTI client is unavailable while DRM diagnostics and property mode control work. Mode control uses the independent DRM probe; optional QTI probe failures cannot block it.

The probe currently tries:

- `IsDisplayConnected(DISPLAY_EXTERNAL)`
- `GetConfigCount(DISPLAY_EXTERNAL)`
- `GetActiveConfig(DISPLAY_EXTERNAL)`
- `GetDisplayAttributes(config, DISPLAY_EXTERNAL)`
- `IsSupportedConfigSwitch(active, config)` when available
- DRM `/dev/dri/card*` enumeration with per-card errors, connector identity, mode `flags`, `type`, derived selector, and active CRTC timing

The app also records root-side system diagnostics such as the current `vendor.display.hdmi_cfg_idx`, composer PID, and DRM DP/HDMI connector status/modes.

## Build

Requirements:

- Android SDK.
- Gradle.
- Android NDK with an arm64 clang toolchain.

Build the debug APK:

```sh
gradle :app:assembleDebug
```

The native probe is built from `app/src/main/cpp/display_probe.cpp` and packaged as `assets/native/arm64-v8a/display-probe`.

The build locates the installed NDK through `ANDROID_HOME` or `ANDROID_SDK_ROOT` and selects its Windows, Linux, or macOS compiler. Generated probe assets are registered with Android's variant API so packaging and Lint depend on the native build.

## Code layout and checks

- `MainActivity`: display UI, selection state, and worker-to-UI callbacks.
- `DisplayProbe` / `DisplayDiagnostics`: native probe extraction, JSON parsing, DRM timings, and optional Qualcomm config diagnostics.
- `QualcommDisplayController`: Qualcomm mode-selector planning and property verification.
- `AndroidDisplayController`: optional chip-independent transient mode requests, kernel verification, and restoration after failure.
- `MediaTekDisplayController`: monitor/topology validation and explicit display-service restart.
- `MemoryProperties`: memory-only `resetprop` transactions, verification, and rollback, including absent properties.
- `RootShell`: bounded root commands and physical external-display validation.

Run the build, JVM regression tests, and Android Lint together:

```sh
gradle :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Regression tests cover temporary-property rollback/restoration, unsupported timings, stale or multiple monitor configurations, shell errors, and missing `resetprop`. Local device logs and vendor binaries under `diagnostics/` are ignored by Git.

## Qualcomm Runtime Flow

Normal diagnostics:

1. App calls Android `DisplayManager`.
2. App renders display information and supported external-display modes.
3. No root is needed.

Set selected mode:

1. User selects a mode on an external display.
2. App asks `su` for root.
3. App runs the optional Qualcomm probe and records config diagnostics.
4. App writes `vendor.display.hdmi_cfg_idx`.
5. App verifies the property with `getprop`.
6. App asks the user to replug Type-C.

## Root Scope

Root is used for display diagnostics and mode control. The MediaTek path also offers an explicit display-service restart. The app does not disable SELinux, install Magisk modules, attach to composer, patch composer memory, inject code, or keep a background native process alive. It does not modify system partitions or boot images.

Unsupported devices still get the non-root diagnostics UI. The Qualcomm property path remains separate from the MediaTek memory-only override.
