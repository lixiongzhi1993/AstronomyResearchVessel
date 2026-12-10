# 交接：预热方案第四轮 —— O3 单次采样（2026-12-10）

- 性质：过程记录（不是规格）。权威设计见
  [`docs/changes/2026-12-10-surface-gpu-warmup-plan.md`](../changes/2026-12-10-surface-gpu-warmup-plan.md)，
  本轮变更见 [`docs/changes/2026-12-10-surface-shader-inline-dedupe.md`](../changes/2026-12-10-surface-shader-inline-dedupe.md)
- 提交：`f08898a`

## 1. 变更内容

用户上一轮选定优化线 **O3+O5**（把产品材质冷编译从 152 s 压向 8–10 s）。本轮只做了 O3，
O5 因实测证据不支持而**暂缓**（见 §3）。

| 路径 | 改了什么 | 为什么 |
| --- | --- | --- |
| `editor-asset/src/main/res3d/probe/Sources/Assets/planetSurface.glsl` | 「高度 + 五类地貌 + 法线 + 细节」从 3 份内联压成 1 份：主路径算一次，`debug 2` / `debug 29` / `debug 9` 共用；`psLandAlbedo` 末三个参数换成 `detailMultiplier` | 真机分区阶梯证明编译代价随内联份数**超线性**（1 份 2.9 s / 4 份 12.3 s / 6 份 34.9 s，KB 05 `C101`） |
| 同文件的 `debug 29` | DEM 天体上恒 0.5（原先把程序化地貌场画在 DEM 天体的窗上） | 那个场本来不参与 DEM 地形，画出来是误导 |
| `ladder-asset/src/main/res3d/ladder/Sources/{Assets,Scenes}` | 14 份变体 + `CompileLadderScene.usda` 由产品图重生成 | 阶梯必须与产品图同源（`--check` 通过） |
| `app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceShaderParityTest.kt` | P2-B4 的 DEM 底色断言接受"内联 / 共享变量"两种写法，并新增「`surfaceDetail` 必须来自 `psLandDetail`」 | 原来的正则只认就地调用，改法一落地就红；新断言防止有人把它换成常量 |
| `docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md` | 新增 §13.8（桌面 A/B + "`matc` 不是 Adreno 代理"） | 本轮最重要的方法学结论 |
| `docs/handover/2026-12-10-warmup-implementation-checkpoint.md` | 新增 P8 / P9 行与 §5.3 读数；原 "O3/O4" 行改为 "O4 / O6 / O7" | 检查点要能直接接续 |

## 2. 开发总结

已实测：

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `matc -a vulkan -p mobile`（`Ladder32Full`） | 产物 **1 316 398 → 1 257 794 B（−4.5%）**，耗时 **290 536 → 287 229 ms（−1.1%）** | 构建期核实 |
| `python tools/asset/verify_bundle.py`（editor / ladder） | 两份都通过 | 构建期核实 |
| `python tools/asset/make-shader-ladder.py --check` | 退出码 0 | 构建期核实 |
| `.\gradlew.bat :app:assembleDebug` | SUCCESSFUL | 构建期核实 |
| `.\gradlew.bat :app:testDebugUnitTest` | 全绿 | JVM |
| `python tools/index/build_index.py --check` | 退出码 0 | 构建期核实 |
| 模拟器装包 + 启动预热 | `材质预热完成 用时=623ms`（同安装第二次冷进程）；新装包首次 3 253 ms | 模拟器已验证 |

未实测：

- **真机 ISA 编译是否真的变快**（这是 O3 的唯一目标，`matc` 答不了）。
- 产品材质的画面（模拟器加载的是 Lite 材质，产品材质只在真机加载）。

## 3. 未完成工作

| # | 事项 | 前置条件 |
| --- | --- | --- |
| 1 | 真机跑一次 `surface ladder` 的 `Ladder32Full`（新图），与 §13.3 的 238.6 s、§12 的 152.6 s 对照 | 开发人员明确说「开始真机调试」 |
| 2 | 同一回合顺带验 perf §13.4-b：**关窗（不画 CPU 光栅）后冷编是否仍 152 s** —— 若成立，结论会从"图要重写"变成"预热期别画光栅" | 同上 |
| 3 | P7：接近段减速能不能藏住、`T_MAX=80 s` 的观感、帧率是否被编译线程拖塌 | 同上 |
| 4 | O5（按图层拆材质）要不要做 | 需先决定目标函数：帧时间 vs 编译时间（见 §4） |
| 5 | O4（32 位哈希进产品）/ O6（锚点相对坐标）/ O7（按高度分档材质） | 均未开工，见 perf §13.5 |

## 4. 注意事项

- **`matc` 只能判"能不能编 / 产物多大"，不能判"Adreno 编多久"**。本轮 A/B 是同结论的第二份证据
  （第一份是 §13.3 的 120× vs 设备的 22×）。以后不要再拿桌面 `matc` 秒数当编译收益。
- **O5 的编译收益被高估了**：§10.1 实测云 1.3 s + 大气 0.55 s，拆图层只省 ≈10%。
  §13.5 里"单份峰值减半"与 §10.4"救不了"互相矛盾，本轮按实测为准，并在 §13.8 末尾写清了。
- **材质缓存的 `.mat` 是按内容寻址的**：`spatial_pack_task` 可能直接复用旧的 `.mat`（文件名哈希不变、
  mtime 也不更新）。做 A/B 时不要按 mtime 取最新，要核对文件名哈希或搜产物里的符号（如 `surfaceDetail`）。
  本轮第一次 A/B 就踩了这个坑（两臂编了同一份 `.mat`）。
- **阶梯生成器依赖锚点行**：`TERRAIN_NORMAL_ANCHOR = "    float heightRatio = height / max(amplitudeM, 1e-6);"`
  等字符串必须唯一且原样存在，改主路径时不要动这些行的字面形式，否则 `make-shader-ladder.py` 会报错或插错位置。
- **`debug 29` 在 DEM 天体上不再有起伏**是**有意的**行为变更，不是回归；判据见修改报告 §2.2。
- 工作区里 `app/src/main/assets/companion/*`、`docs/design/hummingbird-companion.md`、
  `docs/knowledge-base/*`、`docs/plans/*` 的改动属于**另一条线（机械蜂鸟）**，本轮未动、未提交。

## 5. 不要做

- ❌ 拿桌面 `matc` 秒数说"O3 省了 X 秒"
- ❌ 在没确认 `.mat` 内容变化的情况下做 A/B（会两臂编同一份）
- ❌ 未获明确授权就开真机（每轮都要重新授权）
- ❌ 为了"看起来更快"把 `debug 29` 的 DEM 行为改回去（那是刻意的）
- ❌ 顺手把蜂鸟那条线的改动一起提交
