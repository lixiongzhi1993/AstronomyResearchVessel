# 修改报告：跨带交叉淡化（T0/T1/T2 的层切换改成渐变）

- 日期：2026-11-18
- 触发：用户反馈（火星登陆录像 `.tmp-record/v2-landing.mp4`）第 2、3 条：
  「靠近时突然切换成球体模型」「飞行一段距离，球体模型表现突变一次」
- 影响面：设计（渲染分层）· 代码（`surface`、`surface/adapter`、`universe`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 天体细节按半角分带，**到角即整层换掉** | 层切换有 0.45 s 的**透明度斜坡**：旧层淡出、新层淡入，两层同帧共画 | 用户 2026-11-18「仔细地逐级加载」 |
| 2 | 实现 | `createSphereProxyMaterial()` = `BlendingMode.OPAQUE` | `BlendingMode.TRANSPARENT` + `setOpacity`，按天体逐条斜坡推进 | 同上（不透明混合下 alpha 被忽略） |
| 3 | 实现 | T2 CPU 窗面材质恒定满强度 | `SurfaceWindowMaterialSlot.setOpacity(alpha)`，进带后 0.45 s 淡入 | 同上 |
| 4 | 明确不做 | 计划给 T3 地形块也加 alpha | **放弃**：第二 `Custom Function` 节点会让整份材质从 bundle 静默消失（KB 06 §4.0.4.0） | 打包期三档对照实测 |
| 5 | 推翻旧决定 | 2026-11-13「**明确不做交叉淡入**」（`landing-and-terrain.md` §2.1 / ADR-0003 §2.3 / BUG-0071） | 改为"内容就绪门控 **+** 0.45 s 斜坡"，两者正交并存 | 用户 2026-11-18 指出切换仍可见 |

## 2. 每条变更的展开

### 2.1 跨带淡化（`CrossBandFade`）

- **原来的设计**：`SurfaceBandSpec` 只定义**分带边界**（T0→T1 12°、T1→T2 60°、T2→T3 85°，滞回 2°），
  每一带由不同模块独占绘制权。跨过边界的那一帧，旧层直接不可见、新层直接满强度。
  代码证据：`PortholeSpace.updatePlanetSphereProxies` 里 `setEntityVisible(entity, false)`、
  `PortholeEditorHost.advanceTerrainBand` 里 `space.setTerrainOwnedBody(...)` + `space.hideSurfaceView()`。
- **新的设计**：新增纯逻辑类 `surface/CrossBandFade`（时间斜坡，`rampSeconds = 0.45 s`、
  单帧步长上限 0.15 s、初始 alpha = 0）。组合根两侧各持一条斜坡：
  - T1 球面代理：每个天体一条（`PortholeSpace.planetProxyFades`），进带 0→1，被 T2/T3 接管后 1→0，
    淡到 0 才收起实体；
  - T2 CPU 窗面：整层一条（`PortholeSpace.surfaceViewFade`），贴图第一次真的显示后 0→1。
  角度**不参与** alpha 计算：滞回只管"换不换带"，斜坡只管"换得多快"。理由：角度斜坡会在边界附近
  随抖动来回闪，而时间是单调的。
- **为什么改**：层切换本身是设计如此（性能与精度决定），突变是**转场**缺失，不是分带错了。
- **影响**：
  - `surface/CrossBandFade.kt`（新增）+ `app/src/test/.../CrossBandFadeTest.kt`（新增，8 例）；
  - `surface/adapter/SphereProxyAdapter.kt`：混合模式改 TRANSPARENT、不写深度、不显式设剔除；
  - `surface/adapter/SurfaceViewAdapter.kt`：`SurfaceWindowMaterialSlot.setOpacity`；
  - `universe/PortholeSpace.kt`：`planetProxyFades` / `planetProxyMaterials`（世界级）/ `surfaceViewFade`，
    以及 `applyPlanetProxyFade`、`snapPlanetProxyFade`、`planetProxyFadeDeltaSeconds`、`surfaceFadeDeltaSeconds`。
- **没覆盖的**：**T2 的 GPU 窗面与 T3 地形块仍然硬切**。原因是平台限制（见 2.2），不是漏做。

### 2.2 为什么 T2(GPU) / T3 做不到渐变

- `ShaderGraphMaterial` 的 alpha 只能来自 `.usda` 里 `UnlitSurface.inputs:opacity` 的**常量**
  （KB 06 §4.0.4.2 第 8 条：连线实测不出图）；
- 想把它变成材质参数，唯一通道是再挂一个 `Custom Function` 节点 —— 实测会让**整份材质**
  从 bundle 里静默消失（KB 06 §4.0.4.0，三档对照）；
- 所以这两层（默认路径上正是它们在画）没有可变 alpha。要真正消除 T1→T2、T2→T3 的观感跳变，
  下一步只能做**外观对齐**：让顶点色球面、T2 GPU 窗面、T3 地形块用同一套色板 / 同一份云层与雾
  （见 `docs/changes/README.md` 里「地表外观对齐」后续条目），而不是靠透明度溶解。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §2.1 / §S1 | 「T1→T2 不做交叉淡入」→「层切换走 0.45 s 透明度斜坡」；门控保留，写成两条正交规则 |
