# BUG-0124：着色器编译失败时 bundle 静默缺材质，地形整块不画

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-17 |
| 最后更新 | 2026-11-29 |
| 状态 | **复发中（#3 已修，锁未覆盖）**：#1 去 BOM / #2 改保留字均已修，但 `GlslReservedWordTest` 不查 BOM、也不扫 `cloudDome.glsl` · 仍缺构建期 bundle 守卫 |
| 复现次数 | 3 |
| 影响模块 | `editor-asset`（打包） · `surface/gpu`（运行时加载） |
| 回归锁 | `app/src/test/…/surface/GlslReservedWordTest.kt`（#2 起）：扫 `planetSurface.glsl` / `planetSurfaceLite.glsl` 的保留字标识符（**不覆盖 `cloudDome.glsl`、不查 BOM**）；打包产物仍靠 §6 的体积 + `NO_ENTRY` / zip 条目数判据 |
| 相关文档 | [BUG-0123](BUG-0123-surface-dark-and-flat-when-grounded.md) §15.4、[KB 06 §4.0.4.3](../../docs/knowledge-base/pico-emulator/06-api-surface.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前效果极差，分析原因，是否因为还有未开发完成的步骤？」

| 关键词 | 说明 |
| --- | --- |
| `NO_ENTRY` / `No entry for path` | 运行时加载失败的日志串 |
| `TerrainChunkMaterial` | 丢失的那一条资产 |
| `ShaderGraphMaterial load failed` | `SpatialPack` 的报错 |
| `一块色块` / `地面没画` | 用户口语 |

**可观察的行为**：

- `land 5` 后窗内地平线以下**没有地形**，看到的是大气穹顶的淡蓝；`T3-DIAG` 依旧报 `在画=24`（实体在、像素不在）。
- 日志：`T3-POOL: loadFromAssetBundle(TerrainChunkScene/Root/TerrainChunk/TerrainChunkMaterial) 失败 -> ResourceLoadingException: {error code: NO_ENTRY …}`，每个槽位重复 24 次。

**不成立的行为**：

- 不是"没进 T3 接管"：`SURFACE-VIEW: T3 地形接管` 照常打印。
- 不是"参数没传"：失败发生在 `loadFromAssetBundle`，比 `setParameter` 早一步。
- 不是"Gradle 构建失败"：`assembleDebug` **退出码 0**、`spatialbundle pack` **退出码 0**、进度打到 100%。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`editor-asset` 打包 + 模拟器运行） |
| 前置 | `terrainChunk.glsl` 被写成**带 UTF-8 BOM**（`EF BB BF`）的文件 |
| 步骤 | 1. 用带 BOM 的编码改写任一 `.glsl`；2. 清 `probe/.CacheData` + `editor-asset/build`；3. `:app:assembleDebug`；4. 装机后 `land 5` |
| 触发概率 | 必现（只要 BOM 在） |

## 3. 根因

**一句话**：`spatialbundle pack` 在某个材质的着色器编译失败时**不报错、也不中止**，只把该材质的
`shader / materialinstance` 条目从 bundle 里丢掉，留下场景条目 —— 于是运行时按路径查不到材质。

- 根因 A（打包）：`spatialbundle.exe pack` 对 `TerrainChunkScene.usda` 只产出 `mesh + scene`，
  没有 `*.shader.data` / `*.materialinstance.data`；退出码仍是 0。实测缺材质时 bundle **423 880 B**，
  正常 **585 051 B**（差 161 KB ≈ 一个编译后的着色器组）。
- 根因 B（触发条件）：`.glsl` 首字节是 `EF BB BF`（BOM）。其它 `.glsl` 都是 `2F 2F 20`（`// `）。
  带 BOM 的 GLSL 编译失败 —— 而失败被吞掉（见根因 A）。
- 根因 C（运行时不响）：`TerrainMeshPool` 只 `Log.w` 一行就继续，槽位照样"建满 24 个"，
  `T3-DIAG` 的 `在画` 统计的是实体可见性，不是像素 —— 画面上什么也没有却全部自洽。

**为什么以前没发现**：§15.4 那条"GLSL 改动没落到画面"当时归因到缓存，实际同时存在这条静默丢弃；
而"编译失败"在构建日志里是**零输出**，只能靠 bundle 体积或运行时 `NO_ENTRY` 发现。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 去掉 `terrainChunk.glsl` 的 BOM（按无 BOM 的 UTF-8 重写） | `editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl` |

**不变式**（修复后必须一直成立）：

> `editor-asset.bundle` 必须含 `TerrainChunkScene/Root/TerrainChunk/TerrainChunkMaterial`；
> 装机后 `T3-POOL` 不得出现 `NO_ENTRY`，且 `着色=24/24`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| bundle 体积 | 423 880 → **585 051 B** | `模拟器已验证` |
| 运行时日志 | `T3-POOL: 槽位建满 24 个 … 着色=24/24`，无 `NO_ENTRY` | `模拟器已验证` |
| 截图 | 窗内重新出现绿色地面带（`land 5` + `sun phase 45`） | `模拟器已验证` |
| APK 内资产一致性 | `pm path` 拉出的 `base.apk` 内 bundle 与构建产物 **sha256 相同** | `模拟器已验证` |

**未验证的部分**：

- 真机；`spatialbundle` 是否有"失败即中止"的开关（未查工具文档）。
- 其它场景（`PlanetSurfaceScene` 等）是否也会在编译失败时被静默丢材质 —— 未逐一构造。

## 6. 复测清单（每次编译后）

```powershell
Get-ChildItem editor-asset\build\spatial\bundle\editor-asset.bundle | Select-Object Length
```

判据（二选一即失败）：

- 体积 **< 550 000 B** ⇒ 大概率缺材质（正常 585 051 B，容差取 ±5%）；
- 日志出现 `NO_ENTRY` / `ShaderGraphMaterial load failed`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **`spatialbundle pack` 的退出码 0 不代表产物完整**：它对单个材质编译失败是"跳过"，不是"失败"。
   每轮改完 GLSL，先看 **bundle 体积**，再看运行时 `着色=24/24`。
2. **不要用 PowerShell `Set-Content -Encoding utf8` 改写 `.glsl`**：Windows PowerShell 5.1 会写 BOM。
   用 `[System.IO.File]::WriteAllText(path, text, New-Object System.Text.UTF8Encoding($false))`。
3. **`T3-DIAG 在画=24` 不能证明画到了**：它统计实体可见性。像素判据要另找（标记色 / 截图）。

**如果只能留一句**：打包工具的"跳过"和"成功"在日志里长得一模一样 —— 用**产物体积 + 运行时加载日志**当判据，别拿退出码当判据。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-17 | 模拟器 | 用 PowerShell 带 BOM 重写 `terrainChunk.glsl` 后清缓存重建 | —（首次） | — |
| 2 | 2026-11-27 | 模拟器 | W1 把云塔高度系数写进 `planetSurface.glsl` / `planetSurfaceLite.glsl` 时用了 `float sample = psValueNoise(...)` | 当时**没有任何守卫**：#1 的结论只写进文档、`T3-POOL 着色=24/24` 只覆盖 `TerrainChunkMaterial`，对新加的两份 `PlanetSurface*` 材质没有等价判据；而 `sample` 恰好是 GLSL ES 保留字 | 表现形式换了：不是 BOM，而是**源码标识符**；丢失的是 `PlanetSurfaceLiteMaterial` / `PlanetSurfaceMaterial`（不是地形），症状是 `surface gpu status` 报 `GPU=已退 CPU`、窗内退化成 CPU 光栅的低模地面。构建日志依旧零输出，只能靠 `matc` 的 `==2606: float sample` 行号反查 |
| 3 | 2026-11-29 | 模拟器 | 本轮改云高光（BUG-0225）时用脚本重写 `cloudDome.glsl`，**写回时带上 UTF-8 BOM** | `GlslReservedWordTest` 只扫保留字、且 glob 是 `planetSurface*.glsl`，**不覆盖 `cloudDome.glsl`、也不查 BOM**；`pack-shaders.ps1` 只校验 bundle 时间戳前进（BOM 下时间戳照样前进） | 丢失的是 `SurfaceSkyMaterial` ⇒ 天空穹顶 `GPU 天空穹顶: 材质加载失败 → NO_ENTRY`，回退成常量色平天空；判据仍是 bundle 体积（1 740 017 B → 约 1 424 000 B）与 zip 条目里 `SurfaceSkyMaterial` 缺失。**新增做法**：`list_params` / 解包 zip 数条目，一次定位是哪个材质没进包 |

### 复现 #2 的根因与修复（2026-11-27）

**根因**：`sample` 是 GLSL ES 3.00 规范里的保留字（reserved keyword），`matc.exe` 编译到
`planetSurfaceLite.glsl` 的云塔高函数处直接报 `ERROR: 1 compilation errors. No code generated.`。
`spatialbundle pack` 按根因 A 静默跳过这两个材质 ⇒ bundle 里只剩 mesh + scene ⇒
运行时 `loadFromAssetBundle(PlanetSurfaceScene/Root/PlanetSurfaceLite/PlanetSurfaceLiteMaterial)`
报 `NO_ENTRY`，`PlanetSurfaceShaderSurface` 记下"GPU 不可用"后退回 CPU 光栅。

**修复**：

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 2 | 变量改名 `sample` → `towerNoise`（`psCloudTowerTopShare`，两份 shader 各一处） | `planetSurface.glsl` / `planetSurfaceLite.glsl` |
| 3 | 着色器入口参数表去掉夹在参数之间的行注释（`PlanetSurfaceShaderParityTest` 的正则按纯参数列表解析） | 同上 |
| 4 | 新增 JVM 守卫 `GlslReservedWordTest`：去注释后按整词扫保留字；并带一条**扫描器自检**（防止正则退化成恒空） | `app/src/test/java/com/spacetraveler/surface/GlslReservedWordTest.kt` |

**新增不变式**：

> 着色器源码里任何标识符都不得是 GLSL ES 保留字；`GlslReservedWordTest` 必须通过。
> 打包产物侧仍按 §6：`editor-asset.bundle` 必须含 `PlanetSurfaceLiteMaterial` 与 `PlanetSurfaceMaterial`。

**为什么这条锁放在 JVM 侧而不是构建期**：`matc` 的报错只在 `spatialbundle` 的 debug 日志里出现，
默认级别零输出；而"标识符是保留字"是纯文本事实，JVM 单测能在 3 秒内判定，不必等一次完整打包。
（真正的构建期 bundle 守卫仍未做，见 §9。）

## 9. 未决 / 边界

- 建议加构建期守卫：`editor-asset` 里加一条 Gradle 校验（bundle 必须含 `TerrainChunkMaterial`，
  或体积下限），失败即 `throw`。本轮**未做**（先修到能看画面）。
- `TerrainMeshPool` 加载失败时是否应**中止接管**（退回 T2 而不是画空）—— 需产品判断，未做。
