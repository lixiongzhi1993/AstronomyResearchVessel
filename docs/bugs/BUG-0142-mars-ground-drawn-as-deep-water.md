# BUG-0142：干天体的地面被画成深水，地形自阴影算对了画面却逐像素不变

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-19 |
| 最后更新 | 2026-12-13 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 2（2026-11-19 B1 验收现场发现；2026-12-13 v3 CDLOD 顶点色反照率复现） |
| 影响模块 | `surface`（T3 地形片元着色器 + v3 CDLOD 顶点着色器）、`editor-asset`（材质端口） |
| 回归锁 | `TerrainChunkShaderParamsTest.水面分支必须同时要求 hasLiquidWater` + 同类的端口映射三链断言；CDLOD 侧：`cdlodVertex.glsl` 的 `cdBiomeElevation(h, hasWater)` 干色板分支（无 `hasWater` 的写死 Earth 色板会被代码审查拦） |
| 相关文档 | [`docs/design/terrain-horizon-shadow.md`](../design/terrain-horizon-shadow.md) §4.4 / §7 B1；[`BUG-0124`](BUG-0124-silent-material-drop-on-shader-compile-failure.md)（同一轮踩到的静默丢材质） |

## 1. 现象（关键词优先，写用户原话）

> **本轮没有用户原话**：这是在验收「T3 地形自阴影（地平线图）」的 B1 判据时，
> 画面怎么都测不出变化而查出来的。

| 关键词 | 说明 |
| --- | --- |
| `地平线图算对了画面不变` | 探针证明阴影项 0↔1 正确，画面逐像素不动 |
| `horizon off` / `horizon 90` 截图差 0.14/255 | B1 的 A/B 差小于噪声 |
| `waterBranchFlag` / `DEBUG_LIGHT_FACTS == 2` | 探针输出 R 通道全 0 = 每个片元都走了水面分支 |
| `heightM < 0.0` / `tcShadeWater` / `waterFrac` / `mix(seabed, water, ...)` | 判水的那一行与不含阴影的混色式 |
| `地形高=-1667.9m` / `seaLevel=0.22` | 火星基准面远在 0 m 以下 |

**可观察的行为**：

- `land 100 3`（火星）+ `sun phase 30`，把 `horizon off`（阴影项恒 1）与 `horizon 90`（恒 0）
  各拍一张稳定帧求差：整屏平均差 **0.14/255**，受光地面**没有一个像素**变暗。
- 同一时刻的 `DEBUG_HORIZON_FACTS`（R = 阴影项 / G = 仰角 / B = 方位角）显示
  R 在 `horizon off` 时是 255、在 `horizon 90` 时是 0 —— **阴影项是正确的**。
- 火星地面颜色偏暗、偏蓝绿（水面混色的读感），与"赭红干地"的预期不符。

**不成立的行为**（用来排除误解）：

- 不是"贴图没绑上"：`T3-RIG: 地平线图已绑 贴图写入=108 次`，且 `DEBUG_HORIZON_FACTS`
  的 G 通道随太阳高度变化 ⇒ 采样与仰角都在跑。
- 不是"着色器没进 bundle"：`DEBUG_TERRAIN_MARK 1` 出 54 299 个洋红像素，
  证明材质与片元链路都是新的（且 bundle 体积正常，见 BUG-0124 的反例 423 880 B）。
- 不是"没光"：`DEBUG_LIGHT_FACTS` 1 档显示 `lambert ≈ 0.9`、`haze ≈ 0.11`，
  直射项占绝对多数，理论上阴影项 1→0 应让画面明显变暗。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator 6.2.1）；真机未验证 |
| 前置 | `--ez com.spacetraveler.extra.OPEN_STAGE true` 进 Stage；`panel hide` + `tablet hide`；`land 100 3`（火星）；`sun phase 30` |
| 步骤 | 1. `horizon off`，等 10 s 到稳定帧，连拍两张确认逐像素相同<br>2. `horizon 90`，等 10 s，再连拍两张<br>3. 两张 A/B 求差 |
| 触发概率 | 必现（火星 / 水星 / 金星这类基准面低于 0 m 的干天体都成立） |

## 3. 根因

**一句话**：`terrainChunk.glsl` 把「高度低于基准面」当成「有海」，于是干天体的整片可见地面
走了**不含地形自阴影**的水面分支。

