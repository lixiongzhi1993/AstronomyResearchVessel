# 修改报告：`universe` 的 20 个 SDK 文件搬进 `adapter/`

- 日期：2026-12-05
- 触发：自查 —— [代码审查 R17](../review/code-review-2026-12-05.md)（ADR-0008 §4 的已知残留）
- 影响面：架构 · `universe` 包结构 · 分层契约测试（无产品行为变化）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 包结构 | `universe/` 根目录 20 个文件直接 import `com.pico.spatial.*`（星点 mesh / 贴图 / 天体圆盘 / 探针 / 实体装饰） | 全部 `git mv` 到 `universe/adapter/`，包名 `com.spacetraveler.universe.adapter` | ADR-0008 §1「适配层是唯一碰 SDK 的地方」；`surface` / `telescope` / `cockpit` 已按此分 |
| 2 | 架构债务 | `LayeringRules.frozenSdk` 冻结 20 个文件（"尚未迁进 adapter/"） | **删除整张表**；`universe` 进 `sdkFreeOutsideAdapter` 硬规则 | 债务清零后留空表只会让人以为还能再欠 |
| 3 | 契约测试 | `冻结的 SDK 债务只许减少不许增加`（只核对登记过的文件） | `universe 的非 adapter 文件不得 import 平台 SDK`（核对整个包） | 硬规则比冻结表强：新增越界直接红，不需要登记 |
| 4 | 工具 | 无 | `tools/refactor/` 三个脚本（搬移 / 补 import / 补测试 import） | 20 个文件 × 全仓 import 是机械活，脚本可复跑、可 dry-run |

**没有变化的**：任何渲染结果、任何产品行为、任何公开 API（`universe` 与 `universe.adapter`
之间只有包名变化，类名与签名一个没动）。

## 2. 每条变更的展开

### 2.1 20 个文件搬进 `adapter/`

- **原来的设计**：ADR-0008 §4 写的是"`universe/` 未全量去 SDK 化……星点 mesh（`StarPointMesh`）、
  贴图生成（`StarMapTexture`）、实体构造（`Starfield`）**本身就是渲染适配层**，保留 SDK 类型"。
  也就是承认它们是适配层，但**留在领域包里**。
- **新的设计**：它们的"身份"与"位置"一致了 —— 适配层就该在 `adapter/`。搬移清单
  （与 `frozenSdk` 逐字一致，共 20 个）：

  `BodyImpostorMesh` `BodyImpostorTexture` `DeepSkyAtlas` `DeepSkyMesh` `EarthDiscRefresher`
  `MeshProbe` `OrbitRingMesh` `PlaneProbe` `PortalMaterialProbe` `ResourcePoolProbe`
  `SkyBackdropCover` `SkyDome` `StarGlareTexture` `StarPointMesh` `Starfield` `SunDiskMesh`
  `UniverseWorldDecorator` `VoidGalaxyImpostor` `VoidGalaxyMesh` `VoidSkyBackdrop`

- **为什么改**：包的位置是**读者唯一能看的分层信号**。同一个包既放"星表布局的纯函数"
  又放"创建 ECS 实体的代码"，任何"这个包能不能单测"的判断都只能靠逐个文件看 —— 这正是
  R17 说的"领域包实为领域+渲染"。`universe` 93 个根文件里 20 个吃 SDK，比例上不是"个别例外"。
- **影响**：所有引用方（35 个 main 文件 + 测试）的 import 全部改写；`universe` 根目录现在
  `rg "^import com\.pico" app/src/main/java/com/spacetraveler/universe --glob "!**/adapter/**"`
  **无输出**。
- **没覆盖的**：`universe` 根目录还有 6 个文件 import `android.*`（`DeepSkyCatalog`、
  `GalaxySkyTexture`、`GalaxySkyTextureCache`、`HomeGalaxyPanorama`、`StarCatalog`、
  `StarMapTexture` 等，主要是 `android.graphics.Bitmap`）。它们**不属于**这条规则的范围
  （规则核对 `com.pico.*`），本轮不动 —— 见 §5 未决 1。

### 2.2 `frozenSdk` 删除、进硬规则

- **原来的设计**：`LayeringRules.frozenSdk` 是"已经有越界，冻结在册，只许减少"的债务表。
  测试逻辑：实际集合 − 登记集合 必须为空（新增越界要登记）、登记集合 − 实际集合 必须为空
  （修好了要销账）。
- **新的设计**：债务清零，表删除。`universe` 与 `surface` / `telescope` / `cockpit` 一样
  进 `sdkFreeOutsideAdapter`，由现有那条 `渲染包的非 adapter 文件不得 import 平台 SDK` 统一核对。
- **为什么改**：冻结表的价值是"允许欠着但看得见"。清零之后它的唯一作用是把**未来**的越界
  变成"先登记再放行"，方向反了。
