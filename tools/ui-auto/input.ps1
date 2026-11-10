# 向屏幕注入鼠标 / 键盘 / 前台焦点。配套 screen.ps1 使用（OCR 给坐标，本脚本点下去）。
#
# 用途：驱动 egui / 自绘 UI（SubCraft 等）—— 它们没有控件树，SendKeys 也常因焦点问题失效。
#
# 实测要点（2026-11-06，Windows 11 Build 26200）：
# 1. 进程必须 per-monitor DPI 感知，坐标才是真实屏幕像素（否则 150% 缩放下点偏 1.5 倍）；
# 2. 想 SetForegroundWindow 到一个后台窗口，Windows 会拒绝。先按一下 ALT 再调就成功；
# 3. 输入框「先 Ctrl+A 全选再打字」，比逐个退格可靠；
# 4. SendKeys 的保留字符 + ^ % ~ ( ) { } [ ] 必须先转义，否则路径里的字符会被解释成指令。
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('focus', 'click', 'dblclick', 'rightclick', 'drag', 'type', 'key', 'wait')]
    [string]$Action,

    # focus 用：窗口标题的匹配文本（子串、不区分大小写）
    [string]$Title,
    # click / dblclick / rightclick / drag 用：真实屏幕像素
    [int]$X, [int]$Y, [int]$X2, [int]$Y2,
    # type 用：要输入的文本
    [string]$Text,
    # key 用：形如 "ctrl+shift+e" / "esc" / "enter"
    [string]$Keys,
    # key / type 前是否先保证窗口在前台
    [switch]$FocusFirst,
    # wait 用：毫秒
    [int]$Milliseconds = 500
)

$ErrorActionPreference = 'Stop'

Add-Type @"
using System;
using System.Text;
using System.Runtime.InteropServices;
public class UiAutoInput {
  [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr v);
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, uint dx, uint dy, uint d, UIntPtr e);
  [DllImport("user32.dll")] public static extern void keybd_event(byte vk, byte scan, uint flags, UIntPtr extra);
  [DllImport("user32.dll")] public static extern bool EnumWindows(Cb cb, IntPtr l);
  [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
  public delegate bool Cb(IntPtr h, IntPtr l);

  /// 按标题子串找一个可见顶层窗口。
  public static IntPtr FindByTitle(string needle) {
    IntPtr found = IntPtr.Zero;
    EnumWindows((h, l) => {
      if (!IsWindowVisible(h)) return true;
      var sb = new StringBuilder(512);
      GetWindowText(h, sb, 512);
      string t = sb.ToString();
      if (t.Length > 0 && t.IndexOf(needle, StringComparison.OrdinalIgnoreCase) >= 0) {
        found = h; return false;
      }
      return true;
    }, IntPtr.Zero);
    return found;
  }
}
"@

# PER_MONITOR_AWARE_V2
[UiAutoInput]::SetProcessDpiAwarenessContext([IntPtr](-4)) | Out-Null

$VK_ALT = 0x12
$LEFTDOWN = 0x0002; $LEFTUP = 0x0004; $RIGHTDOWN = 0x0008; $RIGHTUP = 0x0010

function Get-ForegroundTitle {
    $sb = New-Object System.Text.StringBuilder 512
    [UiAutoInput]::GetWindowText([UiAutoInput]::GetForegroundWindow(), $sb, 512) | Out-Null
    return $sb.ToString()
}

