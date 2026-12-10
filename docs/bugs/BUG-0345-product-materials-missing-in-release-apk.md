# BUG-0345：release 包里没有任何着色器材质（产品五条通路一起退化）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10 |
| 状态 | **已修复 · 构建期已验证**（release APK 里产品包已在、阶梯包不在；运行时未验证） |
| 复现次数 | 1（2026-12-10 自查：解包 release APK 发现 0 条 `assets/*.bundle`） |
| 影响模块 | `surface` / `porthole` / `universe` / `room`（构建配置） |
| 回归锁 | `tools/asset/verify_bundle.py`（已挂到 `mergeDebugAssets` **与** `mergeReleaseAssets`）+ 解包判据（§6） |
| 相关文档 | [BUG-0088](BUG-0088-editor-asset-shipped-in-release.md)（前提反转）· [修改报告](../changes/2026-12-10-release-asset-packaging.md) · [BUG-0343](BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md) |

## 1. 现象（关键词优先，写用户会说的词）

| 关键词 | 说明 |
| --- | --- |
| `release 包里没有材质` | 现象本身 |
| `editor-asset` / `editor-asset.bundle` / `assets/` | 打包产物里找不到的条目 |
| `debugImplementation` | 根因所在的依赖配置 |
| `debug 包正常、release 包画面全退化` | 同一份代码两种构建类型的差异 |
| `release 包体积 34 MB` | 旧产物（2026-11-14）的体积，说明当时连 GeckoView 都没进去过 |
| `Missing classes detected while running R8` | 同一天暴露的另一个 release 阻塞项（见 §4 第 2 条） |

**可观察的行为**：把 `app-release-unsigned.apk` 解开，`assets/` 下**一条 `.bundle` 都没有**
（2026-12-10 实测：495 个条目，`editor-asset` 命中 **0**）；同一个 APK 的 `classes.dex` 里，
`PlanetSurfaceShaderSurface` / `ShaderDomeGpu` / `TerrainMeshPool` / `GalaxyDiskShader` /
`RoomMeshOccluder` 五个类都在，且都写着 `AssetBundle.load("asset://editor-asset.bundle")`。

**不成立的行为**（用来排除误解）：

- 不是"材质编译失败被跳过"：debug APK 里同一份 bundle 是好的（6.6 MB、`verify_bundle` 通过），
  差别只在**有没有被打进 APK**。
- 不是"release 用另一份资产"：全仓库只有 `asset://editor-asset.bundle` 这一个 URL，
  没有任何 `releaseImplementation` / `src/release/assets`。
- 不是"探针专用的调试资产"：这五条路径全是产品路径（穹顶、地形、行星窗面、星系盘、房间遮挡）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 构建产物（任何机器），解包工具即可 |
| 前置 | 仓库 `app/build.gradle.kts` 里 `editor-asset` 是 `debugImplementation` |
| 步骤 | 1. `.\gradlew.bat :app:assembleRelease`（先过 R8，见 §4）2. 解包 `app-debug.apk` 与 `app-release-unsigned.apk` 3. 比 `assets/*.bundle` |
| 触发概率 | **必现**（只要配置是这样） |

## 3. 根因

**一句话**：2026-11-14 为省 38 KB 把 `editor-asset` 改成 `debugImplementation`（[BUG-0088](BUG-0088-editor-asset-shipped-in-release.md)），
但 2026-11-24 起这个模块开始承载**产品材质**，依赖配置没跟着改 ⇒ release 变体里五个类都去
`AssetBundle.load` 一个不存在的包，五条通路各自静默降级。

- 根因 A（构建配置，`app/build.gradle.kts:113`）：
  `debugImplementation(project(":editor-asset"))` 只把模块加进 debug 变体。release 变体的
  `assembleRelease` 产物里没有 `assets/editor-asset.bundle`。
- 根因 B（时间差，不是代码缺陷但决定了严重度）：`editor-asset` 的职责在 2026-11-24（`a71e9b6`
  备份提交，含 P4-D6a/D6b/D6c）、2026-11-30（`ShaderDomeGpu`）、2026-12-07（`RoomMeshOccluder`）
  三次变更里从"开图验证场景"变成"产品材质容器"，而 BUG-0088 的修复依据（"产品代码从不加载它"）
  从那天起就不成立了。
- 根因 C（可观测性）：五条通路在包缺失时都**静默降级**（`runCatching` + 一行 `Log.w`），
  且降级路径本身是合法的产品形态（CPU 光栅 / 顶点色天空）⇒ 装机后只表现为"画得糙、掉帧"，
  不像"功能缺失"。

**为什么以前没发现**：① 所有验证都装 debug 包；② release 包从 2026-11-14 起就没成功产出过
（R8 缺失类导致 `minifyReleaseWithR8` 直接 FAILED，见 §4 第 2 条），没人有机会解包看；
③ `verify_bundle` 只挂在 `mergeDebugAssets` 上。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `editor-asset` 改回 `implementation`（两种构建类型都带）；阶梯素材拆到新模块 `ladder-asset`（`debugImplementation`） | `app/build.gradle.kts` · `settings.gradle.kts` · `ladder-asset/build.gradle` |
| 2 | 补 R8 的 `-dontwarn`（snakeyaml / smbj 的可选平台类）—— 否则 release **根本构建不出来**，本 bug 无法验证 | `app/proguard-rules.pro` |
| 3 | `verify_bundle.py` 支持 `--scene-root` 单份 scoped，两份模块各查各的场景；A/B 判据（BOM、函数定义）覆盖两份模块 | `tools/asset/verify_bundle.py` |
| 4 | 守卫挂到 `mergeReleaseAssets`（此前只有 debug） | `editor-asset/build.gradle` |
| 5 | 阶梯生成为新模块（变体 GLSL + 阶梯场景），脚本路径同步 | `tools/asset/make-shader-ladder.py` |
| 6 | `ShaderCompileLadder` 改读 `asset://ladder-asset.bundle`；`MaterialProbe` 的"release 里没有这个包"注释作废 | `debug/probe/surface/ShaderCompileLadder.kt` · `debug/probe/porthole/MaterialProbe.kt` |

