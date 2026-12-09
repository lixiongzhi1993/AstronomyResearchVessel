# 沉浸式立方体星图（新 3D 星图）

- 日期：2026-12-03（2026-12-04 补实体层 / HUD 透明与朝向 / 手柄指向 / 分层体积雾与选中语义；
  同日补真实手柄接线、HUD 背景透明的实测结论，以及「背景改半透明黑灰背板」第三次修订；
  **2026-12-08 补 §10.1 手势与 HUD 的交接：食指触碰选中 / 单手抓握平移 / 双手拉伸挤压 /
  平移面板改轮盘，全部"已定口径、未实施"**）
- 状态：**领域层 / 手势 / 航点 / 航线 / 场景装配 / 3D 实体层 / 平板设置 / 调试通道 / 真实手柄
  已实施，模拟器已验证主体画面与 HUD 交互；HUD 面板贴图背景透明已按加法混合达成，
  "压暗背景"由面板后方一块半透明黑灰背板承担（观感未逐像素验证，见 §10）**
  —— 旧桌面沙盘星图保留为兜底，见 §12；实施状态与缺口见 §13。
- 需求来源：项目负责人 2026-12-03 口述第 1–11 条（原文见
  [`../changes/2026-12-03-immersive-star-map.md`](../changes/2026-12-03-immersive-star-map.md) §1）
- 相关：旧星图 [`starmap-linkage.md`](starmap-linkage.md) · 航线 [`autopilot.md`](autopilot.md) ·
  名词 [`../glossary.md`](../glossary.md) §12.4

> 本文写**现行设计与参数**。取舍与"从什么改到什么"写修改报告；未实现的实体层单独列在 §13，
> 不把"设计已定"说成"已经画出来了"。

---

## 1. 它是什么、不是什么

| 是 | 不是 |
| --- | --- |
| 一个 **2 m × 2 m × 2 m** 的立方体区域，玩家走进去用 | 不是桌面沙盘；没有桌子、底座、桌面雷达盘 |
| 立方体里是"当前天文结构内部"的下一层构图（微波背景 → 可见宇宙 → 星系团 → 星系 → 行星系 → 天体） | 不是一张固定的可观测宇宙星图 |
| 只有**平移 + 缩放**，禁用旋转 | 不是旧星图的手腕扭转 / 六自由度 |
| 被选中的结构外面有一圈 **21 cm** 的黄色边界（天文结构展开边界） | 边界不是"锁定环"，未选中时不显示 |
| 超出立方体的内容不显示 | 不是球面截面；旧星图按模型边界球裁，这里按六个平面裁 |

**为什么要有第二套**：旧沙盘星图是"站在桌边看"，交互依赖注视 / 准星 / 桌面；新星图要求
"走进宇宙"，同时保留旧星图作为资源缺失 / 初始化失败时的兜底。

---

## 2. 三层结构（依赖只能向下）

```
表现层   ImmersiveStarMapRig（已实施）
            ↓ 只读
场景装配 ImmersiveSceneBuilder / ImmersiveChartScene（纯数据）
            ↓ 只读
领域层   ImmersiveChartSession / Geometry / Gesture / Route / Waypoint / Fog / HUD
```

| 层 | 文件 | 规则 |
| --- | --- | --- |
| 领域 | `starmap/immersive/*.kt` | **禁止** `import com.pico.spatial.*`；全部可在 JVM 单测 |
| 场景 | `ImmersiveChartScene.kt` | 把状态翻译成"这一帧画什么"；纯数据，不建网格 |
| 实体 | `starmap/immersive/adapter/` | 唯一碰 SDK 的地方；组合根按 `ImmersiveChartMode` 选它或旧 `StarMapRig` |

**依赖方向**：实体层可以读场景层与领域层；领域层不认识实体层，也不认识平板设置。

---

## 3. 几何与参数

### 3.1 坐标

- 全部是**立方体本地坐标**：原点在立方体中心，+X 右、+Y 上、**−Z 面向玩家**，单位米。
- 与 Stage 坐标只差一个平移（立方体中心放在 Stage 的哪个点），由适配层负责。
- 不旋转：没有任何"星图朝向"状态。转视觉 = 转玩家，不转星图。

### 3.2 三条可调参数

| 参数 | 代码 | 默认 | 约束 |
| --- | --- | --- | --- |
| 立方体边长 | `cubeEdgeM` | **2.0 m** | `> 1.0 m`；工程上限 8 m（防误输入） |
| 天文结构展开边界半径 | `boundaryRadiusM` | **0.21 m** | `> squeezeDistanceM` 且 `< 1.0 m`，同时 `< cubeEdgeM / 2` |
| 双手挤压坍缩进程 | `squeezeDistanceM` | **0.10 m** | `> 0.05 m` 且 `< boundaryRadiusM` |

派生值：

```
markedStructureRadiusM = boundaryRadiusM − 0.01 m      // 被选中结构的半径
minExpandedRadiusM     = cubeEdgeM / 2                  // 刚展开时填满立方体
softMaxExpandedRadiusM  = minExpandedRadiusM × 6        // 软上限
maxExpandedRadiusM      = softMaxExpandedRadiusM × 1.06 // 硬上限（橡皮筋区）
```

**为什么默认是半径 20 cm 而不是直径 20 cm**：需求第 2 条写"微波背景球壳默认半径 20 cm"，
第 8 条写"被选中结构半径 = 边界半径 − 1 cm"；边界默认 21 cm ⇒ 被选中半径正好 20 cm。
需求第 3 条出现的"直径 20 cm"按笔误处理（若按直径 20 cm，则与第 2、8 条相差一倍）。
**负责人 2026-12-03 已确认：20 cm 指半径**，第 3 条的"直径"是笔误。

