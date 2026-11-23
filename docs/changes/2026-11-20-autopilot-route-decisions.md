# 修改报告：自动驾驶四项拍板 + 四条录像现象判定

- 日期：2026-11-20
- 触发：用户 2026-11-20 指令「先分析四条录像现象，确认是否为 bug？然后制定自动驾驶模块的开发方案；如有疑问及时提出」
- 影响面：需求（状态推进） · 设计（模块方案，未落代码） · 缺陷库（新增 3 条记录）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 拍板 · 航线存储 | 待定（文件 vs 内存） | **内存对象为唯一真相 + 手写行文本导出**；不引入 JSON/序列化依赖 | 用户 2026-11-20 选择；工程内无任何序列化依赖（已查 `app/build.gradle.kts`） |
| 2 | 拍板 · 降落位置 | 待定（经纬度 vs 方位） | **纬度 / 经度**，与 `land` 指令同口径；方位向量只作内部派生量 | 用户选择；DEM / 地形 / 太阳高度全按经纬度取（`PlaceAtSurface`、`EarthSkin.directionOfLatitudeLongitudeDeg`） |
| 3 | 拍板 · 手操冲突 | 待定（退出 vs 告警） | **立即退出并交还控制**（`MANUAL_OVERRIDE`），HUD 提示 | 用户选择；`modular-decoupling.mdc` §三「单一所有者」 |
| 4 | 拍板 · 路线规划 | 待定（复用分级下潜 vs 独立规划） | **复用分级下潜 + 航点，薄封装** | 用户选择；`WarpApproachPlanner` / 航点降档已有实测节拍 |
| 5 | 现象判定 | 四条现象「待查」 | 1 条 bug（云多边形）、1 条 bug（换带黑屏）、1 条非 bug（角径）、1 条混合（瞬移 + 连续进入缺口），另有 1 条取证通道缺陷 | 见 §2.2；新记录 [BUG-0156](../bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) / [BUG-0157](../bugs/BUG-0157-surface-handover-black-frame.md) / [BUG-0158](../bugs/BUG-0158-surface-gpu-debug-modes-silent.md) |
| 6 | 设计（新，未落代码） | 无自动驾驶设计 | 新增一级包 `com.spacetraveler.autopilot`（契约 / 纯控制器 / 观测 / 适配），接线点唯一 = `FlightSession` 的输入装饰链 | [`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc)；先例 `approachAdjustedInput` |

## 2. 每条变更的展开

### 2.1 四项拍板的落地含义

| 拍板项 | 代码上的后果 |
| --- | --- |
| 内存 + 手写文本 | `RoutePlan` 是普通 data class；导出/导入写成 `toLines()/fromLines()` 纯函数（可 JVM 测），**不加依赖、不加版本号迁移** |
| 经纬度 | `RouteTarget` 的落点字段是 `latitudeDeg: Double? / longitudeDeg: Double?`，`null` = 用天体默认落点；**必须**用 `terrainField.contactHeightM` 做接触面补偿后再算悬停高度 |
| 手操退出 | 控制器每帧读手柄输入，越过死区 ⇒ 状态转 `MANUAL_OVERRIDE` 并**停止写** `FlightInput`；重新接管要显式请求（不允许"松手自动恢复"） |
| 复用分级下潜 | 航段内不新算路径：目标 → `WarpTargeting` 锁定 → 航点降档（既有 5 s 节拍）→ `WarpApproachPlanner` 减速到站 → `DESCENT` |

### 2.2 四条现象的判定（摘要，细节在缺陷记录）

| # | 现象 | 判定 | 记录 |
| --- | --- | --- | --- |
| 1 | 云是规则多边形 | **是 bug**：`puffMask` 半径 0.60–0.95 > 半格 0.5 且不跨格插值（跨格一阶跳变实测 1.0）；T1 代理顶点色是第二条同源路径 | [BUG-0156](../bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) |
| 2 | 地球角径先大后小 | **不是 bug**：脚本先发 `planet 20` 再发 `planet 12`，`planet` 按 `d = R/sinθ` 反解并瞬移，改小半角就是把船往外挪 | 本条只记在报告 |
| 3 | 大气层无过渡 / 16 s 硬切 | 现象本身是 `land 250000 2` **瞬移**；底下有两个真缺口：T1→T2 硬切无交叉淡入、T3 在地球只在 **h ≤ ≈87 m** 可用（40 km 视距 ÷ 1.2 余量反解），且**没有连续进入控制器** | 本条只记在报告（第二条属设计缺口，见 §5） |
| 4 | 黑屏 → 蓝屏 → 出现在水面 | **是 bug**：先卸后装，淡出 0.45 s < 上传 0.8–0.9 s，中间露天空；新图同帧硬贴 ⇒ 饱和蓝 | [BUG-0157](../bugs/BUG-0157-surface-handover-black-frame.md) |
| 附 | `surface gpu debug 2/8/11/12` 说明与画面不符 | **是通道缺陷**：只有 1/4 有输出，其余与 0 档逐像素相同 | [BUG-0158](../bugs/BUG-0158-surface-gpu-debug-modes-silent.md) |

### 2.3 自动驾驶模块方案（设计，未落代码）

```
autopilot/
  RoutePlan.kt            航线 / 航段 / 目标 / 落点（纯数据，可手写文本导出）
  ShipObservation.kt      输入契约：位置·速度·姿态·剩余距离·高度·表面带（本单位类型）
  AutopilotController.kt  纯逻辑：observe + dt → AutopilotCommand（不 import com.pico.spatial.*）
  AutopilotTelemetry.kt   只读状态：日志 / HUD
  adapter/AutopilotInputAdapter.kt   Command → FlightInput
```

状态机：

```
IDLE → PLANNING → ALIGN → WARP → APPROACH → DESCENT → LEVEL → LANDING → SETTLED
                              ↘ HOLD / ABORT / MANUAL_OVERRIDE / SKIP_LEG
```

接线点**只有一处**（与 `approachAdjustedInput` 同层）：

```kotlin
FlightDynamics.step(current, autopilotAdjustedInput(approachAdjustedInput(inputState.snapshot())), deltaSeconds)
```

阶段划分：P0 契约 + 纯控制器 + JVM 曲线测试 → P1 系内全自动 `20° → 5 m`（替代手发 6 条 `land`）
→ P2 多目标航线（含跃迁段）→ P3 调试入口 `auto <航线>` → P4 失败策略 / HUD / 导出。

### 2.4 没覆盖的

- **没写一行实现代码**，没建包、没写数据类。本轮只到"方案 + 拍板"。
- 失败策略（跳过 / 停机 / 等待确认）、气巨是否可降落、是否支持"飞到某高度不落地" 三项**未定**
  （已作为问题提出，用户尚未回答）。
- P1 会撞上 T3 的 87 m 门槛，是否放宽 40 km 视距上限需要另立 ADR；本轮不给结论。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加 3 行（BUG-0156/0157/0158） |
| [`requirements/notes-2026-11-20.md`](../requirements/notes-2026-11-20.md) | §「未实现的设想」①–④ 改为已拍板（记最终选择与理由） |
| [`requirements/index.md`](../requirements/index.md) | 自动驾驶那行状态由「已决定未做」改为「已设计（未实现），四项已拍板」 |
| [`changes/2026-11-20-autopilot-route-requirement.md`](2026-11-20-autopilot-route-requirement.md) | §2.4 待拍板表加一行指针（已拍板，见本报告） |
| [`changes/README.md`](README.md) | 加一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 7 档 GPU 取证 A/B（截图 + 像素差） | 1/4 生效、2/8/11/12 无输出 | `模拟器已验证` |
| `surface gpu status` / `surface where` / `BAND-FADE` 日志 | 60 km 处 T2 激活（半角 82.15°、地距 60 334.9 m）、代理淡出斜坡 0.45 s | `模拟器已验证` |
| 云密度跨格跳变复算 | 最大一阶跳变 1.0 | 已核实（源码 + 数值） |
| 自动驾驶方案 | 未实现、未验证 | **未验证** |

**未验证的部分**：云多边形的**画面**归因（哪一层是主因）；黑帧在 GPU 窗面路径下是否仍存在；
四项拍板后的控制器行为（P0 才验）。

## 5. 未决问题

1. 三项用户问题未答：航线失败策略 / 气巨可降落性 / 是否要"只到高度不落地"的航段类型。
2. T3 的 87 m 门槛是否随自动驾驶一起放宽（40 km → 60–80 km）：ADR 级，需实测视距与深度精度。
3. 云连续场改造会改变云的**形态风格**（更糊），需与用户确认风格取舍。
