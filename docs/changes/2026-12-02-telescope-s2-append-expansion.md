# 修改报告：S2 追加式扩容 —— 星系成员上限可变，前 N 项不换脸

- 日期：2026-12-02
- 触发：施工图 `docs/plans/2026-11-30-telescope-development-plan.md` §7 **S2**（望远镜要在星系内展开 64 个行星系标记）
- 影响面：设计（扩容口径与配方版本）· 代码（`universe/` 两个文件）· 测试（新增 7 条）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 接口 | `systemsOf(galaxy)` 恒生成 `SYSTEMS_PER_GALAXY = 5` 个 | `systemsOf(galaxy, count = SYSTEMS_PER_GALAXY)`；`count ≤ 0` 返回空表 | 施工图 §5.6.1（64 个标记）与 §7 S2 |
| 2 | 新增常量 | 无 | `universe/ProceduralRecipe.kt` 的 `PROCEDURAL_RECIPE_VERSION = 1`，并写清 `+1` / 不必 `+1` 的判据 | 施工图 §5.7 |
| 3 | 不变式 | 未写明 | **追加式扩容**：`count` 只决定列表长度，前 N 项逐字段不变（下标从 0 起拼进种子，不依赖总数、不重排） | 与 BUG-0057 同类风险（"窗里看到的那颗"≠"锁得到的那颗"） |

`galaxiesOf` 与 `expand` **未改**：`expand` 仍用默认值调用，跃迁目标表规模还是 5。

## 2. 展开

### 2.1 为什么上限必须可变

| 消费者 | 需要几个 | 理由 |
| --- | --- | --- |
| 跃迁目标表（`expand`） | 5（`SYSTEMS_PER_GALAXY`） | 目标表越大，捕获锥检索越慢；实际跃迁只用最近那几个 |
| 望远镜星系视图 | **64**（`TelescopeSystemMarkers.MARKER_LIMIT`） | 1° 档像面 61.4 px 的成员盘里，64 个点的平均间距 6.81 px，还能逐个点选；128 个降到 4.81 px 开始糊 |

两者必须**共用同一套生成图**。若望远镜自己调 `ProceduralUniverse` 之外的生成器，或另写一套下标公式，
就会出现"望远镜里看到的那颗行星系"和"锁定到的那颗"是两个目标 —— 这与 BUG-0057
（窗外天体与望远镜里不是同一个方向）是同一种错误形态。

### 2.2 追加式的严格含义

```
seed(index) = SplitMix64(fnv1a64("<galaxy.id>/s<index>"))     // 逐字不动
```

下标直接进哈希，**不掺总数**、不做均匀化、不按总数归一化。所以：

- `systemsOf(g, 64).take(5) == systemsOf(g)` —— 逐字段相同（测试钉住）；
- 已有目标表里的 5 个成员一个都不换脸；
- 因此**不需要** `PROCEDURAL_RECIPE_VERSION + 1`（判据：同 id 生成物有没有变）。

### 2.3 配方版本为什么单独一个文件

`PROCEDURAL_RECIPE_VERSION` 不是给生成器用的，是给**读数与排查**用的：本项目不存 seed
（seed 是 id 的纯函数），真正会换脸的只有配方本身。把它放在只放这一件事的文件里，
让"什么时候该 +1"的判据和常量待在同一页，避免有人改了密度常数却想不起来 +1。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-30-telescope-development-plan.md` | §7 S2 标完成（新增 `ProceduralRecipe.kt` / 改 `systemsOf` / 新增扩容测试） |
| `docs/changes/README.md` | 追加本文一行 |
| `docs/index/files.md` | 新增 `ProceduralRecipe.kt` 与 `ProceduralUniverseAppendTest.kt` 两行；`ProceduralUniverse.kt` 描述补"追加式扩容"探针 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `ProceduralUniverseAppendTest`（7 条） | 同 id 幂等、前五项逐字段相同、id 下标连续到 `-S64`、`count ≤ 0` 空表、非星系目标不展开、`fnv1a64` 与标准向量一致（`""` / `"a"` / `"hello"` / `"Abell 1656-G1/s0"`）、版本常量为 1 | JVM 已验证 |
| `ProceduralUniverseTest`（回归） | 原 12 条全绿（默认规模仍是 5、展开数量仍是层级乘积） | JVM 已验证 |
| `python tools/index/build_index.py --check` | 退出码 0 | — |
| 模拟器 / 真机 | 本轮不涉及渲染，未跑 | — |

## 5. 未决问题

1. **望远镜 64 个标记的接线还没做**：本轮只让上限可变，谁传 64 由 S5 的星系视图决定。
   若 S5 实测"64 个点在同一帧里画不出来"，改的是标记网格的合批方式，不是这里的 `count`。
2. `PROCEDURAL_RECIPE_VERSION` 目前没有消费者（S5 读数才用）。现在加它是为了把判据落成代码，
   不是提前搭抽象 —— 判据注释本身已经是文档承诺。
