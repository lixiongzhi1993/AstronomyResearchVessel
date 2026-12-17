# BUG-0011：T2 曲壳光栅化每帧分配 2–5 MB（GC 抖动、掉帧）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-03 |
| 最后更新 | 2026-12-17 |
| 状态 | 逐纹素迭代器复发已修正，三类均低于 64 KiB/帧，JVM 已复核，待真机 |
| 复现次数 | 2（按根因批次计） |
| 影响模块 | `surface`（`SurfaceView` / 三个 painter / `TerrainHeightField` / `SurfaceColorizer`）· `math` |
| 回归锁 | `surface/SurfaceViewAllocationTest`（预算 64 KB）· `math/SeededNoiseScalarTest` · `surface/TerrainScalarOverloadTest` |
| 相关文档 | [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) · ADR-0009 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `每帧分配` `GC 抖动` `T2 掉帧` `热循环临时对象` | 现象 |
| `T2-ALLOC` `预算 65536 B` | 日志/测试 |
| `MutableVec3` `MutableLinearRgb` `shadeInto` `scalar` | 代码检索词 |

**可观察的行为**：逐纹素光栅化时每帧产生兆级临时对象（气巨 2.08 MB / 岩质 4.96 MB / 光球 2.18 MB），
GC 周期性抖动。

**不成立的行为**：不是贴图太大（单帧分配与分辨率无关地随像素数线性增长）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | JVM（字节计量）· 模拟器（帧时） |
| 前置 | 进入 T2（角径 ≥ 60°）曲壳带 |
| 步骤 | 跑 `SurfaceViewAllocationTest`，看 `T2-ALLOC` 行 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：热循环里"函数要返回多个值"时每次都 `new Vec3` / `new LinearRgb`，
每个像素 3–4 个临时对象。

- `SeededNoise` 的向量重载返回新对象；
- `SurfaceColorizer.shade` 返回新颜色对象；
- 三个 painter 的 `toBodyX/Y/Z` 每次调用都建临时向量。

**为什么以前没发现**：功能完全正确（颜色、地形的数值都对），没有分配量的度量。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增可变载体 `MutableVec3` / `MutableLinearRgb`，热循环复用 | `math/MutableVec3.kt` · `math/MutableLinearRgb.kt`（新） |
| 2 | 噪声加**标量重载**（返回 double，不建向量） | `math/SeededNoise.kt` |
| 3 | 高度场加标量重载与 normal 采样 | `surface/TerrainHeightField.kt` |
| 4 | 颜色器加 `shadeInto`（写入调用方的 sink） | `surface/SurfaceColorizer.kt` |
| 5 | painter 改用 sink + 标量路径 | `TerrainSurfacePainter` · `GasGiantSurfacePainter` · `PhotosphereSurfacePainter` |

**不变式**：

> 标量重载与向量重载必须给出**逐位相同**的结果；
> T2 每帧临时分配 ≤ 64 KB（当前 ~30 KB）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SurfaceViewAllocationTest` | 气巨 30 443 B / 岩质 30 425 B / 光球 30 425 B（预算 65 536 B） | `模拟器已验证`（JVM 字节计量） |
| 优化前对照 | 2 084 483 / 4 957 974 / 2 176 331 B | `模拟器已验证` |
| 视觉等价 | 优化前后导出的 T2 PNG **SHA256 逐张相同** | `模拟器已验证` |
| 逐位一致 | `SeededNoiseScalarTest` / `TerrainScalarOverloadTest` | `模拟器已验证` |
| 真机帧时 | — | **未验证** |

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.SurfaceViewAllocationTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.math.SeededNoiseScalarTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.TerrainScalarOverloadTest"
```

任何改动 rasterizer / painter / 高度场 / 颜色器的提交都必须跑这三条。

## 7. 踩坑教训

1. **热循环里"返回值"就是分配**：三个 double 的返回也要用 sink；Kotlin 的内联/值类
   在 JVM 上不保证消除装箱。
2. **优化必须证明视觉等价**：用同一批纯函数导出 PNG 比 SHA256，比"看起来一样"可靠。
3. **两套重载要锁"逐位相同"**：标量与向量路径各写一遍，最容易在边界（噪声阶梯、
   归一化）产生 1 ulp 差异，最后表现为"地形有细缝"。
4. **有预算的单测比"感觉快了"有用**：64 KB 是预算，不是观测值；超了就失败。
5. 这类缺陷没有崩溃、没有报错，只有帧时曲线；不做字节计量就永远查不到。

**如果只能留一句**：热循环里不要新建对象；优化后用字节预算和 PNG 哈希双重锁住。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-03 | JVM | 进入 T2 曲壳带 | —（首次） | 无分配度量，视觉正确但每帧兆级分配 |
| 2 | 2026-12-17 | JVM，128×59 | 岩质高程逐频带采样，反复触发分配预算失败 | 优化编译器偶尔消除迭代器，未稳定复现 | `HIGH_BANDS` 子列表与几何频带迭代器，改为下标遍历 |

### 2026-12-17 回归

- 两次全量测试测出岩质每帧 279,905 B，超过 65,536 B。另一次全量运行相同用例通过，不能靠重跑消除风险。
- 在本机 JBR 使用 `-XX:-UseTLAB -XX:-DoEscapeAnalysis` 与 JFR 的 `jdk.ObjectAllocationOutsideTLAB` 确认，每次取样各出现一个 Arrays.ArrayItr、AbstractList.ListItr、SubList 迭代器，合计 80 B。三次预热加五次采样分别出现 60,416 个，正好等于 8 × 128 × 59。
- [SurfaceTerrain](../../app/src/main/java/com/spacetraveler/celestial/terrain/SurfaceTerrain.kt) 的 heightMeters 和 vertexBandHeightM 改为原序下标访问。禁逃逸分析下同一测试由 642,428 降至 38,268 B/帧。原预算及测试未修改。六种种子、1,440 个方向与 11 个采样足迹共 95,040 个 Double 的字节摘要一致。见[复测证据](../testing/streaming-1217/jvm.md)。
- 这条记录确认了 GC 压力来源，未证明它导致 12 月 17 日的焦点 ANR。

## 9. 未决 / 边界

- **观感未验**：T2 在模拟器里的实际画面（贴图是否正确、边缘是否平）仍待连拍 + 掩膜。
- 真机帧时未量；模拟器数字不能当预算。
- 本轮性能改动及设备验收见[分阶段方案](../plans/2026-12-17-frame-streaming.md)。
