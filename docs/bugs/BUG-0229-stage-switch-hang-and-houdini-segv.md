# BUG-0229：反复「板 → 近地摆位 → 舷窗」后，画面冻结或进程 SIGSEGV（`libhoudini.so`）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-29 |
| 最后更新 | 2026-11-29 |
| 状态 | **观察中**（两种形态都会自愈：力停 + 冷启 + 30 s 预热即可恢复；但**没有任何护栏**拦住下一次） |
| 复现次数 | 2（2026-11-29 同一轮验收里各一次：一次冻结、一次崩溃） |
| 影响模块 | 无单一模块 —— 触发在调试通道 + 阶段切换（`tablet/PortholeEditorHost` 的 `board` / `land` / `porthole attach` 序列） |
| 回归锁 | 无。判据是"调试通道 `ping` 有回应 + 帧差非 0"，见 §6 |
| 相关文档 | [BUG-0154](BUG-0154-low-altitude-window-shows-sky-only.md)（同一轮验收，取证动线相同）· [`emulator-screenshot` 技能](../../.cursor/skills/emulator-screenshot/SKILL.md) §4（黑帧 / 旧帧判据）· KB C67（窗口不在前台时 `screencap` 拿到旧帧） |

## 1. 现象（关键词优先）

> **用户原话**：（本轮由自查发现，无用户原话）

| 关键词 | 说明 |
| --- | --- |
| `pending=3` | 调试 socket 上三条指令发出去后**不再回包**，脚本卡在 `wait_for` |
| `probe-stall` / `probe-hang2` / `probe-hang3` | 取证时连拍的命名（`.tmp-shots/earthcheck/`），三张几乎同帧 |
| `SIGSEGV` / `libhoudini.so` / `fault addr 0x7473316f` | tombstone 里的崩溃签名 |
| `进程 R 但画面静止` | `adb shell top` 里进程状态 R（运行），但连拍方差 ≈ 0 |
| 板 / `board` / `porthole attach` / `land` | 触发序列里的三条指令 |

**可观察的行为**：

- **形态 A（冻结）**：`board` 回舱 → `land 3000 2 23 10` 摆位 → `porthole attach 1 front`
  之后，调试通道 `ping` 仍回 `ok`，但后续三条指令全部 `pending=3` 不回包；连拍三张
  `probe-stall/hang2/hang3.png` 方差几乎 0（画面冻在某一帧）。
- **形态 B（崩溃）**：同一序列再走一遍后，`com.spacetraveler` 进程消失，logcat 尾部是
  `libhoudini.so`（ARM32/ARM64 → x86_64 二进制翻译层）里的 `SIGSEGV`。

**不成立的行为**（排除误解）：

- 不是"截图接口坏了"：同一时刻 `adb exec-out screencap` 正常出图（只是出的是旧帧）。
- 不是"调试指令写错"：崩溃前最后一次 `ping` 返回 `ok`，同一条 `land` 指令在冷启后原样执行成功。
- 不是"必现"：同一台模拟器、同一条脚本，一天里 12 次落点切换只有 2 次命中。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（x86_64 宿主，guest 侧走 `libhoudini` 翻译），产品包 |
| 前置 | 已进入 `Full`（地表）阶段；`earth-dem`；`porthole attach 1 front` 曾开过 |
| 步骤 | 1. `land 5 2 <lat> <lon>` → `landing start` → 等 `DOCKED` 2. `egress` 出舱截图 3. `board` 回舱 4. `land 3000 2 ...` 摆位 5. `porthole attach 1 front` 6. 再发 3 条指令 |
| 触发概率 | 偶发（约 1/6 次循环）；**第 4–5 步连着做时更容易命中** |

## 3. 根因

**一句话**：**未定**（没有拿到能指到具体代码行的证据）。目前只有两条互相不排斥的嫌疑，
都指向"短时间内反复重建 `Stage` / `WindowContainer` 与地形块池"。

- 嫌疑 A（进程内存）：`egress` / `board` 每次都重建一整批 T3 地形块与 `WindowContainer`
  （63 块 × 顶点缓冲），旧实例如果有一处没被回收，几轮下来会把模拟器 guest 堆吃满；
  形态 A（进程 R 但不出帧）符合"分配失败后主线程卡在 GC / 分配"的表现。