| `docs/architecture/ADR-0003-...` §2.3 | 同上：补上斜坡，并写清它只能落在 `UnlitMaterial` 层 |
| `docs/knowledge-base/pico-emulator/06-api-surface.md` | 新增 §4.0.4.0：一份材质只能有一个 `Custom Function`；三档对照与查法 |
| `docs/knowledge-base/CHANGELOG.md` | 追加一行指向 §4.0.4.0 |
| `editor-asset/.../TerrainChunkScene.usda` | 材质段注释写明"试过、不可用、别再试"（**功能无变化**：opacity 仍是常量 1） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过 | 编译期 |
| `.\gradlew.bat :app:testDebugUnitTest --rerun-tasks` | 257 套 2 524 例 0 失败（含新增 `CrossBandFadeTest` 8 例） | JVM 已验证 |
| `python tools/index/build_index.py --check` | 退出码 0 | 仓库一致性 |
| 装包 + 启动（`emulator-5554`，`am start --ez ...OPEN_STAGE true`） | 启动正常，`DEBUG-CMD` 通道起在 `0.0.0.0:8766` | 模拟器已验证 |
| `planet 20 3`（火星，静止）→ 日志 | `BAND-FADE: 火星 球面代理 目标=淡入 起点=0.33 …` 紧接 `到达 alpha=1.00` ⇒ 斜坡**走完**、代理最终不透明 | 模拟器已验证（日志） |
| `planet 45 3` → 截图 `.tmp-shots/fade-t1-45deg.png` | 窗区（KB C72 矩形）亮面 66.4% / 暖色 95.4% ⇒ 火星圆面是**实心不透明**的，没有半透明鬼影 | 模拟器已验证（出图） |
| `planet 70 3`（GPU 窗面路径）→ 日志 | `BAND-FADE: T2 窗面 目标=淡入 起点=1.00 路径=GPU(无 alpha，直接满强度)` + `BAND-FADE: 火星 球面代理 目标=淡出` ⇒ 接管事件确实进入斜坡分支（GPU 那条路如实标成"无 alpha"） | 模拟器已验证（日志） |
| `surface gpu product off` + `planet 70 3`（CPU 路径）→ 日志 | `BAND-FADE: T2 窗面 目标=淡入 起点=0.17 路径=CPU(斜坡)` ⇒ CPU 窗面真的从中间 alpha 淡进来 | 模拟器已验证（日志） |
| 逼近途中细分 4→5 重建 → 日志 | `BAND-FADE: 火星 球面代理 重建 细分=4→5（斜坡沿用当前 alpha=1.00）` ⇒ 重建不再把 alpha 拍回 0 | 模拟器已验证（日志） |
| 0.45 s 斜坡的**观感**（是否有"鬼影"、快慢是否合适） | 需要一段进带录像由人看，本轮的判据只到"机制与终值正确" | 未验证 |

### 4.1 验证中发现并当场修掉的缺陷（同一轮引入、未出厂）

- 现象：逼近途中每次**细分换档重建**代理实体，alpha 被 `snapTo(0f)` 拍回 0 ⇒ 天体突然变半透明、再花 0.45 s 淡回来（一次暗闪，正是用户说的"表现突变"的同族现象）。
- 根因：`ensurePlanetProxyEntity` 的重建分支无条件 `fade.snapTo(0f)`。它防的是"新材质 opacity 初值 1 会闪一下满强度"，但用"归零"来防，代价是打断正在进行的斜坡。
- 修复：重建时把**斜坡当前 alpha** 直接写进新材质（在 `addChild` 之后、下一帧写之前），斜坡状态保留。日志判据：`重建 …（斜坡沿用当前 alpha=1.00）`。
- 为什么不留独立 bug 记录：该代码路径由本轮新建，从未出厂，且修复后判据已进日志；复发风险由日志与 `CrossBandFadeTest` 覆盖。

### 4.2 递录像时顺带量到的两条（未修，已记账）

1. **落点在夜面时整片近黑**，与用户报的「穿模看见黑色深空」视觉上无法区分：
   `land <高>` 会把太阳相位复位成「真实几何」，本次火星落点太阳·地法线 = −0.57（夜面），
   窗区 RGB 均值 (8, 8, 8) 级；`sun phase 35` 之后同一机位窗区均值升到 111、亮面 57.5%。
   ⇒ 录登陆必须显式给太阳相位，否则取证会误判成 BUG-0133 复发。
2. **贴地时地面被地球蓝的雾/天空压成冷色**：同一颗火星，T1 圆面 RGB (183, 113, 78)（锈红正确），
   贴地 6 m 窗区 RGB (98, 114, 133)、R−B = −35.5（偏蓝）。
   常量来源已定位在四处：`terrainChunk.glsl` 的 `TC_SKY_DAY`、`AtmosphereSky.DAY_SKY`、
   `planetSurface.glsl` / `planetSurfaceLite.glsl` 的 `sky` 分支 —— 全部写死地球蓝，
   没有接入 `SurfaceClimate`（火星档的色板）。
3. 附带一处读数口径不一致：`surface where` 的「离地」是**相对参考球面**（本次 −1661.9 m），
   `T3-DIAG` 的「离地」是**相对地形**（同一帧 6.00 m）。两个同名量、两种含义，
   按 `glossary.mdc` 应当改名（前者叫「相对参考球面高度」）。

## 5. 未决问题

- **T1 透明度在模拟器上的实际观感**（淡入是否"像鬼影"、0.45 s 是否偏慢）需要一次进带录像由人看；本轮判据只到"斜坡走完、终值 1.00、圆面实心"。
- T2 GPU / T3 的硬切要不要用"外观对齐"来消除？这是产品取舍（改色板成本 vs 改平台能力），需要拍板。
- 用户其余三条（云层层次、海岸线与地形立体感、着陆穿模）不在本次范围内，仍待处理。
- 本轮实测顺带确认：`planet <半角>` 摆位后**船仍在飞**（超巡航），细分会随角度变化反复换档；取证时先用 `lever 0` 冻结再摆位，否则日志里会出现一串重建。
