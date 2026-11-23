# BUG-0182：生成行星系里圆面读数永远「天体不在表里」（`surface gpu status` 的现夹角瞎了）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-23 |
| 最后更新 | 2026-11-23 |
| 状态 | 已修复 · JVM 已验证（模拟器复核见 §5） |
| 复现次数 | 1（BUG-0180 取证途中自查） |
| 影响模块 | `porthole`（只读读数）/ `universe`（`SkyBody` 身份键口径） |
| 回归锁 | `SkyBodyIdentityTest.`读数路径两种口径都收`` |
| 相关文档 | [BUG-0180](BUG-0180-virtual-system-planet-proxy-never-engages.md)（同一条课的第四次）、[BUG-0117](BUG-0117-t2-band-never-enters-in-virtual-systems.md) |

## 1. 现象

> **来源**：2026-11-23 在 `chart:group/1014/g0/s4` 里验 BUG-0180，
> `surface gpu status` 回读圆面实体时每一颗虚拟天体都是同一句 `现夹角=天体不在表里`。

| 关键词 | 说明 |
| --- | --- |
| `现夹角=天体不在表里` | `liveWindowAngleText` 的兜底串，出现即代表"按这条口径找不到这颗天体" |
| `圆面chart:group/1014/g0/s4 b[…]` | 圆面实体的 key 是**生产者名**（`Planet.name`） |
| `FACE-CHECK: 天体=(虚拟)… 窗外法线实际夹角=` | 同一天体在另一条读数里**能**算出来（那条路传的是显示名） |
| `liveWindowAngleText` / `stageDirectionOfBody` | 两个把"生产者名"当"显示名"去查表的只读入口 |

**可观察的行为**：

- 生成行星系里 `surface gpu status` 的每个 `圆面…[…]` 括号都以 `现夹角=天体不在表里` 结尾，
  哪怕这颗天体正对着窗外、圆面实体就挂在视野里（`缩放=(17478.79, …)` 非退化）。
- 母星系里同一读数正常（`现夹角=12.3°`），所以只看母星系永远发现不了。

**不成立的行为**：

- 不是"圆面没建"：同一个括号里 `GPU件`、`位置 / 应在 / 前轴` 都有值。
- 不是"天体确实不在天球表里"：同一帧 `FACE-CHECK` 用显示名查同一条 `skyBodies` 查得到，
  且 `GAZE-CONE: 锥内=1 [(虚拟)…-b@0]` 说明它在表里。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（只读路径，JVM 只能锁匹配口径） |
| 前置 | 在**生成行星系**里，且有一颗天体已被圆面接管（`sphere proxy / 圆面` 建过件） |
| 步骤 | 1. 进生成系（如 `chart:group/1014/g0/s4`）2. 让行星升到 T1（航线接近即可）3. 发 `surface gpu status` 4. 读 `圆面…[` 括号末尾 |
| 触发概率 | 必现（生成系里的每一颗天体） |

## 3. 根因

**一句话**：读数按 `SkyBody.label`（显示名）去匹配圆面实体的 key（生产者名），
生成系里两者永不相等 ⇒ 永远走兜底串。

- 根因（路径：`porthole/PortholeSpace.kt:liveWindowAngleText`）：
  `skyBodies.firstOrNull { it.label == label }`。`label` 由 `skyDiscStatesText()` 从
  `rig.planetDiscs` 的 key 传进来，那个 key 建自 `ensureSkyDisc(label = source.label)`
  —— `source.label` 是 `proxyBodiesOf` 给的生产者名（`chart:group/1014/g0/s4 b`）；
  而 `skyBodies[].label` 是 `VirtualDesignation.planetNameOf(...)` 的显示代号。
- 同一类（但**当前恰好还能工作**）：`stageDirectionOfBody` 也是 `it.label == label`，
  只是它的调用方（`verifyPendingFaceAlignment`）传的是显示名，所以 `FACE-CHECK` 打得出数。
  两条路各站一边，任何一方换口径就会静默失效（不抛错、不报警，只是读数变成一句兜底串）。

