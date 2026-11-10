# 修改报告：恒星的放置方式、光晕朝向、抵达窗口与抵达动画

- 日期：2026-11-02
- 触发：负责人模拟器验收反馈（5 条），其中 1–4 是缺陷 / 需求修正，第 5 条是新增流程要求
- 影响面：需求 · 设计 · 代码（`star/`、`platform/`、`universe/`、`warp/`、`flight/`、`tablet/`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 恒星（及天体层）挂在 `skyRoot` 的**正前方固定偏移**上，随船头一起转，永远在视线前面 | 天体位置 = **天球上的固定方向**（世界系）经船姿态旋转后的方向 × 距离；转向时星划过舷窗并离开视口 | 负责人 2026-11-02 原话（见 §2.1） |
| 2 | 需求修正（通用经验） | 日冕 / 日珥平面相对恒星固定，侧看光晕被压成线（截图穿帮） | 法线 = `normalize(eye − center)`，每帧重算；面内自转绕该法线。**后续所有发光天体照此办理** | 同上（见 §2.2） |
| 3 | 需求修正 | 「速度距离匹配补偿」与「10 秒退出倒计时」混成一个按剩余时间重算的倒计时；且窗口依赖当前速度 → **减速这个动作本身把窗口关掉**，只剩归零瞬间能退出 | 拆成**两道门 + 一个闩住的 10 秒窗口**：目标就绪 → 还欠的飞行时间走完 → 开 10 秒窗口，**窗口内任意时刻拉杆即抵达** | 同上（见 §2.3） |
| 4 | 新增表现 | 抵达时没有任何过渡，窗外突然换成 14° 恒星 | 抵达那一帧起：目标恒星从 ~0.8° 光点用 1.4 s 缓出涨到满尺寸，同时 `AC` 幅频抖动 2 s | 同上（见 §2.4） |
| 5 | 新增流程 | 设计 / 需求改动只在对话里说 | 每次改动必须产出 `docs/changes/YYYY-MM-DD-<主题>.md`；规则落 `.cursor/rules/design-change-report.mdc` | 同上（见 §2.5） |
| 6 | 附带修正 | 窗口开着的等待期里，`FlightSession` 仍会升档、仍累加航程 → 等待中可能冲过头 + 目标被换掉 | `isWithinCaptureWindow` 期间冻结升档与航程累加 | §2.3 的必要条件（否则窗口等于没意义） |

## 2. 每条变更的展开

### 2.1 天体位置：从"挂在视线前"改成"钉在天球上"

**原来的设计**（失效）。
`PortholeSpace` 把光球 / 日冕 / 日珥摆在 `skyRoot` 的正前方固定偏移处，
而 `skyRoot` 的旋转跟着船头走（`SkyFlightRig` 的 `R = P · A⁻¹ · S`）。
两者的组合等于"天空中唯一一颗星永远贴在摄像机鼻子上"：船怎么转它都不动。

**新的设计**。
位置只由两样东西决定：**天体在天球上的固定方向**（世界系单位向量，由航程种子派生）
与**船姿态对应的天球朝向** `skyRotation`。

```
光球中心(Stage) = eye + rotateVector(skyRotation, starSkyDirection) × 距离 − skyRoot
```

- 两个纯函数入口：`star/StarLayerLayout.placementOf`（几何）与 `platform/QuatMath.rotateVector`（旋转）。
- 天球方向存在 `StarLayerEntities` 里，只在换星时重算；姿态每帧经 `applySkyOrientation` 更新 `skyRoot`。
- 舷窗外的可见性由几何自然决定（离开视锥就看不见），**没有任何"显示 / 隐藏"开关**。
- 星点球壳 `StarSphereMesh` 与恒星用**同一个方向**，所以"窗外那颗最亮的星"和星点是同一颗。

**为什么改**：负责人的话是判据 ——

