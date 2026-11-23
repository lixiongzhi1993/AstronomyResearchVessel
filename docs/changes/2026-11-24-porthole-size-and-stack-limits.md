# 修改报告：单图元尺寸上限 + 叠加夹取与数量上限

- 日期：2026-11-24
- 触发：缺口 #31（`P4-D2`，[`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) §7）
- 影响面：设计（ADR-0006 新增 D15、设计 §10 参数表）· 代码（`window/model` / `window/session` / `window/editing` / `window/pages` / `debug` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 / 实现 | 尺寸范围（外接半径 0.10–0.60 m）只是**平板滑块**的区间常量（`window/pages/PageFormat.kt`），领域层不判 | 数值唯一来源移到 `window/model/PortholeShapeLimits.kt` 的 `MIN_SHAPE_RADIUS_M` / `MAX_SHAPE_RADIUS_M`；`beginVirtual` / `addShape` / `replaceShape` 一律 `clampedToSizeRange` 等比夹取 | 缺口 #31；同一条范围写在两处必然漂移 |
| 2 | 设计 | 一扇虚拟舷窗的图元数**没有上限** | `MAX_SHAPES_PER_WINDOW = 6`，`addShape` 返回 `AddShapeResult.SHAPES_LIMIT_REACHED` 并保持注册表不动 | 并集实测代价（见 §2.2） |
| 3 | 设计 / 实现 | 叠加每块沿 `x` 右移 0.18 m，**不夹取**：叠多了会把窗推出墙面（`host != null` 但重心在墙外，融合必被拒、窗挂到墙外） | `window/session/StackPlacement.kt` 的 `stackedShapeCenterM`：把落点夹到「整块图元都在墙面内」（四边留 5 cm）；夹取后与已有图元重合 ⇒ 返回 `null`，平板提示「墙面已经放不下更多图元了」 | 缺口 #31「叠到上限时不越界」 |
| 4 | 交互 | 超出上限 / 放不下时没有反馈（布尔返回值被丢弃） | `addShape` 改返回 `AddShapeResult`；平板与调试回执各一句人话（上限 6、放不下先删一块） | 布尔会逼调用方猜原因 |
| 5 | 调试口 | 叠加没有调试入口（模拟器点不到平板按钮） | 新增 `porthole stack <n>`（走同一条 `PortholeEditorState.addShapeToCurrent`，回执带"请求 n 次 → 图元 x→y / 上限 / 最后一句话 / 当前记录"） | 缺口 #31 的判据要在模拟器上可重复 |
| 6 | 未改（待决策） | `moveWindow` 可把窗搬出墙面并清空 `host`（`DETACHED_OUT_OF_WALL`） | **本轮保持原样**，见 §5 未决问题 1 | 会去掉一个已实现的能力，属产品取舍 |

## 2. 每条变更的展开

### 2.1 尺寸上限落到领域层，数值只留一处

- **原来的设计**：`window/pages/PageFormat.kt` 有 `MIN_RADIUS_M = 0.10f` / `MAX_RADIUS_M = 0.60f`，
  只用来算滑块位置；领域层（`PortholeEditSession`）不看这个区间。
- **新的设计**：新增 `window/model/PortholeShapeLimits.kt`（零 SDK）：
  - `MIN_SHAPE_RADIUS_M = 0.10f` / `MAX_SHAPE_RADIUS_M = 0.60f`（外接半径，米）；
  - `enclosingRadiusMOf(shape)`：正多边形 = 外接圆半径、圆 / 椭圆 = **有效**半长轴、凸包 = 顶点到重心最远距离；
  - `clampedToSizeRange(shape)`：等比缩放到区间内（支点是自身重心，形状比例与旋转角不变）。
  `PortholeEditSession.beginVirtual` / `addShape` / `replaceShape` 三处入口都过它；
  `PageFormat.kt` 只留一行注释指向这个文件，`ShapePage` 直接读领域常量。
- **为什么是"夹取"而不是"拒绝"**：上限是几何约束（墙面放不下、并集代价随半径平方增长），
  与 `clampIntoWall` / `EllipseShape.clampFocus` 同类；拒绝会让"点了但没加进去"变成一个需要玩家处理的错误。
- **为什么凸包豁免**：凸包来自「复制真实窗」（`copyToVirtual`），尺寸由那扇真实窗决定
  （默认整墙观察窗的凸包外接半径约 1.8 m）。夹小它等于静默改掉复制结果——玩家看不出为什么复制品变小了。
- **影响**：`window/model/PortholeShapeLimits.kt`（新）、`window/session/PortholeEditSession.kt`、
  `window/pages/PageFormat.kt`（两常量删除）、`window/pages/ShapePage.kt`（改读领域常量）。
- **没覆盖的**：域层**不**校验"重心是否在墙上"（那是 D10 对融合 / 移动的规则，加图元不看）。

