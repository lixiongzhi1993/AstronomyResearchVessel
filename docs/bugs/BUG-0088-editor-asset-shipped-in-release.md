# BUG-0088：验证用的 `editor-asset.bundle` 随每个 release 包分发

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-11-14 |
| 状态 | **已修复**（依赖改 `debugImplementation`；本机已验证 APK 内容） |
| 复现次数 | 1（代码审查发现） |
| 影响模块 | 构建配置（`app/build.gradle.kts`）/ 资产打包 |
| 回归锁 | 无单测；判据见 §6（`.apk` 里查 `assets/editor-asset.bundle`） |
| 相关文档 | 审查 [code-review-2026-11-14-gpu](../review/code-review-2026-11-14-gpu.md) §5；KB `pico-spatial-runtime/05-toolchain.md` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：无（审查发现）。

| 关键词 | 说明 |
| --- | --- |
| `editor-asset` / `editor-asset.bundle` | 那个模块与它产出的资产 |
| `ShaderGraphMaterial` / 着色器图探针 | 唯一的使用方 |
| release 包体积 / 产品包里多一份资产 | 玩家可见的后果只有体积 |
| `implementation(project(":editor-asset"))` | 问题的那一行 |

**可观察的行为**：

- 打开 release 包能看到 `assets/editor-asset.bundle`（38 KB），而产品代码从不加载它
  （`MATERIAL_PROBE_ATTACHED = false`）。

**不成立的行为**（用来排除误解）：

- 不是"探针在 release 里真的运行"：开关是 `false`，没有绘制；
- 不是安全隐患：bundle 里只有一份空的着色器图场景，没有凭据或用户数据。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 构建产物（与设备无关） |
| 前置 | `.\gradlew.bat :app:assembleRelease` |
| 步骤 | 1. 解包 release APK；2. 查 `assets/editor-asset.bundle` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`editor-asset` 是**验证用**的开图场景模块，却以普通依赖进了所有构建类型。

- 根因 A（`app/build.gradle.kts`）：`implementation(project(":editor-asset"))` ——
  没有按构建类型区分。
- 根因 B（`universe/adapter/MaterialProbe.kt`）：探针只在 `MATERIAL_PROBE_ATTACHED = true` 时运行，
  默认为 `false`，所以"产品里其实没人用它"这件事没有任何构建期保证。

**为什么以前没发现**：验证期只装 debug 包，release 包只用来打体积数字；
没人去比对两个 APK 里的资产清单。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `implementation(project(":editor-asset"))` → `debugImplementation(...)`，注释写清"这是验证资产、release 不该有" | `app/build.gradle.kts` |
| 2 | `MATERIAL_PROBE_ATTACHED` 的 KDoc 补一句"只能在 debug 构建里打开，release 里没有这个 bundle" | `universe/adapter/MaterialProbe.kt` |

`noCompress += listOf(".bundle")` 保持不变：debug 包里的 bundle 仍需不压缩，才能被 `AssetBundle.load` 直接读。

**不变式**（修复后必须一直成立）：

> `app-release*.apk` 里**不含** `assets/editor-asset.bundle`；`app-debug.apk` 里**含**它。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:assembleDebug` + `:app:assembleRelease` | 两个构建都成功 | 本机已验证 |
| 解包 `app-debug.apk` | 含 `assets/editor-asset.bundle` | 本机已验证 |
| 解包 `app-release-unsigned.apk` | **不含** `editor-asset` 资产 | 本机已验证 |
| debug 包装机冷启进 Stage | 无 `FATAL`，进程存活 | `模拟器已验证` |
| release 包上机运行 | 未做（release 未签名，本轮只验打包内容） | `未验证` |
| 着色器图探针仍可用 | 未复跑（需要把开关改 true 并重装 debug 包） | `未验证` |

**未验证的部分**：

- release 包实际运行（未签名，未装机）；
- 探针在 debug 包里重新打开后的加载行为（改动只涉及依赖归属，但没实测一遍）。

## 6. 复测清单（每次改动构建配置后）

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleRelease
# 解包两个 APK，查 assets/editor-asset.bundle
```

判据：debug 有、release 无。出现"release 里也有"即回归。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"验证用资产"必须和"产品资产"走不同的依赖配置**。`implementation` 是"所有构建类型都有"，
   而验证资产的全部价值在于 debug；写成 `debugImplementation` 是一次性成本，漏了却是永久体积。
2. **资产类问题不能靠读代码发现**，要靠比对产物。这次的判据（解包看 `assets/`）值得固化成发布前检查项。
3. **开关型探针的"默认关闭"给了虚假安全感**：代码没跑，但资产照样进包。

**如果只能留一句**：验证用的资产与代码要走 `debugImplementation` / `src/debug`，否则 release 包里永远多一份没人用的东西。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-14 | 构建产物 | 解包 release APK | —（首次，代码审查发现） | — |

## 9. 后记（2026-12-10）：这个修复的**前提**后来反转了

本记录的第 2 条教训（"资产类问题不能靠读代码发现，要比对产物"）在 26 天后应验了，但方向相反：

- 2026-11-24（`a71e9b6`）起，`PlanetSurfaceShaderSurface` / `GalaxyDiskShader` / `TerrainMeshPool`
  开始从 `asset://editor-asset.bundle` 取**产品材质**；2026-11-30（`ShaderDomeGpu`）、
  2026-12-07（`RoomMeshOccluder`）各自跟上。
- 于是 `debugImplementation` 从"省 38 KB 验证资产"变成了"**release 包零着色器材质**"：
  解包 2026-12-10 的 `app-release-unsigned.apk`，`editor-asset.bundle` **0 条**。
- 现象、根因与修复见 [BUG-0345](BUG-0345-product-materials-missing-in-release-apk.md)。

**留一句给以后**：`debugImplementation` 的判据不是"这份资产现在没人用"，而是"**这份资产里
没有产品路径要的东西**"。资产模块一旦被产品引用，依赖配置必须跟着一起改。

## 10. 未决 / 边界

- 探针**代码**（`universe/adapter/MaterialProbe.kt`、`ParticleProbe.kt`）仍在 `main` source set，
  只是不再携带资产。彻底移除需要把它们移到 `src/debug/java`，而 `main` 侧的调用点（`UniverseStage`）
  必须一并删掉或改用接口注入 —— 这与审查建议的第二种做法一致，但会牺牲"改一个常量就能复验"的便利，
  本轮**不做**，留作余项。
- release 包未上机（未签名）。