### 3.3 球体与立方体的碰撞

半径 `r` 的球心逐轴夹到 `[-E/2 + r, +E/2 − r]`（`clampCenterToCube`）。
拖动被选中的结构时，球心夹取；拖整张星图时，平移量按"选中半径"留边。
边界圈半径比结构半径大 1 cm，所以结构贴边时圈也不会穿出立方体。

`clipPointToCube` 只用于单点裁剪；线段 / 网格的裁剪由实体层按同一组六个平面做
（`ImmersiveChartScene.clipCubeEdgeM` 是唯一真值）。

---

## 4. 状态机

### 4.1 三个稳定相位

| 相位 | 画面 | 可做的操作 |
| --- | --- | --- |
| `SHELL` | 微波背景球壳（半径 20 cm），没有边界圈 | 抓球壳选中 / 抓空白拖动整图 |
| `SELECTED` | 父层构图 + 被选中的结构 + 黄色边界圈 + 菜单 | 拖动结构 / 双手拉伸展开 / 菜单按钮 |
| `EXPANDED` | 被展开结构内部的下一层构图，填满立方体 | 平移 / 缩放 / 挤压坍缩 |

过渡（`EXPAND` / `COLLAPSE` / `ALIGN` / `RESET`）**不是**相位，存在 `state.transition` 里；
`effectivePose` 每帧插值，`advance(dt)` 推进。展开 1.2 s、坍缩 0.35 s、对齐 / 重置 0.6 s，
全部 `smoothstep`，起止速度为 0。

### 4.2 姿态栈

展开时把父层 `ImmersivePose` 压进 `ArrayDeque`；坍缩时弹出，**回到展开前那一层的构图**
（包括当时的缩放与平移）。没有栈就会"每坍缩一次把父层重置一遍"。

### 4.3 选中 / 取消

- 只能选中 `state.itemTier` 这一层（展开后是内容层的**下一级**）。
- 选中是瞬时的：结构半径立刻变成 `markedStructureRadiusM`，圈出现。
- 取消选中回到父层构图；如果父层是壳，就回 `SHELL`。
- 抓空白拖整图会**先立刻取消选中**，再叠加平移量（需求第 2 条）。

### 4.4 展开 / 坍缩

- 展开条件：`SELECTED` + 没有过渡 + `structure.canExpand`（有内部，且 `expandable`）。
- 展开目标：结构中心 → 立方体中心，半径 → `cubeEdgeM / 2`，整个内容层同步放大。
- 坍缩条件：`EXPANDED` + 栈非空；目标 = 父层构图 + 当前结构被边界圈住。
- 无详细数据且未开虚拟天体（`expandable = false`）：展开按钮置灰，拉伸只允许 5% 橡皮筋，
  松手回弹（需求第 11 条）。

### 4.5 挤压与回弹（需求第 3 条）

在 `EXPANDED` 且已经到 `minExpandedRadiusM` 时，继续向内挤：

- 累加 `squeezeProgressM`（本帧双手间距减少量）；
- `≥ squeezeDistanceM` ⇒ **立刻** `collapse()`（快速收缩）；
- 松手时 `< squeezeDistanceM` ⇒ 回弹到 `minExpandedRadiusM`；
- 拉伸超过 `maxExpandedRadiusM` ⇒ 松手回弹到 `maxExpandedRadiusM`；
- 拉伸**永远不会**跳到下一级（软上限 6×，硬上限 6.36×）。

---

## 5. 手势

`ImmersiveGesture` 是纯函数，输入只有位置 / 握持，不产生任何旋转：

| 手势 | 输出 | 死区 | 每帧上限 |
| --- | --- | --- | --- |
| 单手握持 | `panM`（平移） | 0.5 mm | 无（夹进立方体） |
| 双手拉伸 / 挤压 | `scaleFactor` + `spanDeltaM` | 1% 倍率 | `[0.5, 2.0]` |

- 双手缩放用**中点**做平移、**间距比**做倍率；滚转 / 俯仰分量全部不读。
- 挤压进程只读 `spanDeltaM < 0` 的部分，拉伸不产生负进程。
- 平移夹取上限 = `cubeEdge/2 − markedStructureRadiusM`，保证星图中心还在立方体内。

---

## 6. 层级阶梯与结构

`ImmersiveTier`：

```
COSMIC_MICROWAVE_BACKGROUND → OBSERVABLE_UNIVERSE → GALAXY_CLUSTER
  → GALAXY → PLANETARY_SYSTEM → CELESTIAL_BODY
```

- `hasInterior`：天体是终点（没有内部），所以天体层没有"展开"按钮。
- 内容层 = `container?.tier?.child ?: CMB`；可点选层 = 内容层的 `child ?: 内容层`。
- 适配层把星表 / 程序化宇宙翻译成 `ImmersiveStructure`（id、层级、名字、中心、半径、光谱、
  是否可展开、坐标读数）。领域层不认识 `ChartCatalog`。

---

## 7. 体积雾

`ImmersiveFog` 按**当前容器结构的光谱**给雾配色：

```
主色 = blackbodySrgb(spectrumKelvin)          // 有光谱
基色 = 该层兜底色                              // 没有光谱
雾   = 0.70 × 主色 + 0.30 × 基色
内浓 = 雾 + 白 × 0.22
外淡 = 雾 × 0.65 向黑
```

