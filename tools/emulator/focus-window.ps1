# 把模拟器窗口调到前台（C43：窗口被遮挡时 XR 运行时会掉到 2-4 fps，截图会拿到停帧）。
# 用法：powershell -NoProfile -File tools\emulator\focus-window.ps1 [-ProcessName qemu-system-x86_64]

param(
    [string]$ProcessName = "qemu-system-x86_64",
    [string]$WindowTitleLike = "PICO Emulator"
)

$ErrorActionPreference = "Stop"

Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class WinFocus {
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
    [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);
}
"@

$process = Get-Process -Name $ProcessName -ErrorAction SilentlyContinue |
    Where-Object { $_.MainWindowHandle -ne 0 -and $_.MainWindowTitle -like "*$WindowTitleLike*" } |
    Select-Object -First 1

if ($null -eq $process) {
    Write-Output "没找到窗口：$ProcessName / *$WindowTitleLike*"
    exit 1
}

[WinFocus]::ShowWindow($process.MainWindowHandle, 9) | Out-Null   # 9 = SW_RESTORE
[WinFocus]::SetForegroundWindow($process.MainWindowHandle) | Out-Null
Write-Output "已调到前台：$($process.MainWindowTitle) (pid=$($process.Id))"
