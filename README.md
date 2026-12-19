# ColorOS-RhythmFix

[English](README.md) | [简体中文](README.zh-CN.md)

[![Release](https://img.shields.io/github/v/release/CartQwQ/ColorOS-RhythmFix?style=flat-square&color=EB0028)](https://github.com/CartQwQ/ColorOS-RhythmFix/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-16A34A?style=flat-square)](LICENSE)

A lightweight, rootless workaround for a multi-touch gesture interception bug on OnePlus, OPPO, and realme devices running ColorOS, where simultaneous 4-finger touches are canceled in rhythm games (e.g., *Arcaea*, *Phigros*) unless Competition / Esports Immersion Mode is enabled.

The fix persists across reboots without background services and leaves system three-finger gestures intact outside games.

## Root Cause

Kernel input tracing (`getevent`) paired with framework logs (`logcat`) on a OnePlus 13 (`PJZ110`, ColorOS 17; also reproducible since ColorOS 15) shows that the touch controller and daemon report all four simultaneous contacts normally. The cancellation originates inside `system_server`:

1. **Premature pointer pilfering by `OplusMultiGestureThreeStrategy`**  
   During a 4-finger chord, the first three pointers typically arrive 1–4 ms ahead of the fourth. If their spacing falls within the detection threshold (`checkThreeDistanceRange = true`), `OplusMultiGestureThreeStrategy` calls `pilferPointers()` before any swipe motion occurs. `InputDispatcher` then dispatches `ACTION_CANCEL` to the foreground game, dropping all four active pointers. When the fourth pointer arrives moments later, the detector aborts itself:
   ```text
   D/GestureLog_OplusMultiGestureThreeStrategy: D:checkThreeDistanceRange = true
   D/OIM_Policy: pilferPointers, caller=3888
   D/GestureLog_OplusMultiPointerDetector: D:Four pointers not active, skip!
   ```

2. **Why Competition / Esports Immersion Mode works around it**  
   Enabling that mode sets `mConfineMode` to `0x8`, forcing `OplusGestureObserver` to update `needRegisterGesture: false` and unregister global three-finger gesture listeners.

3. **Why standard Game Mode fails to suppress it**  
   In standard Game Mode (`mConfineMode: 0x0`), Game Assistant (`com.oplus.games`) syncs the global key `secure.oplus_games_prevent_all_three_fingers_touch_switch` (`mThreePointersPreventGame`) from three per-package `Settings.Secure` keys:
   - `<package>oplus_games_prevent_mistaken_touch_switch_key`
   - `<package>oplus_games_screen_shot_prevent_mistaken_touch_switch_key`
   - `<package>oplus_games_four_finger_prevent_mistaken_touch_switch_key`

   By default, `*_four_finger_prevent_mistaken_touch_switch_key` is `0` for most games (or absent on certain regional/channel builds). Manually toggling the global key alone is ineffective across sessions because Game Assistant resets it to `0` on game exit.

## Fix Mechanism

Setting all three per-package `Settings.Secure` keys to `1` (possible via standard `shell` UID 2000 privileges without root) causes Game Assistant to disable three-finger gesture registration automatically ~600 ms after launching the game, while restoring it upon returning to the launcher:

```text
mInGameMode: true, mConfineMode: 0x0, mThreePointersPreventGame: true, needRegisterGesture: false
```

## Usage

### Android App (Recommended, Rootless / No PC)

1. Download and install the APK from [Releases](https://github.com/CartQwQ/ColorOS-RhythmFix/releases/latest).
2. Start [Shizuku](https://shizuku.rikka.app/) via Wireless Debugging and grant permission when prompted. If Shizuku is not running on a rooted device, the app falls back to `su` automatically.
3. Run **one-tap fix** for all automatically discovered games (sourced from Game Assistant keys and `dumpsys game`), or add unlisted apps via the searchable app picker or manual package input.
4. Return to the home screen and reopen the game for the change to take effect. Shizuku and Wireless Debugging can be turned off afterward.

### Desktop / Shell Scripts

Use `fix_coloros_rhythm.bat` / `fix_coloros_rhythm.ps1` (Windows) or `fix_coloros_rhythm.sh` (macOS / Linux / Termux / Shizuku `rish` with `--local`).

### Manual ADB Commands

```sh
adb shell settings put secure <package>oplus_games_prevent_mistaken_touch_switch_key 1
adb shell settings put secure <package>oplus_games_screen_shot_prevent_mistaken_touch_switch_key 1
adb shell settings put secure <package>oplus_games_four_finger_prevent_mistaken_touch_switch_key 1
```

## Verification

Reopen the game and inspect `OplusGestureObserver`:

```sh
adb shell "logcat -d | grep OplusGestureObserver | tail -n 10"
```

Confirm that `mInGameMode: true` is accompanied by `mThreePointersPreventGame: true` and `needRegisterGesture: false`.

## Rollback

Toggle individual entries off or use **Restore All** in the app, run the script with `--restore` / `-Action restore`, or reset the key manually:

```sh
adb shell settings put secure <package>oplus_games_four_finger_prevent_mistaken_touch_switch_key 0
```

## Tested Environment & Limitations

- **Verified hardware/software**: OnePlus 13 (`PJZ110`), ColorOS 17 (`PJZ110_17.0.0.103(CN01)`). The underlying issue has been observed since ColorOS 15.
- **Prerequisites**: The target app must be recognized by Game Assistant (`mInGameMode: true`). If not, add it manually in Game Space / Game Assistant first.
- **Persistence**: Clearing Game Assistant data or performing a factory reset clears these keys; rerun the tool if needed.
- **Signing note**: The `v1.0.0` release APK is signed with a debug key. Switching to a dedicated release key in a future version will require uninstalling the previous build before updating.
- **Compatibility**: Key names may vary across ColorOS versions or OEM builds. If the fix does not apply on your device, open an issue with the output of `adb shell "logcat -d | grep OplusGestureObserver"`.

## License

[MIT License](LICENSE) © 2026 **CarKuno** ([@CartQwQ](https://github.com/CartQwQ))
