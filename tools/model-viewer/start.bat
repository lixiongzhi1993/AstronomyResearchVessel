@echo off
rem 双击启动模型查看器（Windows）。窗口保持打开，关掉窗口或按 Ctrl+C 即停止服务。
cd /d "%~dp0..\.."
python tools\model-viewer\serve.py
if errorlevel 1 (
  echo.
  echo 启动失败：请确认已安装 Python 并加入 PATH。
  pause
)
