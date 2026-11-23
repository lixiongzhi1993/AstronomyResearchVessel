# 修改报告：地形生成途径可在运行时切换（`relief` 调试指令）

- 日期：2026-11-20
- 触发：负责人需求「后续需要多条生成途径效果做交叉对比，甚至混合使用」+ 本轮 A/B 取证时暴露的两处阻塞
- 影响面：设计（调试取证流程）· 代码（`debug.command` / `tablet` / `surface`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 调试能力新增 | 途径只在 **编译期** 常量 `DEBUG_TERRAIN_RELIEF` 里选，换一次要重装一次包 | 新增 `relief <procedural\|earth-dem\|blend:<程序化>:<真实>>`，运行时切换 | 负责人「多条途径交叉对比，甚至混合使用」 |
| 2 | 取证口径修正 | 切途径后船仍在"按旧途径算出的地面上方 N 米" | 切途径后**按同一组 `land` 入参重摆**，保证离地高度、姿态、机位不变 | 2026-11-20 实测：切到 `procedural` 后同一落点离地 2 360 m，超出 T3 上限 87 m ⇒ 画面退回 T2，A/B 比的是渲染器不是途径 |
| 3 | 缺陷修复（另立记录） | `sun phase` 用写死的天顶 `(0,0,−1)` | 天顶由落点子点方向给出 | [BUG-0150](../bugs/BUG-0150-sun-phase-zenith-hardcoded.md) |

## 2. 每条变更的展开

### 2.1 `relief` 指令

- **原来**：`DEBUG_TERRAIN_RELIEF` 是 `const val`，`terrainReliefFor` 直接读它。
  `DebugSwitches` 的注释已写明"要运行时切换需另加一条调试指令（下一轮）"。
- **现在**：
  - 组合根持有 `activeTerrainReliefId`（初值 = 常量），只有 `DEBUG_TERRAIN_RELIEF_BODIES`
    （当前 = 地球）里的天体读它，其余天体恒走程序化；
  - 指令 `relief <id>` 改这个值 → 清 `terrainFieldsByPlanetName`（高度场缓存键里含途径 id）
    → 清 `terrainSurfaceRigBodyLabel` / `terrainSurfaceRigSunDirection`（T3 块只在 `attach`
    时读途径，反照率端口 `usesVertexAlbedo` 是每块写一次的常量）→ 用 `LandRequest` 重摆；
  - 入口校验在 `DebugCommandParser.parseRelief`：格式错**当场拒绝**，不交给运行时兜底。
    `terrainReliefOf` 对未知标识是静默退回程序化，而调试时"静默退回"会读成"改了没效果"。
- **为什么不做成"所有天体都能换"**：真实高程数据只有一份地球，给十颗行星套同一份 DEM
  会长成同一片非洲（`terrainReliefFor` 的判据注释）。

### 2.2 切途径后必须重摆

- **原来的设计**：换途径只重建地形块。
- **新的设计**：换途径后按**最近一次 `land` 的入参**重摆（高度 / 行星 / 经纬度全用原值）。
- **为什么改**：地面高度是**途径**的函数，同一落点在 `earth-dem` 是 −151.5 m、
  在 `procedural` 是 −2 506.8 m、在 `blend:60:40` 是 −2 943.4 m（实测）。不重摆的话
  "离地 5 m"变成"离地 2 360 m"，`SurfaceDrawDistance.canUseTerrainBand` 当场拒绝接管，
  画面退回 T2 曲壳带 —— 三帧里有两帧根本不是同一个渲染器，对比结论无效。
- **影响**：`installDebugLand` 记录 `LandRequest`；`relief` 指令是本轮唯一读它的地方。
- **没覆盖的**：`planet` / `moon` 摆位不进 `LandRequest`（它们没有"离地高度"语义，
  换途径后由用户自行重新摆位）。

### 2.3 顺带确认（不是本轮改的）

- 混合途径的权重算术在设备上对得上：同一落点 `earth-dem` −151.5 m、`procedural` −2 506.8 m，
  `blend:60:40` 实测 −2 943.4 m，与 `(0.6×(−2506.8/6000) + 0.4×(−151.5/11500)) × 11500`
  的手算 −2 944 m 一致（差 0.6 m 来自归一化与夹紧）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0150`](../bugs/BUG-0150-sun-phase-zenith-hardcoded.md) | 新建：`sun phase` 天顶写死 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行（BUG-0150） |
| `docs/changes/README.md` | 加本报告一行 |
| `DebugSwitches.kt` 的 `DEBUG_TERRAIN_RELIEF` 注释 | 补充"运行时切换见 `relief` 指令" |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `DebugCommandParserTest` 新增 2 例（接受三条既有途径 / 拒绝写错的标识）；全量 2 694 例 0 失败 | `JVM 已验证` |
| 模拟器 · 读数 | `relief earth-dem` → 地形高 −151.5 m；`procedural` → −2 506.8 m；`blend:60:40` → −2 943.4 m；三次都 `离地=5.00m`、`视点/上Stage/窗外·上/太阳·地法线` 逐项相同 | `模拟器已验证` |
| 模拟器 · 像素 | 同机位 A/B：`dem vs proc` 平均差 **40.95**（>8 占 65.55%）、`dem vs blend` **42.34**、`proc vs blend` **6.93**（>8 占 16.80%） | `模拟器已验证` |
| 模拟器 · 落点无关 | 撒哈拉（23°N 10°E）与太平洋（0°N 180°E）同一 `sun phase 30` 都是 `太阳·地法线=0.50` | `模拟器已验证` |

**未验证的部分**：真机；`blend` 权重连续滑动（只验了 60:40 一点）；切途径瞬间的画面过渡
（`landing start` 重摆会让船先回 150 m 再降，不是无缝切换）。

## 5. 未决问题

1. `relief` 现在**不在产品路径上**（只是调试指令）。产品默认值仍是 `earth-dem`，
   而它会把地球的 T2 段从 GPU 着色器退回 CPU 光栅 —— 是否保留为默认，等帧率数据。
2. 切途径时"先回 150 m 再降"是 `LandRequest` 的直接后果；若要做无缝对比，
   应改成"按新途径的地形高差平移船位"，属于下一轮。
3. 三条途径的**观感**评判（哪条更像真实地球）本轮没有结论，只有可重复的取证手段。
