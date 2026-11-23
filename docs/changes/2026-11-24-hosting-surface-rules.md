# 修改报告：承载面准入判定（门 / 窗 / 坡面 / 桌面床面）

- 日期：2026-11-24
- 触发：自查（缺口补全计划 `P4-D3`，审查缺口 #32）
- 影响面：需求 · 设计 · 代码（`room`、`window/render`、`tablet`、`debug`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | 承载面判定散落在三个适配层，各自"能过就过" | 收进纯函数文件 `room/HostSurfaceRules.kt`，三层都只调它 | 缺口 #32 判据「三类面各有用例」；`modular-decoupling` 单一判定源 |
| 2 | 需求修正 | `DOOR` / `WINDOW` 语义被当承重墙收进扫描（`STRUCTURAL_SEMANTICS` 含这两类） | 语义白名单只留 `WALL` / `UNKNOWN` / `NONE`；`DOOR` / `WINDOW` 及其它标签一律 `NOT_STRUCTURAL` | 审查 #32；KB `04-scene-and-sense.md`（平面语义实测含 `VERTICAL/DOOR`、`VERTICAL/WINDOW`） |
| 3 | 需求修正 | 斜墙 / 坡面没有倾角门槛，按水平分量就被编进前 / 后 / 左 / 右 | 墙要求 `\|n.y\| ≤ 0.7071`（45°），水平面要求 `\|n.y\| ≥ 0.7071`；越界 `TOO_OBLIQUE` | 审查 #32「斜墙 45° 阈值」；`cos 45° = 0.7071` |
| 4 | 需求修正 | 标成 `FLOOR` / `CEILING` 的锚点无条件当承载面 | 高度**相对最低那块地板**判：地板高出 > 0.20 m ⇒ `ABOVE_FLOOR_BAND`；天花板离地板 < 1.80 m ⇒ `BELOW_HEADROOM` | KB C51（模拟器地板实测 `y ≈ 0.39 m`，Stage 原点不在脚下）；住宅台阶 0.15–0.20 m |
| 5 | 接线 | `RoomScan.bestWall` / `noseWall` / `RoomSurfaceFrames` 直接遍历 `walls`；水平面不过滤 | 三者都走 `hostWalls()` / `admittedHorizontals(...)`；`RoomSurfaceFrames` 的重心分类改调 `wallFacingOf` | 判定单源 |
| 6 | 交互修正 | 有墙但全是门 / 坡面时仍是 `READY`，界面一片空白 | `RoomScanStatus.of` 只判 `hostWalls()`；有墙但 0 面可承载 ⇒ `NO_WALL` + 理由「扫到 N 面墙，但没有一面能装舷窗（门 / 窗 / 坡面不算墙）」 | 审查 #32；缺口 #3 的四态出口 |
| 7 | 调试通道 | 无 | 新增 `room surfaces`（别名 `surface` / `承载面` / `准入`），逐项打出准入 / 拒绝原因、地板基准、各方位承载面 | 缺口 #32 验收要"能在模拟器上逐条核对" |

## 2. 每条变更的展开

### 2.1 判定集中到 `room/HostSurfaceRules.kt`

- **原来的设计**：三处各自判 ——
  `room/adapter/MeshRoomScan.kt` 用 `STRUCTURAL_SEMANTICS` 收墙（含 `DOOR` / `WINDOW`）；
  `room/adapter/PlaneHorizontalSurfaces.kt` 与网格扫描把 `FLOOR` / `CEILING` 直接塞进候选；
  `window/render/RoomSurfaceFrames.kt` 的 `classifyWall` 只看法线水平分量，没有任何倾角门槛。
- **新的设计**：一个纯几何 + 纯语义的文件，零 SDK 依赖，适配层只负责造数据：
  - `WallPlane.rejection(): HostRejection?` —— 先语义、后倾角；
  - `RoomScan.hostWalls()` —— 准入通过的墙，选墙与方位承载面都必须走它；
  - `floorReferenceYOf(candidates)` —— 地板基准 = 最低那块 `FLOOR`；
  - `HorizontalSurface.rejection(floorReferenceY)` / `admittedHorizontals(...)` / `RoomScan.admittedHorizontal(kind)`；
  - `wallFacingOf(normal)` / `wallFacingAlignment(normal)` —— 方位与"多正地对着"（从 `RoomSurfaceFrames` 提出来）；
  - `HostRejection.describe()` —— 拒绝原因的唯一文案源（日志与调试回执共用）。