- 嫌疑 B（二进制翻译缓存）：形态 B 的崩溃签名在 `libhoudini.so` 内部，`fault addr`
  `0x7473316f` 不对应任何业务对象；这类崩溃在 x86_64 模拟器上通常由
  **同一段 ARM 代码被反复 JIT/翻译**诱发，与"反复进出一模一样的阶段切换"吻合。

**为什么以前没发现**：本轮之前没有任何流程会在一分钟内做 4–5 次 `board → land → attach`；
验收脚本按"一轮一个落点、中间人工检查"跑，从没连续跑过。

## 4. 修复

无（本轮只记录，未改代码）。**可做的护栏（未做）**：

| # | 护栏 | 判据 |
| --- | --- | --- |
| 1 | 调试通道在 `board` / `land` 之后加一次"就绪握手"（等到 `surface world 就绪=true` 再允许下一条） | 脚本不会再连发 |
| 2 | `earth_verify.py` 每条指令前先 `ping`，一次不回包就重绑端口 + 冷启 | 验收不会卡死在 `pending=3` |
| 3 | 阶段切换之间强制 ≥ 3 s 静止（不是 `delay` 猜时序，而是等 `就绪=true` 事件后仍留冷却） | 纯操作纪律，非逻辑修法 |

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 力停 + 冷启 + 30 s 预热 + 重绑端口 | 两次都恢复，后续 10 次落点切换正常 | `模拟器已验证` |
| 根因定位 | **未做到**：没采到 `meminfo` 曲线，也没拿到完整 tombstone | `未验证` |

**未验证的部分**：

- 到底是内存还是翻译缓存 —— 需要在复现前持续采样 `adb shell dumpsys meminfo com.spacetraveler`
  与 `top -H`，崩溃后立刻 `adb bugreport` 抓 tombstone。
- 真机上是否复现 —— 未测（真机不走 `libhoudini`，形态 B 大概率不出现）。

## 6. 复测清单

脚本侧（每次跑验收前）：

```powershell
adb shell am force-stop com.spacetraveler
adb logcat -c
```

人工 / 日志判据：

- 每发一条关键指令前 `ping` 一次，回包不是 `ok` ⇒ 立即重绑端口，**不要重试业务指令**；
- 连拍两张间隔 1 s 的截图，逐字节相同且此时应有运动（云 / 星 / 地平线视差）⇒ 判"冻结"；
- `adb logcat -d | Select-String "libhoudini|SIGSEGV|Fatal signal"` 非空 ⇒ 判"崩溃"。

## 7. 踩坑教训

1. **"进程还在"不等于"应用还活着"**：形态 A 里 `ping` 一直回 `ok`，因为回包的是调试线程；
   主线程已经不出帧。判活必须看**帧差**，不能看进程状态。
2. **崩溃后不要原地重试同一条指令**：第一次撞上时先重发了 `porthole attach`，直接导致第二次
   SIGSEGV —— 冷启是唯一可靠恢复手段。
3. **验收脚本的每一步都该有"我在跟谁说话"的确认**：本轮之前在 `land` / `attach` 之后直接发下一条，
   把"指令丢了"当成了"指令无效"。

**如果只能留一句**：连续阶段切换是本机的已知脆弱路径，中间必须等事件、不能连发。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-29 21:06 | 模拟器（产品包，`earth-dem`） | `board` → `land 3000` → `porthole attach` 后连发 3 条 | —（首次） | 形态 A：`pending=3` + 三张同帧 |
| 2 | 2026-11-29 21:11 | 同上 | 恢复后原地重试 `porthole attach` | **上次为何没拦住**：把"不回包"当成"指令被忽略"，原地重发；且恢复时没有冷启，只重绑了端口 | 形态 B：`libhoudini.so` SIGSEGV，进程退出 |

## 9. 未决 / 边界

- 根因未定，**不接受**"重装就能好"作为结论。
- 是否需要给 `board` / `land` / `attach` 加节流，要等根因定下来再决定 —— 先加节流会掩盖问题。
- 若确认为 `libhoudini` 层缺陷（模拟器侧），应回写 KB `05-observed-limits.md`，
  并在验收脚本里固化成"每次循环前冷启"的操作纪律，而不是在业务代码里绕。
