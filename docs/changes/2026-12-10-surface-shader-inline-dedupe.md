# 修改报告：地表着色器「高度 + 地貌 + 法线 + 细节」单次采样（O3）

- 日期：2026-12-10
- 触发：用户 2026-12-10 选择优化线 **O3+O5**（把产品材质冷编译从 152 s 压向 8–10 s）
- 影响面：代码（`editor-asset` 的 `planetSurface.glsl`、`ladder-asset` 生成物、
  `PlanetSurfaceShaderParityTest`）· 读数（`docs/perf` §13.8）
- 背景读数：[`docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md`](../perf/2026-12-10-planet-surface-shader-gpu-feasibility.md) §10 / §13

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 实现（结构） | 「高度 + 五类地貌」在 **3 处**各自内联：`debug 2`、主路径、`debug 29` | 主路径算一次，`debug 2` / `debug 29` 读同一个值 | §10.2 第 3 条：编译代价随**内联份数超线性**增长（KB 05 `C101`） |
| 2 | 实现（结构） | `psLandDetail` 在 DEM 底色、程序化反照率、`debug 9` 各调一次 | 一次采样 → `surfaceDetail`，三处共用 | 同上（少一棵三频带子树的重复内联） |
| 3 | 行为（调试档） | `debug 29` 在 DEM 天体上画**程序化地貌场**（那个场在该天体上并未参与地形） | DEM 天体恒 0.5（= 无地貌）；程序化天体仍是同一份 `psLfUnit` | 旧读数会误导"这块地在起伏"；DEM 档本来就不读地貌 |
| 4 | 接口（内部） | `psLandAlbedo(biome, normal, direction, heightRatio, peakColor, radiusM, footprintM, seed, out rockiness)` | 末三个参数换成 `detailMultiplier: float` | 细节倍率由调用方算一次；函数体内不再二次采样 |
| 5 | 明确不做 | — | **O5（按图层拆材质）** 暂不开工 | §10.1 实测云 1.3 s + 大气 0.55 s，拆开只能省 ~1.9 s / 19.6 s（≈10%），与 §13.5 里"单份峰值减半"的预期矛盾 |

## 2. 每条变更的展开

### 2.1 为什么"份数"是唯一的编译杠杆（不变的前提）

2026-12-10 真机分区阶梯（§10.1，`真机已验证`）：

| 档 | 内联的「高度 + 地貌」份数 | 冷编译 |
| --- | --- | --- |
| L1 高度 | 1 | 1 211 ms |
| L2 地貌 | 1 | 2 941 ms |
| L4 `psNormalAt` | 4 | 12 328 ms |
| L5 主路径 + 法线 | 6 | 34 880 ms |

**不是文件大**（整份 4 105 行不调用只花 872 ms）、**不是哈希宽度**（32/64 位差 3–10%）、
**不是云/大气**（合计 1.9 s）。所以 O3 的做法只有一句：**把同一棵子树的内联份数压到 1**。

### 2.2 具体改法（`planetSurface.glsl`）

1. **删除 `debug 2` 自己那份采样**：它原来重算 `psHeightM + psLfMeters` 只为喂
   `psDerivativeNormal`。现在整段移到主路径之后，直接读共享的 `normal`；
   "没打到球 / 球在身后 / 气巨"三种情况在主路径之前一次性给黑（与旧版三次早退逐位同值）。
2. **主路径**把 `psLfMeters(...)` 拆成 `landformUnit = psLfUnit(...)` 一次、
   再乘 `amplitudeM`（`psLfMeters` 本来就只是这个乘积），`debug 29` 直接读 `landformUnit`。
3. **`psLandDetail`** 提升为 `float surfaceDetail`，DEM 底色、`psLandAlbedo`、`debug 9` 共用。

**判据（不变式）**：主路径输出的 `height` / `normal` / `albedo` 与改动前**逐位相同** ——
采样表达式、运算顺序、夹取都未改，只是提前与共用。唯一有意的行为差异是 §1 第 3 行
（`debug 29` 在 DEM 天体上恒 0.5）。

### 2.3 没有覆盖的

- **真机 ISA 编译是否真的变快**：桌面 `matc` 对这次改动**不敏感**（见 §3），
  只有 Adreno 的 SPIR-V→ISA 编译能给答案 → 需要一次真机 `surface ladder`。
- **低空（< 17.6 km）**：仍走 CPU 光栅，属 O6（锚点相对坐标），不在本轮。

## 3. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/asset/verify_bundle.py`（editor / ladder 各一次） | 通过（BOM、函数定义、实参个数、材质进包） | 构建期核实 |
| `python tools/asset/make-shader-ladder.py --check` | 14 份变体 + 场景与产品图同步 | 构建期核实 |
| `:app:assembleDebug` | SUCCESSFUL（含两份 bundle 的守卫） | 构建期核实 |
| `:app:testDebugUnitTest` | 全绿（先补了 `surfaceDetail` 的守卫，见 §4） | JVM |
| `matc -a vulkan -p mobile`：O3 版 `Ladder32FullMaterial` | **287 229 ms / 1 257 794 B** | 构建期核实 |
| `matc` 同链路：改动前（HEAD）同一档 | **290 536 ms / 1 316 398 B** | 构建期核实 |
| 画面：产品材质在真机上的观感 | **未验证**（模拟器跑的是 Lite 材质，产品材质只在真机加载） | 未验证 |

**桌面 A/B 的解读（重要，别当成"O3 无效"）**：产物 SPIR-V 小了 **4.5%**，
说明重复的内联确实被删掉了；但 `matc` 的**耗时只差 1.1%**，落在噪声内。
原因是 `filamat` 的时间主要花在 MaterialX 图优化上，不随生成代码量线性变化
（§13.3：骨架 2.0 s → 全量 238.6 s = 120×，而设备是 22×）。
**结论：`matc` 只能判"能不能编、产物多大"，不能判"Adreno 编多久"。**

## 4. 文档与测试同步

| 位置 | 改了什么 |
| --- | --- |
| `app/src/test/java/.../PlanetSurfaceShaderParityTest.kt` | P2-B4 的 DEM 底色断言接受两种写法（内联 / 共享变量），并新增一条"`surfaceDetail` 必须来自 `psLandDetail`"，防止有人把它换成常量 |
| `tools/asset/make-shader-ladder.py` 生成物 | 14 份变体 + `CompileLadderScene.usda` 由产品图重生成（`--check` 通过） |
| `docs/perf/...feasibility.md` §13.8 | 新增本节 A/B 读数与"matc 不是 Adreno 代理"的结论 |
| `docs/handover/2026-12-10-warmup-implementation-checkpoint.md` | P8 行：O3 已落地、效果待真机；O5 的实测收益只有 ~1.9 s，暂缓 |

## 5. 未决问题

1. **O3 在真机上到底省多少**：需要一个明确授权的真机回合，跑一次
   `surface ladder` 的 `Ladder32Full`（新图），与 §13.3 的 238.6 s 真机对照。
2. **O5 还要不要做**：按 §10.1 的实测，拆图层对**编译**只有 ~10% 收益；
   它的真实价值（如果有）在**帧时间**（云体积步进可以单独降分辨率 / 降帧），
   那属于另一个目标函数，需要先决定"帧时间优先还是编译时间优先"。
3. **O7（按高度分档材质）**：远档砍频带能把远视距那份压到 3–5 s，是 §13.6 给
   "若仍 > 100 s" 的第二条出口；它要额外材质与切换，官方也提醒"别在交互帧首次引入新变体"。
