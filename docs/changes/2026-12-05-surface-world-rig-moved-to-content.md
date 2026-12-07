# 修改报告：拆掉 `surface ↔ porthole` 环 —— 地表世界装配者从 `surface/adapter` 移到 `content`

- 日期：2026-12-05
- 触发：审查 R6（`docs/review/code-review-2026-12-05.md` §3.5 / §4.6）
- 影响面：设计（模块归属）· 代码（`surface/adapter` → `content`）· 分层规则（冻结边 → 硬禁止边）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 模块归属 | `surface/adapter/SurfaceWorldRig.kt`（3 591 行）住在渲染能力包里 | `content/SurfaceWorldRig.kt`，与 `SurfaceStage` / `UniverseStage` 同层 | 审查 R6：它是**装配者**（认识 avatar / egress / portal / tablet / porthole），不是"地表渲染能力" |
| 2 | 分层契约 | `surface → porthole`（1 文件）与 `surface → tablet`（1 文件）是**冻结债务** | 两条债务销账；改成**硬禁止边** `surface → porthole` / `surface → tablet` / `surface → content` | 债务只许减少；反方向回来就是环 |
| 3 | 分层契约 | `porthole → surface`（6 文件）因"与上一行构成环"冻结 | 退出债务表（正向依赖：舷窗消费地表渲染配方） | 环拆掉后，这条不是债务 |
| 4 | 测试锚点 | `SurfaceFrameStageOrderTest` 读 `surface/adapter/SurfaceWorldRig.kt` | 读 `content/SurfaceWorldRig.kt` | 文件搬家 |

## 2. 每条变更的展开

### 2.1 为什么是"搬家"而不是"抽端口接口"

修前实测（`LayeringRules` 的冻结债务表）：

```text
surface → porthole  files = { surface/adapter/SurfaceWorldRig.kt }
surface → tablet    files = { surface/adapter/SurfaceWorldRig.kt }
```

**同一个文件**同时造成两条越界。看它的 import 表：`avatar` / `egress` / `landing` /
`lighting` / `locomotion` / `portal` / `planet` / `celestial` / `surface` / `debug` / `tablet` /
`porthole` —— 这是"把整个 T3 世界装起来"的形状，构造方也只有 `content/SurfaceStage.kt`。

两条候选修法：

| 修法 | 代价 | 判定 |
| --- | --- | --- |
| 在 `surface/adapter` 里抽一个 18 方法的"地面天空宿主"接口，让 `PortholeSpace` 实现 | 为**单一实现**抽接口（违反"只为已出现的第二个实现抽接口"）；`PortholeSpace` 仍持有天空层 | ❌ |
| 把装配者移到顶层（`content/`） | 只改包名与 6 行 import；行为零变化 | ✅ |

选后者：组合根本来就允许依赖一切（`modular-decoupling`），把装配者放在顶层之后，
`surface` 退回"纯渲染能力"，`porthole` 只剩正向消费。

### 2.2 新增的三条硬禁止边

| 方向 | 为什么 |
| --- | --- |
| `surface → porthole` | 舷窗是地表渲染的下游消费者；反向回来就是环 |
| `surface → tablet` | 地表渲染不得认识表盘 / 平板状态（原唯一越界者已移出） |
| `surface → content` | `content` 现在装着 `SurfaceWorldRig`，反向依赖会立刻成环 |

这三条实测当前都是 **0 文件**，所以按硬规则登记（不留债务）。

### 2.3 代码改动细节

- `git mv` 后只改了一处包声明 `package com.spacetraveler.surface.adapter` → `package com.spacetraveler.content`，
  并补上 5 个原来靠"同包"可见的 import：`TerrainSurfaceRig` / `GroundShadowDisc` /
  `StageGroundSampler` / `SurfaceAmbientRig` / `DisabledHorizonShadowSource` / `HoverVehicleRig`。
