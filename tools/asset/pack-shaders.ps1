# 重新打 `editor-asset.bundle`，并**强制清掉材质编译缓存**。
#
# 为什么不能直接跑 `gradlew :editor-asset:spatial_pack_task`：
# 2026-11-28 实测，`spatialbundle pack` 即使带 `--force-build`（插件里恒为 true），
# 对**已编译过的材质**仍然复用 `src/main/res3d/probe/.CacheData/MaterialCache/<Scene>_<Material>_<hash>.material`。
# 后果是「改了 `.glsl` → 打包日志全绿 → 装上机画面一点没变」：
# 那次在 `cloudDome.glsl` 的 `surfaceSky` 里加了 7/8 调试档和一个哨兵常量，
# 包里搜不到 `7.5` 与哨兵浮点，机上 `cloud debug 7` 与 `0` 逐像素相同。
# 删掉对应场景的 `.material` 再打包，同一份源码立刻打出新分支（包里出现哨兵常量）。
#
# 为什么默认清全部场景：材质编译缓存按场景名分文件，**按场景清**能少重编几分钟，
# 但这次就是因为只改了共享的 `cloudDome.glsl`（被 CloudDomeScene 与 SurfaceSkyScene 共用）
# 而漏了另一个场景才踩坑。宁可多等 45 s，也不要再猜「到底哪一份没重编」。
#
# 用法：
#   powershell -File tools/asset/pack-shaders.ps1                  # 清全部材质缓存后打包
#   powershell -File tools/asset/pack-shaders.ps1 -Scene SurfaceSky  # 只清名字含 SurfaceSky 的材质
param(
    [string]$Scene = "",
    [switch]$KeepCache
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$cacheData = Join-Path $repoRoot "editor-asset\src\main\res3d\probe\.CacheData\MaterialCache"
$bundle = Join-Path $repoRoot "editor-asset\build\spatial\bundle\editor-asset.bundle"

if (-not (Test-Path $cacheData)) {
    throw "找不到材质缓存目录：$cacheData"
}

if (-not $KeepCache) {
    $pattern = if ($Scene) { "*$Scene*" } else { "*" }
    $targets = Get-ChildItem $cacheData -Filter $pattern -File
    # 只删编译产物（.material / .mat / .mtlx / .parameterinfo）；保留目录结构本身
    $removed = 0
    foreach ($file in $targets) {
        Remove-Item $file.FullName -Force
        $removed++
    }
    Write-Host "已清材质缓存 $removed 个文件（模式：$pattern）"
}

# BundleCache 里记着上次的文件 mtime；源码 mtime 变了它会自己失效，但一起清最省事。
$bundleCache = Join-Path $repoRoot "editor-asset\src\main\res3d\probe\.CacheData\BundleCache"
if (Test-Path $bundleCache) {
    Get-ChildItem $bundleCache -File | Remove-Item -Force
    Write-Host "已清 bundle 缓存清单"
}

$beforeStamp = if (Test-Path $bundle) { (Get-Item $bundle).LastWriteTime } else { [datetime]::MinValue }
Push-Location $repoRoot
try {
    & .\gradlew.bat :editor-asset:spatial_pack_task --rerun-tasks 2>&1 |
        Select-String -Pattern "Pack successful|Pack command exit code|rror" |
        ForEach-Object { $_.Line.Trim() }
} finally {
    Pop-Location
}

if (-not (Test-Path $bundle)) { throw "打包后找不到 $bundle" }
$after = Get-Item $bundle
if ($after.LastWriteTime -le $beforeStamp) {
    # 时间戳没变说明任务被判定 UP-TO-DATE，画面一定还是旧的
    throw "bundle 时间戳没有更新（$($after.LastWriteTime)），本次打包没有生效"
}
    Write-Host ("bundle 已更新：{0:HH:mm:ss}  {1} 字节  {2}" -f $after.LastWriteTime, $after.Length, $bundle)
    # 哨兵校验要扫 .material（未压缩），不要扫 bundle：bundle 是压缩容器，浮点常量的字节序列
    # 不一定原样出现（2026-11-28 实测：新档常量 10.5 / 11.5 在 .material 里各 2 次、在 bundle 里 0 次）。
    Write-Host ("编译产物目录（哨兵校验看这里）：{0}" -f (Join-Path $repoRoot "editor-asset\src\main\res3d\probe\.CacheData\MaterialCache"))
    Write-Host "下一步：.\gradlew.bat :app:assembleDebug 后装包"
