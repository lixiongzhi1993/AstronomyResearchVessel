# 修改报告：资产打包拆分 —— 产品材质随 release 出包，编译阶梯只进 debug

- 日期：2026-12-10
- 触发：实施天体预热方案 P6（资产包裁剪）时自查发现「release 包里 0 条 `.bundle`」⇒
  产品五条着色器通路在 release 里全部静默降级（[BUG-0345](../bugs/BUG-0345-product-materials-missing-in-release-apk.md)）
- 影响面：构建配置（`app` / `editor-asset` / 新模块 `ladder-asset`）· 资产管线（`tools/asset/`）· 文档

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 构建配置（缺陷修复） | `editor-asset` 是 `debugImplementation` | `implementation`（debug + release 都带） | BUG-0345：release APK 里 `editor-asset` 命中 0 条 |
| 2 | 构建配置（新增模块） | 阶梯素材（14 份 20 万行 GLSL + `CompileLadderScene.usda`）与产品材质同住 `editor-asset` | 拆到 `ladder-asset` 模块，`debugImplementation` | P6；阶梯是纯调试素材，却让产品包从 1.5 MB 涨到 6.6 MB |
| 3 | 资产管线（守卫） | `verify_bundle.py` 只针对单一根、只挂 `mergeDebugAssets` | `--scene-root` 单份 scoped；两份模块各查各的；A/B 判据覆盖两份 `.glsl`；挂到 `mergeReleaseAssets` | 一份守卫查两个 bundle 会把另一模块的材质误判成缺件；release 才是会伤到产品的构建 |
| 4 | 构建配置（R8） | `proguard-rules.pro` 只有一行注释，`minifyReleaseWithR8` 直接 FAILED | 按 AGP 生成的 `missing_rules.txt` 补 `-dontwarn`（snakeyaml / smbj 可选平台类） | 不补则 release 构建不出来，第 1 条无法验证 |
| 5 | 运行期常量 | `ShaderCompileLadder.BUNDLE_URL = asset://editor-asset.bundle` | `asset://ladder-asset.bundle` | 阶梯材质搬走了；材质**路径**（`CompileLadderScene/Root/...`）不变 |
| 6 | 生成脚本 | 变体 GLSL 与阶梯场景写在 `editor-asset/.../probe/Sources/` | 写到 `ladder-asset/.../ladder/Sources/`；源 `planetSurface.glsl` / `PlanetSurfaceScene.usda` 仍读产品模块 | 生成物与产品源分离，`--check` 仍能判过期 |

---

## 2. 每条变更的展开

### 2.1 `editor-asset` 必须随 release 出包（变更 1）

- **原来的设计**（[BUG-0088](../bugs/BUG-0088-editor-asset-shipped-in-release.md) §4，2026-11-14）：
  `editor-asset` 只是"验证 `ShaderGraphMaterial` 通道的开图场景（38 KB）"，产品代码从不加载它，
  所以写成 `debugImplementation`，删掉探针后再写 `implementation` 会"让每个 release 包都常驻一份
  永远不用的资产"。
- **新的设计**：`implementation(project(":editor-asset"))`。判据写成可断言的一句话：
  > `app-release-unsigned.apk` 的 `assets/` 里必须有 `editor-asset.bundle`，且该包通过
  > `verify_bundle.py`；`ladder-asset.bundle` 只允许出现在 debug APK 里。
- **为什么改**：2026-11-24（`a71e9b6`）、2026-11-30（`ShaderDomeGpu`）、2026-12-07
  （`RoomMeshOccluder`）之后，这个模块装的是**产品材质**：行星窗面（`PlanetSurfaceShaderSurface`）、
  穹顶（`ShaderDomeGpu`）、地形块（`TerrainMeshPool`）、星系盘（`GalaxyDiskShader`）、
  房间遮挡（`RoomMeshOccluder`）全部 `AssetBundle.load("asset://editor-asset.bundle")`。
  解包 2026-11-14 与 2026-12-10 的 release APK：`editor-asset` 命中 **0 条**。
  BUG-0088 的修复依据（"产品代码从不加载它"）从 2026-11-24 起就不成立了。