- 可观测宇宙层没有单一结构光谱，基色固定为**紫色**（需求第 3 条）。
- 浓度按层：CMB 0.35 / 可见宇宙 0.90 / 星系团 0.75 / 星系 0.60 / 行星系 0.35 / 天体 0.20。
- **选中目标的自带雾**：被选中的结构在光圈内另起一团**同层级、同光谱**的雾，
  由 `ImmersiveSceneSelection.fog` 描述；`fitInside = true` 让它按 0.72 缩放收敛，
  保证雾片不探出光圈（需求第 2 条"所有目标都刚好被圈在选中光圈内"）。
- **星系群层的二维贴片**：该层除光点外还画最多 48 片二维星系贴片
  （`ImmersiveLayerSprites`，黑体光谱染色 + 随机自转角），用于"雾里能看出是星系"。
- 配色是 sRGB 显示编码，不是线性：星图材质关掉了色调映射。
- **雾片带星云结构（2026-12-06，需求 3b）**：`StarMapFogSprite.argbNebula` 把天图那套
  `SkyNebula` 噪声**切**进体积雾的公告板贴图 —— 同一份域扭曲噪声，换一个观察切片就是
  雾里的明暗层次，而不是"一块均匀的彩色雾"。雾的**整体浓度与配色**仍由上面那套光谱规则
  决定，星云只改雾片内部的低频结构 ⇒ 两者不打架：结构归噪声，颜色归光谱。
- **焦点星的四道衍射芒（2026-12-06）**：`StarMapStarGlareSprite` 生成 4 道
  Fraunhofer 衍射十字 + 中心光晕（`64 × 64`），叠在雾里的亮星光点上。为什么是 4 道：
  真空里点光源经有限孔径（这里取星图的方形面板/窥孔比例）成像是十字，不是米字也不是
  圆形光斑；十字长度随亮度分档，避免所有星都一样亮。

### 7.1 微波背景球壳的显隐（2026-12-04 补）

球壳是一个**面**：站在外面是一颗球，放大到一定程度就等于站进了球里，
这时再画球面只会把内部的雾 / 光点 / 下一层结构整块挡住。所以：

| 时刻 | 不透明度 | 判据 |
| --- | --- | --- |
| 壳态（`SHELL`，半径 = 家位 20 cm） | 1.00 | 背景本身就是这颗球 |
| 选中微波背景、家位 | 1.00（球面底色 0.92） | `selectionRadiusM = markedStructureRadiusM` |
| 选中微波背景后放大 | 线性淡出到 0 | 半径从家位涨到 `家位 × 1.10`（选中缩放的限位 ≈ `边界 × 1.05`） |
| 展开过渡 | 目标放大进度 0.55 起淡出，1.0 时完全不见 | 加载阶段（进度 0）球壳必须还在，否则画面是空的 |
| 展开完成（`EXPANDED`） | 不画 | 内容已经是下层的雾与光点 |

- 口径唯一实现：`ImmersiveShellVisibility`（纯函数）；渲染层只读
  `ImmersiveSceneShell.opacity` / `ImmersiveSceneSelection.ballOpacity`。
- 低于 `HIDDEN_EPSILON = 0.06` 时**整块 `showOrHide(false)`**，不依赖低 alpha 的混合结果
  （平台的 `TRANSPARENT` 在 alpha≈0 时不一定完全透明，见 BUG-0262）。
- 只有微波背景会淡出：天体 / 星系 / 行星系的选中球是实体模型，放大时不该消失。

#### 实体口径（2026-12-04 补，BUG-0264）

| 时刻 | 画哪个实体 | 不得出现 |
| --- | --- | --- |
| `SHELL` | `ImmersiveShell`（`ImmersiveChartMesh` 壳网格 + Planck 贴图） | — |
| 选中微波背景 | `ImmersiveCmbBall`（单位球 + Planck 贴图，底色 0.92 再乘显隐系数） | `ImmersiveSelectionBall` / `ImmersiveShell` |
| 选中天体 | `ImmersiveSelectionBall`（单位球 + 纯色，**不带贴图**） | `ImmersiveCmbBall` |
| 有光点的层（`EXPANDED`） | `ImmersiveDots`（+ 该层雾） | 任何球壳 / 选中球 |
| 没有光点的层 | 光点实体必须被**摘除**（不是只隐藏） | 可见的 `ImmersiveDots` |

- 微波背景球与天体球拆成两个实体、两份材质：`setBaseColorTexture` 只能绑不能解绑，
  同一材质先画过微波背景再画天体，橙色花纹会留在天体球上（BUG-0264 §3 根因 B）。
- 任何"这一层不再需要"的实体都按「先 `showOrHide(false)` → 再从**它自己的父节点**摘除」处理；
  父节点写错时 `removeChild` 不报错也不生效，实体就成了永远可见的孤儿（BUG-0264）。

---

## 8. 航点与飞船标志

### 8.1 航点草稿

- 点击菜单「创建航点」→ 黄色小球（`ImmersiveWaypointDraft`），扳机拖动。
- 高于行星系层级的结构：**只能贴结构表面**（球面投影）。
- 行星系 / 天体：立方体内自由拖动；离天体表面 ≤ **3 cm** 自动吸附到球面。
- 松开拖拽后按钮变「确定航点」；确认后小球变绿，按钮切回「创建航点」。
- 微波背景**不能**创建航点（需求第 10 条明确排除）。

### 8.2 飞船标志

- 飞船落在某颗天体上时，`ImmersiveShipInput.onBodyId` 指向它。
- 天体**没被选中**：标志与表示它的小球重合（球心）。
- 天体**被选中**：标志贴到球面经纬度（`ImmersiveShipOnBody.markerPosition`），
  放大过程中跟着走；取消选中后缩回球心。
