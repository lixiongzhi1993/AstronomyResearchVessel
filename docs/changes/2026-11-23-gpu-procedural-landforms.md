# 修改报告：把四类地貌搬进 GPU 着色器（P2-B5b），删掉地貌的 CPU 光栅闸门

- 日期：2026-11-23
- 触发：执行缺口补全计划的后续项 `P2-B5b`（`2026-11-23-terrain-landforms.md` §2.5 / 未决问题 1）
- 影响面：设计（`landing-and-terrain.md` §5.2.7）· 代码（`surface/gpu`、`surface/adapter`、`porthole`、`editor-asset` 的两份着色器与 `.usda`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 能力补齐 | `planetSurface.glsl` / `planetSurfaceLite.glsl` 只有 15 / 3 段 fBm，**没有**坑 / 谷 / 锥 / 丘的公式 | 两份着色器各加一段 `[LANDFORM-BLOCK-BEGIN]…END`（17.8 KB，逐字节相同）：`psLf*` 自足块实现四类地貌 + 64 位整数模拟 | 计划 `P2-B5b`：闸门守的是"画出来的地面 = 撞到的地面"（原则 1） |
| 2 | 契约 | 无可调地貌参数 | `.usda` 两份材质各加 5 个 `float3` 输入端口（大坑 / 中坑 / 峡谷 / 火山 / 沙丘），输出色顺延到 `outputs:Default_48` | 槽位与 `Landforms.of` 的产出顺序一一对应 |
| 3 | 接线 | 高度 / 法线只有 fBm | 主入口收五个 `vec3`；`height` 与 `psNormalAt` 的四个邻域高度都加 `psLfMeters(...)`（米），与 CPU `LandformTerrainRelief` 同式 | 高度与法线必须同源，否则"看着有坑、落地是平地" |
| 4 | 删闸门 | `supportsGpuPath` 里"地貌还看得见就退回 CPU"（`texelGroundM < landformFeatureM / 0.6`） | 整条删除。GPU 的 `psLfBandWeight` 与 CPU 的 `bandWeightFor` 是同一条 `smoothstep(0.6, 2.4, λ/footprint)` 曲线 | 同一条曲线 ⇒ 两侧在同一足迹下淡出到 0，不需要再靠"拒绝接管"回避 |
| 5 | 新判据 | —— | 只剩"五槽装不下这份配方"：配方出现第二个峡谷 / 火山 / 沙丘、同盐坑重复、或未知盐时 `exact = false`，仍退回 CPU | `LandformPorts.exact`；着色器五槽是硬上限 |
| 6 | 新调试档 | `debug 0–28` | `debug 29`：地貌偏移体检（`0.5` = 无地貌，亮 = 坑缘 / 锥，暗 = 碗 / 谷）；`DEBUG_MODE_MAX` 28 → 29（`PlanetSurfaceShaderSurface` 与 `DebugCommandParser` 两处同步） | 没有这一档，"地貌到底进没进画面"只能靠成图去猜（BUG-0158 同型） |
| 7 | 缺陷修正 | GPU 侧 64 位种子两半对调（`seed0` ↔ `seed1`） | 改成 `seed0` 最高 16 位，与 `PlanetSurfaceRecipe.seedWords` 一致 | [BUG-0177](../bugs/BUG-0177-gpu-landform-seed-word-order.md) |
| 8 | 新增日志 | —— | `SURFACE-GPU` 报告里带 `landformPortsTextOf(recipe)`；闸门理由多一档"地貌槽(五槽装不下这份配方)" | 现场判断"这次为什么没走 GPU" |

## 2. 每条变更的展开

### 2.1 为什么必须"公式搬进去"，而不是"放宽闸门"

上一轮（`P2-B5`）的选择是**拒绝 GPU**：地貌只在 CPU 高度场里，GPU 窗面没有这四项公式，
一旦足迹还看得见地貌就让 CPU 光栅接管。代价实测（火星 300 km、同一机位）：