- **影响**：release APK 多 1.8 MB（拆分后），换来五条着色器通路在 release 里真的存在。
- **没覆盖的**：release 包上机后的运行时行为（release 只有 `arm64-v8a`，模拟器装不上，需真机）。

### 2.2 阶梯素材独立成模块（变更 2）

- **原来的设计**：`editor-asset/src/main/res3d/probe/` 同时装产品场景与 `CompileLadderScene.usda`；
  后者引用 14 份从 `planetSurface.glsl` 派生的 20 万行变体（`planetSurfaceL*.glsl`）。
- **新的设计**：

```
editor-asset/     （产品材质）   planetSurface.glsl / planetSurfaceLite.glsl / cloudDome.glsl /
                               terrainChunk.glsl / galaxyDisk.glsl / ProbeScene.usda / …
ladder-asset/     （只进 debug） planetSurfaceL{Skeleton,Height,Lf,DemNorm,Norm,Normal,Albedo,
                               Terrain,Clouds,Haze,NoCloud,32Thin,32Full,Uext}.glsl +
                               CompileLadderScene.usda + 两张 64 px 探针贴图（复制）
```

- **为什么改**：单份阶梯着色器的 `*.shader.data` 约 0.48 MB，13 档压进产品包后
  `editor-asset.bundle` 从 1.5 MB 涨到 **6.65 MB**；且每次 `spatialbundle pack` 都要重编
  这些图（本机实测阶梯包全量打包 51 s）。它们对玩家零收益。
- **实测**：`editor-asset.bundle` **6 645 517 → 1 804 287 B**（−73%）；
  `ladder-asset.bundle` **4 844 270 B**（debug 才带）。
- **没覆盖的**：debug APK 总体积没变小（两份都在，6.65 MB ≈ 1.80 + 4.84），收益在 release 与构建时长。
  要更小就得把 `ProbeScene` 等调试场景也拆出去 —— 那是另一条线。

### 2.3 守卫按 bundle scoped（变更 3）

- **原来的设计**：`verify_bundle.py` 的 C（场景里的 Material 必须在 `AssetInfo` 里）与
  D（app 源码里的路径字面量必须在包里）都扫**全部** `.usda` 与**全部**源码字面量，
  因此只对"一个包装全部场景"成立。
- **新的设计**：
  - `--scene-root`（默认产品模块）决定判据 C 扫哪些 `.usda`；
  - 判据 D 只查**属于本包场景**的字面量（字面量第一段必须是 `scene_root` 下某个 `.usda` 的文件名）；
  - 判据 A/B（BOM / 未定义函数 / 实参个数）覆盖两份模块的全部 `.glsl`；
  - `editor-asset` 的 `verifyBundle` 同时挂到 `mergeDebugAssets` 与 `mergeReleaseAssets`；
    `ladder-asset` 有自己的 `verifyLadderBundle` 挂 `mergeDebugAssets`。
- **为什么改**：不 scoped 的话，产品包会因为"没有 `CompileLadderScene` 的材质"而恒失败；
  这正是"守卫看起来在、其实被绕过"的同型问题（BUG-0124）。

### 2.4 R8 缺失类（变更 4）

- **原来的设计**：`proguard-rules.pro` 只有一行注释（"与官方示例一致，暂无额外规则"）。
- **新的设计**：按 AGP 自动生成的 `app/build/outputs/mapping/release/missing_rules.txt` 原样补
  `-dontwarn java.beans.* / javax.el.* / org.ietf.jgss.*`。
- **为什么改**：AGP 8.x 把"缺失类"当**构建失败**：`ERROR: Missing classes detected while running R8`，
  `:app:minifyReleaseWithR8 FAILED`。这些类在 Android 上不存在、对应代码路径也不用
  （snakeyaml 的 JavaBean 内省与 EL 脚本；smbj 的 Kerberos/GSSAPI 分支）。
  不补这一条，"release 有没有材质"永远无法验证 —— 它本身就是 BUG-0345 的掩护。
- **没覆盖的**：升级 snakeyaml / smbj 后要重看一遍 `missing_rules.txt`。

### 2.5 阶梯探针改读新包（变更 5、6）

- `ShaderCompileLadder.BUNDLE_URL` → `asset://ladder-asset.bundle`；13 档材质**路径不变**，
  所以 `STEPS` 表与产品日志格式都不动。