- 经纬度约定：纬度 0 = 赤道、+π/2 = 北极（+Y）；经度 0 = +Z、+π/2 = +X。

---

## 9. 航线

### 9.1 数据

`ImmersiveRoute` 只读镜像：`stops`（按飞行顺序）、`currentIndex`、`inTransit`。
它**不**发起跃迁、**不**改 `FlightSession`；真正的航线执行在 `autopilot` / `warp`。

### 9.2 站点状态

| 状态 | 画法 | 跃迁中 |
| --- | --- | --- |
| `VISITED` | 灰色 | 灰色 |
| `CURRENT` | 飞船标志 | 红色 |
| `NEXT` | 绿色圆圈 | **红色** |
| `PENDING` | 绿色光点 | 绿色 |

### 9.3 弓形排版

`ImmersiveRouteLayout` 把站点按飞行顺序**蛇形**排：第 0 站左、第 1 站右、第 2 站回左……
相邻站点用虚线连接，纵向始终向下推进。半宽 0.06 m、行距 0.045 m（0.5 m 宽的面板能放 6–7 站）。
这是**示意排版**，不是地理投影；真实位置在 `ImmersiveRouteStop.positionM`。

### 9.4 删除规则

- 默认「删除航点」置灰；选中某站后可点。
- **正在跃迁的目标站不能删**（要求先退出跃迁）；其它站可以删。
- 删除后前后站重新连线；删空后游标回到 `START_INDEX`、退出跃迁。
- 「清除航线」= `ImmersiveRoute.cleared()`，同时由组合根停止跃迁。

---

## 10. 立方体外 HUD（需求第 9 条）

- 玩家在立方体**外面**、距某个竖直面 ≤ **1.0 m**、投影落在面内（外扩 0.10 m 余量）时出现。
- 位置 = 该面中心 + 外法线 × **5 cm**（指**倾斜后离面最近的那条边**，面板中心被推到
  5 cm + 半高 × sin30° ≈ 12 cm），高度固定在该面的水平中线，横向与玩家对齐
  （夹到"面板整个落在面内"的范围）。
- 面中心 = 立方体中心高度；四个竖直面 `FRONT / BACK / RIGHT / LEFT`，
  法线朝外，右轴 = 玩家面对该面时的右手方向。
- **朝向（2026-12-04 第二次修订）**：面板先"水平朝向面外"（竖直、字正），再绕该面的右轴
  **固定朝立方体外平面倒 30°**：法线 = 面外法线 × cos30° + 面向上 × sin30°。
  **顶边靠近立方体外平面、底边靠近玩家**（负责人原话）；不再跟眼位上下侧翻。
  BUG-0261 的"面板被看成一条缝"由"中心高度跟眼睛"解决，与倾角方向无关。
- **尺寸（2026-12-04 第二次修订）**：面板整体缩到原来的 **2/3**（宽 0.28 m、高 0.187 m），
  贴图沿用 640×512，字号与控件几何按面板宽高比同比缩小。
- **面数（需求第 11 条）**：HUD 只在**四个竖直面**出现；顶面 / 底面永远没有 HUD。
  立方体本身可以放在水平面上，也可以贴墙固定（`PlacementForm.EITHER`）。
- **背景全透明（2026-12-04 修订，当日第二次改通路）**：贴图只有边框 / 标签页 / 按钮 / 文字，
  空白处 alpha = 0，目标形态是星图（体积雾、光点、天体）从面板后面直接透出来。
  材质走 **`BlendingMode.ADD`（加法混合）**：`TRANSPARENT` 实测把 alpha=0 的像素画成
  **不透明黑**（整块暗板），`MASKED` 的贴图 alpha 在运行时等价于全 1（阈值 0.35 与 0.99
  结果一致，只有 1.01 才整块消失）。加法混合**不读 alpha**：贴图纯黑底加 0 光 = 不改变背景。
  代价是贴图里的非纯黑部分会被直接加到背景上，所以按钮填充压到近黑
  （`rgb(12,9,3)`，背后只抬亮约 4%）。
  **实现状态：已达成（模拟器已验证）**。取证用 `chart hud blink on` 把两种状态压进同一次连拍：
  状态切换 **0.70%** 像素变化、同状态 **0.00%**、面板框内 **86%** 像素与无面板时逐字节相同、
  Δ 亮度 100% 为正。见 BUG-0262 §5.2 与 KB C94。
  **仍未做**：软边 / 渐隐（加法混合没有 alpha），要软边只能走 `ShaderGraphMaterial`。
