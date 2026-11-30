# 修改报告：云密度去饱和（C-D）+ 地形大尺度地貌省（T-A3）

- 日期：2026-11-28
- 触发：负责人反馈（图 1 体积云仍有水平底面/顶面；图 2 地形近景贴图粗糙），并在两轮选项里
  选定 **C-D（密度去饱和）** 与 **opt_province（1–10 km 大尺度地貌省）**
- 影响面：设计（`design/tellux-visual-alignment.md` §2.2.3 / §4.4.1）· 着色器
  （`cloudDome.glsl` / `terrainChunk.glsl`）· 纯函数（`CloudProfile`）· 离线模型
  （`cloud_layer_area_model.py`）· 单测（云 6 条 + 地形 7 条）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 着色器数值 | `coverageDensity` 分母 `filterWidth × headroom` ⇒ 云底 0.073 就饱和到 1.0 | 绝对软宽 `filterWidth`（低/中 0.20、高 0.30），密度是连续 0–1 场 | 负责人选 C-D；离线模型复算 |
| 2 | 着色器算法 | 侵蚀按 `density` 归一化，`density == 1` 时形状/细节是空操作 | 形状与细节腐蚀都改**乘法**（`density *= 1 − erosion`），云核不免疫 | 同上 |
| 3 | 着色器数值 | 空隙门 `0.62` | `0.10 / 0.42`（密度不再是 0/1，旧门会削掉 95% 的云） | 同上 |
| 4 | 着色器新增 | 地形只有 24 m 以内四档噪声 + 24 m 地貌带 | `tcMacroAt` 任意格宽采样 + 2.5 km / 0.7 km 省选择场 + 三省材质族 | 负责人选 opt_province |
| 5 | 着色器新增 | 无岩层线索 | 层理条带按**绝对高度**切 9 m 带，只在陡壁露出、1.2–3.5 km 淡出 | 参考图 2 的台地立面 |
| 6 | 单测新增 | 地形只有 T-A1/T-A2 结构锁 | `TerrainProvinceShaderTest`（7 条） | 本规则 §三 |

## 2. 每条变更的展开

### 2.1 云密度去饱和（C-D）

- **原来的设计**：`CloudProfile.coverageDensity` 的软边宽度是"按剩余空间缩放"的
  （`filterWidth × headroom`）。设计意图是"靠近云顶时更软"，实测后果是**云底**最软
  （`headroom ≈ 0.24` ⇒ 0.073），于是任何超过阈值的天气立刻把密度推到 1.0。
- **新的设计**：软边宽度是**绝对**的（就是 `filterWidth`）；侵蚀一律乘法；
  空隙门按新的连续密度分布重标定。公式两侧（GLSL / Kotlin）与离线模型三处同值，
  由 `CloudDomeShaderParityTest` 的 `CD_DETAIL_CARVE` 断言 + 既有单测共同锁住。
- **为什么改**：C-A 落地后画面仍是灰板；数学上证明了云内 `density == 1.0` 时
  归一化侵蚀恒为 1.0 ⇒ 3.3 km 形状噪声与 167 m 细节噪声在云内是空操作。
- **影响**：`cloudDome.glsl`（`cdLayerDensity` + 调试档 8）、`CloudLayerSpec`（三层 filterWidth）、
  `CloudProfile`（`coverageDensity` / `densityAt` / 三个常量）、`cloud_layer_area_model.py`、
  `CloudProfileTest`（6 条期望值）、`CloudDomeShaderParityTest`。
- **没覆盖的**：云顶**轮廓**（逐列起伏幅度、细节腐蚀深度）本轮没有重新标定；
  俯视云顶的取证机位仍未建立。

### 2.2 地形大尺度地貌省（T-A3）

- **原来的设计**：材质族选择器只有 24 m 一档（T-A1 地貌带），1–10 km 没有任何分区，
  所以平地、坡脚、台地共用同一套噪声强度。
- **新的设计**：`tcProvinceValue` 用 2.5 km（权重 0.65）+ 0.7 km（权重 0.35）两个宏观
  值噪声合成 z 值（除以合成 1σ = 0.1107），按 z 切成三段：台地岩 / 沙原 / 坡积（补集）。
  三段各自换底色、饱和度、细节强度与斑块强度；台地再加按绝对高度切的 9 m 层理条带。
  掩码在**细节分支之外**计算（宏观分布要在 10 km 外也成立，且噪声采样留在统一控制流里）。
- **为什么改**：图 2 的近景是"一大片浅色细沙平地 + 地平线一道层理台地 + 坡脚灰岩屑"，
  三种单元各自成片；缺分区就只能做到"到处一样地粗糙"。
- **影响**：`terrainChunk.glsl`（`tcMacroAt` / `tcProvinceValue` / 常量表 / 主函数三处接线）、
  新增 `TerrainProvinceShaderTest`。
- **没覆盖的**：省的**几何**（台地是不是真的凸起）没做 —— 省只换材质，不改高度场；
  参考图 2 里台地是有台阶状几何的，这一层要等 T-A5（中尺度几何频带）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `design/tellux-visual-alignment.md` | 新增 §2.2.3（C-D）与 §4.4.1（T-A3），含常量表与读数表 |
| `plans/2026-11-28-cloud-form-and-terrain-meso-structure.md` | §1.7（密度饱和的数值证明）、§2 T-A3 状态 |
| `changes/README.md` | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests TerrainProvinceShaderTest --tests TerrainMesoMaterialShaderTest` | 通过（退出码 0） | 模拟器已验证（JVM） |
| `pack-shaders.ps1` | bundle 1 601 011 → 1 625 265 B，退出码 0 | 模拟器已验证 |
| 装机 + logcat | 无 `NO_ENTRY: TerrainChunkMaterial`，地表 Stage 正常装配 | 模拟器已验证 |
| 开云 / 关云 A/B（`cd-off` vs `cd-on`） | 天顶带 RGB **完全不变**（无灰纱）；云带是白加性抬升 | 模拟器已验证 |
| 贴地 A/B（`ground-near` vs `province-after`） | 近景均值 181.1 → 201.2、标准差 36.8 → 29.8 | 模拟器已验证（读数）；观感未验证 |

## 5. 未决问题

1. **沙原是否压过头**：近景标准差 −19%，如果人眼觉得"太平"，把
   `TC_PROVINCE_FLAT_DETAIL_SCALE` 从 0.55 抬回 0.7。
2. **层理是否像台地**：9 m 带 / 0.16 对比是照参考图估的，需要贴地人眼判据。
3. **俯视云顶机位**：C-A + C-D 的云顶轮廓仍只有仰视取证。
4. **真机帧预算**：本轮地形每像素 +2 次宏观噪声（与 2 m 格同价），模拟器帧间隔不能当真机预算。
