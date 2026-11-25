# 修改报告：地表世界的装配口径与出舱遮罩

- 日期：2026-11-24
- 触发：负责人 2026-11-24 决定「出舱 / 回舱允许加载时间，用循环光影延时」
- 影响面：设计 · 代码（`egress` / `surface` / `porthole` / `content`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计细化 | `egress.md` §5：把**世界根**平移 `Δ = 玩家脚下 − 光柱落点` | 地形锚在玩家脚下，**飞船 XZ** 反向对齐光柱落点（世界根不动） | 两种写法等价；世界根有位移会与 `followEye` 的绝对坐标叠加（review S3） |
| 2 | 设计新增 | 没有"无舷窗的宇宙世界"形态 | 新增 `PortholeSpace.createSurfaceWorld`：世界根**不持** `PortalWorldComponent` | 地表没有窗，Portal 世界的内容不会直接进画面（review S1） |
| 3 | 设计新增 | 出舱 = 直接切 Stage，黑屏未处理 | 加载期在眼睛外挂加法光壳，亮度按 `sin` 呼吸，就绪后 0.8 s 淡出 | 负责人 2026-11-24：允许加载时间，播放循环光影 |
| 4 | 设计新增 | 地表参数「按名字重建」 | 交接 `SurfaceHandover`（含 `TerrainHeightField` **实例**） | 保证 I1：同一天体同一座山，不可能因重建漂移 |
| 5 | 口径明确 | 回舱后飞行会话是否保留未写 | 本轮不保留：`closeStage()` 会销毁 `PortholeEditorHost`，D6d-4 处理 | review S4 已记录 |

## 2. 每条变更的展开

### 2.1 世界平移 → 船对光柱

- **原来的设计**：`docs/design/egress.md` §5 的 `Δ = 玩家脚下 − 光柱落点`，把世界根加 `Δ`。
- **新的设计**：
  - 地形 rig 的 `viewpoint` 直接取**眼睛**，`eyeAboveGroundM = eye.y − floorY` ⇒ 接触点落在脚下；
  - 飞船水平位置用 `EgressPlacement.shipWorldForLandingPoint(anchor, 玩家脚下, yaw)` 反解 ⇒ 光柱落点 = 脚下；
  - 世界根保持原点，`originM` 不参与。
- **为什么改**：`PortholeSpace.followEye` 每帧把天球根写成"眼睛的绝对位置"。
  世界根一旦也有位移，脚本里所有"绝对坐标"就会与实际渲染差一个 `Δ`，而两处不在同一文件里，
  这类错最难查（review S3）。改写法后只有一处绝对坐标（天空跟眼），其余全相对于玩家。
- **影响**：`docs/design/egress.md` §5 增加"等价写法"注记；`EgressPlacement` 新增反解函数。
- **没覆盖的**：联机多人时每个人脚下不同，光柱只能对齐一个人（本轮单机）。

### 2.2 无舷窗的宇宙世界

- **原来的设计**：宇宙世界 = `Entity + PortalWorldComponent`，只能从舷窗里看到。
- **新的设计**：`createSurfaceWorld(eye)` 建同一套天空层（银河带球 / 星点 / 深空 / 天球根），
  但世界根是**普通实体**；`SharedUniverseWorld.apertureless = true`，休眠判定对它恒为"醒着"。
- **为什么**：天空层（星等、银河带朝向、地面穹顶）已经有唯一实现，重写一份必然漂移（I2）。
- **影响**：`PortholeSpace` 一个新入口 + 休眠判定一个分支；不影响舷窗路径（`apertureless` 默认 false）。
- **没覆盖的**：星尘（近处尘埃）不在地表挂载；其他行星 / 轨道环暂不投影到地表天空。

### 2.3 加载期循环光影

- **原来的设计**：`EgressPhase.EGRESSING` 注释写"0.8 s 遮罩"，但没有实现。
- **新的设计**：见 `docs/design/surface-world.md` §5。就绪判据是"地形首批块上屏 + 飞船加载完成"，
  不是定时器；超时 20 s 停止呼吸并留内容（不回舱）。
- **为什么**：负责人明确允许加载时间；用事件而不是 `delay()`（`modular-decoupling.mdc` §三）。
- **影响**：`SurfaceStage` 首帧流程、`SurfaceWorldRig` 每帧一步。
- **没覆盖的**：舱内侧遮罩（房间世界的光壳）D6d-4 做。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/surface-world.md` | 新建：装配方案、三条不变量、过渡流程、分片 |
| `docs/design/egress.md` | §5 增加"等价写法"注记与指针 |
| `docs/changes/README.md` | 追加本报告一行 |
| `docs/index/files.md` / `modules.md` | 新增文件与链路探针 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测：`SurfaceHandoverTest` / `EgressPlacement` 反解 | 见测试运行结果 | 未验证（本轮执行后回填） |
| 模拟器：`egress` 调试指令 → 地表截图 → 自动回舱 | 见截图与日志 | 未验证（本轮执行后回填） |

## 5. 未决问题

- `closeStage()` 的黑屏时长未知（首次调用），决定舱内侧遮罩的预算。
- 模拟器 Stage 原点与地板平面的关系未实测（本轮地面取 `y = 0`）。
- 回舱后飞行会话恢复（S4）没有实现，回舱后飞机会回到初始状态。