- 根因（`editor-asset/.../terrainChunk.glsl` 的 `if (heightM < 0.0)`）：
  `heightM` 是「相对天体基准面」的高度，**不是**「相对海平面」的高度。
  火星的基准面（`height01 = 0.5`）落在 `heightM ≈ −1667.9 m`（实测 `T3-DIAG 地形高=-1667.9m`），
  而海平面 `seaLevel01 = 0.22` 对应 `heightM ≈ −0.56 × 振幅`。
  判据取 0 m ⇒ 视场内**每个**片元都满足 `heightM < 0`。
- 水面分支的代价：`lit = mix(seabed, water, mix(0.45, 0.97, waterFrac))`。
  `seabed` 是唯一乘了 `terrainShadow` 的那一项，深水时 `waterFrac → 1`，
  权重只剩 **3%** ⇒ 阴影项从 1 变 0，画面变化被压到千分之几，肉眼与截图都读不出。
- 为什么以前没发现：CPU 侧的 `SurfaceClimate.hasLiquidWater` **早就有**这个判据
  （`ARID/CLOUDED/AIRLESS` 都是 `false`），`BakedHorizonShadowSource` 也用它钳海床，
  只有片元的这一行没接上。而且水面分支在火星上"看起来还挺像地表"，不报错、不黑屏。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 材质新增端口 28（`inputs:Default_27`，`float`）`hasLiquidWater`，输出端口顺延到 `outputs:Default_28` | `editor-asset/.../Scenes/TerrainChunkScene.usda` |
| 2 | `terrainChunk(...)` 末尾新增形参 `float hasLiquidWater`，判水改成 `heightM < 0.0 && hasLiquidWater > 0.5` | `editor-asset/.../Assets/terrainChunk.glsl` |
| 3 | 参数数据类加 `hasLiquidWater: Boolean = true`，池子映射到 `CustomFunction_Default_27` | `surface/gpu/TerrainChunkShaderParams.kt`、`surface/adapter/TerrainMeshPool.kt` |
| 4 | 组合根按气候填值（`currentBody.climate.hasLiquidWater`） | `surface/adapter/TerrainSurfaceRig.kt` |
| 5 | 端口三链（GLSL 形参 / `.usda` 端口 / Kotlin 常量）同步到 28 个端口，并新增判水行为的源码锁 | `app/src/test/.../TerrainChunkShaderParamsTest.kt` |

**不变式**（修复后必须一直成立）：

> 片元走水面分支的充要条件是 `hasLiquidWater > 0.5 && heightM < 0.0`；
> 对 `SurfaceClimate.hasLiquidWater == false` 的天体，`terrainShadow` 必须
> 以 **100% 权重**作用在直射项上（不得被任何混色稀释）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `horizon off` vs `horizon 90`（火星 `land 20 3` / `sun phase 30`，稳定帧） | **433 614 个受光像素平均变暗 42.8%**，**变亮的像素 0 个**；整屏平均差 1.02/255、差异 >8 的像素占 6.09%，全部落在窗内地形带 | `模拟器已验证` |
| 同一对拍在修复前 | 整屏平均差 **0.14/255**，受光地面 0 像素变化 | `模拟器已验证` |
| 门槛算术 | 陆地分支 `lit = albedo × (0.30 + 0.70 × lambert × shadow)` ⇒ 阴影 1→0 应掉 40–55%（含 11% 雾）——实测 42.8% 与该式一致；水面分支只能掉 ≈1.7% ⇒ 数值本身就能区分两条分支 | `模拟器已验证` |
| JVM 端口锁 | `TerrainChunkShaderParamsTest` 4 例全过（含新加的水面判据锁） | `JVM 已验证` |
| 全量单测 | 2 614 例，1 例红 = `SurfaceViewPreviewTest` 光栅化 58.9 ms > 55 ms 粗筛上限（交接文档已记为构建/模拟器抢 CPU 的抖动，不属本轮改动） | `JVM 已验证（含 1 例已知抖动）` |

**未验证的部分**（不许省略）：

- **真机**：`未验证`。
- **真烘焙地平线图在 30° 太阳下的可见阴影**：`horizon bake` 用时 10.5–14.4 s、
  3 张贴图绑定、36 槽位全绑，但同一机位（`land 20 3`、`sun phase 30`）的截图与
  "常量 0"**逐像素相同**。两种解释未区分：（a）火星 4 km 邻域内的地平线仰角普遍低于 30°，
  本就无自阴影；（b）取样基 / 烘焙范围没覆盖到可见地面。**30° 太阳下不能证明烘焙图有效**，
  低太阳角（5°）的那次 A/B 因整屏重摆位（画面整体换掉）不可用，留给下一轮。
