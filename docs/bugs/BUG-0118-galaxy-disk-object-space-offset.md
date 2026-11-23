# BUG-0118：着色器星系底盘整块发黑、只剩一条边（看着像"根本没画出来"）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-16 |
| 最后更新 | 2026-11-21 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 2 |
| 影响模块 | `universe`（`GalaxyDiskShader` / `GalaxyModelProbe`） |
| 回归锁 | `SkyLayerBoundsTest`：星系盘四边形盒心必须在原点且包住四个顶点（2026-11-21 补）；GLSL 侧仍无纯函数可锁，判据是调试档读数 + 椭圆轴比，见 §6 |
| 相关文档 | [`docs/changes/2026-11-16-galaxy-disk-add-blending.md`](../changes/2026-11-16-galaxy-disk-add-blending.md) · KB `pico-emulator/06-api-surface.md` §4.0.4 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「星系底盘搬 GPU」的验收项之一——盘面亮度分布 / 椭圆压扁 / 星点仍在盘内。

| 关键词 | 说明 |
| --- | --- |
| `GALAXY-DISK` / `debugMode` | 底盘着色器日志与调试端口 |
| `fragPos` / `ND_position_vector3` / `inputs:space = "object"` | 着色器拿到的片元坐标 |
| `galaxyDiskQuadBoundingBox` | 单位四边形的包围盒 |
| `烘焙完成` / `着色器底盘建件` | CPU 烘焙与着色器建件的区分日志 |

**可观察的行为**：

- 探针把"盘半径 0.7 m"的底盘摆在眼位 −Z 1.2 m 处，`debugMode = 4`（纯品红）能看到
  一块约 **1894 × 约 850 px** 的品红四边形 —— 说明**材质、几何、变换、混合都通了**；
- 同一块四边形在 `debugMode = 0`（正常画面）下**几乎全是黑的**，只有很靠下的一条边
  有一点暗色内容；
- `debugMode = 9`（坐标×2 读数）里 **`fragPos.x` 是干净的对象空间斜坡（-0.5→+0.5），
  而 `fragPos.y` 整片饱和**（编码后恒为 1.0，即 `fragPos.y ≥ 0.25`）。

**不成立的行为**（用来排除误解）：

- 不是"着色器没编译"：`debugMode` 4/6/7/8/9 每一档都能改画面，`setParameter` 全部写入成功；
- 不是"参数没传进来"：`debugMode = 7` 读数反解出 `diskScaleNorm ≈ 0.65/4`、`bulgeNorm ≈ 0.24/4`、
  `exposure ≈ 1.0`，与 Kotlin 侧写入值一致；
- 不是"混合把颜色乘没了"：`debugMode = 4` 的品红是**满饱和**的。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Emulator 6.2.1 / SDK BOM 6.2.8 / `DEBUG_GALAXY_MODEL_PROBE = true` |
| 前置 | `editor-asset` 里 `GalaxyDiskScene.usda` 的 `Custom Function` 接 `ND_realitykit_unlit_surfaceshader` |
| 步骤 | 1. 进 Stage（`--ez com.spacetraveler.extra.OPEN_STAGE true`）；2. `galaxy disk debug 4` 与 `debug 0` 各截一张对比；3. `galaxy disk debug 9` 读坐标 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`galaxyDiskQuadBoundingBox()` 把包围盒写成了 `[0, +0.85]³`，而几何是 `±0.5`；
盒子中心因此偏到 `+0.425`，着色器里 `inputs:space = "object"` 的 `fragPos` 跟着整体偏移，
盘坐标算错 → `r` 几乎处处 > 1 → 盘外淡出分支把颜色归零。

- 根因 A（`GalaxyModelMesh.kt:galaxyDiskQuadBoundingBox`）：`BoundingBox(Vector3.ZERO, extent)`。
  单位四边形的顶点是 `±0.5`，盒子却从原点长到 `+0.85` —— **盒子既不包住几何，中心也不在原点**。
- 后果的传播路径：`fragPos` 偏移 → `galaxyDisk.glsl` 里 `vec2 uv = fragPos.xy * 2.0` 偏移 →
  `r = length(uv / squash)` 偏移 → `edgeFade = 1 - smoothstep(0.86, 1.0, r)` 处处 0。
- **第二条同因**：注释里"`BlendingMode.ADD` 下一个像素都不出"是**误判**（见
  [`changes/2026-11-16-galaxy-disk-add-blending.md`](../changes/2026-11-16-galaxy-disk-add-blending.md)）：
  真正的原因是盘被算成全黑，黑 + 加法 = 什么都没加。这条误判把底盘改成了 `TRANSPARENT`，
  而平台又拿不到逐像素 alpha，于是整块四边形按不透明画，盘外的黑变成一块盖住房间的黑板。