- **背景是半透明黑灰背板（2026-12-04 第三次修订，负责人口径）**：负责人「星图的 hud 背景色
  由透明改为半透明黑灰色」之后，"压暗背景"这件事不再由贴图承担，而是面板法线**后方 1.5 mm**
  的一块圆角矩形**独立实体**（`ImmersiveHudBackdrop`，`ImmersiveChartMesh.hudBackdrop`）：

  | 项 | 值 | 为什么 |
  | --- | --- | --- |
  | 顶点色 RGB | `(0.09, 0.10, 0.11)` 近黑中性灰偏冷 | 纯黑读成"脏玻璃"，留一点灰能看出是一层灰玻璃 |
  | 顶点 alpha | **0.62** | 背景压到约四成亮度，琥珀字可读；> 0.8 会把星图挡成暗板，< 0.45 亮雾上读不清 |
  | 后退距离 | 1.5 mm | 共面会争深度、文字边缘闪；> 5 mm 斜看像浮一块板 |
  | 混合 / 深度 | `TRANSPARENT`、`setDepthWrite(false)`、不写色调映射 | 薄片写深度会把后面的星图遮成黑块 |

  为什么必须是**独立实体**而不是"把面板贴图填上深色"：面板贴图走 `ADD`，深色像素只会把背景
  **加亮**；而材质级 `setOpacity` 的覆盖度在这条通路上生效，所以只能靠一块没有贴图的几何片。
  **颜色必须走顶点色**：无贴图的 `UnlitMaterial` 实测忽略 `setBaseColor`，整片按白画
  （第一次实现成了灰白玻璃，面板区整片提亮）。`chart status` 有 `背板实体=` 回读；
  背板与面板同生共死（`chart hud panel on|off` / 闪烁取证一起走）。
  **实现状态：已实现；"半透明黑灰"的观感未逐像素验证**（模拟器截图拿不到空间层，KB C20）。
  **调试口**：`chart hud panel on|off` 只切面板本体（光标、悬停、命中都不动），
  `chart status` 回读 `面板实体=`；A/B 必须先做 A/A（必须 0 像素）再比。
- **手柄指向**：射线与面板平面求交，落点驱动两个独立小片——**光标**（1.2 cm 琥珀点，
  加法混合）与**悬停高光**（命中标签页 / 按钮时垫一层淡琥珀，1.08 倍外扩）。
  两者都只写变换、不重光栅化（一次 `TextureResource.create` 要 0.8–0.9 s，KB C50）。
- 两页标签（2026-12-04 起三页）：`星图设置`（平移面板 + 自动回正缩放条 + 星图对齐 / 重置星图）、
  `航线编辑`（清除航线 / 删除航点 + 弓形图）、`搜索`（模糊搜索天文结构 → 行列表 → 「查看」）。
- **平移面板**：十字四键（上 / 下 / 左 / 右），方向以当前 HUD 附着的立方体面为参照；
  底层写的是 `ImmersiveChartSession.dragChartBy()`，与手柄拖动同一条领域写路径。
- **自动回正缩放条**：上滑放大、下滑缩小；滑动中按拇指位移的**增量**改星图缩放，
  松手后拇指回到中央但**不撤回**已经应用的缩放。缩放**不会**因为到限位自动跳到下一层
  （需求第 3 条"不自动进入星系团尺度"）。
- **搜索页「查看」**：`ImmersiveChartSession.focusOn(hit)` —— 跳到目标的上级尺度、
  把目标平移／缩放到立方体中心、选中它，并在选中光圈里加载出来。
- 「星图对齐」：当前结构回到最小展开状态，几何中心与立方体中心重合。
- 「重置星图」：回到初始微波背景球在立方体中心对齐的状态（清栈、清选中）。
- 「删除航点」可用性由 `ImmersiveHud.canDeleteSelectedStop` 判；选中航点的信息
  （层级 / 名称 / 坐标）在左下角。
- 导航飞行中整块 HUD 只读：`interactionEnabled = !navigating && transition == null`。
- **实现形态（负责人 2026-12-03 确认）**：**3D 贴片**——面板内容自己光栅化成一张纹理，
  贴在公告板四边形上；不走平台面板注册。理由：位姿要严格是"离面 5 cm、水平中线、
  与玩家横向对齐"，注册面板会把这套位姿交给平台机制去摆。

### 10.1 手势与 HUD 的交接（2026-12-08 需求重提，未实施）

**用户原话**：

> 「星图手指食指触碰天文结构时需要触发选中，选中天文结构，双手在星图区域内任意位置同时抓握
> 可以做拉伸/挤压操作，详细描述见沉浸式星图的需求/设计，单手在星图区域内抓握拖动星图平移的
> 交互逻辑也需要补上，同样参考沉浸式星图的需求/设计」
>
> 「问题2.星图的 hud 屏幕无法交互，需要检查并修复，星图 HUD 上的星图平移小面板改为轮盘，
> 不再受限于"上下左右"4 个独立按钮导致的只能同时单方向移动问题」

#### 10.1.1 领域层已有、缺的是"输入源"

| 能力 | 领域层 | 现状 |
| --- | --- | --- |
| 单手抓握拖动平移 | `ImmersiveGesture.resolve` → `panM` → `dragEmptySpaceBy` / `dragGrabbedSelectionBy` | ✅ 已实现（§5） |
| 双手抓握拉伸 / 挤压 | 同上（中点平移 + 间距倍率 + `spanDeltaM`） | ✅ 已实现（§5） |
| 抓空白先取消选中 | `dragEmptySpaceBy` | ✅ 已实现（§4.3） |
| **食指触碰选中结构** | — | ❌ 未实现：现在只有"抓球 → 选中"这一条，且 `applyGesture` 的输入来自 `ControllerRaySource.currentHandPoses()`（**手柄手**的腕位姿），不是手部关节的食指指尖 |
| HUD 点击 | `clickHud()` / `ImmersiveHudPointer.hit` | ⚠️ 只接受**手柄射线**（`localRayOf` 的 `debugRay` 或 `lastRealPointerRay`），没有眼球 / 头显 / 手部捏合 |

⇒ 所以"星图 HUD 无法交互"不是 HUD 面板本身的问题，而是**指向源只有一条，且那条源在
手部追踪模式下不存在**（2026-12-08 真机实测）。

#### 10.1.1b 官方给我们留了什么（2026-12-08 补，先读再动手）

星图手势这件事官方有现成积木，不要自己从零造（来源：
[KB 06 §1–§3](../knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md) +
官方语料 `spatial-sdk_interaction_spatial-gesture.md`）：

