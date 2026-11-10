# 从 HYG 星表生成运行时星表资产
#
# 输入：HYG v4.1 的 CSV（约 34 MB，119 626 行）
# 输出：app/src/main/assets/stars/star_catalog.bin（约 80 KB，8 920 颗 ≤6.5 等星）
#
# 为什么要裁剪：APK 里塞 34 MB 文本不合适，而且舷窗里能看到的天区很小，
# 6.5 等（人眼在理想暗空下的极限）以外的星对画面没有贡献。
#
# 二进制格式见 docs/astronomy/star-catalog.md。
# 用法：
#   powershell -ExecutionPolicy Bypass -File tools\star-catalog\build_star_catalog.ps1
param(
    # HYG 原始 CSV 路径。不存在时会报错并提示下载地址，脚本不自行联网
    [string]$CsvPath = "E:\SpaceTraveler\build\hyg_v41.csv",
    # 输出路径
    [string]$OutPath = "E:\SpaceTraveler\app\src\main\assets\stars\star_catalog.bin",
    # 星等上限：6.5 ≈ 人眼极限（全天约 8900 颗）
    [double]$MaxMagnitude = 6.5
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path $CsvPath)) {
    throw "找不到 HYG CSV：$CsvPath`n下载：https://raw.githubusercontent.com/astronexus/HYG-Database/main/hyg/CURRENT/hygdata_v41.csv"
}

# 颜色指数缺失时的替代值：0.5 ≈ 太阳（G2V）的 B-V，视觉上是中性白
$DefaultColorIndex = 0.5

# HYG 用 100000 pc 表示"距离未知"（实测本表 8 920 颗里有 206 颗是哨兵值）
$UnknownDistanceParsec = 100000.0

# 距离编码：0.1 pc 一步，uint16 上限 6553.5 pc。
# 实测本表最远的真实距离是 980 pc（天津四一类），留了 6 倍余量。
$DistanceStepParsec = 0.1

# 光谱型编码：光谱类 0..6 × 6 + 光度级 0..5，未知用 255。
$SpectralClasses = @{ 'O' = 0; 'B' = 1; 'A' = 2; 'F' = 3; 'G' = 4; 'K' = 5; 'M' = 6 }
# 光度级：I 超巨星 / II 亮巨星 / III 巨星 / IV 亚巨星 / V 主序；查表顺序必须长串在前，
# 否则 'III' 会先命中 'I'、'IV' 会先命中 'I'。
$LuminosityClasses = @(
    @{ Token = 'III'; Index = 2 },
    @{ Token = 'II'; Index = 1 },
    @{ Token = 'IV'; Index = 3 },
    @{ Token = 'I'; Index = 0 },
    @{ Token = 'V'; Index = 4 }
)
$UnknownSpectralCode = 255

function Get-SpectralCode([string]$spect) {
    # 只认 OBAFGKM 开头 + 罗马数字光度级；`sdB`、`DA2`、`G2IV-V` 这类怪值一律记"未知"，
    # 不猜 —— 猜错会让一颗红矮星按红巨星的半径去算。
    if ([string]::IsNullOrWhiteSpace($spect)) { return $UnknownSpectralCode }
    $trimmed = $spect.Trim()
    $className = $trimmed.Substring(0, 1).ToUpperInvariant()
    if (-not $SpectralClasses.ContainsKey($className)) { return $UnknownSpectralCode }
    $luminosity = 5
    foreach ($candidate in $LuminosityClasses) {
        if ($trimmed.Contains($candidate.Token)) { $luminosity = $candidate.Index; break }
    }
    return $SpectralClasses[$className] * 6 + $luminosity
}

$rows = New-Object System.Collections.Generic.List[object]
$reader = [System.IO.File]::OpenText($CsvPath)
try {
    $null = $reader.ReadLine() # 表头
    while ($null -ne ($line = $reader.ReadLine())) {
        # 直接 split 逗号：HYG 里只有 proper 名可能带引号且不含逗号，实测安全
        $parts = $line.Split(',')
        if ($parts.Length -lt 17) { continue }

        # 太阳也在表里（id=0, proper=Sol, mag=-26.7），但它是观测者所在地，
        # 不能出现在星图上：不排除的话会在 RA 0h / Dec 0° 画出一颗盖住整片天区的光斑。
        if ($parts[0] -eq '0' -or $parts[6] -eq 'Sol') { continue }

        $magText = $parts[13]
        if ([string]::IsNullOrEmpty($magText) -or $magText -eq '""') { continue }
        $mag = [double]::Parse($magText, [Globalization.CultureInfo]::InvariantCulture)
        if ($mag -gt $MaxMagnitude) { continue }
        # 全天最亮的恒星是天狼星 -1.46；比它还亮的只可能是太阳系的记录错误
        if ($mag -lt -1.6) { continue }

        $raHours = [double]::Parse($parts[7], [Globalization.CultureInfo]::InvariantCulture)
        $decDeg = [double]::Parse($parts[8], [Globalization.CultureInfo]::InvariantCulture)

        $ciText = $parts[16]
        if ([string]::IsNullOrEmpty($ciText) -or $ciText -eq '""') {
            $ci = $DefaultColorIndex
        } else {
            $ci = [double]::Parse($ciText, [Globalization.CultureInfo]::InvariantCulture)
        }

        $distText = $parts[9]
        if ([string]::IsNullOrEmpty($distText) -or $distText -eq '""') {
            $distPc = 0.0
        } else {
            $distPc = [double]::Parse($distText, [Globalization.CultureInfo]::InvariantCulture)
            if ($distPc -le 0 -or $distPc -ge $UnknownDistanceParsec) { $distPc = 0.0 }
        }

        $rows.Add([pscustomobject]@{
            RaHours = $raHours
            DecDeg  = $decDeg
            Mag     = $mag
            ColorIndex = $ci
            DistancePc = $distPc
            SpectralCode = (Get-SpectralCode $parts[15])
        })
    }
}
finally {
    $reader.Close()
}

