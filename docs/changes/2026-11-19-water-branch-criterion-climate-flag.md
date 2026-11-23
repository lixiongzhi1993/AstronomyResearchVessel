# 修改报告：水面分支的判据从「高度 < 0」改成「气候有液态水」

- 日期：2026-11-19
- 触发：用户在选项中选择 `climate_flag`（原选项是改判据 / 改基准面 / 两者都不改）；
  直接起因是 B1 验收时发现地形自阴影算对了但画面不变（[BUG-0142](../bugs/BUG-0142-mars-ground-drawn-as-deep-water.md)）
- 影响面：设计（[`terrain-horizon-shadow.md`](../design/terrain-horizon-shadow.md) §4.1 / §4.3）·
  代码（`editor-asset` 材质与 GLSL、`surface/gpu`、`surface/adapter`、`climate` 读侧）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 实现约定（升格为设计） | 片元用 `heightM < 0.0` 判"这一像素是海" | 必须**同时**满足 `hasLiquidWater > 0.5 && heightM < 0.0` | 用户选择 `climate_flag` |
| 2 | 材质端口 | 27 个输入 / 输出 `outputs:Default_27` | 28 个输入（新增 `float inputs:Default_27 = hasLiquidWater`）/ 输出顺延 `outputs:Default_28` | 本报告 §2.2 |
| 3 | 气候语义固化 | `SurfaceClimate.hasLiquidWater` 只被 CPU 侧（海床钳制、色板）使用 | 同一字段同时决定 GPU 走不走水面分支 —— **一个判据两处同源** | 本报告 §2.1 |
| 4 | 验收口径 | 地形自阴影 B1 只看"阴影项 1→0 画面是否变暗" | 额外要求"变亮像素数 = 0"，并要求干天体的地形带必须以**100% 权重**受 `terrainShadow` | BUG-0142 §5 |

## 2. 每条变更的展开

### 2.1 为什么不能从高度反推"有没有海"

- **原来的设计**：`terrainChunk.glsl` 里 `if (heightM < 0.0) { 水面分支 }`。
  隐含假设是"0 m 就是海平面"。
- **新的设计**：海陆分界由**气候**决定。`SurfaceClimate.hasLiquidWater` 已经是既有字段
  （`TEMPERATE` / `CLOUDED` 为 `true`，`ARID` / `AIRLESS` 为 `false`），
  片元只接收它的 0/1 形态；`heightM < 0` 退化成"水面分支内部的海床深度判据"。
- **为什么改**：
  - 火星的基准面（`height01 = 0.5`）落在 `heightM ≈ −1667.9 m`，海平面 `seaLevel01 = 0.22`
    对应的是更负的高度。用 0 m 判水 ⇒ 视场内每个片元都判成深海。
  - 水面分支不含 `terrainShadow`（设计文档 §4.3 早就写明"水面反射里的自阴影后续单独接"）。
    于是阴影项从 1 变 0，画面只差千分之几 —— 阴影功能"算了但看不见"。
  - `hasLiquidWater` 是**物理属性**，`heightM` 是**几何相对量**。用几何量反推物理属性，
    只要天体的基准面定义一变就会再次出错（这次是火星，下次可能是任何非地球天体）。
- **影响**：火星 / 水星 / 月球 / 金星等地表配色回到陆地分支（锈红 / 灰）；
  类地天体（地球、有液态水的行星）行为不变。
- **没覆盖的**：类地天体海面上的 `terrainShadow` 仍然缺失（水面分支不含自阴影，
  这是 §4.3 明确留作后续的缺口），本轮不动。

### 2.2 端口为什么是 27 号、输出为什么顺延

- **原来的设计**：B1 之前 T3 材质有 27 个输入端口（21 号是白昼天空色，22/23 是地平线图的东西轴，
  24–26 是三张地平线图的连线端口）。
- **新的设计**：新增 `float inputs:Default_27`，输出从 `outputs:Default_27` 改成 `outputs:Default_28`。
- **为什么改**：港口必须先追加在**末尾**——端口下标与 `terrainChunk()` 的形参顺序强绑定，
  插在中间会让所有既有参数错位。24–26 是**连线端口**（不吃参数表），所以下一个可用的参数位是 27。
- **影响**：`.usda` 的 `reorder properties`、GLSL 形参、`TerrainMeshPool` 常量三处必须同序改；
  B1 之前就出现过"改了 GLSL 没改 reorder ⇒ 参数写了没效果"的事故，`TerrainChunkShaderParamsTest`
  现在同时锁这三条链。
- **没覆盖的**：端口数上限仍未找到（28 个正常工作，继续加的成本没测）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/terrain-horizon-shadow.md`](../design/terrain-horizon-shadow.md) | §4.1 换成**实际落地的端口编号表**（22–27 + 输出 28）与取样基改名（`EastDot_in2` 等四个节点输入，不再有 `horizonOriginM` / `horizonInvSpanM` 端口）；§4.3 水面行补判水条件；§7 B 组逐条标状态（B1 通过、B4/B8 部分、其余未测）；§8.1 记 `filtertype = "linear"` 已接受；§9 烘焙位置定案 |
| [`docs/bugs/BUG-0142`](../bugs/BUG-0142-mars-ground-drawn-as-deep-water.md) | 新建：现象 / 根因 / 修复 / 不变式 / 验证 / 复测清单 / 教训 |
| [`docs/knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) | §4.0.4.4 补"28 个输入仍正常 + 加端口四处同序"；§4.0.10 的 `linear` 从待确认升为已接受 |
| [`docs/knowledge-base/CHANGELOG.md`](../knowledge-base/CHANGELOG.md) | 追加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 火星 `land 20 3` + `sun phase 30`：`horizon off` vs `horizon 90` 稳定帧 | 433 614 个受光像素**单向**变暗 42.8%，**变亮 0 个**；差 >8 的像素占 6.09% 且全在窗内地形带；与陆地分支"阴影 1→0 掉 40–55%"的算术一致 | `模拟器已验证` |
| 同一对拍在修复前 | 整屏差 0.14/255，受光地面 0 像素变化 | `模拟器已验证` |
| `TerrainChunkShaderParamsTest` | 4 例全过（端口三链 + 判水源码锁） | `JVM 已验证` |
| 真机 | — | `未验证` |

## 5. 未决问题

| # | 问题 | 现在的处理 |
| --- | --- | --- |
| 1 | 真烘焙地平线图在低太阳角下是否真的出山影 | 30° 太阳下与"无阴影"逐像素相同，未区分是"该邻域地平线本来就低于 30°"还是"取样基没覆盖到"。留给 B4 的 8° 端 |
| 2 | 类地天体海面的自阴影 | 仍缺（§4.3 已登记），不在本条范围 |
| 3 | 干天体的水岸线 / 海床配色是否还有意义 | 目前 `heightM < 0` 的干天体像素走纯陆地色，与"低于基准面的盆地"读感是否合理**未做人眼评估** |
