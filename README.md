# ColorOS 四指触控修复 (ColorOS-RhythmFix)

[![Release](https://img.shields.io/github/v/release/CartQwQ/ColorOS-RhythmFix?style=flat-square&color=EB0028)](https://github.com/CartQwQ/ColorOS-RhythmFix/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-16A34A?style=flat-square)](LICENSE)

解决一加 / OPPO / 真我（ColorOS）手机玩 Arcaea、Phigros 等多指音游时，**4 指同按全部失灵、只有开「赛事沉浸模式」才恢复**的问题。免 Root、免电脑、重启不失效，不影响桌面三指截屏。

## Bug 与原理

通过 `getevent` + `logcat` 实机抓包（OnePlus 13 `PJZ110` / ColorOS 17，问题自 ColorOS 15 起复现），触控驱动本身正常上报 4 个触点，**真正原因是系统层三指手势误抢指针**：

1. 4 指同按时，前 3 指通常比第 4 指早到 1～4ms。只要间距落在判定范围内，`system_server` 中的 `OplusMultiGestureThreeStrategy` 甚至不等滑动，就抢先调用 `pilferPointers` 发 `ACTION_CANCEL`，**取消掉整拍全部 4 个触点**；随后第 4 指到达时它自己又跳过退出：
   ```text
   D/GestureLog_OplusMultiGestureThreeStrategy: D:checkThreeDistanceRange = true
   D/OIM_Policy: pilferPointers, caller=3888
   D/GestureLog_OplusMultiPointerDetector: D:Four pointers not active, skip!
   ```
2. 开启「赛事沉浸模式」时，系统将 `mConfineMode` 设为 `0x8` 并置 `needRegisterGesture: false`，注销了三指手势监控，所以临时恢复正常。
3. 普通游戏模式下，游戏助手根据每个包名对应的隐藏 `secure` 键决定是否关闭三指手势（并同步控制全局 `oplus_games_prevent_all_three_fingers_touch_switch`）：
   - `<包名>oplus_games_prevent_mistaken_touch_switch_key`
   - `<包名>oplus_games_screen_shot_prevent_mistaken_touch_switch_key`
   - `<包名>oplus_games_four_finger_prevent_mistaken_touch_switch_key`

   大多数游戏的 `*_four_finger_prevent_mistaken_touch_switch_key` 默认为 `0`（部分包名甚至缺失），直接改全局开关会在切回桌面后被游戏助手覆写回 `0`。
4. 将对应游戏的上述 3 个键设为 `1`（无需 Root）后，进入游戏约 0.6s 系统会自动切换为：
   ```text
   mInGameMode: true, mConfineMode: 0x0, mThreePointersPreventGame: true, needRegisterGesture: false
   ```
   切回桌面时自动恢复，日常三指手势不受影响。

## 使用方法

- **手机端（推荐，免 Root / 免电脑）**：到 [Releases](https://github.com/CartQwQ/ColorOS-RhythmFix/releases/latest) 下载安装 APK，通过 [Shizuku](https://shizuku.rikka.app/)（无线调试）授权后一键修复。自动读取游戏助手与系统游戏列表，也支持从已安装应用列表多选或手动输入包名；有 Root 时可自动走 Root 模式。
- **电脑端脚本**：运行 `fix_coloros_rhythm.bat` / `.ps1` / `.sh`。
- **手动 ADB**：
  ```sh
  adb shell settings put secure <包名>oplus_games_prevent_mistaken_touch_switch_key 1
  adb shell settings put secure <包名>oplus_games_screen_shot_prevent_mistaken_touch_switch_key 1
  adb shell settings put secure <包名>oplus_games_four_finger_prevent_mistaken_touch_switch_key 1
  ```
- **验证**：重进游戏后执行 `adb shell "logcat -d | grep OplusGestureObserver | tail -n 10"`，确认 `mThreePointersPreventGame: true, needRegisterGesture: false`。
- **还原**：在 App 内关闭对应开关 / 点「全部还原」，或把 `four_finger_prevent_mistaken_touch_switch_key` 改回 `0`。

## 作者与协议

**CarKuno** ([@CartQwQ](https://github.com/CartQwQ)) · [MIT License](LICENSE)
