param(
    [ValidateSet("fix", "restore", "status")]
    [string]$Action = "fix",
    [string[]]$Package = @(),
    [switch]$NoGameManager
)

$ErrorActionPreference = "Stop"

if (-not (Get-Command adb -ErrorAction SilentlyContinue)) {
    Write-Host "错误: 未找到 adb，请先安装 Android Platform Tools 并加入 PATH。" -ForegroundColor Red
    exit 1
}

$devicesRaw = adb devices
$devices = @()
foreach ($line in $devicesRaw) {
    if ($line -match '^(\S+)\s+device$') {
        $devices += $matches[1]
    }
}

if ($devices.Count -eq 0) {
    Write-Host "错误: 未检测到已授权的 ADB 设备，请确认已开启 USB 调试并允许授权。" -ForegroundColor Red
    exit 1
}

Write-Host "已连接设备: $($devices -join ', ')" -ForegroundColor Cyan

$installedSet = New-Object 'System.Collections.Generic.HashSet[string]'
adb shell "pm list packages" | ForEach-Object {
    $p = ($_ -replace '^package:', '').Trim()
    if (-not [string]::IsNullOrWhiteSpace($p)) {
        [void]$installedSet.Add($p)
    }
}

$targets = @()
if ($Package.Count -gt 0) {
    $targets = $Package | Where-Object { -not [string]::IsNullOrWhiteSpace($_) } | Sort-Object -Unique
} else {
    $discovered = New-Object 'System.Collections.Generic.HashSet[string]'

    # 来源 1：游戏助手 (com.oplus.games) 在 settings secure 中已记录的游戏包名
    adb shell "settings list secure" | ForEach-Object {
        if ($_ -match '^(\S+?)oplus_games_.*_prevent_mistaken_touch_switch_key=') {
            $pkg = $matches[1].Trim()
            if (-not [string]::IsNullOrWhiteSpace($pkg)) {
                [void]$discovered.Add($pkg)
            }
        }
    }

    # 来源 2（兜底）：Android GameManagerService 识别的游戏
    if (-not $NoGameManager) {
        adb shell "dumpsys game" 2>$null | ForEach-Object {
            if ($_ -match 'package\s+(\S+)') {
                $pkg = $matches[1].Trim()
                if (-not [string]::IsNullOrWhiteSpace($pkg)) {
                    [void]$discovered.Add($pkg)
                }
            }
        }
    }

    $targets = $discovered | Sort-Object
}

$count = 0
foreach ($pkg in $targets) {
    if (-not $installedSet.Contains($pkg)) {
        continue
    }
    $count++

    $kPrevent = "${pkg}oplus_games_prevent_mistaken_touch_switch_key"
    $kShot = "${pkg}oplus_games_screen_shot_prevent_mistaken_touch_switch_key"
    $kFour = "${pkg}oplus_games_four_finger_prevent_mistaken_touch_switch_key"

    switch ($Action) {
        "fix" {
            adb shell "settings put secure $kPrevent 1; settings put secure $kShot 1; settings put secure $kFour 1" | Out-Null
            Write-Host "[已修复] $pkg" -ForegroundColor Green
        }
        "restore" {
            adb shell "settings put secure $kFour 0" | Out-Null
            Write-Host "[已还原四指键] $pkg" -ForegroundColor Yellow
        }
        "status" {
            $vPrevent = (adb shell "settings get secure $kPrevent").Trim()
            $vShot = (adb shell "settings get secure $kShot").Trim()
            $vFour = (adb shell "settings get secure $kFour").Trim()
            Write-Host "$pkg -> prevent=$vPrevent screenshot=$vShot four_finger=$vFour"
        }
    }
}

if ($count -eq 0) {
    Write-Host "未发现已安装的游戏。可先打开游戏助手添加游戏，或用 -Package <包名> 手动指定。" -ForegroundColor Yellow
} else {
    Write-Host "完成，共处理 $count 个已安装游戏。" -ForegroundColor Cyan
    if ($Action -eq "fix") {
        Write-Host "提示: 请切回桌面再重新进入游戏即可生效（桌面三指截屏不受影响）。" -ForegroundColor Cyan
    }
}