if ($rows.Count -eq 0) { throw "没有筛出任何恒星，检查 CSV 格式" }

# 编码：每颗星 9 字节
#   ra_h:   u16 = raHours / 24 * 65535
#   dec:    i16 = (decDeg + 90) / 180 * 65535 - 32768
#   mag:    u8  = (mag + 2) * 20        （-2..10.75 等，步长 0.05 等）
#   ci:     u8  = (ci + 0.5) * 40       （-0.5..5.875，步长 0.025）
#   dist:   u16 = distPc / 0.1          （0 = 未知，上限 6553.5 pc）
#   spect:  u8  = 光谱类 * 6 + 光度级   （255 = 未知）
$buffer = New-Object System.IO.MemoryStream
$writer = New-Object System.IO.BinaryWriter($buffer)

$writer.Write([byte[]](0x53, 0x54, 0x43, 0x32))   # "STC2"
$writer.Write([uint16]2)                          # 格式版本
$writer.Write([uint32]$rows.Count)

$unknownDistanceCount = 0
$unknownSpectralCount = 0
foreach ($row in $rows) {
    $ra = [int][Math]::Round($row.RaHours / 24.0 * 65535)
    $dec = [int][Math]::Round(($row.DecDeg + 90.0) / 180.0 * 65535) - 32768
    $mag = [int][Math]::Round(($row.Mag + 2.0) * 20)
    $ci = [int][Math]::Round(($row.ColorIndex + 0.5) * 40)
    if ($row.DistancePc -gt 0) {
        $dist = [int][Math]::Round($row.DistancePc / $DistanceStepParsec)
    } else {
        $dist = 0
        $unknownDistanceCount++
    }
    if ($row.SpectralCode -eq $UnknownSpectralCode) { $unknownSpectralCount++ }

    # 夹到类型范围内：个别数据（如 ci = 3.33）仍在范围内，但防御性处理
    if ($ra -lt 0) { $ra = 0 }; if ($ra -gt 65535) { $ra = 65535 }
    if ($dec -lt -32768) { $dec = -32768 }; if ($dec -gt 32767) { $dec = 32767 }
    if ($mag -lt 0) { $mag = 0 }; if ($mag -gt 255) { $mag = 255 }
    if ($ci -lt 0) { $ci = 0 }; if ($ci -gt 255) { $ci = 255 }
    if ($dist -lt 0) { $dist = 0 }; if ($dist -gt 65535) { $dist = 65535 }
    $spect = [int]$row.SpectralCode

    $writer.Write([uint16]$ra)
    $writer.Write([int16]$dec)
    $writer.Write([byte]$mag)
    $writer.Write([byte]$ci)
    $writer.Write([uint16]$dist)
    $writer.Write([byte]$spect)
}

$writer.Flush()
$bytes = $buffer.ToArray()
$writer.Close()
$buffer.Close()

$outDir = Split-Path -Parent $OutPath
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir -Force | Out-Null }
[System.IO.File]::WriteAllBytes($OutPath, $bytes)

Write-Output ("wrote {0} stars ({1} bytes, {2:N1} KB) -> {3}" -f $rows.Count, $bytes.Length, ($bytes.Length / 1KB), $OutPath)
Write-Output ("mag range: {0:N2} .. {1:N2}" -f ($rows | Measure-Object -Property Mag -Minimum).Minimum, ($rows | Measure-Object -Property Mag -Maximum).Maximum)
Write-Output ("distance: max {0:N1} pc, unknown {1}" -f ($rows | Measure-Object -Property DistancePc -Maximum).Maximum, $unknownDistanceCount)
Write-Output ("spectral: unknown {0}" -f $unknownSpectralCount)
