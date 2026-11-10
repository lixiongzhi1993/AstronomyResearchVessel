# 读屏定位：截图 → Windows 自带 OCR → 打印「文字 + 真实屏幕坐标」。
#
# 用途：给 egui / 自绘 UI 的软件（SubCraft、部分游戏）做自动化。
# 这类窗口没有控件树，Windows UIA 读不到按钮；但 OCR 能读到文字，坐标可直接喂给 input.ps1。
#
# 与 input.ps1 配套：先 -View 找按钮文字的中心点，再 input.ps1 -Action click -X .. -Y ..
#
# 注意三条实测结论（2026-11-06）：
# 1. 进程必须先声明 per-monitor DPI 感知，否则坐标是缩放后的逻辑坐标，点下去会偏；
# 2. 纯 XAML 表面（系统「打开方式」框、设置页）GDI 截图全白，OCR 无字可读；
# 3. 同一个词在 OCR 里可能被拆成多段（"SubCraft" → "仅 z01"），要看坐标不要死认文本。
param(
    # 截图落盘位置（会被覆盖）
    [string]$Out = "$env:TEMP\ui-auto-shot.png",
    # 只打印该矩形内的词（真实屏幕像素）
    [int]$XMin = 0, [int]$XMax = 100000, [int]$YMin = 0, [int]$YMax = 100000,
    # 词坐标 JSON 的落盘位置
    [string]$JsonOut = "$env:TEMP\ui-auto-words.json",
    # 打印按行聚合的视图（默认）
    [switch]$Raw
)

$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.Runtime.WindowsRuntime, System.Drawing, System.Windows.Forms | Out-Null
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class UiAutoDpi {
  [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr v);
}
"@
# -4 = PER_MONITOR_AWARE_V2
[UiAutoDpi]::SetProcessDpiAwarenessContext([IntPtr](-4)) | Out-Null

# ── 1. 截全屏（多屏取虚拟桌面） ────────────────────────────────────────────
$screen = [System.Windows.Forms.SystemInformation]::VirtualScreen
$bitmap = New-Object System.Drawing.Bitmap($screen.Width, $screen.Height)
$graphics = [System.Drawing.Graphics]::FromImage($bitmap)
$graphics.CopyFromScreen($screen.Left, $screen.Top, 0, 0, $bitmap.Size)
$graphics.Dispose()
$bitmap.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$bitmap.Dispose()

# ── 2. WinRT OCR ──────────────────────────────────────────────────────────
$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
})[0]

function Await($operation, $type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($operation))
    $task.Wait(-1) | Out-Null
    return $task.Result
}

[Windows.Storage.StorageFile, Windows.Storage, ContentType = WindowsRuntime] | Out-Null
[Windows.Graphics.Imaging.BitmapDecoder, Windows.Graphics.Imaging, ContentType = WindowsRuntime] | Out-Null
[Windows.Media.Ocr.OcrEngine, Windows.Media.Ocr, ContentType = WindowsRuntime] | Out-Null

$file = Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($Out)) ([Windows.Storage.StorageFile])
$stream = Await ($file.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])
$decoder = Await ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])
$softwareBitmap = Await ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])

$engine = [Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()
if ($null -eq $engine) { throw 'OCR 引擎不可用：系统未安装识别语言包' }
$result = Await ($engine.RecognizeAsync($softwareBitmap)) ([Windows.Media.Ocr.OcrResult])

if ($result.Lines.Count -eq 0) {
    Write-Warning "OCR 没读到任何文字（截图 $Out）。整屏纯白通常是 XAML 表面，GDI 抓不到。"
}

$words = @()
foreach ($line in $result.Lines) {
    foreach ($word in $line.Words) {
        $words += [pscustomobject]@{
            text = $word.Text
            x    = [int]$word.BoundingRect.X
            y    = [int]$word.BoundingRect.Y
            w    = [int]$word.BoundingRect.Width
            h    = [int]$word.BoundingRect.Height
        }
    }
}
$words | ConvertTo-Json -Depth 3 | Set-Content -Path $JsonOut -Encoding UTF8

# ── 3. 输出 ───────────────────────────────────────────────────────────────
$inside = $words | Where-Object { $_.x -ge $XMin -and $_.x -le $XMax -and $_.y -ge $YMin -and $_.y -le $YMax }

if ($Raw) {
    foreach ($word in $inside) {
        '{0,5},{1,5}  w={2,4} h={3,3}  {4}' -f $word.x, $word.y, $word.w, $word.h, $word.text
    }
}
else {
    # 同一行：y 相差 12 px 以内视为一行（行高随 DPI 变，150% 缩放下约 14–19 px）
    $rows = @{}
    foreach ($word in $inside) {
        $key = [int][math]::Round($word.y / 12)
        if (-not $rows.ContainsKey($key)) { $rows[$key] = @() }
        $rows[$key] += $word
    }
    foreach ($key in ($rows.Keys | Sort-Object)) {
        $rowWords = $rows[$key] | Sort-Object x
        $firstX = ($rowWords | Measure-Object x -Minimum).Minimum
        $firstY = ($rowWords | Measure-Object y -Minimum).Minimum
        '{0,5},{1,5}  {2}' -f $firstX, $firstY, (($rowWords | ForEach-Object { $_.text }) -join ' ')
    }
}

"--- shot: $Out   words: $($words.Count)   json: $JsonOut"
