# 句柄继承探针（临时文件，测完删除）。
#
# 目的：复现 BUG-0062 的形态 —— 脚本拉起一个**长命子进程**后立刻结束，
# 若子进程继承了调用方捕获输出的那个句柄，调用方的管道就等不到 EOF（表现为"命令不返回"）。
#
# 三种启动方式各测一次，判据只看**外层命令何时返回**：
#   A = 现在的写法（Start-Process + 重定向）
#   B = cmd /c start "" /b cmd /c "... > log 2>&1"（候选 ①）
#   C = UseShellExecute = true（候选 ③）
param(
    [ValidateSet("A", "B", "C")]
    [string]$Mode = "A"
)

$sleeper = "$env:TEMP\probe-sleeper.log"
$childLine = 'powershell.exe -NoProfile -WindowStyle Hidden -Command "Start-Sleep -Seconds 30"'

switch ($Mode) {
    "A" {
        Start-Process -FilePath "powershell.exe" `
            -ArgumentList "-NoProfile", "-WindowStyle", "Hidden", "-Command", "Start-Sleep -Seconds 30" `
            -RedirectStandardOutput "$env:TEMP\probe-a.log" `
            -RedirectStandardError "$env:TEMP\probe-a.err" | Out-Null
    }
    "B" {
        $inner = "$childLine > `"$sleeper`" 2>&1"
        Start-Process -FilePath "cmd.exe" -WindowStyle Hidden `
            -ArgumentList "/c", "start", '""', "/b", "cmd.exe", "/c", $inner | Out-Null
    }
    "C" {
        $psi = [System.Diagnostics.ProcessStartInfo]::new("powershell.exe", '-NoProfile -WindowStyle Hidden -Command "Start-Sleep -Seconds 30"')
        $psi.UseShellExecute = $true
        $psi.WindowStyle = "Hidden"
        [System.Diagnostics.Process]::Start($psi) | Out-Null
    }
}

Write-Host "MARKER-$Mode"
