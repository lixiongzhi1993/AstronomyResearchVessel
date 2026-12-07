$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path -Parent $PSScriptRoot) 'emulator\DetachedLaunch.ps1')
$out = Join-Path $env:TEMP 'st-detached-check.txt'
$err = "$out.err"
Remove-Item $out -ErrorAction SilentlyContinue
Remove-Item $err -ErrorAction SilentlyContinue

# 用 cmd 内建 echo 作为子进程：只要它真的被拉起来，就会写出文件
Start-DetachedProcess -FilePath 'cmd.exe' `
    -Arguments @('/c', 'echo hello-detached') `
    -StandardOutputPath $out
Start-Sleep -Seconds 3
if (Test-Path $out) {
    "OUT=" + ((Get-Content $out -Raw) -replace "\r?\n", '|')
} else {
    "NO-OUTPUT-FILE"
}
if (Test-Path $err) { "ERR=" + ((Get-Content $err -Raw) -replace "\r?\n", '|') } else { "ERR-FILE-MISSING" }
