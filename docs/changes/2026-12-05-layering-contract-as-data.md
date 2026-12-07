# 修改报告：分层契约从 6 个硬编码测试变成数据表 + 扫描器（R13）

- 日期：2026-12-05
- 触发：审查 `docs/review/code-review-2026-12-05.md` R13（自查发现）
- 影响面：工程护栏（`app/src/test/java/com/spacetraveler/architecture/`）· 文档（ADR-0025 §7.2）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 工程护栏 | `LayeringContractTest` 的 6 个方法各锁一条方向（每条要复制一遍检查代码） | 规则落成数据表 `LayeringRules`，检查逻辑只有一份 | R13 |
| 2 | 覆盖范围 | 5 条已修好的方向 + 1 条反向探针 | + 10 条禁止边、8 条冻结边、5 个叶子包、1 个受限包、18 个零 SDK 包、16 个 adapter 例外包、20 个 SDK 债务文件 | R6 / R7 / ADR-0008 / ADR-0025 |
| 3 | 已存在的环 | `surface ↔ porthole`、`platform → autopilot / flight / window`、`universe ↔ warp` 完全无人管 | 冻结在册：新增越界 → 红；修好但没销账 → 也红 | R13 |
| 4 | 护栏自身 | 扫描器逻辑没有测试，解析错就静默全绿 | 新增 `LayeringAuditTest`：临时源码树验子包归属 / `as` 别名 / `adapter/` 例外 / 规则表一致性 | R13 |

## 2. 展开

### 2.1 为什么"每条规则一个 @Test"不可持续

修前的形态：

```kotlin
@Test fun `universe 不得 import surface`() { assertNoImport("universe", "import com.spacetraveler.surface.") }
@Test fun `surface 不得 import universe`() { ... }
```

问题不是写法，而是**新增一条方向 = 复制一个方法**。于是审查里 R6（`surface ↔ porthole`）、
R7（`platform` 反向依赖 3 个领域包）虽然被写进报告，却没有任何测试去锁 —— 下次谁再补一文件，
没人会红。规则数量增长后，"到底锁了哪些方向"只能靠读全文。

现在规则是一行数据：

```kotlin
FrozenEdge(
    from = "porthole", to = "surface",
    files = setOf("porthole/PortholeSpace.kt", /* … */),
    reason = "R6：舷窗渲染读地表 / 天空配方（6 文件），与上一行构成环",
)
```

### 2.2 三种力度，对应三种现实

| 力度 | 表 | 现状 | 违反时 |
| --- | --- | --- | --- |
| 硬规则 | `forbiddenEdges` | 10 条全部实测为 0 | 构建失败 |
| 冻结债务 | `frozenEdges` / `frozenSdk` | 8 条边 + `universe` 20 文件 | 新增失败；修好未销账也失败 |
| 包级约束 | `leafPackages` / `restrictedPackages` / `sdkFreePackages` / `sdkFreeOutsideAdapter` | 5 / 1 / 18 / 16 | 构建失败 |

**"修好但没销账也失败"是刻意的**：债务表一旦允许悄悄过期，它就不再是事实，下次有人照着
过期的表判断"这里本来就允许越界"。上一次 `ADR-0025` 的回潮（`universe ↔ surface` 从 0 长回
1 / 6 文件）正是"文档说已修好、没有可执行的东西在拦"。

### 2.3 为什么扫描器必须自己也有测试

护栏的价值全在"越界就红"。解析器任何一处错都会让护栏**永远绿**，那比没有护栏更糟：

| 容易错的地方 | 后果 |
| --- | --- |
| 只认顶层目录、不认 `surface/adapter/X.kt` 的一级包 | `surface ↔ porthole` 永远查不到 |
| 不认 `import ... as X` | 别名 import 静默漏掉 |
| 不区分 `adapter/` 内外 | `universe` 的 29 个 SDK 文件全被算进债务，表失去意义 |

`LayeringAuditTest` 用 `Files.createTempDirectory` 造最小源码树，逐条验上述三点；
另断言规则表**同一方向不许登记两次**、每条必须写理由、冻结文件集不许为空。

### 2.4 没覆盖的

- 没有引入 detekt / ktlint：规则只在 `:app:testDebugUnitTest` 拦，IDE 里不会即时提示；
- 只扫描静态 `import`：同包内的隐藏依赖、反射、`ServiceLoader` 式装配不在范围内；
- `surface ↔ porthole` 等环仍是**债务**，本次只锁"不许变大"，没有拆环（那属于 R6 / R7）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/review/code-review-2026-12-05.md` | R13 标为已修复；新增 §4.5 说明三种力度与负向验证 |
| `docs/architecture/ADR-0025-planet-data-owner.md` | §7.2 的护栏描述从"5 条方向 + 1 条反向探针"更新为数据表 + 冻结机制 |
| `docs/changes/README.md` | 加本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.architecture.*"` | 12 例全绿（8 条契约 + 4 条扫描器自测） | JVM 已验证 |
| 负向验证：临时给 `math/Vec3.kt` 加 `import com.spacetraveler.universe.SkyBody` | `叶子包不得 import 任何项目包` 立刻红，信息含"文件 + import 行 + 依据"；`git checkout` 还原后全绿 | JVM 已验证 |
| 全量 `:app:testDebugUnitTest` | 579 套 / 5 464 例 / 0 失败（1 条既有 skip） | JVM 已验证 |
| `python tools/index/build_index.py --check` | 退出码 0 | 静态 |

复测命令：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.architecture.*"
```

## 5. 未决问题

- 是否引入 detekt（或自定义 Gradle `verifyLayering` 任务）让规则在 IDE 里即时红。
  当前形态已经能挡住合并，缺的是"写代码时就看见"；引入构建插件的代价是工具链多一个依赖，
  按 `research-before-decide` 应先用一轮实测对比（detekt 规则 DSL 能否表达"冻结文件集"）。
- `surface ↔ porthole` 的拆法（R6）需要先定"窗面装配归谁"，与 `universe ↔ warp`（目标表归谁）
  同属业务归属决策，不在本报告范围。