| 官方能力 | 接口 | 语义 | 星图里怎么用 |
| --- | --- | --- | --- |
| 眼手协同点击 | `detectSpatialTapGesture` → `SpatialTapValue`（`kind = GazePinch`） | 注视选中 + 捏合确认 | **HUD 三页的按钮 / 标签 / 行** |
| 近场指尖戳 | 同上（`kind = Poke`） | 食指指尖触碰 | **点选天文结构**（近场，配合实体化结构） |
| 双手缩放 | `detectSpatialScaleGesture` → `scaleValue`（增量） | 双手捏合靠近 / 拉开 | 拉伸 / 挤压的**平台等价物** |
| 双手平移 + 旋转 + 缩放 | `detectSpatialTransformGesture` → `dragAmount` / `scaleValue` / `rotation`（**单手只给平移增量**） | 双手捏合 | 与我们 `ImmersiveGesture` 语义最接近的一条 |
| 单手拖动 | `detectSpatialDragGesture` → `dragAmount` | 捏住并移动 | 单手平移的**平台等价物** |

**两条必须写的边界**：

1. 官方检测器要求实体挂 `InteractableComponent` + `CollisionComponent`，且**一个
   `pointerInput` 只能放一个手势**（同文件明确：多个 `detectSpatial*` 会互相消费）。
   星图内容层是一个大 `containerRoot`，把"拖整图"和"点结构"放在两个 `pointerInput` 里，
   用 `targetedToEntity` 分流。
2. 官方 `dragAmount` 是**像素增量**（`Offset3D`，需 `convertPxToMeter`），
   而我们领域层的 `panM` / `spanDeltaM` 是**米**。接的时候必须换算，
   不能把像素当米喂进去（同类坑：[BUG-0300](../../docs/bugs/BUG-0300-spatial-tap-view-pixel-unit.md)）。

**取舍（建议，未拍板）**：优先接官方 `Scale` / `Transform`，把 `ImmersiveGesture` 降级为
"官方不给的语义"的实现者（挤压坍缩进程 `squeezeProgressM`、以及模拟器 / 手部追踪缺失时的注入路径）。
理由：官方检测器已被系统校准过、按 `InteractionKind` 分源、且与系统手势避让协议一致；
自建路径唯一的优势是"能读握拳"，而握拳只对**抓握**必要，对**缩放**不必要。

#### 10.1.2 三条交互的口径

| 交互 | 判据 | 与现有实现的关系 |
| --- | --- | --- |
| **食指触碰选中** | 食指指尖（`HandPose` 的 `indexTip`）到结构球心距离 ≤ `半径 + 指尖半径(0.012 m)`，**且该手未握拳**；或用平台的 `Poke`（`kind = POKE` 的 `SpatialTapValue.targetEntity` = 结构实体） | 新增；不改变"抓球 = 拖整图但保留选中"（§4.3），触碰只是更轻的选中。**优先用平台的 `Poke`**：它就是官方定义的近场指尖触碰，`targetEntity` 直接给结构，不必自算 |
| **单手抓握平移** | 区域内任意位置握拳并移动 → 平移（已有 `panM`） | 输入源从"手柄腕位姿"换到"手部关节掌心"（抓握自建，见 `grab-interaction.md` §2.1 / §1.4）；也可用官方 `detectSpatialDragGesture` 的 `dragAmount`（换算像素→米） |
| **双手抓握拉伸 / 挤压** | **区域内任意位置**两只手同时握拳 ⇒ 间距比 = 缩放、间距减少量 = 挤压进程；**不要求抓住某个结构** | 平台对应能力是 `detectSpatialScaleGesture` / `detectSpatialTransformGesture`（双手捏合）；两者都可以，**同一时刻只准用一条**（不许平台缩放 + 自建缩放同时写 `scaleFactor`） |

#### 10.1.3 平移面板改轮盘

| 项 | 旧（十字四键） | 新（模拟轮盘） |
| --- | --- | --- |
| 形态 | 上 / 下 / 左 / 右 4 个独立按钮 | 一个圆盘：按下点相对圆心的**方向 + 半径** |
| 输出 | 每按一次 = 一格固定位移 | `panM` 速度 = `方向 × (半径/半径上限) × V_MAX`，逐帧连续 |
| 斜向 | 只有单轴（同时按两个做不到） | 任意方向（半径与方向都连续） |
| 死区 | 无 | 圆心死区 15% 半径（手抖不漂） |
| 写路径 | `dragChartBy()` | **同一条** `dragChartBy()`（不改领域层） |

> 数值（`V_MAX`、死区、半径上限）实施时按面板实际尺寸标定并写进本节；先定"连续、可斜向、
> 有死区"三条，避免又回到离散按钮。

#### 10.1.4 顺带必须修的一处

`PortholeEditorHost.advanceStarMap` 里，沉浸星图的 `frame(...)`（它同时负责**指向 / 悬停 / 命中**）
被 `if (reprojectDue)` 包住 ⇒ 指向点按"重投影节拍"刷新（稳态 ~4 Hz、跃迁途中硬下限 1 Hz），
与同文件注释承诺的"指向点必须每帧跟手"矛盾。拆分方式：**重投影**按节拍，
**指向 + 悬停 + 光标**每帧。见 [BUG-0314](../../docs/bugs/BUG-0314-immersive-chart-hud-not-interactable.md)。

#### 10.1.5 HUD 点击必须走平台眼手协同（2026-12-08 补）

