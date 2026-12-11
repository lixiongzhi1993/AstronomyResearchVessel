# 修改报告：天星花蜜改为即时抓握、姿态恒平放、取消"没放平就吃不到"

- 日期：2026-12-11
- 触发：负责人当天 14:0x 的修改需求（原话）：①「花被抓握移动，只会位置移动，姿态不会变始终保持平放，以此确保鸟吸食花蜜的动作不会歪斜，并且鸟都可以吸食花蜜，取消花姿态不对时无法吸食的设计」；②「花的抓握属于即时抓握，不需要等 3 秒才能抓握」。
- 影响面：需求（修正 2026-12-11 §c 与 §8 的两条细则）· 设计（[`hummingbird-companion.md`](../design/hummingbird-companion.md) §14、[`store.md`](../design/store.md) §4.3、[`grab-interaction.md`](../design/grab-interaction.md) §4.3）· 代码（`interaction` / `tablet` / `companion` 三个包）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 花 = `GrabMode.SELF_LOCKING`：贴住 + 握拳满 3.0 s 才起拖 | 花 = `GrabMode.INSTANT`：握拳贴住当帧起拖 | 负责人原话② |
| 2 | 需求修正 | 花跟手腕一起转（`CabinFurnitureGrab` 把腕部偏航传给端口，端口自己忽略） | 花**不接受偏航**（`FurnitureGrabPort.acceptsYaw = false`），偏航钉在 0，读数写"固定" | 负责人原话①「姿态不会变始终保持平放」 |
| 3 | 需求修正 | 花形态 / 放平不合格 ⇒ 采蜜被拒：飞过去发焦急鸣叫 + 气泡「没有在平面放好，啾啾吃不到」 | **整条门控删除**：花存在且有蜜 ⇒ 鸟就能来吃 | 负责人原话①「取消花姿态不对时无法吸食的设计」 |
| 4 | 设计补充 | `CabinFurnitureGrab` 同一帧多件重叠时按"壳距离最近"选 | 按 `GrabPartPriority` 选：即时优先，同语义内按登记序 | `grab-interaction.md` §4.3（2026-12-08 用户定，此前只在座舱实施） |

## 2. 展开

### 2.1 花为什么该是即时抓握

旧口径把花归为"误抓代价大"（抓到半空会让「来吃饭」一直失败），所以走 3 s 自锁定。
负责人的新口径推翻了这个前提：**花是被反复摆位的东西** —— 想让鸟来吃，玩家会挪几十厘米找位置，
每挪一次都握 3 s 会让人干脆不摆。而"挪错"的代价本来就不该存在（见 §2.3）。

对比同样即时的东西：平板本体、摇杆杆身、唱片机中心件 —— 都是"抓着就用"的部位。
语义差别只在 `interaction/GrabHold` 的状态机里（`INSTANT` 当帧 `GRABBED`），
`CabinFurnitureGrab` 只按 `state.mode` 打不同日志。

### 2.2 姿态锁写进接口，而不是让端口偷偷忽略参数

`FurnitureGrabPort` 新增 `acceptsYaw`（默认 `true`），天星花蜜端口覆写为 `false`。

- `CabinFurnitureGrab.yawOffset` 对这类件恒返回 0；
- `furniture status` 写「偏航=固定（不跟手腕转）」，不再显示一个假的 `偏航=90°`；
- `furniture turn` 直接回「不跟手腕转（姿态恒平放，只挪位置）」。

**为什么不复用"端口内部忽略 yaw"**：那种写法会让读数与实物不一致。日志显示转了 90°、
花其实没转 —— 下次排查"花为什么歪了"会白查一轮（`coding-standards.mdc`：日志要能指到事实）。

落位侧同样只写位置：`StarNectarRig.moveTo` 只设 `TransformComponent.position`，
根实体姿态沿用加载时（直立）。所以"只改位置 ⇒ 恒平放"在放置与拖动两条路径上都成立。

### 2.3 取消"没放平就吃不到"

删掉的是 `CompanionSystem.startEating` 里这一段门控：

- `CompanionRoam.isFlatOnSurface(..., marginM = 0f)` 为假 → 气泡 + `CHIRP_ANXIOUS` + 20 s 冷却 + 拒绝。

删掉之后的行为：只要 `nectar != null` 且 `nectarState.depleted == false`，就飞过去吃。
采食点是 `rig.headM() + UP × FLOWER_FEED_HOVER_UP_M`（跟着花走），所以花在桌上、半空、
桌沿都能吃 —— 鸟落到花头上方悬停。