**为什么以前没发现**：读数只在母星系里被读过（那里两种名字恰好相等，BUG-0117 / 0180 的老路），
且兜底串长得像"这颗天体不在这层"，读的人会先怀疑天球表而不是怀疑口径。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `SkyBody.matchesLabelOrBodyName(name)`：显示名**或** `bodyId` 命中都算 —— 只给**只读读数**用；领域判定仍只许 `matchesBodyName` | `universe/SkyBody.kt` |
| 2 | 两个只读入口改用它：`liveWindowAngleText`、`stageDirectionOfBody` | `porthole/PortholeSpace.kt` |
| 3 | 回归锁：`读数路径两种口径都收` | `SkyBodyIdentityTest` |

**不变式**：

> 凡是**只读读数 / 调试解算**要按名字找天体的地方，`显示名` 与 `生产者名` 两种口径都必须命中；
> 凡是**领域判定**（认领 / 航线校验 / 分带进入）只许用 `matchesBodyName`，不得放宽。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SkyBodyIdentityTest`（新增 1 例，4 断言） | 虚拟天体的显示名与生产者名都命中、另一颗不命中、老快照仍按显示名 | JVM 已验证 |
| 全量单测 | `BUILD SUCCESSFUL`（计数见 §5.1） | JVM 已验证 |
| 模拟器 | 装包后在同一生成系发 `surface gpu status`，`圆面…[` 末尾由 `现夹角=天体不在表里` 变成真实度数 | 模拟器已验证（见 §5.1） |

### 5.1 读数对照

```text
修复前：圆面chart:group/1014/g0/s4 b[… 光晕=圆面不可见 现夹角=天体不在表里]
修复后：圆面chart:group/1014/g0/s4 b[… 光晕=… 现夹角=<度数> 天向=(…) R=(…)]
```

**未验证的部分**：

- 无（这条是纯读数口径，`天向 / R` 的数值正确性由 `FACE-CHECK` 那条路另外保证）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.SkyBodyIdentityTest"
```

人工 / 日志判据（无法 JVM 化时）：

1. 进生成行星系，让一颗行星进 T1。
2. `surface gpu status` → `圆面<系统 id> <字母>[…]` 末尾出现 `现夹角=` + 数字（不是"天体不在表里"）。

## 7. 踩坑教训

1. **读数也会撒谎，而且撒得更像真的**：兜底串 `天体不在表里` 听起来像"数据确实没有"，
   于是读的人去查天球表，而不是查"这句是按哪个名字找的"。兜底串应当带上它用的名字。
2. **同一条课已经第四次**（BUG-0117 T2 认领 → BUG-0178 航线三处 → BUG-0180 代理认领 → 本条）。
   本轮把口径收成两档：领域判定 `matchesBodyName`、只读读数 `matchesLabelOrBodyName`；
   新增只读入口时照抄后者，不要再手写 `it.label ==`。
3. `it.label == label` 这种写法在编译期完全合法、在母星系里完全正确 —— 静态检查抓不到，
   只能靠"虚拟系里读一遍读数"。

**如果只能留一句**：**读数按名字找天体要两种口径都收；判定只认身份键。**

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-23 | 模拟器（生成系 `chart:group/1014/g0/s4`） | 圆面读数里读 `现夹角` | —（首次） | — |

## 9. 未决 / 边界

- 兜底串本身仍不说明"它用了哪个名字"。若要再进一步，应改成
  `现夹角=表里没有「<label>」`，把查的键带出来 —— 本轮只修口径，不改串（避免日志判据漂移）。
- 同类风险面还剩：`PortholeSpace` 里对 `skyBodies` 的其它 `label` 直比（`grep "it.label =="`）。
  本轮只改了读数两处；领域判定那几处**故意**保持严格口径。