`clickHud()` 现在只认 `localRayOf()` 给的射线（调试注入或手柄），这是"星图 HUD 无法交互"的
第一根根因。按官方口径（`interaction-standard.md` §2.4）：

| 动作 | 应走的路 |
| --- | --- |
| 面板按钮 / 标签页 / 搜索行 | **平台 `detectSpatialTapGesture`**（`kind ∈ {GazePinch, DirectPinch, Poke}`）→ `SpatialTapValue.targetEntity` 命中 HUD 实体 → 用**换算成米**的 `position` 求 `u,v` → `performHudAction` |
| 光标 / 悬停高亮 | 我们自算（平台不给 hover 细节），**每帧**刷新，只做反馈 |
| 调试通道 | `chart ray` + `chart click` 保留（模拟器唯一路径），但与产品路径**分开记日志**，避免把调试绿灯当成功能可用 |

> 面板是**一块贴图四边形**（§10 末），所以行 / 按钮的区分只能靠 `uv`。这意味着
> "看着这一行点到下一行"这类误差会全部落在我们这边 —— 与
> [BUG-0307](../../docs/bugs/BUG-0307-hud4-tap-lands-one-row-low.md) 同源，验收时应一并做
> "看着第 N 个按钮 → 动的是第 N 个"的判据。

---

## 11. 场景装配

`ImmersiveSceneBuilder.build(state, structures, viewerM, route, waypointDraft, ship)` 输出
`ImmersiveChartScene`：

| 字段 | 谁读 |
| --- | --- |
| `shell` | 壳态 / 展开前的背景球 |
| `panM` | 内容层整体平移（只动内容，不动立方体棱与 HUD） |
| `selection` | 选中结构 + 边界圈 + 选中体积雾 + 正对玩家的朝向 + 菜单按钮 |
| `dots` | 当前内容层的光点（不含被选中的那个） |
| `layerSprites` | 星系群尺度下的二维星系贴片（光谱染色 + 随机自转） |
| `fog` | 体积雾配色与浓度 |
| `hud` | 立方体外 HUD 位姿；`null` = 隐藏（顶面 / 底面永远 `null`） |
| `route` / `routeNodes3D` | 弓形平面图 + 立方体里的三维站点 |
| `waypointDraft` | 黄色小球 |
| `ship` | 飞船标志（含是否贴在天体上） |
| `clipCubeEdgeM` | 实体层做六面裁剪 |
| `containerScale` / `selectionScale` | 归一化内容层的整体缩放 |
| `interactionEnabled` | 导航中 / 过渡中禁用操作 |

**壳与选中不重复画**：只有"没有展开、也没有选中"时 `shell` 才非空；选中之后同一颗球由
`selection` 画。

**内容根与框架根分开（2026-12-04）**：实体层有两层根——`rigRoot` 下挂**立方体棱（角标）**
与 **HUD**，`contentRoot` 下挂光点 / 雾 / 选中光圈 / 选中雾 / 贴片 / 航线 / 飞船标志。
每帧只给 `contentRoot` 写一次 `panM`，于是"平移星图"只挪内容，棱与 HUD 钉在立方体框架上。

**选中雾夹在光圈内**：选中目标自带的体积雾按 `fitInside`（缩放 0.72）收敛，
保证雾片中心 + 半宽永远落在选中光圈半径以内（`(0.93 + 0.40) × 0.72 = 0.958 < 1.0`）。

---

## 12. 两套星图与兜底

`ImmersiveChartMode`：

| 模式 | 含义 |
| --- | --- |
| `IMMERSIVE` | 新的沉浸式立方体星图（默认） |
| `TABLETOP` | 旧的桌面沙盘星图（兜底） |

- 模式持久化在平板设置（键 `immersive.mode`）。
- 组合根按模式选实体层；**禁止**在渲染循环里写 `if (immersive)`。
- 新星图初始化失败（资产 / 实体建立异常）时由组合根调 `fallBackToTabletop()`，
  旧星图原样接管。
- 当前默认走 `IMMERSIVE`（`ImmersiveChartSettings.mode` 的默认值），旧桌面沙盘保留为兜底；
  模式在**装配期求值一次**（`immersiveChartActive`），**不允许**每帧读设置或写 `if (immersive)`；
  `starmap` 指令只作用于旧沙盘，`chart` 指令只作用于新星图，两套不互相冒充
  —— 模式不对时 `chart` 返回明确拒绝文案而不是静默排队。

---

## 13. 实施状态（2026-12-04 更新）