### 2.2 每窗图元上限 = 6（实测依据）

编辑期重建按 16 ms 节流（R3 结论），最贵的一步是 `unionPolygons`（O(n²)，n = 总边数）。
2026-11-24 在**桌面 JVM**（不是模拟器、不是真机）量了单次并集耗时，图元半径 0.26 m、沿 x 每块错开 0.18 m：

| 图元 | 边数 | 并集单次耗时 |
| --- | --- | --- |
| 6 块正六边形 | 36 | 0.48 ms |
| 6 块圆（96 段） | 576 | **9.94 ms** |
| 8 块圆 | 768 | 14.04 ms |
| 12 块圆 | 1152 | 25.70 ms |
| 16 块圆 | 1536 | 49.37 ms |
| 24 / 32 块圆 | 2304 / 3072 | 143.57 / 253.82 ms |

取 6 而不是 8 / 12：最坏情形（全是圆）9.94 ms，给"真机更慢"留 1.6 倍余量；
8 块已吃掉整个 16 ms 刷新槽，12 块超预算 1.6 倍。**这一条是预算判据，不是手感**——
若以后有实测证明真机也够快，只改这一个常量。

### 2.3 叠加落点夹进墙面（"叠到上限不越界"）

- **原来的行为**：`nextShapeCenter` 只做 `base.x + 0.18 × 已有块数`。墙越叠越窄时，
  第 N 块会落到墙外；而 `addShape` 不重判 D10，于是得到一扇 `host != null` 但重心在墙外的窗：
  渲染仍贴在墙平面上但轮廓挂到墙外，融合时必然被 `CENTROID_OUT_OF_WALL` 拒。
- **新的行为**（`window/session/StackPlacement.kt`）：
  1. 第一块直接用 `base`（组合根给的墙内落点）；
  2. 之后按 `STACKED_SHAPE_STEP_M = 0.18 m` 沿 `x` 错开；
  3. 吸附在墙上时，落点夹到 `|x| ≤ halfWidth − 半径 − 0.05`、`|y| ≤ halfHeight − 半径 − 0.05`
     —— 保证**整块图元**在墙内（比"只看重心"严格，因为并集是各图元的子集，也能顺带保证 D10 不变式）；
  4. 夹取后与已有图元重心重合（1 mm 内）⇒ 返回 `null`，平板提示「墙面已经放不下更多图元了：
     先删一块，或把窗往墙内挪一点」—— 不允许"叠了个看不见的图元"；
  5. 悬浮窗（`host == null`）不夹取：没有墙可判，也就没有越界。
- **为什么用外接半径而不是重心**：只用重心判时，一块 0.6 m 半径的图元可以有一半挂在墙外，
  而它仍算"没越界"，与玩家直觉相反。
- **影响**：`window/session/StackPlacement.kt`（新）、`window/editing/PortholeEditorState.kt`
  （`nextShapeCenter` / `ADDED_SHAPE_STEP_M` 删除，改调 `stackedShapeCenterM`）、`addShape` 改收 `AddShapeResult`。
- **没覆盖的**：落点基准仍是**墙心**（`spawnCenterM`），不是当前窗的重心 ——
  把窗挪到墙边再叠加，新图元会落在墙心附近、可能与已有图元不连通（既有行为，本轮不动）。

### 2.4 调试口 `porthole stack <n>`

