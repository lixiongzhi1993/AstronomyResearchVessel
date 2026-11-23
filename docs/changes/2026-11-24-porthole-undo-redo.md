# 修改报告：舷窗编辑撤销 / 重做 + 融合重心出墙改为拒绝

- 日期：2026-11-24
- 触发：缺口 #30（`P4-D1`，[`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) §7）
- 影响面：设计（ADR-0006 D10 口径、平板「保存与融合」页）· 代码（`window/session` / `window/editing` / `window/pages` / `debug` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 / 实现 | 舷窗编辑没有任何撤销入口，改坏只能手动改回去或删除重建 | 每次**真的改了注册表**的编辑都进撤销栈（容量 50）；平板「保存与融合」页两颗按钮 + `porthole undo` / `porthole redo` 同一入口 | 缺口 #30 |
| 2 | 设计（推翻 ADR-0006 D10） | 融合后新轮廓重心出墙 ⇒ 新舷窗 `planeId = null`，成为**脱离墙面的悬空窗**（背面玻璃、不能再次融合） | 融合**直接拒绝**（`MergeRefusal.CENTROID_OUT_OF_WALL`），原班窗保持不动，提示「融合后重心会出墙：先把这扇窗往墙内挪一点，再融合」 | 缺口 #30 的验收判据「融合不进墙时拒绝并提示」 |
| 3 | 实现 | `MergePlanner.plan()` 返回可空计划，拒绝原因由调用方各自推断 | 新增 `MergeOutcome`（`Done` / `Refused`）+ `MergeRefusal`（7 个枚举），`evaluate` 是唯一判定入口；`plan` / `refusal` 都转发它 | 拒绝原因要能**唯一来源**地翻成一句人话 |
| 4 | 交互 | 撤销 / 重做没有按钮 | 「保存与融合」页底部一行 `UndoRedoRow`（「撤销」「重做」），按 `canUndo` / `canRedo` 置灰 | 只放一页，不在每页都塞两颗按钮（760×520 dp 已满） |

## 2. 每条变更的展开

### 2.1 撤销 / 重做：快照栈（`PortholeEditHistory`）

- **原来的设计**：`PortholeEditSession` 的每个编辑方法（`beginVirtual` / `moveWindow` /
  `attachWindowTo` / `deleteWindow` / `setStyle` / `attachToWall` / `detachFromWall` /
  `confirm` / `unconfirm` / `discard` / `merge` / `mutateEditing`）直接写 `PortholeRegistry`，
  写过就没有回退路径。
- **新的设计**：新增 `window/session/PortholeEditHistory`，栈元素是
  `PortholeEditSnapshot(records: List<PortholeRecord>, editingId: Long?)` —— 一份**不可变快照**
  （注册表本身也是"整体替换列表"的写模型，见 `PortholeRegistry`）。`PortholeEditSession` 用
  `mutating { … }` 包住所有写方法：**动作前后比对 `registry.revision`**，revision 没变（点了但没改动，
  例如平移被互斥挡住）就**不消耗**一步撤销；变了才把动作前的快照压栈，并清空重做栈。
- **为什么是快照而不是反向操作**：融合要跑二次布尔并集，反向"拆回原样"需要保存并集前的全部输入，
  等价于保存快照；而且反向操作在凹角 / 连通性边界上会出现"撤销后与原状差一点"的漂移。
  快照没有这个问题，代价只是 50 × 记录列表的内存（每条记录是几十个点）。
- **`nextId` 有意不回卷**：撤销把窗恢复到旧 id，但注册表的 `nextId` 继续单调递增。
  这样调试回执、日志与场景实体不会出现"同一个 id 先后指两扇不同的窗"，代价是 id 会出现空洞
  （`nextId=8` 而只有 3 扇窗）。
- **容量**：`DEFAULT_UNDO_CAPACITY = 50`（约等于"1 m / 5 cm 平移"的 2.5 倍，够走完一次布置）；
  超容量从栈底丢最旧的一步。
- **影响**：`PortholeEditSession` 的 12 个写方法；`PortholeEditHistory` 是新文件；
  `PortholeEditorState` 增加 `canUndo` / `canRedo`（`mutableStateOf`，由 `history.onChanged` 驱动）
  与 `undo()` / `redo()`，并在撤销后调 `syncEditingIdFromSession()` 让面板镜像跟上
  （否则面板会显示"正在编辑一扇已经不存在的窗"）。
- **没覆盖的**：撤销**不会**撤销落盘。存档仍由既有的 1 s 节流写入，
  即"撤销后不等节流就杀进程"会读到撤销前的布置；`porthole save` 会立刻落盘。

### 2.2 融合重心出墙：从"降级成悬空窗"改成"拒绝"

- **原来的设计**（ADR-0006 D10，2026-10-31）：
  融合产生的新轮廓如果重心不在墙面矩形内，就把新舷窗的 `planeId` 置空。
  后果是一扇**既不是虚拟也不是合法真实窗**的悬空窗：渲染成背面玻璃、无法再次融合、
  玩家只能删掉重来，而"删掉"连原先那扇真实窗也一起没了。
