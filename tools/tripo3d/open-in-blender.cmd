@echo off
chcp 65001 >nul
setlocal

rem ===========================================================================
rem  入口别名 —— 真正的实现在 Blender 安装目录里的「打开GLB并编辑.bat」。
rem
rem  为什么实现不放在仓库里而放在 Blender 目录：那份 bat 要用 %~dp0 找到同级的
rem  blender.exe，只有放在安装目录里才能做到「Blender 换路径只改一处」。
rem  这里只做转发，避免维护两份会各自漂移的启动逻辑。
rem
rem  用法与实现完全一致：双击 = 打开现役飞船模型；把 .glb 拖上来 = 打开那个文件。
rem ===========================================================================

set "LAUNCHER=E:\blender-5.4.0-release\打开GLB并编辑.bat"

if not exist "%LAUNCHER%" (
  echo [错误] 找不到启动器：%LAUNCHER%
  echo        装了新版本 Blender 的话，去新目录里运行它自带的「打开GLB并编辑.bat」，
  echo        或修改本文件里的 LAUNCHER 变量。
  pause
  exit /b 1
)

call "%LAUNCHER%" %*
endlocal