**为什么以前没发现**：早先只验到"品红四边形出图"就停了 —— 那一步证明的只是**通道**通，
不证明**坐标**对。`fragPos` 从未被当成可读量；直到加了 `debugMode = 9`（坐标×2 读数）
与 `debugMode = 10`（三轴绝对读数）才把它读出来。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 包围盒改成关于原点对称的 `±extent` | `GalaxyModelMesh.kt:galaxyDiskQuadBoundingBox` |
| 2 | 混合方式改回 `BlendingMode.ADD`，并写明误判与根因 | `GalaxyDiskShader.kt` |
| 3 | 新增 `debugMode = 10`（三轴绝对读数，不放大，能反解偏移量） | `editor-asset/.../galaxyDisk.glsl` |
| 4 | `debugMode` 上限 9 → 10（Kotlin 夹取、指令文案同步） | `GalaxyDiskShader.kt` / `DebugCommandParser.kt` |

**不变式**：

> 单位四边形（`±0.5`、法线 `+Z`）的包围盒必须关于原点对称；
> 否则 `inputs:space = "object"` 的 `fragPos` 会带一个恒定位移，且这个位移**不会报任何错**。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志 | `GALAXY-DISK: 着色器底盘建件 521–761 ms`，同进程无 `GALAXY-MODEL: 烘焙完成` | `模拟器已验证` |
| 截图（逐像素 A/B，模型 on/off 同一进程） | 盘面椭圆等效半宽 主 743 px / 次 334 px → **轴比 0.458**（配方 0.45） | `模拟器已验证` |
| 截图（径向剖面） | 中心 23.8 → 0.2 环 20.8 → 0.4 环 19.5 → 0.6 环 15.2 → 0.8 环 8.7 → 1.0 环 2.5 → 1.2 环 1.1，单调下降 | `模拟器已验证` |
| 混合对比 | `add` 整幅均值 105.59（房间 103.01，不再压黑）；`alpha` 整幅均值 40.24（黑板书） | `模拟器已验证` |
| 「星点仍在盘内」 | **未验证**：`debugMode = 2` 下星点贡献在截图里淹没在房间纹理噪声里，判据不可靠 | `未验证` |
| 帧时间 / GPU 占用 | 模拟器 vsync 与 CPU 上限导致读数无意义（KB C70），留真机 | `未验证` |

**未验证的部分**：

- 星点云与盘面的像素级重合（需要真机或更干净的背景）；
- 真机上 `BlendingMode.ADD` 与模拟器是否一致（模拟器是宿主 GPU 合成，可能有差异）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest -q
```

人工 / 日志判据（无法 JVM 化）：

1. `adb logcat -s GALAXY-DISK:I` 里出现 `着色器底盘建件`，且**没有** `烘焙完成`；
2. `galaxy disk debug 9` 后截图：`fragPos.x` 与 `fragPos.y` **两轴都是斜坡**（有一轴整片饱和就是复发）；
3. `galaxy disk debug 0` 后 A/B（`galaxy model on|off`）：盘面椭圆轴比落在 0.40–0.50。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"能出图"不等于"坐标对"**。先用常量色证明通道，再用坐标读数证明坐标系，两件事分开验。
2. **包围盒不是"随便给个非空值就行"**：平台拿它参与对象空间原点。几何 `±0.5` 就必须对称。
3. **黑 + 加法混合 = 不生效**，这种组合会把"算错"伪装成"混合不支持"。
   判据要选能把两者分开的：常量色（验通道）vs 坐标读数（验坐标系）。
4. 调试档要**分级设计**：`×2` 放大看趋势，`×1` 不带放大看绝对偏移 —— 只留放大档会看不见"偏了多少"。

**如果只能留一句**：出图通不代表坐标通，`fragPos` 必须被当成可读量读出来。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-16 | 模拟器 6.2.1 | `DEBUG_GALAXY_MODEL_PROBE = true`，`debug 0` | —（首次） | — |
| 2 | 2026-11-21 | 模拟器 6.2.1 / 2064×2208 | 全量扫 `BoundingBox(` 时发现 `galaxyDiskQuadBoundingBox` 仍把 `(-e,-e,-e)` 当中心（盒实际覆盖 `[-2e, 0]³`） | **修复 1 只写了"对称"的意图**，没意识到 `BoundingBox(中心, 半尺寸)` 的第一个参数不是 min 角点；当时也没有任何测试卡"盒心在原点"，而只查"盒包住原点"对旧盒照样通过 | 本轮改成 `Vector3.ZERO` 并新增 `SkyLayerBoundsTest` 的"星系盘四边形盒心必须在原点"一条；机制已在 BUG-0164 §12 / KB C77 结案 |

## 9. 未决 / 边界

- 平台是否真的用"包围盒中心"当对象空间原点，**只是与观测一致的推断**（改成对称盒后一切正常）；
  若要坐实，需要在 `debugMode = 10` 下换一个明显非对称的盒子再看读数。本条按"推断"记，不写成结论。
- 探针摆位用了 `PROBE_EYE_HEIGHT_COMPENSATION_M = 0.45 m`（模拟器没有头显位姿，KB C41）；
  真机上这个补偿会把探针略微抬高，属可接受（探针只在调试构建里存在）。