- `tools/asset/make-shader-ladder.py`：`ASSET_DIR` / `SCENE_DIR` 指向 `ladder-asset`，
  `SOURCE_GLSL` / `SOURCE_SCENE` 仍指向产品模块（派生源是产品文件）。
  `--check` 已跑：14 份变体 + 场景全部"校验通过"。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0345-...md`](../bugs/BUG-0345-product-materials-missing-in-release-apk.md) | 新建：现象 → 根因 → 修复 → 验证 → 复测清单 |
| [`docs/bugs/BUG-0088-...md`](../bugs/BUG-0088-editor-asset-shipped-in-release.md) | 新增 §9 后记：该修复的**前提**在 2026-11-24 反转，指向 BUG-0345 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行（BUG-0345） |
| [`docs/handover/2026-12-10-warmup-implementation-checkpoint.md`](../handover/2026-12-10-warmup-implementation-checkpoint.md) | P6 标完成并换成实测数字；新增 P6b（release 打包） |
| [`docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md`](../perf/2026-12-10-planet-surface-shader-gpu-feasibility.md) | §13 的"包内场景数 9 / `CompileLadderScene.usda` 680 953 B"补一行时点说明（数字是拆分前的） |
| `docs/knowledge-base/pico-emulator/05-observed-limits.md` | C73 / C101 的证据路径改成 `ladder-asset/...`；补一行"2026-12-10 拆到只进 debug 的模块" |
| `docs/knowledge-base/CHANGELOG.md` | 追加一行 |
| `app/build.gradle.kts` · `settings.gradle.kts` · `editor-asset/build.gradle` · `ladder-asset/build.gradle` · `app/proguard-rules.pro` · `.gitignore` | 构建配置与注释 |
| `tools/asset/verify_bundle.py` · `tools/asset/make-shader-ladder.py` | 两模块 scoped 与路径 |
| `debug/probe/surface/ShaderCompileLadder.kt` · `debug/probe/porthole/MaterialProbe.kt` | 常量与作废的 KDoc |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/asset/verify_bundle.py` | 通过（`editor-asset.bundle` 1 804 287 B） | 构建期已验证 |
| `verify_bundle.py --bundle ladder-asset/... --scene-root ladder-asset/src/main/res3d` | 通过（`ladder-asset.bundle` 4 844 270 B） | 构建期已验证 |
| `python tools/asset/make-shader-ladder.py --check` | 14 份变体 + 场景"校验通过"，退出码 0 | 构建期已验证 |
| 解包 `app-debug.apk` | 两份 bundle 都在（1 804 229 B + 4 844 111 B） | 构建期已验证 |
| 解包 `app-release-unsigned.apk` | `editor-asset.bundle` 1 804 203 B，无 `ladder-asset.bundle` | 构建期已验证 |
| `.\gradlew.bat :app:assembleRelease` | BUILD SUCCESSFUL（修复前 `minifyReleaseWithR8` FAILED） | 构建期已验证 |
| `.\gradlew.bat :app:testDebugUnitTest` | 全绿 | JVM |
| `python tools/index/build_index.py --check` | 退出码 0 | JVM |
| release 包装真机后五条着色器通路真的走 GPU | **未验证**（release 只含 arm64-v8a） | 未验证 |
| debug 包上重跑 `surface ladder` | **未验证**（包与守卫已过，编译行为未重测） | 未验证 |

---

## 5. 未决问题

1. **release 包是否用于赛事提交 / 云打包**：仓库没写。若最终用 debug 包提交，本改动的收益是
   "发布路径可用"而非"提交包变了"。这一条要开发人员确认后写进赛事文档。
2. **要不要把调试探针整体搬进 `src/debug/java`**：`ShaderCompileLadder` 仍在 `main`，
   release 里它的 URL 指向不存在的包（只在调试指令触发时才会 `load`，失败有一行日志）。
   与 BUG-0088 §9 的余项同一件事，本轮不做。
3. **release APK 267 MB**：`libxul.so` 148 MB + `assets/starmap/observable-tracers.bin` 25 MB。
   包体策略是另一条线，本报告不涉及。
