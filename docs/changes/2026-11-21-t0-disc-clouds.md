# 修改报告：T0 圆面（12° 以内的地球）开始画云

- 日期：2026-11-21
- 触发：用户反馈（[BUG-0156](../bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) 复现 #4：「远看地球完全没有云，靠近到某一距离后画面突变出现大量六边形云」）
- 影响面：需求（云的视觉连续性口径）· 设计（T0 层的云表达）· 代码（`universe` / `surface` / `porthole`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 行为修正 | T0 圆面贴图**只烘反照率**，12° 以内地球没有任何云 | 图集右槽逐纹素叠云：`CloudField.Sampler.proxyDensity`（80 km 足迹）+ 与 T1 同值的混入比例 | BUG-0156 复现 #4；`EarthDiscCloudTest` |
| 2 | 常量收敛 | `SphereProxy` 里私有 `T1_CLOUD_ALPHA = 0.72`，T0 侧没有对应值 | 唯一常量 `CloudField.LOW_RES_CLOUD_ALPHA = 0.72`，T0 与 T1 同读 | 同一份云场必须有同一个混入比例，否则 12° 交接云量跳变 |
| 3 | 重烘判据 | 只在观察方向偏离 ≥ 10° 时重烘圆面 | 方向变 **或** 云层变（`DiscCloudInput` 不等）就重烘 | 图集首建发生在拿到行星系之前；只看方向会永远停在"没有云的圆面" |
| 4 | 可观测性 | 圆面重烘只打"中心方向 / 累计次数" | 再打一行 `地球圆面云层 云量=… 种子=…`（每换一次一行） | BUG-0156 §10 要求"哪一层云"可读；`debug 11/12` 仍是 BUG-0158，先用日志替代 |

## 2. 每条变更的展开

### 2.1 T0 圆面叠云

- **原来的设计**：`universe/BodyImpostorTexture.fillEarthDiscSlot` 逐纹素只调
  `EarthDiscBake.surfaceLinearInto`（反照率 + 临边昏暗 + 大气边），**没有任何云项**。
  12° 以内窗里画的就是这张贴图，所以远看地球是一颗"没有天气的星球"。
- **新的设计**：同一支循环里再算一次 `CloudField.Sampler.proxyDensity(方向, 80 km 足迹, 云量)`，
  按 `density × 0.72 × 边缘退场` 把颜色拉向 `CloudField.litCloudColor(大气散射色)`。
  足迹取 `EarthDiscBake.FOOTPRINT_RAD`（80 km）——它就是这张贴图假定的采样尺度，
  与 T1 顶点色用的是同一条"面积平均"，不是另起一套。
- **为什么改**：云必须在**所有**距离段用同一份场表达。T0 / T1 / T2 / 天穹四层里，
  T0 是唯一"完全没云"的一层；跨它时云整片出现，用户读作"画面突变"。
- **影响**：`app/src/main/java/com/spacetraveler/universe/BodyImpostorTexture.kt`（新 `DiscCloudInput`、
  `earthDiscLinearInto`）、`universe/EarthDiscRefresher.kt`（云层参与重烘判据）、
  `porthole/PortholeSpace.kt`（`earthDiscCloudOf(system)`）、`surface/CloudField.kt`（新常量）、
  `surface/SphereProxy.kt`（改读共享常量）。地球在 12° 以内的观感会变（云量≈0.5 的那一份）；
  `DEBUG_EARTH_REAL_SKIN=false` 时行为不变（没有地球槽、也就没有云）。
- **没覆盖的**：T1（12°–60°）仍是顶点色包络平均（一团模糊的白），T2 交接处的**体积云淡入**
  仍属 [BUG-0157](../bugs/BUG-0157-surface-handover-black-frame.md) 根因 C；真机未验证。

### 2.2 为什么不是 §10 原候选的「T1 换成低分辨率贴图」

`MeshModel` 不暴露 UV（KB 06 §4.0.7），`UnlitMaterial.setBaseColorTexture` 只能按顶点 UV 采样，
且"贴图 × 顶点色"行为未验证（KB 06 §4.0.10.1）。要走贴图必须回 Spatial Editor 导一份
带 `ND_position → uv` 的 `ShaderGraphMaterial`（一个 bundle 构建回合，且只验证过常量色图）。
本轮选的是更上游、零构建回合的一条：**T0 圆面本来就是 CPU 烘的贴图，叠云只是在同一次烘焙里多算一次采样**。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0156`](../bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) | 新增根因 D、§4.3 修复表、§5 验证两行、§6 复测清单"远 → 近"一条、§11 本轮做到哪；状态改「部分修复」 |
| [`docs/bugs/README.md`](../bugs/README.md) | 索引表的次数 / 状态 / 最近验证三列同步 |
| 本文件 + `docs/changes/README.md` | 新增一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `EarthDiscCloudTest`（5 例：叠上了 / 比例上限 / 逐点等于同一份场 / 边缘退场 / 云量 0 逐位相同） | 全绿 | JVM |
| 全量单测 `:app:testDebugUnitTest` | 288 套件 / 2810 例 0 失败 | JVM |
| 装机后图集真的带云 | 日志 `PORTHOLE-SPACE: 地球圆面云层 云量=0.50 种子=721619`，重烘填充 117 ms（与改前 150 ms 同档波动） | 模拟器已验证 |
| 12° 交接处**观感连续**（人眼） | 本轮取证机位没把地球摆进窗（`land 250000` 是 250 km 高度），**未做** | 未验证 |
| 云边缘无长直线段（3 km 连拍） | **未做** | 未验证 |

## 5. 未决问题

1. 「六边形」到底是 T1 顶点色插值还是 T2 体积云换带造成的 —— 需要按 BUG-0156 §6 的四帧
   （`planet 4 2` / `12 2` / `20 2` + `land 3000 2`）先定位突变发生在哪个半角。
2. `debug 11/12` 报告三层云贡献仍不可用（BUG-0158）。
3. 真机帧率未测（本轮只多了 CPU 烘焙期的 65 536 次 `proxyDensity`，与原有反照率采样同量级）。