# 激活窗口：ALT 轻敲一次解除前台锁，再 SetForegroundWindow。
function Set-TargetForeground([string]$needle) {
    $handle = [UiAutoInput]::FindByTitle($needle)
    if ($handle -eq [IntPtr]::Zero) { throw "找不到标题含 '$needle' 的可见窗口" }
    [UiAutoInput]::keybd_event($VK_ALT, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 60
    [UiAutoInput]::keybd_event($VK_ALT, 0, 2, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 60
    [UiAutoInput]::SetForegroundWindow($handle) | Out-Null
    Start-Sleep -Milliseconds 400
    $title = Get-ForegroundTitle
    Write-Host "foreground: $title"
    return $title
}

function Invoke-Click([int]$cx, [int]$cy, [uint32]$downFlag, [uint32]$upFlag, [int]$count = 1) {
    [UiAutoInput]::SetCursorPos($cx, $cy) | Out-Null
    Start-Sleep -Milliseconds 120
    for ($i = 0; $i -lt $count; $i++) {
        [UiAutoInput]::mouse_event($downFlag, 0, 0, 0, [UIntPtr]::Zero)
        Start-Sleep -Milliseconds 45
        [UiAutoInput]::mouse_event($upFlag, 0, 0, 0, [UIntPtr]::Zero)
        Start-Sleep -Milliseconds 120
    }
}

$keyMap = @{
    'ctrl' = 0x11; 'shift' = 0x10; 'alt' = 0x12; 'win' = 0x5B
    'esc' = 0x1B; 'enter' = 0x0D; 'tab' = 0x09; 'space' = 0x20
    'delete' = 0x2E; 'backspace' = 0x08; 'home' = 0x24; 'end' = 0x23
    'up' = 0x26; 'down' = 0x28; 'left' = 0x25; 'right' = 0x27
    'pageup' = 0x21; 'pagedown' = 0x22
}

switch ($Action) {
    'focus' {
        if (-not $Title) { throw 'focus 需要 -Title' }
        Set-TargetForeground $Title | Out-Null
    }
    'click' {
        if ($FocusFirst) { Set-TargetForeground $Title | Out-Null }
        Write-Output "foreground before click: $(Get-ForegroundTitle)"
        Invoke-Click $X $Y $LEFTDOWN $LEFTUP
        Write-Output "left click at $X,$Y"
    }
    'dblclick' {
        if ($FocusFirst) { Set-TargetForeground $Title | Out-Null }
        Invoke-Click $X $Y $LEFTDOWN $LEFTUP 2
        Write-Output "double click at $X,$Y"
    }
    'rightclick' {
        if ($FocusFirst) { Set-TargetForeground $Title | Out-Null }
        Invoke-Click $X $Y $RIGHTDOWN $RIGHTUP
        Write-Output "right click at $X,$Y"
    }
    'drag' {
        # 按住左键从 (X,Y) 拖到 (X2,Y2)，分 12 步走，避免被当成「点击」
        [UiAutoInput]::SetCursorPos($X, $Y) | Out-Null
        Start-Sleep -Milliseconds 120
        [UiAutoInput]::mouse_event($LEFTDOWN, 0, 0, 0, [UIntPtr]::Zero)
        Start-Sleep -Milliseconds 80
        for ($step = 1; $step -le 12; $step++) {
            $mx = [int]($X + ($X2 - $X) * $step / 12)
            $my = [int]($Y + ($Y2 - $Y) * $step / 12)
            [UiAutoInput]::SetCursorPos($mx, $my) | Out-Null
            Start-Sleep -Milliseconds 25
        }
        [UiAutoInput]::mouse_event($LEFTUP, 0, 0, 0, [UIntPtr]::Zero)
        Write-Output "dragged $X,$Y -> $X2,$Y2"
    }
    'type' {
        if ($FocusFirst) { Set-TargetForeground $Title | Out-Null }
        Add-Type -AssemblyName System.Windows.Forms | Out-Null
        $escaped = [regex]::Replace($Text, '([+^%~()\[\]{}])', '{$1}')
        [System.Windows.Forms.SendKeys]::SendWait($escaped)
        Write-Output "typed $($Text.Length) chars"
    }
    'key' {
        if ($FocusFirst) { Set-TargetForeground $Title | Out-Null }
        $virtualKeys = @()
        foreach ($part in ($Keys.ToLower() -split '\+')) {
            $token = $part.Trim()
            if ($keyMap.ContainsKey($token)) { $virtualKeys += $keyMap[$token] }
            elseif ($token.Length -eq 1) { $virtualKeys += [byte][char]([char]::ToUpper($token)) }
            else { throw "未知键名: $token" }
        }
        foreach ($vk in $virtualKeys) { [UiAutoInput]::keybd_event($vk, 0, 0, [UIntPtr]::Zero); Start-Sleep -Milliseconds 40 }
        [array]::Reverse($virtualKeys)
        foreach ($vk in $virtualKeys) { [UiAutoInput]::keybd_event($vk, 0, 2, [UIntPtr]::Zero); Start-Sleep -Milliseconds 40 }
        Write-Output "sent $Keys"
    }
    'wait' {
        Start-Sleep -Milliseconds $Milliseconds
        Write-Output "waited $Milliseconds ms"
    }
}
