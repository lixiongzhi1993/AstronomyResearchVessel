# 真机温度 / 频率采样（性能测量期间同步记录，防止把降频当成我们的缺陷）。
#
# 用法：
#   powershell -File tools\device\thermal-sample.ps1 -Serial 192.168.31.124:8020 -Seconds 900
#
# 输出：artifacts/device-logs/thermal-<yyyyMMdd-HHmmss>.csv
# 列：time,zone0..zone2,gpu_busy,gpu_freq_mhz,cpu7_freq_mhz
#
# 为什么单独一个脚本：`res status` 里的 CPU 只说明"谁在跑"，降频要另看温度与频率；
# 两者必须同一时间轴，否则分不清"跑满 38 fps"与"降频 38 fps"。

param(
    [Parameter(Mandatory = $true)]
    [string]$Serial,

    [int]$Seconds = 900,

    [int]$IntervalSeconds = 5
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$outDir = Join-Path $repoRoot 'artifacts\device-logs'
if (-not (Test-Path -LiteralPath $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$out = Join-Path $outDir "thermal-$stamp.csv"

$adb = Join-Path $repoRoot 'docs\emulator\pico-sdk\platform-tools\adb.exe'

# 单引号包整条 remote 命令：PowerShell 不改写里面的 $ / " ，交给设备 shell 展开。
$remote = 't0=$(cat /sys/class/thermal/thermal_zone0/temp); t1=$(cat /sys/class/thermal/thermal_zone1/temp); t2=$(cat /sys/class/thermal/thermal_zone2/temp); gb=$(cat /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null); gf=$(cat /sys/class/kgsl/kgsl-3d0/devfreq/cur_freq 2>/dev/null); c=$(cat /sys/devices/system/cpu/cpu7/cpufreq/scaling_cur_freq 2>/dev/null); echo "$t0,$t1,$t2,$gb,$gf,$c"'

"time,zone0,zone1,zone2,gpu_busy,gpu_freq_khz,cpu7_freq_khz" | Out-File -FilePath $out -Encoding utf8

$deadline = (Get-Date).AddSeconds($Seconds)
while ((Get-Date) -lt $deadline) {
    $stampNow = Get-Date -Format 'HH:mm:ss'
    $value = (& $adb -s $Serial shell $remote 2>&1) -join ''
    if ($value -match '^\d') {
        "$stampNow,$($value.Trim())" | Out-File -FilePath $out -Append -Encoding utf8
    }
    Start-Sleep -Seconds $IntervalSeconds
}

Write-Output "温度采样结束：$out"
