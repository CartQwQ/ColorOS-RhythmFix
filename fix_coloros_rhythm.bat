@echo off
chcp 65001 >nul
setlocal

echo ========================================================
echo   ColorOS / 一加 游戏四指同按失灵 免 Root 修复工具
echo   （自动跟随游戏助手与系统游戏列表，无需维护包名清单）
echo ========================================================
echo.
echo   1. 一键修复游戏助手里的全部已安装游戏
echo   2. 指定包名修复单个游戏（补录未入库游戏）
echo   3. 查看当前修复键状态
echo   4. 还原四指防误触键（改回 0）
echo.
set /p CHOICE="请选择操作 [1-4]: "

if "%CHOICE%"=="1" (
    powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0fix_coloros_rhythm.ps1" -Action fix
) else if "%CHOICE%"=="2" (
    set /p PKG="请输入游戏包名（例如 com.xd.arcaea.tapcn）: "
    powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0fix_coloros_rhythm.ps1" -Action fix -Package "%PKG%"
) else if "%CHOICE%"=="3" (
    powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0fix_coloros_rhythm.ps1" -Action status
) else if "%CHOICE%"=="4" (
    powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0fix_coloros_rhythm.ps1" -Action restore
) else (
    echo 无效选项。
)

echo.
pause
