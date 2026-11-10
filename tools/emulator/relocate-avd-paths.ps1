<#
.SYNOPSIS
    把仓库内 AVD 副本里的**绝对路径**重定位到本机当前所在位置。

.DESCRIPTION
    为什么需要它：AVD 不是"纯相对路径"的目录。至少这四个文件写死了绝对路径，
    换盘 / 换机器 / 改文件夹名之后不重写就起不来（或起错 SDK）：

    | 文件 | 写死的路径 |
    | --- | --- |
    | `avd/Pico.ini` | `path=<绝对路径>/Pico.avd` |
    | `avd/Pico.avd/hardware-qemu.ini` | `kernel.path` / `disk.*Partition.path` / `android.sdk.root` / `android.avd.home` |
    | `avd/Pico.avd/hardware.ini`（同上的模板） | 同上 |
    | `avd/Pico.avd/snapshots/*/hardware.ini` | 同上（快照自带一份） |
    | `avd/Pico.avd/emu-launch-params.txt` | 上次启动用的 `emulator.exe` 绝对路径 |
    | `avd/Pico.avd/config.ini` | `image.sysdir.1` 是**相对** SDK 根的，不用改 |
    | `avd/Pico.avd/*.qcow2` | **backing file 的绝对路径写在镜像头里**（`system.img.qcow2` → `system.img`、`vendor.img.qcow2` → `vendor.img`），文本替换改不到，必须用 `qemu-img rebase -u`（2026-11-10 实测：不改会报 `Could not open backing file: ... 系统找不到指定的路径`） |

    做法：把任何「某盘符:...\pico-sdk」改成本仓库的 `docs/emulator/pico-sdk`，
    「某盘符:...\avd」改成 `docs/emulator/avd`。幂等 —— 已经指向本机的位置时再跑一次没有变化。

.PARAMETER Root
    仓库内 `docs/emulator` 目录。默认按脚本位置解析（`<repo>/tools/emulator/` → `<repo>/docs/emulator`）。

.PARAMETER DryRun
    只报告会改哪些行，不写文件。

.EXAMPLE
    powershell -File tools/emulator/relocate-avd-paths.ps1
