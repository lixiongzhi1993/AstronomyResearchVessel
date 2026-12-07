# tools/device：真机测试工具

完整的连接步骤、证据纪律与首轮要验的项见
[`docs/testing/real-device-debugging.md`](../../docs/testing/real-device-debugging.md)。
这里只放最短用法。

```powershell
# 0. 无线调试（本机端口 8020）：开 / 看 / 关
powershell -File tools\device\wifi-debug.ps1 -Action start
powershell -File tools\device\wifi-debug.ps1 -Action status
powershell -File tools\device\wifi-debug.ps1 -Action stop

# 自检：只认真机，只连着模拟器会退出 2
powershell -File tools\device\doctor.ps1

# 部署：构建 → 安装 → 直接进 Stage
powershell -File tools\device\install-run.ps1

# 一轮测试：开始记录 → 戴头显操作 → 结束并读日志
powershell -File tools\device\test-session.ps1 -Action start -Label "landing-A"
powershell -File tools\device\test-session.ps1 -Action finish

# 读已保存的日志（退出码 1 = 有 FATAL / ANR）
powershell -File tools\device\log-read.ps1 -Path artifacts\device-logs\<会话>\host-logcat.log
```

约定：

- 无线调试端口 **8020**（用户 2026-12-06 分配，替代早期文档里的 8091）。
  `wifi-debug.ps1` 幂等：已连上会直接返回，设备重启后重跑一次即可。
- 日志只写 `artifacts/device-logs/`（gitignore），不提交。
- 多设备时一律用 `-Serial` 指定真机；脚本不会自动挑模拟器。
- 设备侧日志用 `nohup logcat` 滚动写 `/sdcard/Download/SpaceTravelerLogs/`，
  `finish` 时拉回并合并；拔线后仍可继续写（模拟器已验证，真机首轮确认）。
- 不改产品代码来落盘：先把系统 logcat 的能力用尽（理由见文档 §4.3）。
