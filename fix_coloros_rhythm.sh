#!/bin/sh
# ColorOS / 一加 音游「4 指同按全部失灵」免 Root 自动修复脚本
# 默认自动跟随「游戏助手」已记录的游戏包名 + 系统 GameManager 游戏列表（与本机已安装应用取交集）。
# 支持在电脑通过 ADB 执行，也支持在手机 Termux / Shizuku (rish) 下加 --local 执行。

set -eu

ACTION="fix"
LOCAL_MODE=0
CUSTOM_PKGS=""
INCLUDE_GAME_MANAGER=1

usage() {
  cat <<'EOF'
用法:
  ./fix_coloros_rhythm.sh [选项]

选项:
  --fix              为自动发现的游戏开启防误触修复键（默认）
  --restore          还原对应游戏的四指防误触键为 0
  --status           查看对应游戏当前的修复键状态
  --pkg <包名>       仅操作指定包名（可多次传入，用于补录未入库游戏）
  --no-gamemanager   仅读取游戏助手已有键，不合并 dumpsys game 列表
  --local            直接在本机 shell / Shizuku (rish) 中执行，不走 adb
  -h, --help         显示帮助
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --fix) ACTION="fix" ;;
    --restore) ACTION="restore" ;;
    --status) ACTION="status" ;;
    --no-gamemanager) INCLUDE_GAME_MANAGER=0 ;;
    --local) LOCAL_MODE=1 ;;
    --pkg)
      shift
      [ $# -gt 0 ] || { echo "错误: --pkg 需要提供包名"; exit 1; }
      CUSTOM_PKGS="$CUSTOM_PKGS $1"
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "未知参数: $1"
      usage
      exit 1
      ;;
  esac
  shift
done

run_cmd() {
  if [ "$LOCAL_MODE" -eq 1 ]; then
    sh -c "$1"
  else
    adb shell "$1"
  fi
}

if [ "$LOCAL_MODE" -eq 0 ]; then
  if ! command -v adb >/dev/null 2>&1; then
    echo "错误: 未找到 adb，请先安装 Android Platform Tools 并加入 PATH。"
    exit 1
  fi
  DEVICES=$(adb devices | awk 'NR>1 && $2=="device"{print $1}')
  if [ -z "$DEVICES" ]; then
    echo "错误: 未检测到已授权的 ADB 设备，请确认已开启 USB 调试并允许授权。"
    exit 1
  fi
  echo "已连接设备: $(echo "$DEVICES" | tr '\n' ' ')"
fi

INSTALLED=$(run_cmd "pm list packages" | sed 's/^package://' | tr -d '\r')

if [ -n "$CUSTOM_PKGS" ]; then
  TARGETS="$CUSTOM_PKGS"
else
  # 来源 1：游戏助手 (com.oplus.games) 在 settings secure 中已记录的游戏包名
  GAMES_ASSISTANT=$(run_cmd "settings list secure" | tr -d '\r' | grep 'oplus_games_.*_prevent_mistaken_touch_switch_key=' | sed 's/oplus_games_.*//' | awk 'NF>0')
  # 来源 2（兜底）：Android GameManagerService 识别的游戏（补录刚安装、尚未生成键的游戏）
  GAMES_SYS=""
  if [ "$INCLUDE_GAME_MANAGER" -eq 1 ]; then
    GAMES_SYS=$(run_cmd "dumpsys game" 2>/dev/null | tr -d '\r' | grep 'package ' | sed 's/^.*package //' | awk 'NF>0' || true)
  fi
  TARGETS=$(printf '%s\n%s\n' "$GAMES_ASSISTANT" "$GAMES_SYS" | awk 'NF>0' | sort -u)
fi

COUNT=0
for pkg in $TARGETS; do
  if ! printf '%s\n' "$INSTALLED" | grep -qx "$pkg"; then
    continue
  fi
  COUNT=$((COUNT + 1))

  K_PREVENT="${pkg}oplus_games_prevent_mistaken_touch_switch_key"
  K_SHOT="${pkg}oplus_games_screen_shot_prevent_mistaken_touch_switch_key"
  K_FOUR="${pkg}oplus_games_four_finger_prevent_mistaken_touch_switch_key"

  case "$ACTION" in
    fix)
      run_cmd "settings put secure $K_PREVENT 1; settings put secure $K_SHOT 1; settings put secure $K_FOUR 1"
      echo "[已修复] $pkg"
      ;;
    restore)
      run_cmd "settings put secure $K_FOUR 0"
      echo "[已还原四指键] $pkg"
      ;;
    status)
      V_PREVENT=$(run_cmd "settings get secure $K_PREVENT" | tr -d '\r')
      V_SHOT=$(run_cmd "settings get secure $K_SHOT" | tr -d '\r')
      V_FOUR=$(run_cmd "settings get secure $K_FOUR" | tr -d '\r')
      echo "$pkg -> prevent=$V_PREVENT screenshot=$V_SHOT four_finger=$V_FOUR"
      ;;
  esac
done

if [ "$COUNT" -eq 0 ]; then
  echo "未发现已安装的游戏。可先打开游戏助手添加游戏，或用 --pkg <包名> 手动指定。"
else
  echo "完成，共处理 $COUNT 个已安装游戏。"
  if [ "$ACTION" = "fix" ]; then
    echo "提示: 请切回桌面再重新进入游戏即可生效（桌面三指截屏不受影响）。"
  fi
fi
