# ui-auto：用 OCR + 注入点击驱动「没有控件树」的 Windows 软件

给 egui / IMGUI / 自绘 UI（SubCraft、部分游戏启动器）做自动化。
这类窗口的按钮**不是 Windows 控件**，UIA（`Get-ChildItem`、PowerShell UI Automation、
AutoHotkey 的控件名）一律读不到；能用的只有「看得见文字 → 按坐标点下去」。

## 两条命令

```powershell
# 1. 读屏：截图 + Windows 自带 OCR，打印「x,y 文字」（默认按行聚合）
powershell -ExecutionPolicy Bypass -File tools\ui-auto\screen.ps1 -XMin 0 -XMax 1400 -YMin 0 -YMax 900
powershell -ExecutionPolicy Bypass -File tools\ui-auto\screen.ps1 -Raw      # 逐词 + 宽高

# 2. 注入：把 OCR 给出的坐标点下去
powershell -ExecutionPolicy Bypass -File tools\ui-auto\input.ps1 -Action focus -Title SubCraft
powershell -ExecutionPolicy Bypass -File tools\ui-auto\input.ps1 -Action click -X 320 -Y 1322
powershell -ExecutionPolicy Bypass -File tools\ui-auto\input.ps1 -Action key   -Keys "ctrl+shift+e"
powershell -ExecutionPolicy Bypass -File tools\ui-auto\input.ps1 -Action type  -Text "E:\out"
powershell -ExecutionPolicy Bypass -File tools\ui-auto\input.ps1 -Action drag  -X 100 -Y 200 -X2 600 -Y2 200
```

`-Action` 取值：`focus` / `click` / `dblclick` / `rightclick` / `drag` / `type` / `key` / `wait`。
`focus` 用 `-Title` 匹配窗口标题（子串、不区分大小写）；`click` 等可加 `-FocusFirst -Title ...`。

## 已实测

2026-11-06：用这套完成「SubCraft 场景导出 GLB」的全流程 ——
打开导出窗口（`Ctrl+Shift+E`）→ 改输出目录 → 打开格式下拉选 `GLB (single file)` →
点 `Export model + textures`，零人工介入，导出结果逐项校验通过。
细节见 [`docs/resources/starship/subcraft-workflow.md` §5.1](../../docs/resources/starship/subcraft-workflow.md)。

## 必须知道的坑

| 坑 | 现象 | 做法 |
| --- | --- | --- |
| DPI 未声明 | 150% 缩放下坐标点偏约 1.5 倍 | 两个脚本都已声明 `PER_MONITOR_AWARE_V2`；**自己写脚本时要加** |
| 目标是纯 XAML 表面 | 截图全白、OCR 零词（系统「打开方式」框、设置页实测如此） | 这类只能查注册表或配置，不要指望截图取证 |
| 前台锁 | `SetForegroundWindow` 静默失败，按键仍发给旧窗口 | 脚本已内置：先轻敲一次 ALT 再调用 |
| OCR 会把词拆碎 | `SubCraft` 被识别成 `仅 z01` | 用坐标定位，不要用文本严格匹配 |
| 点了不该点的地方 | 自绘 UI 没有「控件存在性检查」，点到什么就是什么 | 每次点击前先 `screen.ps1` 确认该坐标确有目标文字；不确定时先点无副作用的标题栏 |

## 边界

- 只用于**自己机器上的本地软件**。不要拿它去操作带账号/支付/授权的界面。
- 不要把「点到了」当成「生效了」：每次动作后要看日志、看输出文件，或再 OCR 一次确认。
- 它替代不了接口：能用命令行 / API 完成的事，就不要用 OCR + 点击（SubCraft 的导出就没有 CLI，
  才需要这套）。
