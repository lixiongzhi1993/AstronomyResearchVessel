# 修改报告：舷窗布置持久化 + 真实窗移动 / 换墙 / 删除

- 日期：2026-11-23
- 触发：执行缺口补全计划 §6 `P3-C1`（审查缺口 #1 #2）
- 影响面：需求 · 设计 · 代码（`window/session`、`window/editing`、`window/pages`、`platform`、`tablet`、`debug/command`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 能力补齐 | 舷窗布置只活在内存里，`force-stop` 后整份丢失，重启永远是"默认观察窗" | 整份布置（记录 + 下一 id）序列化成一段带版本号的文本，写进独立偏好文件 `porthole_layout`，启动时先恢复、恢复失败才装默认窗 | 审查缺口 #1（`review/module-gap-audit-2026-11-22.md` §二 第 1 条） |
| 2 | 能力补齐 | 真实窗只能"复制"，不能移动 / 换墙 / 删除；`translate()` 零调用、`attachToWall()` 只在单测里 | `PortholeEditSession` 新增 `moveWindow` / `attachWindowTo` / `deleteWindow`，平板「全部舷窗」页长出方向键 / 换墙 / 删除按钮，调试通道补 `porthole move\|attach\|delete\|list\|save\|clear` | 审查缺口 #2 同上 |
| 3 | 设计细则 | 恢复时"存档里的平面 id 这次扫描没有"没有口径 | 恢复时按当前扫描重建宿主：平面不在 ⇒ 脱离（`host = null`，转背面玻璃）；重心离墙边超过 `RESTORE_WALL_SLACK_M = 0.05 m` ⇒ 同样脱离；**绝不把窗塞到另一面墙上** | 原则 1「不许伪造状态」：房间变了就说"变了"，不能悄悄搬到别的墙 |
| 4 | 设计细则 | 空布置与"没有存档"无法区分 | **空布置不落盘**（`write` 遇到 0 扇直接清空偏好）⇒ 删光窗 + 重启 = 回默认整墙观察窗 | 防止玩家删光窗后满墙无窗、窗外一片黑，且自己不知道该怎么恢复 |
| 5 | 存档格式 | 无 | `PortholeSnapshot` v1：`v=1 / next=<id> / w=<记录块>*`；未知版本、截断、NaN、重复 id、缺 `end` **整份拒绝**（回默认布置），不做部分恢复 | 部分恢复会得到自相矛盾的布置（墙是新的、形状是旧的），比丢干净更难查 |

## 2. 每条变更的展开

### 2.1 布置存档（缺口 #1）

- **原来的设计**：`PortholeRegistry` 是唯一写者，但只在内存里；`PortholeEditorHost.sync()`
  在注册表为空时无条件装默认窗（`installMarkedWallViewport`）。因此每次冷启动都是"首次布置"。
- **新的设计**：
  - 存档单位 = **整份快照**（`PortholeSnapshot(records, nextId)`），不是"每扇窗一个键"。
    一份布置里的状态 / 墙面 / 重心 / 几何必须同时成立；拆键存会出现"墙是新墙、形状是旧形状"
    而每个键单独看都合法。
  - 编解码 = `window/session/PortholeRegistryCodec`（纯函数、零 SDK、JVM 可测）：
    `encode` 出一段 `\n` 分隔文本，`decode` 严格校验版本 / 字段数 / `end` 配对 / 有限浮点 /
    id 唯一；任一条不成立返回 `null`。`nextId` **一起存**，恢复后新窗不会覆盖已恢复的 id。
  - IO = `platform/PortholeStore`（`SharedPreferences("porthole_layout")` 单键 `porthole.snapshot`），
    用 `commit()` 而不是 `apply()`：布置变更稀疏（已节流到 1 s 一次），而"刚摆好就退出"很常见。
  - 时机 = 组合根在 `sync()` 里**先恢复再装默认窗**（顺序反了会把玩家布置顶掉），
    之后挂"注册表变更 → 1 s 内最多写一次"的监听；`dispose()` 补一次未落盘的写入。
- **为什么整份拒绝而不是尽量恢复**：见变更清单 #5。
- **影响**：`PortholeRegistry` 增 `restore(records, storedNextId)`（一次通知里换掉全部记录并抬高 `nextId`）；
  `PortholeEditorHost` 增三个字段（`portholeStore` / `portholeRestoreAttempted` / `portholeSaveDirty`）
  与 `restorePortholesIfNeeded` / `attachPortholePersistence` / `persistPortholesIfDue` / `writePortholes`。