> 当前恒星始终在飞船前面，这是不对的……飞船转向天体也一直在飞船前方视野不符合天体位置固定的物理常识。
> 需求提到的跃迁到达目的地落在某行星系恒星前面，是因为目标在前方……而不是将星体始终挂在视线前方。

**影响**：`universe/PortholeSpace.kt`、`star/adapter/StarLayer.kt`、`star/StarLayerLayout.kt`、
`platform/QuatMath.kt`、`platform/VectorBridge.kt`。旧的"每帧只更新动画、不动位置"假设被推翻，
位置改为每帧重算（纯算式，不分配对象）。

**没覆盖的**：行星 / 星系 impostor 已经跟着同一套天球方向摆（本来就按方向算），
但它们的**每帧重算**只在换目标时走；若将来行星也要求"划过舷窗"，需要把同一路径补齐。

### 2.2 发光面片：法线必须对齐"摄像机 → 面片中心"

**原来的设计**。日冕 / 日珥四边形的朝向由恒定偏移与恒定旋转给出，法线相对**恒星**固定。
结果是玩家侧看、或恒星滑到舷窗边缘时光晕退化成一条线（负责人截图即此）。

**新的设计**（定为通用经验，写进 `.cursor/skills/spatial-app-dev/SKILL.md` §五）：

| 项 | 规则 |
| --- | --- |
| 法线 | `normalize(eye − center)`，每帧 |
| 朝向 | `quatFromTo(Vector3(0,0,1), normal)` |
| 面内自转 | `billboardRotation × spinZ(角)` —— 绕法线转，法线不变 |
| 适用范围 | 光球外的所有发光面片（日冕、日珥、halo、后续任何发光体） |
| 不适用 | 真球（光球几何体），侧看自然收窄是正确的 |

**为什么不用平台 billboard / `lookAt`**：平台面片没有 `Billboard` 组件；
`lookAt` 在极点处上方向退化会突然翻转。显式的 `eye − center` 没有退化点。

**影响**：`star/adapter/StarLayer.kt` 的 `applyLayout` / `updateAnimation`，
调用方 `PortholeSpace` 每帧把 `eyeWorldM` 传下去。

**没覆盖的**：星点、星尘不做面片朝向（它们是点精灵 / 挂窗面坐标系），不适用于本条。

### 2.3 抵达窗口：补偿时间与 10 秒窗口拆开

**原来的设计**（缺陷）。

```
countdown = 剩余距离 ÷ 当前速度        // 每帧重算
isWithinCaptureWindow = countdown ≤ 10
```

`isWithinCaptureWindow` 依赖**当前速度**，而玩家的退出动作就是"拉杆减速"：
一减速，剩余时间立刻变大，窗口在同一次操作里关掉了。表现出来就是
**只有倒计时归零那一瞬间拉杆才算抵达**，其余时刻都是"落虚空"。

**新的设计**（`warp/WarpTransit.kt`，四段串行）：

| 段 | 状态 | 谁推进 | 玩家能做什么 |
| --- | --- | --- | --- |
| ① 自动对准 | `phase = ALIGNING`（0.6 s） | 时间 | 不能退出（`abort` 会取消，原地不动） |
| ② 升档并保持 | `phase = TRANSIT` | 档位机 | 可以退出（停虚空） |
| ③ 速度距离匹配补偿 | `awaitingDistanceMatch = true`，`matchingSecondsLeft = 剩余时间` | 剩余时间到 ≤ 0 | **还不能**被捕获（窗口未开） |
| ④ 10 秒退出窗口 | `exitWindowSecondsLeft = 10.0`，**闩住**，只按 dt 递减 | 真实时间 | **任意一帧拉杆 = 抵达**；到期按到站结算 |