- 走平板按钮同一条 `PortholeEditorState.addShapeToCurrent`，因此落点夹取与数量上限都真的经过。
- 没有编辑中的窗时第一次调用会「新建一扇」（按钮的同一行为），所以它自带完整前置，能独立取证。
- 回执：`舷窗叠加 · 请求 8 次 → 图元 0→6（上限 6） · 回执=一扇窗最多 6 块图元… · #2 EDITING 图元=6 重心=(…) 墙=前墙(…)`。
- **为什么这次可以加**：与 `P4-D1` 拒绝的 `porthole merge` 不同 —— 叠加的落点是**确定性**的
  （同一个纯函数算出来），不需要人工摆位步骤，判据可复现。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0006-porthole-custom-shape.md` | 新增 **D15**：单图元半径 0.10–0.60 m、每窗最多 6 块、叠加步长 0.18 m 并夹进墙面 |
| `docs/design/porthole-editor.md` | §10 参数表：修正「尺寸范围」一行（旧值 0.2–3.0 m 是**整扇窗**口径，与单图元半径不是一回事）、新增图元数量上限 / 叠加步长 / 落点留白三行；§11.5 文件表补两个新文件与测试；§11 验证表补两条判据 |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P4-D2` 标 ✅ 与验证档位 |
| `docs/requirements/index.md` | 新增 `P4-D2` 一行、W4 状态 |
| `docs/review/module-gap-audit-2026-11-22.md` | Gap #31 收口 |
| `docs/changes/README.md` | 本报告一行 |
| `docs/index/files.md` / `modules.md` | 两个新文件 / 新符号的探针（见 §6） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` 全量 | **3359 例 / 0 失败 / 1 skipped**（新增 `PortholeShapeLimitsTest` 6、`StackPlacementTest` 5、`PortholeEditSessionTest` +2、`PortholeEditorStateTest` +3；`PortholeEditHistoryTest` 的 20 次编辑从"叠加图元"改成"平移 1 cm"—— 图元数现在有上限，不能再用它刷步数） | `JVM 已验证` |
| 模拟器 `emulator-5554`：无编辑窗时 `porthole stack 8` | `图元 0→6（上限 6）`，回执「一扇窗最多 6 块图元：先删掉一块，或另建一扇」，`#2 EDITING 图元=6 重心=(0.450,-0.585)m 墙=前墙(平面=15821718)` —— **叠加停在上限、窗仍在墙上** | `模拟器已验证` |
| 模拟器：叠满后再 `porthole stack 2` | `图元 6→6`，回执同上；随后 `porthole undo` 的可撤销数仍是 6 ⇒ **被拒的叠加不吃撤销步** | `模拟器已验证` |
| 模拟器：6 次 `undo` / 6 次 `redo` | 图元 6→0→6，重心逐次 `(0.000,−0.585)` … `(0.450,−0.585)`；`porthole save` 后 `存档=1 扇`，现场回到 1 扇真实窗 | `模拟器已验证` |
| 叠加夹取（窄墙） | `StackPlacementTest` + `PortholeEditorStateTest` 断言"每块图元都在墙内、`host` 不为 null、放不下时提示" | `JVM 已验证`；**模拟器 `未验证`**：演示房间的墙都远宽于 6 块的总跨度（前墙半宽约 3.3 m），夹取路径在这台模拟器上不可达 |
| 尺寸上限 | `PortholeShapeLimitsTest` 6 例 + 会话层"2 m 半径写进记录后是 0.6 m、0.01 m 变 0.10 m" | `JVM 已验证`；模拟器只走滑块，滑块本来就到不了范围外（`未验证` 无对象） |
| 图元上限的依据数据 | 桌面 JVM 单次并集耗时（§2.2 表） | `桌面 JVM 实测`（**不能**当真机预算） |

**恢复现场**：本轮结束时注册表回到 1 扇真实窗、`porthole save` 落盘 `存档=1 扇`，与开工前一致。

## 5. 未决问题

1. **`moveWindow` 出墙是否也夹取**（本轮唯一没动的取舍）。现状：平板四向按钮每步 5 cm，
   把窗搬出墙后 `host = null`（背面玻璃），回执写明"已脱离墙面"，可用撤销退回。
   - 保持现状的理由：这是"把窗从墙上摘下来"的唯一产品路径（真实窗没有单独的脱离动作）；
     每一步都是玩家的明确意图且逐步可见，撤销能退回；而且存档恢复路径
     （`reconcileHosts` 的 `RESTORE_WALL_SLACK_M`）仍会产出脱离墙面的窗，这个状态本来就得存在。
   - 改成夹取的理由：与叠加夹取口径一致（"窗不许离墙"），玩家不会把窗搬到一半变成背面玻璃。
   - **建议保持现状**（本轮已按此交付）；要改的话，第 5 步是加 `WindowMoveResult.CLAMPED_AT_EDGE` +
     平板文案 + 去掉 `DETACHED_OUT_OF_WALL` 的测试，改动面比叠加小。
2. **窄墙夹取只能 JVM 验**：演示房间（6.0 × 5.2 × 2.6 m）的墙都太宽，夹取在模拟器上不可达。
   要真机 / 模拟器验，得先有一个"窄墙"场景（`room demo` 换一间、或允许调试指定墙尺寸）。
3. **真机全部项 `未验证`**（无设备）。
4. **叠加落点基准仍是墙心**（见 §2.3 末条），与"在墙上点选落点"的交互一起做。

## 6. 索引

本轮新增 2 个领域文件（`window/model/PortholeShapeLimits.kt`、`window/session/StackPlacement.kt`）
与 2 个测试文件；`AddShapeResult` / `DebugCommand.PortholeStack` / `parsePortholeStack` /
`PortholeEditorHost.portholeStackLine` 为新符号。

- `docs/index/files.md`：新文件 4 行人工写探针；`PortholeEditSession` / `PortholeEditorState` /
  `PageFormat` / `ShapePage` / `DebugCommand` / `DebugCommandParser` / `PortholeEditorHost` 七行补探针。
- `docs/index/modules.md`：第 2 节新增本链路一行，「舷窗编辑」行的职责与主路径补尺寸上限 / 叠加夹取。
- `symbols.md` / `symbols.json`：脚本重生成，未手改。
- `python tools/index/build_index.py --check` **退出码 0**（唯一告警是既有的 `TierTargetKind.kt` 无声明）。