| 项 | 状态 | 证据 |
| --- | --- | --- |
| 参数 / 几何 / 状态机 / 手势 / 雾 / 航点 / 航线 / HUD 模型 | ✅ 已实施 | `starmap/immersive/` 纯领域文件 |
| 纯三角网格图元（立方体棱、边界圈、公告板片、虚线、光点球） | ✅ 已实施 | `ImmersiveMeshGeometry.kt` + 12 例单测 |
| 场景装配 | ✅ 已实施 | `ImmersiveChartScene.kt` + 12 例单测 |
| 平板设置（三参数 + 模式） | ✅ 已实施 | `settings/ImmersiveChartSettings.kt` + `SettingsAppScreen` |
| JVM 回归 | ✅ 通过 | `:app:testDebugUnitTest --tests "…immersive.*"`，**181 例 0 失败**（2026-12-04） |
| MeshModel 转换（纯网格 → SDK 资源） | ✅ 已实施 | `adapter/ImmersiveChartMesh.kt` |
| 3D 实体层（棱 / 壳 / 光点 / 雾 / 圈 / 菜单 / HUD / 光标 / 航线） | ✅ 已实施 | `adapter/ImmersiveStarMapRig.kt`（实体数见 `chart status`） |
| 组合根按模式分支 + 失败回退桌面沙盘 | ✅ 已实施（2026-12-05 改读设置，见 [BUG-0280](../bugs/BUG-0280-immersive-chart-mode-setting-ignored.md)） | `PortholeEditorHost.immersiveChartActive` + `ImmersiveStarMapHost.rigReady` |
| 手柄**指向**（射线 → HUD 光标 / 悬停 / 命中） | ✅ 已实施 | `ImmersiveHudPointer` + 12 例单测；实体层只写变换 |
| 手柄**扳机点击** HUD 按钮 | ✅ 已实施（模拟器只验证路径） | `consumeTriggerClick()` → `hudHitUnderPointer()` 仲裁 → `clickHudFromTrigger()`；未落在面板上时把点击留给四面板 HUD |
| 手柄**握持手势**（拖动 / 双手缩放 / 挤压） | ✅ 已实施（模拟器只验证路径） | `ImmersiveGrabRouter`（选中结构 vs 空处的纯几何判定）+ `ImmersiveGestureTracker`（开局锁目标、松手一次 `endGrip`）+ 19 例单测；握持期间四面板 HUD 让出抓取 |
| HUD 面板单独显隐（取证口） | ✅ 已实施 | `chart hud panel on\|off` → `ImmersiveStarMapRig.setHudPanelHidden`；光标 / 悬停 / 命中不动 |
| HUD 半透明黑灰背板（面板后方 1.5 mm，顶点色 alpha 0.62） | ✅ 已实施（观感未验证） | `ImmersiveStarMapRig.buildHudBackdrop` / `ImmersiveChartMesh.hudBackdrop`；`chart status` 回读 `背板实体=`；与面板同生共死（闪烁取证一起走） |
| 立方体角标（8 个顶点各 3 段 5 cm 线段，不再画 12 条整棱） | ✅ 已实施 | `ImmersiveMeshGeometry.cubeCornerBrackets` |
| 内容根与框架根分离（平移只动内容） | ✅ 已实施 | `ImmersiveStarMapRig.contentRoot` + `chart pan` 回执 |
| 选中体积雾夹在光圈内 / 星系群二维贴片 | ✅ 已实施 | `ImmersiveSceneFog.fitInside` / `ImmersiveLayerSprites` + 3 例单测 |
| HUD 三标签（设置 / 航线 / 搜索） + 平移面板 + 自动回正缩放条 | ✅ 已实施 | `ImmersiveHudTab` / `ImmersiveHudLayout` + 单测 |
| 立方体可放地面或贴墙（`PlacementForm.EITHER`） | ✅ 已实施 | `PlacementSolver` + `chart place` |
| 立方体六面裁剪的 GPU 实现 | ⚠️ 用逐图元裁剪 | 纯函数 `clipToCube` 已有；未做片元级裁剪 |
| 模拟器画面验证 | ✅ 主体已验，含 HUD 透明 | 壳 / 展开光点 / 边界圈 / 雾 / HUD 倾角 / 光标与点击回执；**面板背景透明已达成**（`ADD` + 逐帧闪烁取证：状态切换 0.70%、同状态 0.00%、框内 86% 逐字节相同，BUG-0262 §5.2）；**微波背景球出图已验**（`chart select id cmb` vs SHELL 同机位差 1.53%、单一圆形簇 506×322 px、Δ 亮度 +27.6、球区暖色 55.2% → 60.3%、平均色 (155,102,73) → (165,118,84)） |
| 真机验证 | ❌ 未验证 | 无设备；手势与扳机一次都没在真机上跑过 |

**剩余缺口（按优先级）**：

1. ~~**HUD 面板背景透明**~~：已按 `ADD` 加色通路达成（BUG-0262 §5.2）；
   ~~**半透明**~~ 已由面板后方独立背板承担（§10 第三次修订，整片均匀 alpha 0.62）。
   剩下的是**软边 / 渐隐**——加法混合没有 alpha，要做只能走 `ShaderGraphMaterial`（`gpu-dual-path.mdc`）。
2. 真机取证：HUD 字形在亮背景上的可读性（`ADD` 会把背景提亮）、眼高与倾角、握持手感、扳机点击。
3. 巡航 / 跃迁期间 HUD 与星图的禁用已由 `interactionEnabled` 覆盖，但**没有真机手势验证**。


---

## 14. 单测索引

| 测试 | 锁什么 |
| --- | --- |
| `ImmersiveChartParamsTest` | 三条约束、sanitize、派生半径、可调区间 |
| `ImmersiveGeometryTest` | 立方体夹取、经纬度往返、边界圈朝向、HUD 贴面 |
| `ImmersiveChartSessionTest` | 选中 / 展开 / 坍缩 / 挤压 / 回弹 / 对齐 / 重置 / 导航门 |
| `ImmersiveGestureTest` | 单手平移、双手倍率、挤压进程、死区、每帧上限 |
| `ImmersiveWaypointTest` | 草稿生命周期、表面吸附、层级限制、飞船贴天体 |
| `ImmersiveRouteTest` | 站点状态、删除规则、弓形排版、跃迁红段 |
| `ImmersiveFogTest` | 光谱混色、紫色基色、浓度 |
| `ImmersiveMeshGeometryTest` | 棱线不出立方体、圈在正对平面、虚线段数、球面半径、退化输入 |
| `ImmersiveChartSceneTest` | 壳 / 选中 / 光点 / 雾 / 菜单 / 飞船 / HUD / 航线 / 导航门 |