| 路径 | 窗面 | 帧耗时 |
| --- | --- | --- |
| CPU 光栅 | `128x62 覆盖=100.0% 纹素地距=3665.4m` | `t2Raster ≈ 136 ms`、整帧 ≈ 193 ms（≈ 7 fps） |
| GPU（本轮） | 着色器窗面（足迹 271 m / 3642 m 两扇） | 帧体均 21.8 ms、间隔均 37.3 ms、p95 50 ms（≈ 26.8 fps） |

所以本项不是"把闸门放松"，而是**把 CPU 的那套公式搬进着色器**，再删闸门。
搬运的硬约束是"逐位同源"：坑在哪一格必须与 `TerrainLandform.kt` 相同。

### 2.2 自足块的三条设计约束

1. **只用 `psLf` 前缀**：GLSL 没有命名空间，`planetSurface.glsl` 里已经有 `ps*` 的一大堆
   同名概念（`psValueNoise` 是 `uint` 种子，地貌要 `uvec2`）。镜像锁测试
   （`PlanetSurfaceLandformParityTest.地貌块只用自己那套 psLf 前缀`）防止两边串味。
2. **64 位整数靠 `uvec2` 模拟**：`psLfMul32To64` / `psLfShr` / `psLfXor` / `psLfMixCell`
   与 Kotlin 的 `Long` 运算逐位对齐。这是"坑心落在同一格"的唯一保证。
3. **两份着色器的地貌块逐字节相同**：`planetSurface.glsl`（真机）与
   `planetSurfaceLite.glsl`（模拟器）由测试按 BEGIN/END 标记取块比对，改一处必须改两处。

### 2.3 槽位契约（五个 `float3` 端口）

| 端口 | 形参 | 认领规则 | 分量 |
| --- | --- | --- | --- |
| `CustomFunction_Default_43` | `landformCraterLarge` | 陨石坑 + `CRATER_SALT_LARGE` | `(强度, 特征尺度 m, 密度)` |
| `CustomFunction_Default_44` | `landformCraterSmall` | 陨石坑 + `CRATER_SALT_SMALL` | 同上 |
| `CustomFunction_Default_45` | `landformCanyon` | 第一条峡谷 | `(强度, 特征尺度 m, 密度)`（密度不读，但如实透传） |
| `CustomFunction_Default_46` | `landformVolcano` | 第一条火山 | 同上 |
| `CustomFunction_Default_47` | `landformDune` | 第一条沙丘 | 同上（密度不读） |

**为什么是 `vec3` 而不是 15 个标量端口**：`inputs:Default_N` 按声明顺序映射到 GLSL 形参
（KB 06 §4.0.4），端口越多"错一位"越容易；一个 `vec3` 让 5 个槽的语义可读。
输出色从 `Default_43` 顺延到 `Default_48`，`UnlitSurface.inputs:color` 同步改了连线。

**为什么密度照传不伪造 0**：着色器忽略该分量即可，端口值保留配方真值 —— 日志回读与
CPU 配方是同一个数，出现不一致时能直接看出是哪一侧算错。

### 2.4 GPU 闸门留下的是"表达不了"而不是"画不好"

```kotlin
fun supportsGpuPath(minFootprintM: Double = GPU_MIN_FOOTPRINT_M): Boolean {
    if (texelGroundM < minFootprintM) return false   // float32 精度，与地貌无关
    if (eyeDistanceM <= radiusM) return false        // 球内求交退化成"整屏地面"
    if (!landforms.exact) return false               // 五槽装不下这份配方
    return true
}
```

`exact = false` 的四种形态：第二个同类配方、同一种盐的坑出现两次、未知盐的坑、
槽位以外的种类。它们共同的性质是"着色器会**少算**一类地貌"，也就是
"画出来是平的、撞上去有坑"——那不是画面质量问题，是原则 1 的违规。

### 2.5 判据：模拟器实测