- 门 1 `awaitingTargetLoad`：落点天体没装好时窗不开（沿用 2026-11-01 的 `gate_only`）。
- 门 2 `awaitingDistanceMatch`：还欠的飞行时间（"目标星体生成加载完毕**且**飞行时间满足
  当前速度和距离的计算"）。**可能为 0 s**（剩余已 ≤ 0 时当帧开窗）。
- 窗口一旦打开就不再重算，因此**减速不会把窗口关掉**；HUD 显示的是截止时间而不是生效时刻。
- `countdownSeconds` 保留为 `exitWindowSecondsLeft` 的只读视图（HUD / 日志不用改）。

**配套冻结**。`FlightSession` 在 `isWithinCaptureWindow` 期间不执行 `advanceTier`、
不累加 `travelledLightYears`：否则等待期里越界档会继续升档、目标被换掉，
窗口打开的那一刻目标已经不是原来那个。

**影响**：`warp/WarpTransit.kt`（状态机 + 两个 gate + `clearArrivalGates`）、
`flight/FlightSession.kt`（冻结）、`tablet/PortholeEditorHost.kt`（日志
`WARP-WAIT-BODIES` / `WARP-WAIT-MATCH` / `WARP-WINDOW-OPEN` / `WARP-WINDOW`）。

**没覆盖的**：HUD 上"正在调整跃迁速度…"的文案与进度条样式**未做视觉调整**，
只把状态接到现有文本位（`statusText`）。

### 2.4 抵达动画：目标天体扑面 + AC 抖动

**原来的设计**：抵达时窗外直接是 14° 的恒星，没有过渡。

**新的设计**：两件事同时开始，互为解说。

| 阶段 | 触发 | 表现 |
| --- | --- | --- |
| 等待期 | `preloadArrivalBodies` → `PortholeSpace.beginStarApproach()` | 目标恒星压到 `MIN_APPARENT_SCALE × 2 ≈ 0.06`（~0.8° 半角）：一颗远处的亮星 |
| 抵达那一帧 | `showArrivalOf` → `startStarArrivalZoom()` + `pendingArrivalShake` | 缩放 0.05 → 1.0，三次缓出，**1.4 s**；同时 `ShakeModel.Presets.WARP_EXIT`（幅度 A 0.12°、频率 C 3.6 Hz、2.0 s、快起 0.2 s / 慢收 0.9 s） |
| 结束 | — | 恒星满尺寸；视角由天球模型接管 |

**为什么这些参数**：

- 1.4 s ≈ 抖动 2 s：放大完成时抖动还在收尾，读起来是"同一次减速"；再短像瞬移，再长是干等。
- 抖动幅度必须**小**：同一时刻有一颗天体正涨到 14° 半角，抖大了只剩晕眩。
- 放大的是**缩放系数**而不是距离：位置由天球方向决定，改距离会把恒星推出窗外。

> ⚠️ **2026-11-02 阶段 E 已推翻这一条**：距离现在由 `StarApproach` 逐窗给出（`d_start → d_arrival`），
> 放大改成了真实逼近。见 [`2026-11-02-star-approach-distance.md`](2026-11-02-star-approach-distance.md)。
> 其余参数（1.4 s、三次缓出、起点 0.05）不变。

**影响**：`universe/PortholeSpace.kt`（`beginStarApproach` / `startStarArrivalZoom` /
`advanceStarArrivalZoom` / `setApparentScale`）、`star/adapter/StarLayer.kt`、`flight/ShakeModel.kt`、
`tablet/PortholeEditorHost.kt`。

**没覆盖的**：抵达**行星系时主角是行星**而不是中心恒星，行星的"扑面"还没接（同一接口，
需另定时机与缩放曲线）；星系 / 星系团层级同样未接。

### 2.5 流程：设计与需求改动必须出修改报告

**原来的设计**：改了什么只在对话里说，隔一天再回看时分不清"设计变了"还是"我记错了"。

**新的设计**：`.cursor/rules/design-change-report.mdc`（alwaysApply）。