- **新的设计**：`MergePlanner.evaluate` 在 `!host.contains(anchor)` 时返回
  `MergeOutcome.Refused(MergeRefusal.CENTROID_OUT_OF_WALL)`。
  `PortholeEditSession.merge()` 返回 `null` 且**不改任何舷窗记录**（`revision` 不变 ⇒ 不占撤销步；
  `nextId` 仍会 +1，与"撤销不回卷 id"同一口径），平板提示「融合后重心会出墙：先把这扇窗往墙内挪一点，再融合」。
  解决方向从"造一个悬空结果"变成"让玩家把窗挪回墙内"——挪动本来就是 `moveWindow` 的既有能力。
- **为什么改**：悬空窗在数据层是非法的中间态（`host = null` 同时出现在"从未吸附"与"融合越界"），
  任何依赖 `host` 的下游都要额外判空；拒绝则让"能融合 ⇔ 结果一定在墙上"成为不变式。
- **影响**：`MergePlanner`（新增 `MergeOutcome` / `MergeRefusal` / `evaluate`）、
  `PortholeEditSession.merge()` / `planMerge()` / `mergeRefusal()`、
  `PortholeEditorState.describeMergeFailure`（改收枚举）、
  [ADR-0006](../architecture/ADR-0006-porthole-custom-shape.md) D10 行、
  [`design/porthole-editor.md`](../design/porthole-editor.md) §5.2 第 5 步。
- **没覆盖的**：**移动**（`moveWindow`）仍然允许重心出墙并让该窗脱离墙面（D10 的另一半，`DETACHED_OUT_OF_WALL`）。
  那是玩家主动搬出墙外的结果，与"融合算出一个放不下的重心"不是同一类事；
  要不要也改成拒绝，留给 `P4-D2`（尺寸上限与夹取）一起定。

### 2.3 调试通道：`porthole undo` / `porthole redo`

- 与平板按钮走同一条 `PortholeEditSession.undo/redo`。回执带
  `可撤销=<n> 可重做=<n>` + 当前 `porthole list`，这样在模拟器里连按 20 次可以逐条核对。
- 没有可撤销 / 可重做的步骤时回执说明原因，不改任何状态。
- **没覆盖的**：融合拒绝没有专属调试指令（`porthole merge` 不存在），
  这条分支靠 JVM 用例锁；模拟器上只能通过平板 UI 走到，见 §4。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0006-porthole-custom-shape.md` | D10 改成「融合重心出墙即拒绝」，并标注 2026-11-24 修订 |
| `docs/design/porthole-editor.md` | §5.2 第 5 步改成拒绝；新增 §5.5 撤销 / 重做；§8 平板「保存与融合」页补两颗按钮；§9 文件表补 `PortholeEditHistory.kt`；§11 验证判据 |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P4-D1` 行标 ✅ 与验证档位；W4 行状态 |
| `docs/requirements/index.md` | 新增「舷窗编辑撤销 / 重做 + 融合越界拒绝」一行 |
| `docs/review/module-gap-audit-2026-11-22.md` | Gap #30 标已收口 |
| `docs/changes/README.md` | 本报告一行 |
| `docs/index/files.md` | 新文件 `window/session/PortholeEditHistory.kt` + 探针；`PortholeEditSession` / `MergePlanner` 探针补撤销与拒绝 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` 全量 | **3343 例 / 0 失败 / 1 skipped**（新增 `PortholeEditHistoryTest` 9 例；`MergePlannerTest` 11 例里含"重心出墙被拒"；`PortholeEditorStateTest` 加撤销 / 重做 / 拒绝提示） | `JVM 已验证` |
| 模拟器：20 次 `porthole move` 交替 ±0.01 m（净位移 0） | 撤销深度 21（含先前一步 +0.05 m）；逐次 `porthole undo` 20 次回到这 20 步之前的重心 `(-0.184, 0.165)`，`可撤销=1 / 可重做=20`；第 21 次 undo 回到最初 `(-0.234, 0.165)`，`可撤销=0 / 可重做=21` | `模拟器已验证` |
| 模拟器：紧接着 21 次 `porthole redo` | 逐步回到 `(-0.184, 0.165)`（20 步）再到 `(-0.174, 0.165)`（第 21 步），`可撤销=21 / 可重做=0`；与撤销前逐位一致 | `模拟器已验证` |
| 空栈边界 | 无编辑时 `porthole undo` 回「没有可撤销的编辑」，不改 `list` | `模拟器已验证` |
| 融合重心出墙拒绝 | `MergePlannerTest` / `PortholeEditorStateTest` 断言 `plan == null`、`refusal == CENTROID_OUT_OF_WALL`、提示原文；模拟器 UI 未走（无 `porthole merge` 指令，虚拟窗+真实窗的越界几何只能手工摆） | `JVM 已验证`；**模拟器 UI 路径 `未验证`** |

## 5. 未决问题

1. **融合拒绝的模拟器人眼路径**：需要先在保存页摆出"并集重心越界"的两扇窗，再点「融合保存」看提示。
   没有调试指令直达这一点；若以后要给 `porthole merge` 入口，得同时给出摆位步骤，否则判据不可复现。
2. **移动出墙是否也拒绝**：`moveWindow` 仍可把真实窗搬出墙（脱离墙面）。属 `P4-D2` 的夹取决策。
3. **撤销不覆盖落盘**：撤销后存档仍按 1 s 节流写；若要"撤销即落盘"，需要把节流与撤销栈关联，
   本轮不动。
