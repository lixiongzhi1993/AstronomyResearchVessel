# 修改报告：组合根上闸（结构规模棘轮）+ 文件级常量块迁出

- 日期：2026-12-05
- 触发：全项目审查 R1 / R3（[code-review-2026-12-05.md](../review/code-review-2026-12-05.md)）
- 影响面：结构 · 测试（`architecture` 契约）· 代码（`tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 结构 | `PortholeEditorHost.kt` 26 062 行，且**无人拦增长**（审查当天又从 24 767 长到 26 062） | 105 个文件级常量迁到同包新文件 `tablet/PortholeEditorHostTuning.kt`（-820 行）；类体剩 25 242 行 | 审查 §3.1：8 个角色共处一类；"先别拆"但不该继续无闸增长 |
| 2 | 结构 | 规模只写在审查文档里，下一次审查才会被读一次 | 新增 `HostBudgetRules`（数据表）+ `HostBudgetTest`（棘轮）：**涨也红、跌也红** | 同 `LayeringRules.frozenEdges` 的既有口径："债务表不许过期" |
| 3 | 度量 | 审查用"行数 / 函数 / 可变字段 / import / 一级包"人工统计 | 测试锁 **4 个结构指标**：`import 行` / `可变字段` / `函数` / `一级包`；**行数不锁**（只进失败信息） | 补注释也会涨行数；锁行数会训练成"红一次改大一次" |
| 4 | 覆盖 | 只有组合根被审 | 预算表同时登记 `porthole/PortholeSpace.kt`（R3） | 第二条巨类同样无闸（10 501 行 / 239 函数 / 136 可变字段） |

## 2. 每条变更的展开

### 2.1 为什么这一轮先上闸、而不是直接拆

审查 §6 的结论是"**不建议**先拆 `PortholeEditorHost`"：`R2` 的 19 包强连通分量还在，
此刻拆只会把 24 767 行变成 30 个互相调用的小文件，环从"一个文件里能看见"变成"看不见"。

但审查同时给出了另一组事实：它在 11-21 → 12-05 之间长了 **73.6%**，而审查写完之后
**当天又长了 1 295 行**（24 767 → 26 062，本轮实测）。也就是说，"等 R2 解开再拆"这段时间里
它每加一个功能就多一块责任，且**没有任何信号**。

所以本轮做的是"让增长变成一次有意识的决定"，而不是拆：

- 结构指标（新增函数 / 字段 / 依赖包）一旦上涨，`HostBudgetTest` 当即红，失败信息里
  带着"为什么允许这么大"和"下一刀摘哪一块"——作者必须选择搬出去，或**显式**上调并写理由；
- 拆掉一块之后数字必须下调，否则同样红（"债务表不许过期"）。

### 2.2 为什么只锁四个结构指标、不锁行数

| 指标 | 变化说明什么 | 会因注释/换行变化吗 |
| --- | --- | --- |
| `import 行` | 又多认识了一组模块 | 否 |
| `一级包`（import 里出现的项目包） | 又多伸进了一个领域 | 否 |
| `可变字段`（带可见性修饰符的 `var`） | DI 容器又多一个可写状态 | 否（局部变量不写修饰符） |
| `函数` | 又多了一段逻辑住在这里 | 否 |
| ~~行数~~ | 可被注释、换行、格式化改变 | **会** |

锁行数的后果是可预见的：补 5 行 KDoc 就要改一次预算，几轮之后所有人都会养成
"红了就把数字改大"的习惯——那正好是这条闸要防的事。行数仍然在失败信息里报出
（`tablet/PortholeEditorHost.kt（实测 25243 行）`），供人工判断"这次是加逻辑还是加注释"。

### 2.3 为什么摘出的常量放在同包新文件，而不是分给各模块

那 105 个文件级 `val` / `const val` 原本排在类体**结束之后**，是纯常量表：
不读实例状态、不被别处 import。搬到同包新文件是**零风险机械移动**（零 import 变更、
零行为变更），先让组合根降下来。

它们最终确实应该跟着"用它的那条机制"走（HUD 刷新间隔 → `hud`，停靠滑行 → `warp`），
但那是后续切片：逐组迁出时预算表跟着下调，每一步都可验证。**本轮不做**，写进
`HostBudgetRules` 的 `nextSlice` 里。

可见性从 `private` 改成 `internal` 是必然代价（同包不同文件 `private` 失效）：
`internal` 仍然只有本模块可见，没有扩大对外契约，也没有新增跨包依赖
（`tablet` 不在 `sdkFreePackages` / `sdkFreeOutsideAdapter` 任何一张表里，
但它多出的 3 条 import —— `debug.DEBUG_TIER_DRILL` / `DEBUG_WARP_DRILL`、
`surface.SurfaceProximity` —— 在改前的 `PortholeEditorHost.kt` 里本来就有，
所以包级依赖边**一条都没新增**）。

### 2.4 判据口径（写清"怎么算")

- `import 行` = `readLines()` 里以 `import ` 开头的行数。
- `一级包` = 上述行里 `import com.spacetraveler.<x>` 的 `<x>` 去重计数。
- `可变字段` = 正则 `^\s*(private|internal|protected)\s+var\s` 的匹配数。
- `函数` = 正则 `^\s*((private|internal|public|protected|open|override|suspend|inline|operator|tailrec|infix|abstract)\s+)*fun\s` 的匹配数。

四个口径都只读源码文本，不编译、不加载类，`:app:testDebugUnitTest` 里毫秒级跑完
（与 `LayeringAudit` 同一做法）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [code-review-2026-12-05.md](../review/code-review-2026-12-05.md) | R1 / R3 两行状态改为"上闸 + 第一刀已完成"，附新实测数字与 `HostBudgetRules` 指针；§3.1 补一段"棘轮为什么先于拆分" |
| `docs/index/files.md` / `symbols.md` / `symbols.json` | 新增文件与迁出的 105 个符号 |
| 本文件 + `docs/changes/README.md` | 新增一条索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过（首轮编译暴露 3 个未解析引用，见 §5 教训） | — |
| `:app:testDebugUnitTest`（全量） | **5 473 例 / 0 失败 / 1 skipped**（较上轮 +2：`巨类的结构规模只许下降` + `计量口径自己也要有锁`） | — |
| 计量口径自锁：合成最小文件（别名 import / `lateinit var` / `suspend fun` / `override fun` / 局部 `var`） | 四个指标逐条对上（3 / 2 / 4 / 2）—— 防止正则失效时指标静默变成 0、闸形同不存在 | JVM 已验证 |
| 负向注入：往类体加 `private var budgetProbeInjected = 0` | `HostBudgetTest` 当场红，报 `超预算：可变字段 实测 357 / 预算 356` + 理由 + 下一刀；移除后全绿 | JVM 已验证 |
| 负向注入：把预算从 507 调到 600 | 报 `已下降：函数 实测 507 / 预算 600` + "债务表不许过期"；改回后全绿 | JVM 已验证 |
| 模拟器冷启 + 进 Stage | 无 `FATAL` / `NoSuchMethodError` / `ClassNotFoundException`（只有系统级 `BoostFramework` 噪声）；`status` 回 `档位=SUBLIGHT 天体=15 弧=13 离地=地球:离面 5 m`；`porthole side` 回 `显示=星空 面=星空 Portal=开`；`scene objects` 回 `根=40 合计=107` | 模拟器已验证 |
| 连拍截图（`shot.py --burst 6`） | 拿到可用帧（非全黑/全白），舱内 + 舷窗星空正常 | 模拟器已验证 |
| `python tools/index/build_index.py --check` | 通过（`symbols.json` 14496 条 / 1391 文件；迁出的 105 个顶层常量以新文件归属登记，`tablet/PortholeEditorHostTuning.kt` 下 105 条） | — |

## 5. 未覆盖 / 未决

| 项 | 说明 |
| --- | --- |
| 真正的第一刀（`FrameContext`） | 按 36 个 `advance*` 抽帧内共享参数对象，再交给 `frame/FrameStage` 列表；这是 `HostBudgetRules` 里登记的 `nextSlice` |
| 常量按机制分组迁出 | 本轮只搬位置，没有按 `hud` / `warp` / `surface` 分组 |
| `PortholeSpace`（R3） | 只上闸（212 import / 136 字段 / 239 函数 / 14 包），没有动结构 |
| 真机 | 未验证（本轮无画面/行为变化，仍是 `未验证`） |
| 索引既有缺口 | `build_index.py` 一直报 `flight/TierTargetKind.kt 没有抽到任何声明`：该文件只有两个**扩展属性** `val ThrottleTier.jumpTargetKind` / `crossingKind`，解析器不认这种顶层扩展属性。属既有缺口，本轮未动 |

**教训（首轮编译失败）**：摘出来的块里有 5 个常量是**带 4 空格缩进**的（历史上从
companion object 里拷出来），按 `^private const val ` 前缀替换会漏掉它们，症状是
`Cannot access 'val …': it is private in file`。机械搬运必须按"声明正则"而不是"行首前缀"。