- **没覆盖的**：真正的**空间锚点**仍未做。存档里是 `planeId` + 墙面平面坐标，
  与 `CabinLayoutStore` 同一条口径 —— 跨"重启应用"稳定，跨"换位置打开 Stage"不稳定
  （房间扫描给的平面 id 变了就会按 §2.2 转成悬浮）。这条已知差额记在
  [`design/cockpit-systems.md`](../design/cockpit-systems.md) §8 #7 与本文 §5。

### 2.2 恢复时的宿主重建（`reconcileHosts`）

- **规则**（纯函数，JVM 全测）：
  1. 记录的 `planeId` 在当前扫描的承载面表里 **不存在** ⇒ `host = null`；
  2. 存在，但重心离墙面矩形边界超过 `RESTORE_WALL_SLACK_M = 0.05 m` ⇒ `host = null`；
  3. 其余保持原宿主，但半宽 / 半高改用**当前扫描**的值（房间重扫后尺寸会变，
     沿用旧尺寸会让 D10 判据用错边界）。
- **为什么留 5 cm 松弛**：房间扫描每次有几厘米抖动（同一面墙的 halfWidth 会变），
  贴边的窗不该因为 2 cm 的扫描噪声被逐个判成"脱离"。
- **脱离之后的表现**：沿用 ADR-0006 D10 —— `host == null` 的真实窗渲染成背面玻璃，
  平面坐标原样保留，玩家可以再 `attach` 回去。日志
  `PORTHOLE-RESTORE: N 扇没匹配到原墙面（房间变了？）→ 转为悬浮` 明确说"房间变了"，
  不许静默吸到另一面墙。

### 2.3 真实窗移动 / 换墙 / 删除（缺口 #2）

- **`moveWindow(id, delta)`**：真实窗平移**外轮廓**（虚拟窗平移全部图元）。
  重心离开墙面 ⇒ 结果 `DETACHED_OUT_OF_WALL`，宿主按 D10 置空；否则 `MOVED`。
  这是 ADR-0006 D13「墙体截断本轮不做」的既有口径 —— 出墙就脱离，不做几何裁剪。
- **`attachWindowTo(id, host, targetAnchor)`**：把窗几何**整体平移**到"旧重心 → 新落点"的位移上，
  宿主换成目标平面；落点不在目标墙内 ⇒ `OUT_OF_WALL`（调用方负责夹取，见下）。
- **`deleteWindow(id)`**：真实窗与虚拟窗都删，删除后由 `PortholeScene.pruneVisuals()`
  回收实体与**该窗独有的宇宙世界**（`PortholeRegistry` 仍是唯一写者）。
- **换墙落点**由 `window/session/PortholeWallOptions` 给出：`nextWallOption` 按
  「前 → 后 → 左 → 右 → 地板 → 天花板」轮换，`clampIntoWall` 把重心夹进目标墙并留
  `WALL_ANCHOR_MARGIN_M = 0.05 m` 边距（贴边会被下一次恢复判成脱离）。
- **为什么把入口放在平板而不是 3D 抓取**：模拟器给不了手柄位姿、也命中不了任意 3D 实体
  （KB V12 / C15），3D 抓取只能在真机验；而"移动 / 换墙 / 删除"是领域能力，
  平板按钮与调试指令都能驱动同一套 `PortholeEditSession`，真机抓到之后接同一个入口即可。
- **UI**：平板「全部舷窗」页选中一扇后出现操作卡 —— 四向移动（步长 `PORTHOLE_MOVE_STEP_M = 0.05 m`）、
  换墙（下一面承载面）、删除、编辑形状（虚拟窗）。
