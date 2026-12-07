# BUG-0124：着色器编译失败时 bundle 静默缺材质，地形整块不画

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-17 |
| 最后更新 | 2026-12-05 |
| 状态 | **已修复（#4 2026-12-05，结构性：构建期 bundle 守卫上闸）** |
| 复现次数 | 4 |
| 影响模块 | `editor-asset`（打包） · `surface/gpu`（运行时加载） |
| 回归锁 | 构建期 `tools/asset/verify_bundle.py`（挂在 `:editor-asset:verifyBundle`，`mergeDebugAssets` 依赖它 ⇒ 不过就不出包）：源码侧 BOM / 未定义或晚定义的 `ps*` 函数 / 实参个数，产物侧每个 `.usda` 的 Material 与 app 源码引用的路径都必须在 `AssetInfo` 里；另带三条解析器自检下限防止"守卫恒过"。JVM 侧保留 `GlslReservedWordTest`（保留字 + BOM，整目录递归） |
| 相关文档 | [BUG-0123](BUG-0123-surface-dark-and-flat-when-grounded.md) §15.4、[KB 06 §4.0.4.3](../../docs/knowledge-base/pico-emulator/06-api-surface.md)、[修改报告](../changes/2026-12-05-shader-bundle-guard.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前效果极差，分析原因，是否因为还有未开发完成的步骤？」

| 关键词 | 说明 |
| --- | --- |
| `NO_ENTRY` / `No entry for path` | 运行时加载失败的日志串 |
| `TerrainChunkMaterial` | 丢失的那一条资产（#1） |
| `Invalid material from shader graph` | 打包时的真实报错（默认日志级别看不到） |
| `no matching overloaded function found` | `matc` 对"调用了不存在的函数"的报错（#4） |
| `ShaderGraphMaterial load failed` | `SpatialPack` 的报错 |
| `一块色块` / `地面没画` | 用户口语 |

**可观察的行为**：

- `land 5` 后窗内地平线以下**没有地形**，看到的是大气穹顶的淡蓝；`T3-DIAG` 依旧报 `在画=24`（实体在、像素不在）。
- 日志：`T3-POOL: loadFromAssetBundle(TerrainChunkScene/Root/TerrainChunk/TerrainChunkMaterial) 失败 -> ResourceLoadingException: {error code: NO_ENTRY …}`，每个槽位重复 24 次。

**不成立的行为**：

- 不是"没进 T3 接管"：`SURFACE-VIEW: T3 地形接管` 照常打印。
- 不是"参数没传"：失败发生在 `loadFromAssetBundle`，比 `setParameter` 早一步。
- 不是"Gradle 构建失败"：`assembleDebug` **退出码 0**、`spatialbundle pack` **退出码 0**、进度打到 100%。
- 不是"缓存没清"：#4 已清 `MaterialCache` + `BundleCache` + `build/spatial` 重跑，产物依旧缺材质。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`editor-asset` 打包 + 模拟器运行） |
| 前置 | 任一材质对应的 GLSL 在 `matc` 阶段编译失败（BOM / 保留字 / **调用了不存在的函数**） |
| 步骤 | 1. 触发上述任一形态；2. 清 `probe/.CacheData` + `editor-asset/build/spatial`；3. `:editor-asset:spatial_pack_task`；4. 装机后看 `NO_ENTRY` |
| 触发概率 | 必现（只要源码有编译错误）；**且默认日志下零输出**，所以观测成本高 |

## 3. 根因

**一句话**：`spatialbundle pack` 在某个材质的着色器编译失败时**不报错、也不中止**，只把该材质的
`shader / materialinstance` 条目从 bundle 里丢掉，留下场景条目 —— 于是运行时按路径查不到材质。

- 根因 A（打包）：`spatialbundle.exe pack` 对出问题的场景只产出 `mesh + scene`，
  没有 `*.shader.data` / `*.materialinstance.data`；退出码仍是 0。实测缺一份材质时 bundle 体积少 160 KB 量级。
- 根因 B（触发条件）：**四种**已实测的编译失败形态 —— ① `.glsl` 首字节带 `EF BB BF`（BOM）；
  ② 标识符用了 GLSL ES 保留字（`sample`）；③ 调用了**没有定义**的函数；④ 函数定义了但在调用之后
  （GLSL 没有前向声明）。①② 已由 `GlslReservedWordTest` 覆盖，③④ 直到 #4 才有守卫。
- 根因 C（运行时不响）：加载方只 `Log.w` 一行就继续，槽位照样"建满 24 个"，`T3-DIAG` 的 `在画`
  统计的是实体可见性不是像素 —— 画面上什么也没有却全部自洽。

**为什么前三次的锁都没拦住 #4**：`GlslReservedWordTest` 判的是"标识符是不是保留字"，
而 #4 的源码**每个标识符都合法**，错在"少了一个定义"—— 词表类守卫对"引用了不存在的东西"天然无效。
所以 #4 必须换成**基于引用的检查**（C / D 两条判据），不能继续往词表里加东西。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 去掉 `terrainChunk.glsl` 的 BOM（按无 BOM 的 UTF-8 重写） | `editor-asset/…/Assets/terrainChunk.glsl` |
| 2 | 变量改名 `sample` → `towerNoise` | `planetSurface.glsl` / `planetSurfaceLite.glsl` |
| 3 | 恢复被误删的 `psGasEnu` / `psGasCellHash`（#4），放到**所有调用者之前** | 同上两份 |
| 4 | **构建期 bundle 守卫**：`tools/asset/verify_bundle.py` + `:editor-asset:verifyBundle`（`mergeDebugAssets` 依赖它） | `tools/asset/` · `editor-asset/build.gradle` |

**#4 的删除点**：`git log -S` 定位到提交 `9a1386b`（2026-11-30，「登陆许可开关」）—— 该提交在
`psGasCloudAlpha` 一带重排了云团代码，把这两个辅助函数连同注释一起删掉，**调用点留了 5 + 3 处**。
`matc` 报的正是 `'psGasCellHash' : no matching overloaded function found`。
恢复时第一次把定义放在文件末尾（函数定义之后），仍然报同一个错 —— 因为 GLSL 没有前向声明，
**位置本身也是判据**，所以守卫 B 同时检查"存在"与"在首次调用之前"。

**不变式**（修复后必须一直成立）：

> `editor-asset.bundle` 里，每个 `.usda` 声明的 Material 与 app 源码引用的每条
> `<Scene>/Root/...` 路径都必须存在；`python tools/asset/verify_bundle.py` 退出码 0。
> 装机后 `T3-POOL` 不得出现 `NO_ENTRY`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 打包产物（修前） | `materialinstance` **13** 条，`PlanetSurfaceMaterial` / `PlanetSurfaceLiteMaterial` 缺失 | `模拟器已验证` |
| 打包产物（修后） | `materialinstance` **15** 条，15 条源码引用路径全部命中（`miss=0`） | `模拟器已验证` |
| 构建期守卫 · 正路径 | `:editor-asset:mergeDebugAssets` → `> Task :editor-asset:verifyBundle` / `bundle 守卫：通过` / BUILD SUCCESSFUL | `模拟器已验证` |
| 构建期守卫 · 负例 1 | 对着修前的产物（缺 2 材质）跑 → **失败 4 条**，逐条指出缺失的材质名与代码引用文件 | `模拟器已验证` |
| 构建期守卫 · 负例 2 | 临时把 `psGasCellHash` 改名（调用保留）→ **失败 1 条**并给出行号；还原后 SHA256 与改前一致、守卫通过 | `模拟器已验证` |
| `matc` 真实报错（修前） | `--log-level debug` 抓到 `MATC]ERROR: …:4144: 'psGasCellHash' : no matching overloaded function found` + `Invalid material from shader graph` | `模拟器已验证` |
| 装机后画面 | **未做**（本轮按用户 2026-12-05 口径收敛：天体画面效果归专门分支） | `未验证` |

**未验证的部分**：

- 真机；装机后 `着色=24/24` 与人眼画面（材质已进包，但本轮不再投入画面核对）。
- 守卫的 D 条判据只覆盖"字面量形如 `XxxScene/Root/...`"的引用；拼接出来的路径不在覆盖内。

## 6. 复测清单（每次改 `.glsl` / `.usda` 后）

```powershell
# 1. 构建期守卫（<2 s，不需要打包；直接读源码 + 现有产物）
python tools/asset/verify_bundle.py

# 2. 需要重新打包时（守卫挂在 mergeDebugAssets 上，跟着构建自动跑）
.\gradlew.bat :editor-asset:mergeDebugAssets
```

判据（任一即失败）：

- `verify_bundle.py` 退出码非 0，或输出里出现"调用了 X 但没有定义"/"没进 bundle"/"bundle 里没有这条路径"；
- 守卫自检失败（"材料扫描器失效"/"源码扫描器失效"）—— 这说明守卫恒过，比缺材质更危险。

定位打包为什么丢材质：

```powershell
& "$env:LOCALAPPDATA\PICO\sdk\6.2\editor\spatialbundle\spatialbundle.exe" pack `
  -p editor-asset/src/main/res3d/probe -s editor-asset/src/main/res3d/probe/Sources/Scenes `
  -o "$env:TEMP\dbg.bundle" --formats usda --override-output --force-build --recursive `
  --log-level debug --log-file "$env:TEMP\pack-debug.log"
Select-String -Path "$env:TEMP\pack-debug.log" -Pattern 'MATC\]ERROR|Invalid material'
```

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **`spatialbundle pack` 的退出码 0 不代表产物完整**：它对单个材质编译失败是"跳过"，不是"失败"。
   判据只能是**产物内容**，不是退出码。
2. **默认日志级别下，编译错误在构建日志里是零输出**：必须 `--log-level debug --log-file`。
   这也解释了为什么前三次都靠"体积变小"才发现。
3. **不要用 PowerShell `Set-Content -Encoding utf8` 改写 `.glsl`**：Windows PowerShell 5.1 会写 BOM。
   用 `[System.IO.File]::WriteAllText(path, text, New-Object System.Text.UTF8Encoding($false))`。
4. **词表类守卫挡不住"引用了不存在的东西"**：保留字表检查的是"这个词合法吗"，而 #4 的每个词都合法。
   新形态需要新判据（存在性 / 顺序 / 实参个数），不要指望扩充词表。
5. **GLSL 没有前向声明**：把被删的函数补回去时，位置必须早于首次调用 ——
   "补回来了"和"补对位置了"是两件事，实测两者都会报同一个错。
6. **守卫必须带自检**：解析器一旦退化成恒空，守卫会永远通过（前三次正是这个形态）。
   所以 `verify_bundle.py` 里每条扫描都有下限断言。

**如果只能留一句**：打包工具的"跳过"和"成功"在日志里长得一模一样 —— 判据要落在**产物内容**上，并且让它在**构建期**失败。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-17 | 模拟器 | 用 PowerShell 带 BOM 重写 `terrainChunk.glsl` 后清缓存重建 | —（首次） | — |
| 2 | 2026-11-27 | 模拟器 | W1 把云塔高度系数写进 `planetSurface.glsl` / `planetSurfaceLite.glsl` 时用了 `float sample = psValueNoise(...)` | 当时**没有任何守卫**：`T3-POOL 着色=24/24` 只覆盖 `TerrainChunkMaterial`，对新加的 `PlanetSurface*` 材质没有等价判据；而 `sample` 恰好是 GLSL ES 保留字 | 表现形式换了：不是 BOM 而是**源码标识符**；丢失的是 `PlanetSurfaceLiteMaterial` / `PlanetSurfaceMaterial`，症状是 `surface gpu status` 报 `GPU=已退 CPU`。构建日志依旧零输出，靠 `matc` 的 `==2606: float sample` 行号反查 |
| 3 | 2026-11-29 | 模拟器 | 改云高光（BUG-0225）时用脚本重写 `cloudDome.glsl`，**写回时带上 UTF-8 BOM** | `GlslReservedWordTest` 只扫保留字、glob 只覆盖 `planetSurface*.glsl`，**不扫 `cloudDome.glsl`、不查 BOM**；`pack-shaders.ps1` 只校验 bundle 时间戳前进（BOM 下时间戳照样前进） | 丢失的是 `SurfaceSkyMaterial` ⇒ `GPU 天空穹顶: 材质加载失败 → NO_ENTRY`。新增做法：解包 zip 数条目，一次定位是哪个材质没进包 |
| 4 | 2026-12-05 深夜（01:5x–02:0x） | 模拟器 | 提交 `9a1386b`（2026-11-30 登陆许可开关）重排云团代码时把 `psGasEnu` / `psGasCellHash` 的定义删掉，调用点留了 5 + 3 处 | 三次修的都是**词表类**判据（BOM / 保留字），而 #4 的源码每个标识符都合法，错在"引用了不存在的函数"；此外 `GlslReservedWordTest` 只读源码、**从不看打包产物**，`.usda` 里声明了 15 个材质、产物只进 13 个这件事没有任何判据 | 第 4 次触发者不是"我改了 GLSL"，而是**一次无关提交的删除**；现象从"地形不画"变成"GPU 地表整条退 CPU 光栅"。本轮不再补词表，改上**构建期守卫**（存在性 + 顺序 + 实参 + 产物一致性），并让它在 `mergeDebugAssets` 前失败 |

## 9. 未决 / 边界

- **构建期守卫依赖 `python`**：与仓库里 `tools/index/build_index.py` 同一前提（开发机都装了）。
  没有 python 的机器会在 `verifyBundle` 直接失败 —— 这是有意的（静默跳过比失败更危险）。
- **`-–log-level debug` 不进构建**：默认构建仍然看不到 `matc` 的原文；守卫只报"哪个材质没进包"，
  具体 GLSL 行号要靠 §6 的手工命令。若要自动化，下一步是解析 `--log-file` 抓 `MATC]ERROR` 行。
- **`TerrainMeshPool` 加载失败时是否应中止接管**（退回 T2 而不是画空）—— 需产品判断，仍未做。
  本轮按用户口径（画面效果归专门分支）不再推进这一侧。
- **同类静默丢弃可能还存在于别的资产通道**（`spatial` 的 texture / mesh 条目）：本轮只做材质判据，
  因为四次复现都在材质上。