- **`sun phase` 之外的太阳方位**：本轮只走"常量仰角"这一条，B3（阴影随方位转）未测。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.gpu.*"
```

人工 / 日志判据（无法 JVM 化时）：

1. 重新打包前**必须**先删 `editor-asset/src/main/res3d/probe/.CacheData`
   （`MaterialCache` 的缓存键不含 GLSL 内容，见 BUG-0120 / BUG-0135）。
2. 装机后 `logcat -s SpaceTraveler | Select-String "T3-POOL|NO_ENTRY"`：
   无 `NO_ENTRY`、`T3-DIAG … 失败=0`。有 `NO_ENTRY` 说明材质被静默丢弃（BUG-0124）。
3. 火星上 `horizon off` → `horizon 90` 两张稳定帧求差：受光地面必须**单向变暗**
   （变亮的像素数必须为 0；出现双向变化就说明对比的不是同一条渲染路径）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"高度 < 0"不等于"有水"**。凡是拿基准面高度当下限的判据，都要问一句
   "这个 0 是谁的 0"。火星基准面在 −1667.9 m，任何"低于 0 就怎样"的写法都会把整颗星判错。
   正确做法是把"有没有液态水"当成**气候属性**传进来，而不是从高度反推。
2. **探针要能证伪"下游把效果吃掉了"**。这次之所以能定位，靠的是把式子拆成
   `lambert / haze / 分支标志 / 阴影项` 四个数分别打出来；
   只盯着"阴影项算得对不对"会一直得到"对"的答案。
3. **A/B 截图必须双向检查**。纯阴影只会让像素变暗；一旦出现大量"变亮"，
   说明两次拍的不是同一条路径（面板 / 平板 / 重摆位 / 材质回落），结论不能用。
   本轮就因为没做这一步，一度把 26.6/255 的"路径切换差"误当成阴影效果。
4. **调试指令有生效延迟**。`horizon …` 的绑定要等下一次位移阈值 / 一次烘焙，
   实测 4 s 内截图可能什么都没变；必须等到 `T3-RIG: 地平线图已绑` 出现再拍。
5. **改 GLSL 必须连缓存与端口三链一起动**。本轮两次"改了没效果"都不是代码逻辑问题，
   一次是 `MaterialCache` 旧产物，一次是 `.usda` 端口没同步（多一个端口就要重排 `reorder`）。

**如果只能留一句**：`heightM < 0` 判的是"低于基准面"，不是"有海"——
凡是从高度反推物理属性的判据，都要先问这个 0 是谁的 0。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-19 | 模拟器 | `land 100 3` + `sun phase 30`，切 `horizon off/90` | —（首次） | — |
| 2 | 2026-12-13 | 模拟器 | `land 100 3`（火星）+ `surface cdlod rig on`，舷窗内 CDLOD 顶点色反照率 | 上次只修了 `terrainChunk.glsl` 片元判水那一行，没把「`hasLiquidWater` 是着色器判水的必要条件」推广为**跨着色器**的结构约束；v3 CDLOD（2026-12-12 新建）的 `cdlodVertex.glsl` 反照率 `cdBiomeElevation` 写死 Earth 色板（深水→雪线），没有 climate 输入，重新踩了「从高度反推物理属性」的同一坑 | 路径从 v2 T3 片元（`terrainChunk.glsl`）换成 v3 CDLOD 顶点色反照率（`cdlodVertex.glsl`）；修法从「判水加 `hasLiquidWater` 条件」升级为「反照率按 `hasWater` 分海陆/干盆两套色板（干盆取 `PlanetAppearance.MARTIAN` 暖棕）」 |

## 9. 未决 / 边界

- 真烘焙图在低太阳角下是否真的产生可见山影：**未验证**（本轮 30° 太阳下画面与"无阴影"逐像素相同）。
- 水面分支本身仍不含 `terrainShadow`（设计文档 §4.3「水面反射里的自阴影」明确留作后续）。
  类地天体（`hasLiquidWater = true`）的海面阴影缺失仍是已知缺口，不在本条修复范围。
- 编号说明：`0140` / `0141` 未使用（无对应记录）；本条沿用修复时已写进源码注释的 `0142`，
  避免为了对齐编号去改 6 个文件的注释。
