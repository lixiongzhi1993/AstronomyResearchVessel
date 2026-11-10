# .glb 关联的入口已迁移到 tools\blender-glb\associate_glb.ps1
#
# 为什么不在这里保留实现：
# 早期关联的目标是「打开GLB并编辑.bat」，那个 bat 里写死了仓库绝对路径，
# 拷到别的电脑就失效。现在 .glb 的默认打开方式是 BlenderGLB.exe（自带运行时、
# 能与 Blender 一起打包分发），注册逻辑必须跟着它走，否则两处会各自漂移。
#
# 本文件只做转发，保证旧的文档引用与肌肉记忆仍然可用。

$target = Join-Path (Split-Path -Parent $PSScriptRoot) 'blender-glb\associate_glb.ps1'

if (-not (Test-Path $target)) {
    Write-Host "[错误] 找不到新的关联脚本：$target"
    exit 1
}

& $target @args
exit $LASTEXITCODE