- **没覆盖的**：撤销 / 重做、尺寸上限与叠加夹取、承载面语义细化仍是 `P4-D1/D2/D3`；
  3D 抓取拖动仍待真机。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/porthole-editor.md`](../design/porthole-editor.md) | 新增 §2.1 布置存档、§5.4 移动 / 换墙 / 删除；§9 文件清单补 3 个新文件；§11.5 进度表更新 |
| [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | §6 `P3-C1` 标完成、§9 状态表加行、§10 缺口 #1 #2 补结论 |
| [`review/module-gap-audit-2026-11-22.md`](../review/module-gap-audit-2026-11-22.md) | §二 第 1、2 条与 §三.1「舷窗编辑」一行补现状 |
| [`requirements/index.md`](../requirements/index.md) | 计划行状态（W3 进行中 → C1 完成）+ 「舷窗是摆件」一行补持久化与编辑入口 |
| [`knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) | 「装完要补 `pm grant SPATIAL_DATA`」补一条：`pm clear` 同样撤回授权（本轮实测踩到） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM：`PortholeRegistryCodecTest`（17 例：往返 / 版本 / 截断 / 缺 `end` / NaN / 重复 id / 边界松弛 / 宿主重建 4 例） | 全绿 | JVM 已验证 |
| JVM：`PortholeEditSessionTest` 新增 6 例（墙内平移 / 重心出墙脱离 / 换墙 / 落点出墙被拒 / 删除真实与虚拟 / 缺 id 安全） | 全绿 | JVM 已验证 |
| JVM：`PortholeEditorStateTest` 新增 4 例（平板移动 → 注册表 / 换墙轮换 / 单墙房间提示 / 删除选中） | 全绿 | JVM 已验证 |
| JVM：全量 `:app:testDebugUnitTest` | 0 失败 | JVM 已验证 |
| 模拟器：首次启动（无存档）→ `porthole list` | `1 扇 · 下一id=2 · 存档=1 扇 · #1 REAL 轮廓=4点 重心=(-0.234,0.165)m 墙=前墙(平面=15702528)`（默认窗装完 1 s 内自动落盘） | 模拟器已验证 |
| 模拟器：`porthole move 1 0.1 0.1` | 重心 `(-0.234,0.165) → (-0.134,0.265)`，`墙=前墙` 保持 | 模拟器已验证 |
| 模拟器：`porthole attach 1 back` → `porthole save` | `→ 后墙(平面=15696682)`，重心不变；`舷窗落盘 · 窗=1 结果=成功 · 存档=1 扇` | 模拟器已验证 |
| 模拟器：`am force-stop` → 重启 → `porthole list` | 逐项一致：`1 扇 · 下一id=2 · #1 REAL 轮廓=4点 重心=(-0.134,0.265)m 墙=后墙(平面=15696682)`，且**没有**再装一扇默认窗 | 模拟器已验证 |
| 模拟器：`porthole delete 1` → `porthole save` → 重启 | `剩 0 扇`；`舷窗落盘 · 窗=0 … 存档=无`；重启后回到默认整墙观察窗（空布置不持久，见清单 #4） | 模拟器已验证 |
| 模拟器：把存档改写成 `v=99`（未知版本）→ 重启 | 日志 `PORTHOLE-SAVE: 布置存档无效（长度=46），回默认布置`，随后装默认窗 `#1 前墙` 并重新落盘 | 模拟器已验证 |
| 模拟器：前墙那扇窗的连拍（`shot.py --burst 6 --hide-panels`） | 画面是舷窗（窗外星空 + 天体 + 窗框），恢复后的窗**真的在画**；后墙姿态下相机的视点不动（模拟器无相机位姿 API），所以换墙只能靠读数取证 | 模拟器已验证（画面在 / 读数对）；画面是否"落在后墙"未验证 |
| 真机 | 未跑 | 未验证 |

## 5. 未决问题

1. **空间锚点存档**：当前存 `planeId` + 平面坐标（与 `CabinLayoutStore` 同口径）。
   换一台设备 / 重扫房间导致平面 id 变化时，窗会按 §2.2 转成悬浮而不是"自己找回去"。
   要做真正的空间锚点，需要先解决 `docs/knowledge-base` 里"锚点持久化未验证"那条。
2. **空布置不持久**是本次的功能口径。若将来要允许"我就是要一面墙都不开窗"，
   需要把"空布置"与"无存档"分开（存一个显式标记），并给玩家一个"重装默认窗"的入口。
3. **删除后的回收**：`PortholeScene` 回收该窗独有的宇宙世界已实现，但"反复删除 / 新建 N 次"
   的监听器与实体计数没有自动化判据（`P4-D4` 的范围）。
4. 恢复只尝试一次（`portholeRestoreAttempted`）。若首次扫描失败、重扫成功后想再恢复，
   目前要重启应用 —— 这与 `C2` 房间扫描四态（重试）一起处理更合适。