**不变式**（修复后必须一直成立）：

> `app-release-unsigned.apk` 的 `assets/` 里**必须有** `editor-asset.bundle`，
> 且该包通过 `verify_bundle.py`（产品场景的每个 Material 都在 `AssetInfo` 里）；
> `ladder-asset.bundle` **只允许**出现在 debug APK 里。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/asset/verify_bundle.py` | 通过（`editor-asset.bundle` 1 804 287 B） | 构建期已验证 |
| `verify_bundle.py --bundle ladder-asset... --scene-root ladder-asset/src/main/res3d` | 通过（`ladder-asset.bundle` 4 844 270 B） | 构建期已验证 |
| 解包 `app-debug.apk` | `assets/editor-asset.bundle` **1 804 229 B** + `assets/ladder-asset.bundle` **4 844 111 B** | 构建期已验证 |
| 解包 `app-release-unsigned.apk` | `assets/editor-asset.bundle` **1 804 203 B**，无 `ladder-asset.bundle`；APK 267 MB（含 `libxul.so` 148 MB） | 构建期已验证 |
| `.\gradlew.bat :app:assembleRelease` | BUILD SUCCESSFUL（修复前 `minifyReleaseWithR8` FAILED） | 构建期已验证 |
| `.\gradlew.bat :app:testDebugUnitTest` | 全绿 | JVM |
| release 包装机后窗面/穹顶/地形真的走 GPU | **未验证**（release 只有 arm64-v8a，模拟器装不上；需要真机） | 未验证 |

**未验证的部分**：

- release 包在真机上的运行时行为（材质能否真加载、`NO_ENTRY` 是否消失）；
- 拆分后 `surface ladder` 在 debug 包上重跑一遍（阶梯包体积与 `verify_bundle` 已过，
  编译行为未重测 —— 上一轮读数见 KB C73/C101，改的是打包归属不是 GLSL 内容）。

## 6. 复测清单（每次改动构建配置后）

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleRelease
python tools/asset/verify_bundle.py
python tools/asset/verify_bundle.py --bundle ladder-asset/build/spatial/bundle/ladder-asset.bundle --scene-root ladder-asset/src/main/res3d
python tools/asset/make-shader-ladder.py --check
```

人工 / 产物判据（无法 JVM 化）：

- 解包两个 APK 的 `assets/`：release 有 `editor-asset.bundle`、**没有** `ladder-asset.bundle`；
  debug 两个都有。
- `verify_bundle` 必须退出码 0；出现"材质没进 bundle"即回归（BUG-0124 形态）。
- 出现 `minifyReleaseWithR8 FAILED` 时先看 `app/build/outputs/mapping/release/missing_rules.txt`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **依赖配置是"资产模块的职责"的函数，不是一次性决定**。同一个模块从"验证场景"变成
   "产品材质容器"时，`debugImplementation` 会静默变成"产品缺件"，而代码一行都没改。
2. **"release 构建不出来"会掩盖更严重的问题**。R8 缺类的那个 BUILD FAILED 反过来成了
   保护色：它让"release 没有材质"这件事永远不可能被发现。构建不过，任何"release 会怎样"
   的结论都是空话。
3. **静默降级让缺陷看起来像性能问题**。五条通路都"能跑但很慢/很糙"，只是 CPU 光栅与顶点色
   本来就是合法兜底 —— 所以判据必须是"包里有没有这个文件"，不是"画面像不像"。
4. **守卫要挂在会出包的那个任务上**。`verify_bundle` 挂了两个月，只挂 debug，正好漏掉唯一
   会伤到产品的构建类型。

**如果只能留一句**：资产模块一旦被产品路径引用，`implementation` / `debugImplementation` 的判据
就从"这份资产现在谁用"变成"**这份资产里有没有产品要的东西**"；同时守卫必须挂到 release 上。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 | 构建产物（Windows 本机） | 解包 2026-11-14 与当天的 release APK | —（首次，自查发现；BUG-0088 的修复在 26 天后前提反转） | — |

## 9. 未决 / 边界

- **release 包是否用于提交**：仓库里没有写明赛事/云打包是否用 release 变体。若最终用 debug 包提交，
  本 bug 的**实际影响**就只是"release 分支不可用"；但那是发布路径，不能靠"反正不用"来维持。
- **`ShaderCompileLadder` 仍在 `main` source set**：release 里它的 `BUNDLE_URL` 指向一个不存在的包
  （只在调试指令触发时才加载，失败有日志）。彻底干净需要把调试探针整体搬到 `src/debug/java`
  ——与 BUG-0088 §9 的余项同一件事，本轮不做。
- **release APK 267 MB**：`libxul.so` 148 MB（GeckoView arm64）+ `assets/starmap/observable-tracers.bin`
  25 MB。要不要裁是另一条线（包体策略），本记录不涉及。
- R8 那条 `-dontwarn` 是按 AGP 自己生成的 `missing_rules.txt` 原样抄的；升级 snakeyaml / smbj 后
  应重新看一遍那份文件。