- **为什么改**：审查 #32 的三条现象（门当墙、坡面当墙、桌面床面当地板）分别位于三个适配层，
  没有一个地方能回答"这块面到底能不能装窗、为什么不能"。做成纯函数之后可以 JVM 逐条钉住，
  真机上换数据源也不会退化。
- **影响**：`MeshRoomScan` 的 `WallCluster` 现在按三角形计票取**主导语义**
  （`semanticTriangleCounts` → `dominantSemantic()`），`RoomScan.merged()` 合并碎片时取面片最大者的语义；
  `PortholeEditorHost` 恢复布置时传给 `reconcileHosts` 的承载面表来自准入结果，
  所以**存档里装在门上的窗**下次启动会转成悬浮（`host = null`），不会被硬吸到别的墙。
- **没覆盖的**：真机语义标签的分布（模拟器 13 面全是 `WALL` / `UNKNOWN`，门 / 窗分支只有 JVM 覆盖）。

### 2.2 45° 是墙与坡面之间唯一的分界线

- **原来的设计**：没有门槛。`classifyWall` 只看 `|n.x|` 与 `|n.z|`，斜顶、斜坡、台阶斜面都进了"前 / 后 / 左 / 右"。
- **新的设计**：`HOST_TILT_AXIS_COMPONENT = 0.7071f`（= `cos 45°`）。
  - 墙：`|n.y| ≤ 0.7071`；
  - 水平面：`|n.y| ≥ 0.7071`；
  - 恰好 45°（浮点表示 `0.7071068`）落在**拒绝**一侧 —— 判定稳定、不随浮点误差左右摇。
  - 法线先按模长归一，调用方给未归一化法线不会把长法线误判成坡面；零长法线按 `TOO_OBLIQUE` 拒绝（不崩）。
- **为什么改**：斜墙本身（≤ 45°）要能装窗（现代阁楼斜顶很常见），但超过 45° 就不该再被当成"墙皮"。
- **影响**：`RoomSurfaceFrames` 的方位分类不再自己写一份判据；`wallFacingAlignment` 仍然给 0.707…1 用于同方位排序。
- **没覆盖的**：`HorizontalSurface.normal` 由 `kind` 推导（恒 `±Y`），所以"水平面倾角不足"这一支在现构造下不可达，
  `rejection` 里的检查只作防御，JVM 无法造出对应输入。

### 2.3 高度判据用"相对最低地板"，不用绝对高度

- **原来的设计**：`FLOOR` / `CEILING` 有就直接用，没有任何高度合理性检查。
- **新的设计**：
  - `floorReferenceYOf` = 所有 `FLOOR` 候选里的最低 `center.y`（模拟器实测 0.39 m）；
  - `FLOOR_LEVEL_BAND_M = 0.20f`：高出基准 > 0.20 m 的地板面 ⇒ `ABOVE_FLOOR_BAND`（桌面 / 床面）；
  - `CEILING_MIN_HEADROOM_M = 1.80f`：离基准 < 1.80 m 的天花板 ⇒ `BELOW_HEADROOM`（桌面 / 柜顶 / 书架隔板）；
  - 没扫到地板时天花板以 `CEILING_REFERENCE_WITHOUT_FLOOR_M = 0f`（玩家脚下）兜底。
- **为什么改**：KB C51 已证 Stage 原点不在脚下（地板 0.39 m、天花板 3.69 m、层高 3.30 m）。
  用绝对高度判会整体错 39 cm，相对最低地板才稳。
- **影响**：`MeshRoomScan` / `PlaneHorizontalSurfaces` 先收全候选、最后一次性过 `admittedHorizontals` ——
  **不能边收边判**，因为"最低那块地板"可能出现在后面；`RoomScanSources.supplementHorizontals`
  改用 `admittedHorizontal(CEILING) == null` 判"天花板缺不缺"。
- **没覆盖的**：家具面高度是常见尺寸推理（桌面 0.72–0.75 m、床面 0.45–0.60 m **本项目未实测**）；
  模拟器房间是客厅，没有床，只有 JVM 用例。

### 2.4 已知边界：只有一块地板候选时以它为基准

- **新的设计（有意取舍）**：如果这间屋只扫到**一块**标成 `FLOOR` 的面，它就是基准，任何高度都判不出来 ⇒ 一律准入。
- **为什么这样定**：错认一块桌面当地板，玩家看得见（窗装在桌上）并能重扫；
  而"整间屋没有任何承载面、一扇窗都装不上"更容易被当成应用坏了。
- **影响**：`RoomScan.admittedHorizontal` 的语义是"没有更好的候选就用它"，不是"一定可信"。