- `content/SurfaceStage.kt` 删掉对 `surface.adapter.SurfaceWorldRig` 的 import（同包了）。
- 类名不变（`SurfaceWorldRig`），日志标签不变（仍是 `SpaceTraveler`），**产品行为逐位不变**。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/review/code-review-2026-12-05.md` | R6 标为已修复；新增 §4.6（判定过程 + 修前修后方向表 + 验证表）；§4.5 的规则计数改为 13 禁止 / 6 冻结；§3.5 环表把 `surface ↔ porthole` 标为已解开；路线图第 6 / 8 行更新 |
| `docs/changes/README.md` | 加一行索引 |
| `docs/design/egress.md` | 实现位置表：`surface/adapter/SurfaceWorldRig.kt` → `content/SurfaceWorldRig.kt` |
| `docs/design/generation-paths-inventory.md` | `SURF-11` 与文件清单里的路径改为 `content/SurfaceWorldRig` |
| `docs/index/files.md` / `docs/index/modules.md` | 该文件行从 `surface` 段移到 `content` 段（探针不变，补一句"为什么移动"）；模块链路里的路径同步 |
| `app/src/test/.../LayeringRules.kt` | 冻结边删 3 条（`surface→porthole` / `surface→tablet` / `porthole→surface`）、新增 3 条禁止边；KDoc 写明 R6 已拆 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过（补 import 后一次过） | 模拟器已验证 |
| `:app:testDebugUnitTest` 全量 | 579 套 / 5 464 例 / 0 失败；架构子集 12 例全绿 | 模拟器已验证 |
| 负向验证 | 临时给 `surface/CloudLayer.kt` 加 `import com.spacetraveler.porthole.PortholeSpace` → `禁止方向一条都不许出现` 红，打印"文件 + import 行 + 依据 R6"；还原后全绿 | 模拟器已验证 |
| T3 装配（模拟器日志） | `SURFACE-STAGE: 地表世界已装配` → `SURFACE-WORLD: 锚点已钉` / `太阳平行光 仰角=45.0° 强度=1999.9 可见=true` / `环境光已挂` / `形象已装配` / `飞船已落地` / `舱外门 配对=成立` | 模拟器已验证 |
| T3 图层读数 | `surface world` → 地形=on 块=63/63 穹顶=on 云=on 空气=on 飞船=on 光=on 环境光=on 指示器=on 遮罩=HIDDEN 就绪=true 太阳盘=开 | 模拟器已验证 |
| T3 地形 A/B | `surface world terrain off` 前后两帧：逐像素平均差 58.74，差异 > 8 占 81.76%（8×8 块最大 126.9，集中在地面区） | 模拟器已验证 |
| 天空层 A/B | `surface world dome off` 前后差 0.288 / 0.68% 像素（产品路径走 GPU 穹顶，`sky_dome` 只切 CPU 穹顶，属已知口径） | 模拟器已验证（差异存在但小） |
| 回舱 | `board` → `STAGE-OPEN[调试指令 → 舱内]: 平台接受`，帧与日志无异常 | 模拟器已验证 |
| 真机 | — | 未验证 |

## 5. 未决问题

1. **`PortholeSpace` 仍持有地面天空层**（R3）：`showSkyDome` / `showCloudDome` / `showSunDisk` /
   `setGroundSkyOrientation` / `setSkyLayerRadiusM` 的实体归它所有，所以 `SurfaceWorldRig`
   仍然**通过构造参数**拿 `PortholeSpace`（现在是 `content → porthole`，合规）。
   真正的收口是"天空层实体归 `surface`"，那是 R3 的活。
2. **`SurfaceWorldRig` 3 591 行没有拆**：本次只搬家。它的 16 段帧顺序已由
   `SurfaceFrameStageOrderTest` 锁住，内部拆分属 R1/R5。
3. **`porthole → surface` 不再有数量上限**：将来若出现"舷窗要求地表配合"的反向需求，
   会形成新环，只能靠代码审查发现（现有规则表拦不住"事实依赖"）。