| 项 | 读数 | 证据 |
| --- | --- | --- |
| 火星 300 km 走 GPU | `SURFACE-GPU: 着色器窗面建件 …（半径 3389372 m，视距 3696254 m，足迹 271 m）`；`BAND-FADE: T2 窗面 … 路径=GPU(无 alpha，直接满强度)` | logcat |
| 不再出现 CPU 光栅 | 该机位无 `t2Raster` 明细，`FRAME` 明细里没有 `cruiseSurfaceBand` 的大头 | logcat |
| 帧率 | 两轮读数：① `样本=240 间隔均=37.3ms p95=50.0 帧体均=21.8ms → 26.8fps`（单扇窗 GPU、足迹 271 m）；② 装包后复测 `间隔均=51.6ms p95=83.3 帧体均=32.2ms → 19.4fps`（足迹 7776 m、两扇窗都在画、`debug 0`）。都远好于改前的 193 ms | `res` 回执 |
| `debug 29` 的开销 | 同机位 `debug 29` 帧体均 34.8 ms（比 `debug 0` 的 32.2 ms 多约 2.6 ms） | `res` 回执 |
| `debug 29` 出图 | 探针窗内矩形（2064×2208 帧的 x 600–1780 / y 780–1470）均值 133.6 / 255、p5 = 34、p95 = 159；同机位 `debug 0`（夜面）均值 13.8 —— 说明 29 档画的是 `0.5` 平地基线 + 亮暗起伏，地貌块真的在跑 | `shot.py` + 像素统计 |

### 2.6 没覆盖的

- **T2 仍然是"色带 + 法线"，不位移几何**：地貌进画面靠高度 → 色带与高度 → 法线两条链，
  真正逐顶点位移要到 T3。这是 `P2-B5` 就已写明的可见性上限，本轮没有改变（GPU 只是把
  同一条链算在着色器里）。
- **真机未验证**：`planetSurface.glsl` 只在 Editor + `spatialbundle` 里编译过，
  没上真机看过；两侧地貌块逐字节相同，但"真机对着坑"没人眼判据。
- **像素级坑位对拍没有**：见 BUG-0177 §5「未验证的部分」。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) | §5.2.7 的「GPU 闸门与代价」改写为「地貌在 GPU 上：五槽契约 + 淡出曲线 + 唯一残留判据」 |
| [`docs/plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | `P2-B5b` 结项 |
| [`docs/bugs/BUG-0177`](../bugs/BUG-0177-gpu-landform-seed-word-order.md) | 新增：GPU 地貌种子字序对调 |
| [`docs/changes/2026-11-23-terrain-landforms.md`](2026-11-23-terrain-landforms.md) | §2.5 末尾加一行指针（闸门已在本项删除） |
| [`docs/changes/README.md`](README.md) | 索引加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `PlanetSurfaceLandformParityTest`（镜像锁 / 34 个常量 / 3 个盐 / 槽位 / 端口号） | 全绿 | `JVM 已验证` |
| `PlanetSurfaceLandformPortsTest`（五槽映射 / 溢出 / 未知盐 / 分量顺序） | 全绿 | `JVM 已验证` |
| `PlanetSurfaceRecipeTest`（干旱档近距离仍走 GPU / 五槽装不下拒绝 / 没叠地貌不额外拒绝） | 全绿 | `JVM 已验证` |
| `PlanetSurfaceShaderParityTest`（两份着色器的端口字面量、输出号 48、调试档上限） | 全绿 | `JVM 已验证` |
| 全量 `.\gradlew.bat :app:testDebugUnitTest` | 0 失败 | `JVM 已验证` |
| `assembleDebug` + `spatial_pack_task` | 两份 `.glsl` 与 `.usda` 编进 bundle，退出码 0 | `模拟器已验证`（构建） |
| 模拟器：火星 300 km 走 GPU、帧体 21.8–32.2 ms、`debug 29` 出图 | 见 §2.5 | `模拟器已验证` |
| 真机 | 未测 | `未验证` |

## 5. 未决问题

1. **真机上地貌块的开销**：8 格完备搜索 × 2（大/中坑）+ 6 层 fBm（峡谷）在移动 GPU 上的
   每像素成本未量；模拟器用宿主 4060，数字不能当真机预算。
2. **`debug 29` 只画"偏移"，不画"哪一格"**：要逐点对拍坑位，需要一条把
   `landformSeed` 或坑心坐标输出成颜色的档位（BUG-0177 §9 提议 `debug 30`）。
3. **五槽上限**：目前配方最多五类，若以后按气候生成"两个峡谷"这类形态，会整段退回 CPU 光栅。
   届时的选项是加槽（端口数与形参一起改）或改配方生成规则，两者都不该在渲染循环里分支。
