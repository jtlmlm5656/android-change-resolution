# 有线投屏助手 1.3.0

**原作者 [Tao Wen（@taowen）](https://github.com/taowen)** · [原版 Android Change Resolution](https://github.com/taowen/android-change-resolution) · [MIT 许可证](LICENSE)

本分支由 [jtlmlm5656](https://github.com/jtlmlm5656) 维护，提供中文界面、平板双栏首页和 Redmi K Pad 2 第三方绘制窗口同步。原版的外屏模式读取、切换与还原功能来自 Tao Wen。

包名为 `com.jtlmlm5656.androidchangeresolution`，可与上游版共存。下方原版下载链接指向上游，不含绘制同步功能。

## Redmi K Pad 2（yili）

1. 在 Root 管理器中为有线投屏助手单独授权，关闭其他绘制镜像模块。
2. 连接一台横向 DP 显示器，使用系统镜像模式。需要改变输出时，先在外屏卡片读取并设置模式，按提示应用，再验证实际输出。
3. 点击「同步第三方绘制窗口」并确认。悬浮窗、通知等私人信息也可能投出。开启后由独立的 Root 进程同步，应用的前台服务提供状态通知。拔线或进入扩展模式时暂停，恢复系统镜像时自动重连，包括连接其他兼容显示器。可在通知栏或应用内停止。建议允许通知。划掉后台后同步仍在运行，即使通知消失也可重新打开应用停止。重启设备后需手动开启。

### 投屏声音

点击「使用平板扬声器」后，独立的 Root 进程在 DP 连接且媒体仅路由到 HDMI 时切回平板。划掉应用后继续运行，重启设备后需重新开启。点击「恢复系统音频输出」可停止并交还系统选择。沿用 [Redmi-KPad2-DP 音频工具](https://github.com/jtlmlm5656/Redmi-KPad2-DP/tree/6d90838e65a24abcaee63a4e5a18cd0bffb3b02a/suite) 的 classes.dex，打包为 audio/route.dex。

绘制功能默认关闭，使用 [Redmi-KPad2-DP 的 kpad_draw 和 draw.sh](https://github.com/jtlmlm5656/Redmi-KPad2-DP/tree/6d90838e65a24abcaee63a4e5a18cd0bffb3b02a/suite)。worker.sh 校验内置二进制的 SHA-256，按当前图层栈与屏幕尺寸启动镜像。仅 OS4.0.4.0.XAKCNXM 使用原项目的额外刷新调用。绘制同步本身不会解锁新时序。

实测 OS4.0.6.0.XAKCNXM、KernelSU、Mi Monitor，系统报告 1920 × 1080、120 Hz 时可同步第三方窗口。未验证 2560 × 1440 高刷与绘制同步同时工作。

## 上游说明

# Android Change Resolution

**Change Resolution / 分辨率切换** · [Download the latest release](https://github.com/taowen/android-change-resolution/releases/latest)

Root-only external-display mode control with one shared workflow for Qualcomm and MediaTek firmware. Public Android display diagnostics remain available without root.

## Workflow

1. Connect one external monitor and tap **Load monitor modes (root)**.
2. Choose a progressive timing from the monitor's DRM mode list.
3. Tap **Configure selected mode**. The app validates the connected monitor again, snapshots the original memory properties, then updates and verifies them with `resetprop -n`.
4. Follow the detected firmware's activation instruction, then tap **Verify active output** to compare the requested resolution/refresh rate with the external kernel CRTC timing.
5. **Restore original mode** restores the original memory values, including deleting properties that were originally absent. Follow the same activation instruction to apply the restoration.

A property being configured does not prove that output changed or that the monitor's picture is healthy. Check the monitor's input information and picture as well as the kernel verification.

## Firmware profiles

The controller, UI, property transaction, rollback, verification, and restore implementation are shared. Profiles contain only the vendor property encoding and activation differences; there are no model or chip-name checks.

| Detected interface | Memory property encoding | Activation |
| --- | --- | --- |
| Qualcomm | `vendor.display.hdmi_cfg_idx=width:height:refresh:selector` | Replug the external display |
| MediaTek | `persist.vendor.hwcomposer.boot_display_config.display_1=index_widthxheight@period_ns`, plus `state.display_1=ENABLE` under the same prefix | Explicitly restart the display service |

Qualcomm's selector is derived from the DRM timing's low flag bits; it is not the mode index. MediaTek uses the exact DRM timing index and vsync period. Its single-external-display HWC topology is checked before writing.

On X300, restarting `vendor.hwcomposer` reloads Android UI and can stop running apps. It does not reboot the phone; unlock and reopen this app afterwards. The app presents a disruption warning before restarting. Qualcomm does not need this restart.

The native probe reads composer/SDM binaries to identify supported property interfaces and enumerates all `/dev/dri/card*` nodes. Unsupported or ambiguous interfaces, stale timings, multiple external displays, and interlaced/doublescan timings are rejected. The legacy QTI displayconfig client and speculative Android preferred-mode fallback have been removed; neither is needed for the validated shared workflow.

## Temporary root scope

KernelSU or Magisk's `resetprop` is required. All property writes use **`resetprop -n`**, bypassing the property service and persistent-property storage, even when the property name begins with `persist.`. There is no persistent-setting fallback.

The app does not modify system files, system partitions, boot images, SELinux policy, or composer memory. It does not install boot modules, inject code, or keep a native background process running. Rebooting the phone discards the temporary override. The restore snapshot is stored only in this app's private preferences.

## Validated devices

- OnePlus 8T / KB2000: memory-only Qualcomm override switched the portable monitor to 1920x1080@120. The user confirmed a normal picture after replugging.
- Lenovo Y700 / TB321FU / SM8650: the Qualcomm property interface switched 1080p between 60Hz and 120Hz, verified by kernel timing and the monitor menu.
- vivo X300 / V2509A / MT6993: memory-only MediaTek profile switched 1080p between 60Hz and 120Hz, verified by kernel timing and the monitor menu.

This evidence establishes the supported property profiles, not compatibility with every Android firmware.

## Build and checks

Requirements: Android SDK, Gradle, an installed Android NDK, and `ANDROID_HOME` or `ANDROID_SDK_ROOT`.

```sh
gradle :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The build selects the installed NDK's Windows, Linux, or macOS compiler. Android's generated-source API connects native assets to packaging and Lint. `app/src/main/cpp/display_probe.cpp` is packaged as `assets/native/arm64-v8a/display-probe`; it performs read-only DRM and capability diagnostics.

### Signed release

Build and check the release variant, then sign the exact APK using an external keystore and local signing environment file:

```powershell
gradle :app:assembleRelease :app:testDebugUnitTest :app:lintRelease
./tools/sign-release.ps1 `
  -Apk app/build/outputs/apk/release/app-release-unsigned.apk `
  -KeyStore C:/games/arlinux/android/keystores/arlinux-release.jks `
  -SigningEnv C:/games/arlinux/.secrets/android-release-signing.env `
  -Output out/ChangeResolution-1.0.0.apk
```

The signing helper accepts `ARLINUX_RELEASE_*` or `ARCTRL_RELEASE_*` key alias, store password, and key password variables from the external file. Passwords are passed through environment references, never command-line values. It verifies the certificate against the requested keystore, checks v1/v2/v3 signatures and APK alignment, and writes a `.sha256` checksum. Keys and credentials are never copied into the repository.

Official releases use the ARLinux signing certificate. An earlier debug-signed APK cannot be upgraded in place to the official signature: uninstall that test build first. Future official releases can update the installed official APK.

## Code layout

- `MainActivity`: one display-control panel and worker-to-UI callbacks.
- `DisplayController`: shared validation, profile selection, memory updates, verification, and restoration.
- `MemoryProperties`: verified memory-only transactions and rollback.
- `DisplayProbe` / `DisplayDiagnostics`: native helper extraction and DRM data.
- `RootShell`: bounded root commands and external-display validation.

JVM regression tests cover both encodings through the same transaction engine, absent/empty properties, rollback, stale/multiple monitors, unsupported interfaces, and kernel verification. Local logs and vendor binaries in `diagnostics/` stay outside Git.