- **影响**：`LayeringContractTest` 换掉一个用例；`LayeringAuditTest` 去掉 frozenSdk 的一致性检查。
- **没覆盖的**：无。若将来真需要再欠，应该重新设计表（例如带到期日），不是把这张空表留着。

### 2.3 三个脚本与两个真实坑

| 脚本 | 做什么 | 踩到的坑（已写进脚本注释） |
| --- | --- | --- |
| `move_universe_sdk_files.py` | 20 个 `git mv` + 改包名 + 改写全仓 import（默认 dry-run） | 顶层符号抽取漏了 `suspend fun` → `probeMeshAnchors` / `runMeshPoolProbe` 四条 import 没改写 |
| `add_universe_imports.py` | 给搬移后互相引用的文件补 import | 第一版按整段文本匹配，KDoc 里提到的 `WarpApproachRig` 也被当成"用到却没 import" |
| `add_test_imports.py` | 给测试补 461 条 import（测试原来靠同包可见性） | 必须排除 **private 顶层声明**：`DeepSkyMesh.kt` 的 `private fun dot` 补 import 会 `Cannot access` |

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0008-domain-sdk-boundary.md` | §4 残留项标为已收口、§5 增加 `universe` 的命令与期望 |
| `docs/review/code-review-2026-12-05.md` | R17 行标 ✅、§3.5 补收口动作、第六/七批进度、优先级表第 8 行 |
| `docs/index/files.md` | 20 个文件的路径与探针更新（`universe/X.kt` → `universe/adapter/X.kt`），`LayeringRules` 描述 |
| `docs/index/symbols.md` / `symbols.json` | 重新生成 |
| `docs/changes/README.md` | 索引加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` / `compileDebugUnitTestKotlin` | 通过（0 错误） | — |
| `:app:testDebugUnitTest` 全量 | **5 471 例 / 0 失败 / 1 跳过**（与迁移前同数） | — |
| 负向注入：往 `universe/SkySpherical.kt` 加 `import com.pico.spatial.core.math.Vector3` | 两条规则同时红（通用 adapter 规则 + `universe` 专属断言），移除后 0 失败 | — |
| `rg "^import com\.pico" .../universe --glob "!**/adapter/**"` | 无输出 | — |
| 模拟器：装新 APK 冷启 + 舱内 Stage | 无 `FATAL` / `NoSuchMethodError` / `ClassNotFoundException`；`SKY-PROFILE 已应用程序化档 … 星系=1`、`SKY-FOLLOW` 正常，`ST/cruiseOrbitRings` 在帧明细里（1 次 137 ms 属冷启首帧） | 模拟器已验证 |
| 模拟器：`porthole side` / `porthole list` | `显示=星空 面=星空 Portal=开`、`1 扇 … 墙=前墙` —— 舷窗星空（`StarPointMesh` / `DeepSkyMesh` / `Starfield` 全在搬走的 20 个里）照旧 | 模拟器已验证 |
| 模拟器：`scene objects` | 根=44 / 合计=236 / 类=5，网格 201 件（含 `CloudDome` / `AtmosphereDome` / `Arm`）—— 实体构造没因包名变化丢件 | 模拟器已验证 |
| 模拟器：`hud item star_map` 放出 → 收起 | `HUD-4: 星图 → 放出`、帧明细里有 `ST/starMap` 3–4 ms，收起回执正常；同批连拍 6 帧全部合格（均值 62.65、方差 55.34、无半帧黑带） | 模拟器已验证 |

## 5. 未决问题

1. **`android.*` 的 6 个文件**：`Bitmap` / 纹理构造严格说也是渲染适配，但它们在 JVM 单测里
   能跑（`Bitmap` 只在运行期用到），所以没有被 `LayeringRules` 记为债务。要不要一起搬，
   取决于"`adapter/` 的判据是 `com.pico.*` 还是'不可单测'" —— 这是设计口径问题，留给下一次。
2. **天体圆盘的像素标定没重做**：本轮只验了"能画、不崩、件数不变"（`porthole side`、
   `scene objects`、连拍合格），**没有**对搬动前后的画面做逐像素 A/B —— 因为纯包位置变化
   理论上零像素差，做 A/B 的收益低于成本。若将来有人怀疑"某次改动影响了圆盘"，起点应选
   本报告之前的提交，而不是这里。

## 6. 复现方式

```powershell
python tools/refactor/move_universe_sdk_files.py --dry-run   # 看要搬哪些、改哪些 import
python tools/refactor/add_universe_imports.py                # 补 universe 家族内部
python tools/refactor/add_test_imports.py                    # 补测试
.\gradlew.bat :app:testDebugUnitTest
python tools/index/build_index.py --check
```