**保留的部分**：

- `placeNectar` 仍做吸附（底面吸到低于眼睛的水平面），只是 `放平=` 变成**诊断读数**；
- `EAT_FLY` 超时的 12 s / 20 s 重试冷却仍生效（那是"飞不到"，不是"不合法"）；
- `CompanionSound.CHIRP_ANXIOUS` 与音频素材保留（"着急"音色的唯一来源，将来飞不到 / 被反复打断时要用），
  但**当前没有事件触发它**，已在枚举注释里写明。

### 2.4 顺带补上的优先级规则

花变即时之后，它与栖杆物理上可以挨着（都放在桌上）。旧 `CabinFurnitureGrab` 按"壳距离最近"
选部位，手卡在两者之间会随机选中一件 —— 想挪花却等满 3 s 把鸟的栖杆搬走。

改为调用既有的 `interaction/GrabPartPriority`（`grab-interaction.md` §4.3 定的统一规则：
即时优先 + 同语义内登记序）。这是**把设计里已有的口径补实施到第二处**，不是新规则。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/hummingbird-companion.md` §14 | 顶部加 14:0x 修正块；§14.1 表格改为"花＝即时"，补姿态锁与同帧优先；§14.2 第 4 条改为"`放平` 只是读数、不再是采食门控"；§14.4 补一句"花不会因姿态被拒绝采食" |
| `docs/design/store.md` §4.3 | 「可采食判据」整段改写：只要花在、还有蜜就能吃；花是即时抓握 |
| `docs/design/grab-interaction.md` §4.3 | 实施状态追加"2026-12-11 又接上一处：`CabinFurnitureGrab.nearestPortId`" |
| `docs/design/glossary.md` | 未改（没有新名词。"即时抓握 / 自锁定抓握"是既有术语） |
| `docs/changes/2026-12-11-companion-prop-grab.md` | 顶部加"已被后续修正"指针（花的部分作废，栖杆部分仍有效） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM：`CabinFurnitureGrabTest`「两件重叠时即时部位优先」 | 花（即时）与栖杆（自锁定）同时够得到 ⇒ 当帧抓起花、栖杆不起拖 | 已验证（JVM） |
| JVM：`CabinFurnitureGrabTest`「不接受偏航的件手腕怎么转都不传偏航」 | 腕转 90° ⇒ 端口收到偏航恒 0；`status` 含「偏航=固定」；`debugTurn` 拒绝 | 已验证（JVM） |
| JVM：`CockpitDomainTest` 的两种语义清单 | `nectar` 从自锁定移到即时，全绿 | 已验证（JVM） |
| JVM：全量 `:app:testDebugUnitTest` | BUILD SUCCESSFUL（0 失败） | 已验证（JVM） |
| 模拟器：产品路径即时抓握（`cabin hand … fist` 贴住花） | 贴住 `阶段=IDLE` → 握拳**下一帧** `阶段=GRABBED 部位=nectar 进度=100%`（无 `CHARGING`），日志「握拳当帧即时抓握」 | `模拟器已验证` |
| 模拟器：花不跟手腕转 | `furniture turn 90` 被拒；腕转 45° 拖动 `偏航=固定（不跟手腕转）`，落位 `放平=true` | `模拟器已验证` |
| 模拟器：取消「没放平吃不到」 | `bird hunger 30` + `bird say 啾啾，吃饭啦` → `采蜜完成 吃掉=70.2 饥饿=100/100 花蜜剩=129`，无焦急鸣叫 | `模拟器已验证` |

## 5. 没覆盖的

- **真机手感**：即时抓握意味着"贴住花握拳会立刻抓走"，误抓概率比 3 s 自锁定高。
  这是新口径的已知代价（负责人原话要求即时），真机上的误抓率未测。
- **"放平=否"这条输入在模拟器上构造不出来**：`snapBelowEye` 总会把花吸到下方最近的水平面
  （实测抬到 +5 m 也被拉回地板 `y=0.39`），所以无法用"未放平的花"去反向证明旧门控会拒绝。
  门控的删除是**源码层面**的（`startEating` 里已无 `isFlatOnSurface` 调用），
  正向判据是"正常放置的花照常采食"这一条。
- **花悬空时的采食观感**：逻辑上鸟会落到花头上方悬停并吃完，但本轮未构造该输入取证。

## 6. 未决问题

无。两条修改都是负责人明确要求的行为改变，没有需要再拍板的取舍。