- **触发**：用户提出 / 修正需求；设计文档里的行为、数值、交互、验收口径变了；
  新增或删除功能面、状态机、动画阶段。
- **不触发**：只修实现 bug、只改注释 / 重命名 / 重构。
- **位置**：`docs/changes/YYYY-MM-DD-<英文短横线主题>.md`，同一天多主题各写一份，不合并。
- **必填结构**：变更清单（原来 / 现在 / 依据）· 每条展开（原设计 / 新设计 / 为什么 / 影响 / 没覆盖的）·
  文档同步 · 验证（必须带 `模拟器已验证` / `真机已验证` / `未验证` 档位）· 未决问题。
- **同时**：同步 `docs/design/`、更新 `docs/changes/README.md` 一行索引、
  平台事实按 `shared-knowledge-base.mdc` 回写 `docs/knowledge-base\`。

**为什么**：负责人原话 ——「我需要知道你改了哪些需求和设计，避免需求和设计理解不同步。」

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/throttle-tiers-and-warp.md` | §3.3 缓冲时间改称"退出窗口长度"；§6.4 整节重写为四段 + 三道门表；§6.4.1 补门 2 与窗口内行为；§4.3 越过定义同步 |
| `docs/design/universe-visuals.md` | 新增 §6.11（天体贴天球）、§6.12（光晕正对摄像机，通用规则）、§6.13（抵达扑面动画） |
| `docs/design/flight-controls.md` | §6.5 三个配方 → 四个配方，新增 `AC` 跃迁退出与参数理由 |
| `docs/design/landing-and-terrain.md` | §6.5 预热窗口改称"10 秒退出窗口"；拍板记录新增第 7 条（抵达判定口径） |
| `.cursor/skills/spatial-app-dev/SKILL.md` | 新增「五、发光面片必须正对摄像机」；「不要做」新增"不许把天体挂在摄像机正前方" |
| `.cursor/rules/design-change-report.mdc` | 新建（本报告的产出规则） |
| `docs/changes/README.md` | 新建（报告索引与分工说明） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（全量 672 条） | 通过（`BUILD SUCCESSFUL`） | 已实测（JVM 单测） |
| `star/StarLayerLayoutTest` | 船转 90° 后方位跟着转、星方向不随船动、退化方向不产生 NaN | 已实测（JVM 单测） |
| `warp/WarpTransitTest` | 两道门 → 窗口闩住；窗口内拉杆抵达；窗口到期结算；补偿为 0 的边界 | 已实测（JVM 单测） |
| `flight/FlightSessionWarpTest` | 窗口期冻结升档与航程；抵达队列顺序 | 已实测（JVM 单测） |
| 模拟器观感（恒星随转向划过舷窗、光晕不再压扁、扑面动画） | **未做** | 未验证 |

> 单测通过只证明"算式与状态机自洽"，**不证明观感正确**。空间层截图也拿不到（KB C20），
> 必须在模拟器 / 真机上看一眼。这一条是下一轮必做项。

## 5. 未决问题

1. **抵达扑面的主角**：行星系抵达时窗外主角是行星，是否也做同一套缩放？缩放终点是否等于
   它的物理张角？（倾向：做，但曲线要比恒星更慢，且抖动幅度再降一档。）
2. **HUD 文案**：窗口期写"拉杆即抵达"还是"XX 秒内可退出"？两者意思一样，前者更可执行。
   需要负责人在模拟器上读一遍确认可读性。
3. **抖动只受渲染层影响**（`S` 矩阵），窗口期冻结档位是状态层 —— 这条界线必须保持，
   否则落点判定会被观感噪声污染。当前实现符合，后续改动不得打破。
4. 门 2 的 `matchingSecondsLeft` 与 HUD 的剩余时间目前是**同一个数**（剩余距离 ÷ 速度），
   会不会让玩家以为"还在飞"而不敢拉杆？需要在模拟器上按第三人称视角判断文案。