### 2.5 有墙但无可承载墙 ⇒ 无墙态，而不是空白 READY

- **原来的设计**：`RoomScanStatus.of` 只看 `scan.walls.isEmpty()`。
- **新的设计**：`READY` 要求 `hostWalls()` 非空；`wallCount` 报的是**准入后**的面数。
  用户看到的是「扫到 N 面墙，但没有一面能装舷窗（门 / 窗 / 坡面不算墙）」+ 原有的「重新扫描 / 演示房间」两个出口。
- **影响**：`RoomScanOutcome` 仍是"有几何就 ready"（几何要留给读数），是否 READY 由状态机判。

### 2.6 调试通道 `room surfaces`

- 输出示例（模拟器实测）：
  `ROOM-SURFACES: 墙 11→准入 11 · 水平面[FLOOR@y=0.39m 准入; CEILING@y=3.69m 准入] 地板基准=0.39m · 承载面=FRONT,FRONT,… 演示=否`
- 被拒绝的墙会带原因（`语义不是墙皮` / `倾角超过 45°`），与日志同一份文案（`HostRejection.describe()`）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/porthole-editor.md`](../design/porthole-editor.md) | §6 新增 §6.0「承载面准入」：哪些墙 / 水平面可装窗、45° 与高度两条门槛、已知边界 |
| [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | `P4-D3` 标完成；W4 状态行；缺口追溯矩阵 #32 |
| [`review/module-gap-audit-2026-11-22.md`](../review/module-gap-audit-2026-11-22.md) | 缺口 #32 行改为已收口，写明四条判据与未覆盖项 |
| [`requirements/index.md`](../requirements/index.md) | 新增本报告指针 |
| `changes/README.md` | 新增索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `HostSurfaceRulesTest`（23 例） | 门 / 窗 / 其它语义拒绝、44° 准入与 45° / 53° 拒绝、未归一化与零长法线、地板基准取最低、桌面 / 床面拒绝、台阶准入、低天花板拒绝、无地板兜底、只有一块地板时的边界、方位 45° 分档与 alignment | `JVM 已验证` |
| JVM 全量 `:app:testDebugUnitTest` | **3382 例 / 0 失败 / 1 skipped**（353 套件）；`RoomScanSnapTest` 11、`RoomScanStatusTest` 8、`DemoRoomTest` 8 全绿 | `JVM 已验证` |
| 模拟器 `emulator-5554`：`room surfaces` | `墙 11→准入 11`（13 面碎片合并成 11 面，全部竖直）、`FLOOR@0.39 准入`、`CEILING@3.69 准入`、`地板基准=0.39m`、`承载面=12 个方位 + FLOOR + CEILING` | `模拟器已验证` |
| 模拟器：`room status` | `相位=READY 墙=11 来源=sense://mesh-tracking 几何=墙11/水平面2 编辑器=已建(1 扇)` —— 准入过滤没有把真实房间扫空 | `模拟器已验证` |
| 模拟器：门 / 坡面 / 桌面拒绝 | **不可达**：模拟器房间的 11 面墙全是 `WALL` / `UNKNOWN` 且 `\|n.y\| < 0.05`，没有门 / 窗语义面，也没有桌面候选 | `未验证`（JVM 覆盖） |
| 真机 | 未做 | `未验证` |

## 5. 未决问题

1. **家具面高度没有实测**：桌面 / 床面的常见尺寸是从生活常识推的，本项目没有量过。
   若真机上出现"床面被当地板"，先看 `room surfaces` 里的地板基准与候选高度，再决定放宽 / 收紧 0.20 m。
2. **语义主导靠三角形计票**：一面墙被门洞切成两半、分别标 `WALL` 与 `DOOR` 时，取面积大的一方。
   模拟器上没有这种墙，真机需复核。
3. **`HorizontalSurface` 的法线由 `kind` 推导**，倾角检查不可达；如果以后要支持"斜地板"（楼梯平台），
   必须先把法线变成构造参数，再补 JVM 用例。
4. **演示房间往返的一次性观察（未复现）**：`room demo` → `room retry` 的两次往返中，有一次回到真实房间后
   `porthole list` 报 `墙=悬浮`（重心与平面 id 都对得上当前前墙），`porthole attach 1 front` 立即恢复；
   同一序列重做一次正常。现象与本轮判定无关（11 面墙全部准入，与改动前一致），但恢复时机值得复核：
   下次复现先看 `PORTHOLE-RESTORE: 已恢复 N 扇（悬浮 M）` 的 M 与当时 `承载面=` 数量。
