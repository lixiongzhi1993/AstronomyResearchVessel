<#
.SYNOPSIS
    把 BlenderGLB 打包成单个 exe；加 -WithBlender 时额外产出一份「解压即用」的便携文件夹。

.DESCRIPTION
    两种产物：

    1) 默认：out\BlenderGLB.exe
       单文件、自带 Python 运行时，不需要目标机器装 Python。
       但目标机器仍要有 Blender（点「浏览…」指定 blender.exe）。

    2) -WithBlender：out\BlenderGLB-portable\
       里面是 BlenderGLB.exe + Blender\ + 使用说明.txt，
       并且会在 Blender\portable\ 放下便携标记（实测：有它时 Blender 把
       config / scripts / datafiles 全部重定向到该目录，见 blender_bridge.py 的说明）。
       于是整个文件夹可以直接压缩发给别人，配置与插件不落到对方的 %APPDATA%。

.PARAMETER BlenderDir
    要一起打包的 Blender 目录（含 blender.exe）。缺省按 -WithBlender 时报错要求显式给出。

.PARAMETER InstallTo
    打包完把 exe 复制到这个目录。典型用法是指向 Blender 安装目录，
    让 exe 和 blender.exe 并排放着（它就自动认得 Blender，不用再点「浏览…」）。

.PARAMETER PythonExe
    用来跑 PyInstaller 的 Python。默认 `python`（需已在 PATH 里）。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File tools\blender-glb\pack.ps1 `
        -InstallTo "E:\blender-5.4.0-release"

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File tools\blender-glb\pack.ps1 -WithBlender -BlenderDir "E:\blender-5.4.0-release"
#>
param(
    [string]$PythonExe = "python",
    [string]$BlenderDir = "",
    [string]$InstallTo = "",
    [switch]$WithBlender
)

$ErrorActionPreference = "Stop"

$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$outDir = Join-Path $here "out"
$buildDir = Join-Path $here "build"

# ---- 1. PyInstaller 可用性检查（缺失时报清楚，而不是让打包脚本崩在半路）----
& $PythonExe -m PyInstaller --version *> $null
if ($LASTEXITCODE -ne 0) {
    throw "找不到 PyInstaller。先执行：$PythonExe -m pip install pyinstaller"
}

# ---- 2. 打包单文件 exe ----
# --add-data 把桥接脚本塞进解包目录：它是运行时被 Blender 读取的普通 .py 文件，
# 不能像 bridge_client 那样靠 import 自动收集（app.py 是用路径传给 Blender 的）。
#
# glb_io.py / glb_texture.py 来自 tools\tripo3d：贴图替换的实现与命令行脚本共用一份
# （避免两处各修一半）。它们在运行时被 `import glb_texture` 加载，PyInstaller 本可自动
# 收集，但显式 add-data 能保证这两个文件按原样落到解包目录，便于现场排查。
#
# --exclude-module numpy / PIL：glb_texture 刻意只用标准库（见其模块文档），
# 但 glb_io 里的 `accessor_view` 仍然 `import numpy`；不排除的话 PyInstaller 会把
# numpy 整个打进来（+20 MB），而 GUI 的贴图替换路径从来不调用它。
Write-Host "[1/3] PyInstaller 打包中……"
& $PythonExe -m PyInstaller `
    --noconfirm --clean --onefile --noconsole `
    --name BlenderGLB `
    --add-data "$here\blender_bridge.py;." `
    --add-data "$here\..\tripo3d\glb_io.py;." `
    --add-data "$here\..\tripo3d\glb_texture.py;." `
    --exclude-module numpy `
    --exclude-module PIL `
    --distpath $outDir `
    --workpath $buildDir `
    --specpath $buildDir `
    "$here\app.py"
if ($LASTEXITCODE -ne 0) {
    throw "PyInstaller 打包失败（上方为原始输出）"
}

$exePath = Join-Path $outDir "BlenderGLB.exe"
if (-not (Test-Path $exePath)) { throw "打包后没找到 $exePath" }
Write-Host ("[2/4] 生成：{0}（{1:N1} MB）" -f $exePath, ((Get-Item $exePath).Length / 1MB))

# ---- 3. 可选：部署到 Blender 目录 ----
# 与 blender.exe 并排后，`detect_blender` 的 `exe 同级 blender.exe` 一条就能命中，
# 用户不用再点「浏览…」；同时这个位置也是 .glb 文件关联指向的目标。
if ($InstallTo) {
    if (-not (Test-Path $InstallTo)) { throw "部署目录不存在：$InstallTo" }
    if (-not (Test-Path (Join-Path $InstallTo "blender.exe"))) {
        Write-Warning "$InstallTo 里没有 blender.exe —— 仍会复制，但启动时要手动指定 Blender 路径。"
    }
    Copy-Item $exePath (Join-Path $InstallTo "BlenderGLB.exe") -Force
    Write-Host ("[3/4] 已部署到：{0}" -f (Join-Path $InstallTo "BlenderGLB.exe"))
} else {
    Write-Host "[3/4] 跳过部署（要放进 Blender 目录请加 -InstallTo <目录>）"
}

if (-not $WithBlender) {
    Write-Host "[4/4] 完成（未包含 Blender，目标机器需自备 blender.exe）"
    exit 0
}

# ---- 4. 便携文件夹 ----
if (-not $BlenderDir) { throw "-WithBlender 需要同时给出 -BlenderDir <含 blender.exe 的目录>" }
$BlenderDir = (Resolve-Path $BlenderDir).Path
if (-not (Test-Path (Join-Path $BlenderDir "blender.exe"))) {
    throw "$BlenderDir 里没有 blender.exe"
}

$packageDir = Join-Path $outDir "BlenderGLB-portable"
if (Test-Path $packageDir) { Remove-Item $packageDir -Recurse -Force }
New-Item -ItemType Directory -Path $packageDir -Force | Out-Null

Write-Host "[4/4] 复制 Blender（约 1 GB，耗时取决于磁盘）……"
$targetBlender = Join-Path $packageDir "Blender"
Copy-Item $BlenderDir $targetBlender -Recurse -Force

# 便携标记：让 Blender 的 config / scripts / datafiles 全部留在本文件夹内。
# 为什么不只建空目录：部分解压工具会丢掉「只有目录项、没有文件」的空目录，
# 标记一旦丢失，Blender 就退回 %APPDATA%，包就不再是便携的。放个文件才稳。
$portableDir = Join-Path $targetBlender "portable"
New-Item -ItemType Directory -Path $portableDir -Force | Out-Null
Set-Content -Path (Join-Path $portableDir ".portable-marker.txt") -Encoding utf8 -Value @(
    "这个文件的存在表示：本 Blender 以便携模式运行。",
    "实测（Blender 5.4）：有 portable\ 目录时，config / scripts / datafiles 全部重定向到本目录，",
    "不会写入目标机器的 %APPDATA%\Blender Foundation。",
    "删掉这个文件不影响功能，但请保留 portable\ 目录本身。"
)

Copy-Item $exePath (Join-Path $packageDir "BlenderGLB.exe") -Force
Copy-Item (Join-Path $here "使用说明.txt") (Join-Path $packageDir "使用说明.txt") -Force

$sizeMb = (Get-ChildItem $packageDir -Recurse -File | Measure-Object Length -Sum).Sum / 1MB
Write-Host ("完成：{0}（{1:N0} MB）。整个文件夹直接压缩即可分发。" -f $packageDir, $sizeMb)
