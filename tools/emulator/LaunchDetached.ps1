# 独立启动器（由 DetachedLaunch.ps1 用 UseShellExecute 起，见那里的头注释）。
#
# 它唯一的职责：读一份 JSON 启动说明，把目标进程拉起来（stdout/stderr 重定向到文件），
# 然后立刻退出。之所以要"多一层进程"，是因为只有**不共享调用方句柄**的进程拉起的子进程，
# 才不会把调用方捕获输出的那个句柄一路带下去（BUG-0062）。
#
# 注意：本文件不要改造成"顺便做点别的事"。它跑在隐藏窗口里、没有输出可看，
# 失败信息只能写进 `<spec>.error.log`。
param(
    [Parameter(Mandatory = $true)][string]$SpecPath
)

$errorLog = "$SpecPath.error.log"
try {
    $spec = Get-Content -Path $SpecPath -Raw -Encoding UTF8 | ConvertFrom-Json

    $startParameters = @{
        FilePath               = $spec.filePath
        RedirectStandardOutput = $spec.standardOutput
        RedirectStandardError  = $spec.standardError
        WindowStyle            = "Normal"
    }
    if ($spec.arguments) { $startParameters.ArgumentList = @($spec.arguments) }
    if ($spec.workingDirectory) { $startParameters.WorkingDirectory = $spec.workingDirectory }

    Start-Process @startParameters | Out-Null
} catch {
    # 启动器没有可看的输出（隐藏窗口），只能落文件；调用方用不到它，但排错时是第一站。
    "启动器失败：$($_.Exception.Message)`n$($_.ScriptStackTrace)" | Set-Content -Path $errorLog -Encoding UTF8
} finally {
    # 说明文件只在一次启动里有效，删掉避免 TEMP 里堆垃圾。
    Remove-Item -Path $SpecPath -Force -ErrorAction SilentlyContinue
}