#>
param(
    [string]$Root = "",
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"

if (-not $Root) { $Root = (Resolve-Path (Join-Path $PSScriptRoot "..\..\docs\emulator")).Path }
$avdPath = Join-Path $Root "avd"
$sdkPath = Join-Path $Root "pico-sdk"

if (-not (Test-Path $avdPath)) { throw "找不到 AVD 目录：$avdPath" }
if (-not (Test-Path $sdkPath)) { throw "找不到模拟器运行时：$sdkPath" }

# 两个替换规则：只认「盘符开头 + 一段路径 + 结尾就是 pico-sdk / avd」。
# 用惰性匹配取**第一个** `\pico-sdk` / `\avd`，这样 `X:\...\avd\..\avd\Pico.avd\...` 也能落成
# `<本机>\avd\..\avd\Pico.avd\...`（仍然指向同一个位置）。
$rules = @(
    @{ Pattern = '(?i)[A-Za-z]:[\\/][^"=\r\n]*?[\\/]pico-sdk'; Value = $sdkPath },
    @{ Pattern = '(?i)[A-Za-z]:[\\/][^"=\r\n]*?[\\/]avd';       Value = $avdPath }
)

$targets = Get-ChildItem $avdPath -Recurse -File -Include *.ini, *.txt -ErrorAction SilentlyContinue
$changedFiles = 0
$changedLines = 0
foreach ($file in $targets) {
    # Pico.ini 的 path= 由下面的「正斜杠归一」单独处理。
    # 若让它也走通用规则，每次都会在 "/" 与 "\" 之间来回翻一次 ⇒ 脚本不幂等（2026-11-10 实测）。
    if ($file.Name -eq "Pico.ini") { continue }
    $lines = [System.IO.File]::ReadAllLines($file.FullName)
    $touched = $false
    for ($i = 0; $i -lt $lines.Count; $i++) {
        $line = $lines[$i]
        $new = $line
        foreach ($rule in $rules) {
            $new = [regex]::Replace($new, $rule.Pattern, { param($m) $rule.Value })
        }
        if ($new -ne $line) {
            $changedLines++
            $touched = $true
            Write-Host ("{0}`n  - {1}`n  + {2}" -f $file.FullName.Replace($Root, "docs/emulator"), $line.Trim(), $new.Trim())
            $lines[$i] = $new
        }
    }
    if ($touched) {
        $changedFiles++
        if (-not $DryRun) {
            # AVD 的 ini 是 ASCII 键值对，UTF-8 无 BOM 写入最安全
            $encoding = New-Object System.Text.UTF8Encoding($false)
            [System.IO.File]::WriteAllLines($file.FullName, $lines, $encoding)
        }
    }
}

# `Pico.ini` 的 path= 用正斜杠写（官方格式），单独归一一次
$picoIni = Join-Path $avdPath "Pico.ini"
if (Test-Path $picoIni) {
    $text = [System.IO.File]::ReadAllText($picoIni)
    $forward = ($avdPath -replace '\\', '/') + "/Pico.avd"
    $fixed = [regex]::Replace($text, '(?m)^path=.*$', "path=$forward")
    if ($fixed -ne $text) {
        $changedFiles++
        Write-Host "Pico.ini → path=$forward"
        if (-not $DryRun) {
            $encoding = New-Object System.Text.UTF8Encoding($false)
            [System.IO.File]::WriteAllText($picoIni, $fixed, $encoding)
        }
    }
}

# 模拟器是否在跑：qcow2 与"残留锁"两处都必须看这个状态。
# 运行中删 hardware-qemu.ini.lock 是动正在用的锁；rebase 则会报"另一个程序正在使用此文件"。
$emulatorRunning = [bool](Get-Process -Name qemu-system-x86_64 -ErrorAction SilentlyContinue)

# 异常退出会留下锁 / 上次启动参数，跨机器复制过来必须清掉
$stale = @("multiinstance.lock", "hardware-qemu.ini.lock")
foreach ($name in $stale) {
    $path = Join-Path $avdPath "Pico.avd\$name"
    if (Test-Path $path) {
        if ($emulatorRunning) {
            Write-Warning "模拟器正在运行，跳过清理 $name（那是正在用的锁）"
            continue
        }
        if (-not $DryRun) {
            Remove-Item $path -Recurse -Force -ErrorAction SilentlyContinue
            Write-Host "清理残留：$name"
        } else {
            Write-Host "将清理残留：$name（-DryRun，未执行）"
        }
    }
}

# qcow2 的 backing file 路径写在**镜像头**里，上面的文本替换改不到它。
# 这类引用只出现在 "覆盖层 → 基础镜像" 上（system / vendor），data / cache / encryptionkey 用的是同目录相对名。
# 模拟器运行中这些文件被 qemu 独占打开，rebase 会失败，所以直接跳过并提示。
$qemuImg = Join-Path $sdkPath "emulator\qemu-img.exe"
if (Test-Path $qemuImg) {
    if ($emulatorRunning) {
        Write-Warning "模拟器正在运行，跳过 qcow2 重定位；关掉模拟器后再跑一次本脚本"
    } else {
        foreach ($img in (Get-ChildItem (Join-Path $avdPath "Pico.avd") -Filter *.qcow2 -File -ErrorAction SilentlyContinue)) {
            $infoLines = & $qemuImg info $img.FullName 2>$null
            $backingMatch = $infoLines | Select-String -Pattern '^backing file:\s*(.+)$'
            if (-not $backingMatch) { continue }
            $oldBacking = $backingMatch.Matches[0].Groups[1].Value.Trim()
            # 只认「盘符开头 + …\pico-sdk\…」，避免把同目录相对名（raw 文件名）也当成绝对路径
            if ($oldBacking -notmatch '(?i)^[A-Za-z]:[\\/].*?[\\/]pico-sdk[\\/]?(.*)$') { continue }
            $relativePart = ($Matches[1] -replace '/', '\') -replace '\\{2,}', '\'
            if (-not $relativePart) { continue }
            $newBacking = Join-Path $sdkPath $relativePart
            # 比较时统一分隔符，否则 "E:/x/system-images/\a.img" 与 "E:\x\system-images\a.img"
            # 会被判成不同而每次重写（脚本必须幂等）
            $oldNormalized = ($oldBacking -replace '/', '\') -replace '\\{2,}', '\'
            if ($newBacking -eq $oldNormalized) { continue }
            Write-Host ("qcow2 rebase: {0}`n  - {1}`n  + {2}" -f $img.Name, $oldBacking, $newBacking)
            if (-not $DryRun) {
                & $qemuImg rebase -u -b $newBacking -F raw $img.FullName 2>&1 | Out-Null
                if ($LASTEXITCODE -ne 0) {
                    Write-Warning "qcow2 rebase 失败（退出码 $LASTEXITCODE）：$($img.Name)"
                    continue
                }
            }
            $changedFiles++
            $changedLines++
        }
    }
} else {
    Write-Warning "找不到 qemu-img.exe（$qemuImg），跳过 qcow2 重定位"
}

Write-Host ""
Write-Host ("完成：{0} 个文件 / {1} 行；AVD={2}；SDK={3}" -f $changedFiles, $changedLines, $avdPath, $sdkPath)
Write-Host "下一步：powershell -File tools/emulator/restart-clean.ps1"
