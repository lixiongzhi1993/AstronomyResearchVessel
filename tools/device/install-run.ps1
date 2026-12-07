# 构建 debug APK、装到真机、直接进 Stage（真机测试的部署步骤）。
#
# 用法：
#   powershell -File tools\device\install-run.ps1
#   powershell -File tools\device\install-run.ps1 -Serial <序列号> -SkipBuild
#   powershell -File tools\device\install-run.ps1 -NoOpenStage   # 停在 2D 首页
#
# 为什么默认带 `OPEN_STAGE=true`：空间窗口的坐标点不进去，冷启后停在 2D 首页
# 会让“测试一轮”变成“先在头显里找图标、再点进去”。调试入口见 `Main.kt` 的
# `EXTRA_OPEN_STAGE`。release 包带这个参数无效。
#
# 退出码：0 = 装包 + 进程已起；1 = 构建 / 安装 / 启动失败。

param(
    [string]$Serial = '',
    [switch]$SkipBuild,
    [switch]$NoOpenStage
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\device-common.ps1"

trap {
    Write-Output ("错误：" + $_.Exception.Message)
    exit 1
}

$repoRoot = Get-SpaceTravelerRepoRoot
$target = Select-SpaceTravelerRealDevice -Serial $Serial
$adb = $target.Adb
$serial = $target.Serial

Write-Output ("目标真机：{0}（{1}）" -f $serial, $target.Model)

$apk = Join-Path $repoRoot 'app\build\outputs\apk\debug\app-debug.apk'
if (-not $SkipBuild) {
    Write-Output '== 构建 debug APK =='
    Push-Location $repoRoot
    try {
        & .\gradlew.bat :app:assembleDebug
        if ($LASTEXITCODE -ne 0) {
            throw "构建失败（gradlew exit=$LASTEXITCODE）"
        }
    } finally {
        Pop-Location
    }
}
if (-not (Test-Path -LiteralPath $apk)) {
    throw "找不到 APK：$apk。先构建，或去掉 -SkipBuild。"
}

Write-Output '== 安装（覆盖 + 授予权限）=='
$install = & $adb -s $serial install -r -g $apk 2>&1
$installText = ($install | ForEach-Object { "$_" }) -join "`n"
Write-Output $installText
if ($LASTEXITCODE -ne 0 -or $installText -notmatch 'Success') {
    throw "安装失败（adb exit=$LASTEXITCODE）。常见原因：签名不同、架构不匹配、存储空间不足。"
}

Write-Output '== 启动 =='
& $adb -s $serial shell am force-stop com.spacetraveler | Out-Null
$launchArgs = @(
    'shell', 'am', 'start', '-W',
    '-n', 'com.spacetraveler/.platform.LaunchActivity'
)
if (-not $NoOpenStage) {
    $launchArgs += @('--ez', 'com.spacetraveler.extra.OPEN_STAGE', 'true')
}
$launch = & $adb -s $serial @launchArgs 2>&1
$launchText = ($launch | ForEach-Object { "$_" }) -join "`n"
Write-Output $launchText
if ($LASTEXITCODE -ne 0) {
    throw "启动失败（adb exit=$LASTEXITCODE）"
}

# 等进程真正起来：`am start -W` 返回时进程通常已在，但冷启时偶发还要几百毫秒。
$processId = ''
for ($attempt = 0; $attempt -lt 40; $attempt++) {
    $pidText = (& $adb -s $serial shell pidof com.spacetraveler 2>&1 | Out-String).Trim()
    if ($pidText -match '^\d+') {
        $processId = ($pidText -split '\s+')[0]
        break
    }
    Start-Sleep -Milliseconds 500
}
if (-not $processId) {
    throw "应用进程没有起来。先抓崩溃日志：adb -s $serial logcat -b crash -d"
}

Write-Output ("已启动：pid={0}" -f $processId)
Write-Output ("下一步：powershell -File tools\device\test-session.ps1 -Action start -SkipDeploy -Serial {0}" -f $serial)
exit 0
