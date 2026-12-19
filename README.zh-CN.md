# ColorOS-RhythmFix

[English](README.md) | [简体中文](README.zh-CN.md)

[![Release](https://img.shields.io/github/v/release/CartQwQ/ColorOS-RhythmFix?style=flat-square&color=EB0028)](https://github.com/CartQwQ/ColorOS-RhythmFix/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-16A34A?style=flat-square)](LICENSE)

针对一加 / OPPO / 真我（ColorOS）设备的轻量级免 Root 修复工具，用于解决游玩 *Arcaea*、*Phigros* 等多指音游时，**4 指同按被系统取消、仅在开启「赛事沉浸模式」后恢复**的多点触控缺陷。

修复结果写入系统设置并跨重启保留，无后台常驻进程，且不影响游戏外的三指全局手势。

## 根因分析

在 **OnePlus 13（`PJZ110`） / ColorOS 17**（该问题自 ColorOS 15 起复现）上联合采集 `getevent` 与 `logcat` 可确认：触控驱动与守护进程均完整上报了 4 个并发触点，**触控取消发生在 `system_server` 框架层**：

1. **`OplusMultiGestureThreeStrategy` 提前抢占指针**  
   4 指同按时，前 3 个触点通常比第 4 个早到达 1～4 ms。只要前 3 点间距满足检测阈值（`checkThreeDistanceRange = true`），策略会在未发生滑动的情况下提前调用 `pilferPointers()`，由 `InputDispatcher` 向当前游戏派发 `ACTION_CANCEL`，导致整拍 4 个触点全部失效。第 4 点随后到达时，手势检测器自行放弃并退出：
   ```text
   D/GestureLog_OplusMultiGestureThreeStrategy: D:checkThreeDistanceRange = true
   D/OIM_Policy: pilferPointers, caller=3888
   D/GestureLog_OplusMultiPointerDetector: D:Four pointers not active, skip!
   ```

2. **为何开启「赛事沉浸模式」可规避**  
   该模式将 `mConfineMode` 置为 `0x8`，触发 `OplusGestureObserver` 将 `needRegisterGesture` 设为 `false`，从而注销全局三指手势监听。

3. **为何普通游戏模式下仍会误触发**  
   普通游戏模式（`mConfineMode: 0x0`）下，游戏助手（`com.oplus.games`）会依据以下三个按包名保存的 `Settings.Secure` 隐藏键，同步更新全局开关 `oplus_games_prevent_all_three_fingers_touch_switch`（即 `mThreePointersPreventGame`）：
   - `<package>oplus_games_prevent_mistaken_touch_switch_key`
   - `<package>oplus_games_screen_shot_prevent_mistaken_touch_switch_key`
   - `<package>oplus_games_four_finger_prevent_mistaken_touch_switch_key`

   默认状态下，绝大多数游戏的 `*_four_finger_prevent_mistaken_touch_switch_key` 为 `0`（部分渠道服或第三方包甚至未创建该键）。若仅手动修改全局开关，退出游戏后会被游戏助手覆写回 `0`。

## 修复原理

通过 `shell`（UID 2000，无需 Root）将目标游戏对应的上述三个 `Settings.Secure` 键置为 `1` 后，游戏助手会在进入游戏约 600 ms 内自动注销三指手势监听，并在返回桌面时自动恢复：

```text
mInGameMode: true, mConfineMode: 0x0, mThreePointersPreventGame: true, needRegisterGesture: false
```

## 使用方法

### Android 客户端（推荐 · 免 Root / 免电脑）

1. 前往 [Releases](https://github.com/CartQwQ/ColorOS-RhythmFix/releases/latest) 下载并安装 APK。
2. 通过「无线调试」启动 [Shizuku](https://shizuku.rikka.app/) 并授予本应用权限（若设备已 Root 且未启动 Shizuku，应用会自动回退至 `su` 模式）。
3. 点击一键修复全部自动识别的游戏（来源合并自游戏助手键值与 `dumpsys game`），也可通过已安装应用列表搜索多选或手动输入包名补录未入库应用。
4. 切回桌面并重新进入游戏即可生效；修复完成后可关闭 Shizuku 与无线调试。

### 脚本工具

- Windows：`fix_coloros_rhythm.bat` / `fix_coloros_rhythm.ps1`
- macOS / Linux / Termux / Shizuku `rish`（加 `--local`）：`fix_coloros_rhythm.sh`

### 手动 ADB 命令

```sh
adb shell settings put secure <package>oplus_games_prevent_mistaken_touch_switch_key 1
adb shell settings put secure <package>oplus_games_screen_shot_prevent_mistaken_touch_switch_key 1
adb shell settings put secure <package>oplus_games_four_finger_prevent_mistaken_touch_switch_key 1
```

## 生效验证

重新进入游戏后执行：

```sh
adb shell "logcat -d | grep OplusGestureObserver | tail -n 10"
```

在 `mInGameMode: true` 的输出行中看到 `mThreePointersPreventGame: true` 且 `needRegisterGesture: false`，即表示修复已生效。

## 还原方式

在应用内关闭对应开关或点击「全部还原」，或执行脚本 `--restore` / `-Action restore`，也可手动还原：

```sh
adb shell settings put secure <package>oplus_games_four_finger_prevent_mistaken_touch_switch_key 0
```

## 验证环境与局限

- **已验证设备与系统**：OnePlus 13（`PJZ110`），ColorOS 17（`PJZ110_17.0.0.103(CN01)`），同类现象自 ColorOS 15 起即可复现。
- **前提条件**：目标应用需被游戏助手识别为游戏（`mInGameMode: true`）；若未识别，请先在系统「游戏空间 / 游戏助手」中手动添加。
- **持久性说明**：清除「游戏助手」数据或恢复出厂设置会清空上述键值，重新执行修复即可。
- **签名说明**：`v1.0.0` Release APK 使用调试签名打包；后续若切换正式签名需先卸载旧版再安装。
- **兼容性**：不同 ColorOS 版本或机型的键名可能存在差异；若无效，欢迎附带 `adb shell "logcat -d | grep OplusGestureObserver"` 输出提交 Issue。

## 许可协议

[MIT License](LICENSE) © 2026 **CarKuno** ([@CartQwQ](https://github.com/CartQwQ))
