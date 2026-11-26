# BUG-0103：跃迁到星系后，贴脸结束远处还挂着一个该星系的小模型

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-15 |
| 最后更新 | 2026-11-25 |
| 状态 | **已改（结构性拆场）· 模拟器已验证拆场与收尾日志，真机人眼未复测** |
| 复现次数 | 2（第 2 次为用户口述，未抓日志） |
| 影响模块 | `warp` / `universe` / `tablet` |
| 回归锁 | 无纯函数可锁（组合根的收尾逻辑 + 实体显隐，JVM 表达不了）；复测判据见 §6 |
| 相关文档 | [修改报告](../changes/2026-11-15-arrival-whole-system-approach.md) §2.3 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「跃迁到星系时，星系贴脸消失后，远处此星系起点处出现一个此星系的小模型/贴图，不符合视觉逻辑」
>
> 追问后确认：出现在**正前方远处**，而且**一直留着**。

| 关键词 | 说明 |
| --- | --- |
| 贴脸消失后还有星系 | 用户口语 |
| 正前方远处一个小星系 / 小模型 / 贴图 | 位置与形态 |
| 一直留着 / 不消失 | 关键判据：不是"来不及收"，是没人收 |
| `WARP-SKY` · `SKY-PROFILE` · `WARP-APPROACH: 已清途中星系占位` · `虚空星系层` · `clearVoidGalaxies` | 日志串 / 符号 |

**可观察的行为**：

- 跃迁到星系，走完六段逼近（光点 → 光斑 → 模型显现 → 贴脸 → 拉线闪白 → 换天）。
- 贴脸的白闪过去之后，正前方**远处**仍有一个该星系的小模型或贴片。
- 视角怎么转它都留在世界里的那个方向（不是贴在屏幕上），而且等多久都不消失。

**不成立的行为**（用来排除误解）：

- 不是"换天没换"：程序化天图会正常出现（用户没报"窗外还是黑"）。
- 不是"星空里本来就有一颗远处的星系"：那个方向上是**刚抵达的那颗**，位置与跃迁起点一致。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机（用户报告）；模拟器可复现"同一帧该不该清"的**日志差异**（见 §5），但截不到窗外（KB C20） |
| 前置 | 跃迁到**另一个**星系（跨 `galaxyId`），或 `galaxy approach` 演示 |
| 步骤 | 1. 锁定另一颗星系 2. 升档跃迁 3. 看完整段逼近 + 抵达 4. 转回正前方 |
| 触发概率 | 未知（用户遇到一次）；按本记录 §3 的代码事实，**虚空档下必现** |

## 3. 根因

### 3.1 主根因（已坐实 · 代码事实 + 模拟器两分支实测）

途中 impostor 是**顶替**虚空档的团成员层挂上去的：

```kotlin
// 逼近窗口里每帧（`advanceWarpSkyHandoff`）：整块网格被换成一颗目的星系
space?.showVoidGalaxies(listOf(approachVoidGalaxyOf(impostor)))
```

而旧版的清场函数在**虚空档下直接跳过**清理，却照样把两个记账字段置空：

```kotlin
// 旧实现（已改）
private fun clearWarpApproachImpostorIfNeeded() {
    if (warpApproachImpostorGalaxyId == null) return
    if (appliedSkyProfile != SkyProfile.VOID) {   // ← 虚空档：整个 clear 被跳过
        space?.clearVoidGalaxies()
    }
    warpApproachImpostorGalaxyId = null           // ← 但记账已经清了
    warpApproachImpostorKey = null
}
```

两个后果叠在一起就是"永远没人清"：

1. 贴脸段一开始 `windowImpostorOf()` 返回 `null` → 调用清场函数，**这一帧窗外仍是虚空档**
   （换天提交在同一函数的更后面）→ 实体没被隐藏；
2. 记账已置 `null` → 之后每一次调用都在第一行早退，换天时的
   `applySkyProfileNow(PROCEDURAL)` 虽然是最后一根救命稻草，但只要那次提交被
   "闪烁忙 / 待烘天图" 挂起（`pendingProceduralGalaxyId`），清场就再也不会发生。

**为什么"不碰团成员"的初衷不能这么实现**：`showVoidGalaxies(listOf(impostor))` 已经把团成员
**挤掉了**。跳过清理保住的不是团成员，而是那颗目的星系的贴片。

### 3.2 已排除的候选

| 候选 | 结论 |
| --- | --- |
| B. 逼近模型 `WarpApproachRig` 没隐藏 | 排除：贴脸段日志已见 `模型=true 世界=true 可见=false` |
| C. `GalaxyDepartureRig` 退到一半冻结 | 排除：离别收尾有 `GALAXY-DEPARTURE: … 已停（模型已隐藏）`，本现象与离别段无关 |
| D. 模型留在旧宇宙世界树 | 未排除，但本路径不需要它解释：虚空层的网格是**共用**实体（`worldRigs.forEach`），贴片残留已在 §3.1 完全解释 |

> §3.1 能解释"贴片留着"。**§3.2 的 D 若成立会是第二个独立原因**，真机复测仍需确认（§6）。

## 4. 修复

### 4.1 第一版（2026-11-15 上午）：清场改成"清 + 补"

`tablet/PortholeEditorHost.kt`

1. **清场改成"清 + 补"**，两条分支都要把画面收干净：

```kotlin
private fun clearWarpApproachImpostorIfNeeded() {
    if (warpApproachImpostorGalaxyId == null) return
    val clearedGalaxyId = warpApproachImpostorGalaxyId
    if (appliedSkyProfile == SkyProfile.VOID) {
        // 虚空档的网格是"团成员"的家：逼近时被顶替了，清完必须装回去（空列表 = 清空）
        val location = flight?.location
        val restored = if (location == null) emptyList() else voidGalaxiesOf(location)
        space?.showVoidGalaxies(restored)
        Log.i(TAG_EDITOR_HOST, "WARP-APPROACH: 已清途中星系占位 星系=$clearedGalaxyId（虚空档，团成员恢复=${restored.size}）")
    } else {
        space?.clearVoidGalaxies()
        Log.i(TAG_EDITOR_HOST, "WARP-APPROACH: 已清途中星系占位 星系=$clearedGalaxyId（非虚空档，直接隐藏）")
    }
    warpApproachImpostorGalaxyId = null
    warpApproachImpostorKey = null
}
```

2. **加一条收尾日志**：清场现在必然留痕，真机复测不用再靠"看画面猜"。

**不变式**（可断言的一句话）：

> `warpApproachImpostorGalaxyId` 非空时，窗外那片虚空星系网格里装的一定是**目的星系的贴片**；
> 把它置空的那一帧，网格必须**同时**变成"团成员"或"隐藏"，二者不允许脱节。

### 4.2 结构性替代（2026-11-15 晚，随 BUG-0104 一起做）

"清 + 补"只是把两个状态强行绑在一起，根子还在**占位顶替了团成员层**。修 BUG-0104
（角径 / 亮度每帧变 ⇒ 每秒重建 9.6 次）时，占位改成了**自己的实体**
（`PortholeSpace.showVoidGalaxyImpostor` / `clearVoidGalaxyImpostor`），团成员层从此不被顶替：

```kotlin
private fun clearWarpApproachImpostorIfNeeded() {
    if (warpApproachImpostorGalaxyId == null) return
    val clearedGalaxyId = warpApproachImpostorGalaxyId
    space?.clearVoidGalaxyImpostor()   // 只隐藏自己那一份，不碰团成员层
    warpApproachImpostorGalaxyId = null
    Log.i(TAG_EDITOR_HOST, "WARP-APPROACH: 已清途中星系占位 星系=$clearedGalaxyId")
}
```

**新的不变式**（比 §4.1 更强）：

> 逼近占位的实体与虚空档团成员层是**两份**实体；任何时刻清占位都只需隐藏占位，
> 团成员层的显隐只由"当前剖面是不是虚空档"决定。二者互不影响 ——
> 所以本现象（"记账清了、贴片还在"）的结构性前提**不存在了**。

注意：§4.1 的"清 + 补"代码已随这次改动删除，不是并存。保留在这里是为了解释为什么
第一版会成立、以及它为什么还是不如解耦。

### 4.3 结构性拆场（2026-11-25 晚，覆盖"第 2 次"形态）

第 2 次的描述多了"运动"与"后方"两个特征，指向**同一颗星系的两个模型**（逼近件 / 船尾后掠件）
与"只藏不拆"的显隐机制。逐件补"清哪一份"不会再做了，改成按世界尺度拆场
（[修改报告](../changes/2026-11-25-world-scale-scene-teardown.md) §2.7）：

| 改动 | 位置 | 不变式 |
| --- | --- | --- |
| 逼近窗口一关就**销毁**模型（实体 + 网格 + 贴图 + 材质），不再 `setVisible(false)` | `WarpApproachRig.clearVisible` | 窗口关着时该函数每帧被调，必须幂等且只打一行日志；三个字段（`isBuilt` / `baked` / `requestedGalaxyId`）都空 = 无内容可收 |
| 目的地星系的**虚空占位**清场改成销毁（摘实体 + 关网格 + 关材质） | `PortholeSpace.clearVoidGalaxyImpostor` | 该实体只在逼近窗口内存在；窗口一关，实体与资源必须同时消失 |
| 团成员星系层离开虚空档即销毁整份网格 | `PortholeSpace.clearVoidGalaxies` | `voidGalaxies` 置空的那一帧，`voidGalaxyMesh` 必须已关、实体已摘 |

**为什么这条比"再清一次"更可靠**：第 1 次修的是"记账与资源不同步"，第 2 次的特征说明
**同一颗星系有多份模型、各自归谁清**才是根子。拆场之后"有几份、谁清"不再是需要记住的知识点 ——
离开这一段，场景就该没；回访按稳定 id 重建（`GalaxyModelBake.bake(galaxyId)`）。


## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 代码事实（旧实现）：虚空档分支不调 `clearVoidGalaxies` | 记账置空而实体保留 ⇒ 之后永久早退 | `模拟器已验证`（日志） |
| `galaxy approach` 演示 · 剖面 = HOME | 贴脸段那帧 `虚空星系层已隐藏` + `已清途中星系占位 …（非虚空档，直接隐藏）` | `模拟器已验证` |
| `galaxy boundary cross` 把层级清到团外（剖面 = VOID）后跑同一演示 | `已清途中星系占位 …（虚空档，团成员恢复=0）` + `虚空星系层已隐藏`；之后该层再无新行 | `模拟器已验证` |
| 结构性替代后（§4.2）重跑演示 | `WARP-APPROACH: 已清途中星系占位 星系=galaxy:approach-demo` 1 行；末尾无 `（虚空档…）` 后缀 | `模拟器已验证` |
| `:app:compileDebugKotlin` / `:app:testDebugUnitTest` | 通过，1964 例 0 失败 | `模拟器已验证`（JVM） |
| 拆场后（§4.3）`galaxy approach` 演示走完 | `WARP-APPROACH: 模型已收起并释放（下一次逼近重新烘）` **只有 1 行**；后续帧命中早退，无重复 close / 日志刷屏 | `模拟器已验证` |
| 拆场后逼近六段仍完整 | `段=光点 → 光斑遮挡 → 模型显现 → 贴脸 → 拉线闪白 → 换天`，模型 `模型=true 世界=true`，最后一帧后才销毁 | `模拟器已验证` |
| 真机人眼：贴脸后远处不再有目的星系贴片 / 同款星系从后方出现 | — | `未验证` |

**未验证的部分**：

- §3.2 候选 D（旧宇宙世界树里的残留模型）——§4.3 的销毁在**同一棵树**上摘实体，按代码事实应当覆盖它，
  但没有真机人眼证据。
- 虚空档 **团内**（`clusterId` 非空）时团成员层的销毁：模拟器当前在团外深空，
  `voidGalaxiesOf` 返回空列表，只验到了"无可拆"这一支。

## 6. 复测清单

真机跃迁到星系时抓：

```powershell
adb logcat -s SpaceTraveler | Select-String "WARP-APPROACH|虚空星系层|WARP-SKY|SKY-PROFILE|GALAXY-DEPARTURE"
```

判定：

| 日志 | 结论 |
| --- | --- |
| 贴脸段那帧出现 `WARP-APPROACH: 已清途中星系占位 星系=…`（无后缀），之后 `虚空星系层` 再无新行 | 本修复生效（§4.2 结构） |
| 有上面那行，**但画面仍残留** | 转候选 D：查旧宇宙世界树的 `GalaxyModelRig` 实体 |
| 连 `已清途中星系占位` 都没有 | 说明 `warpApproachImpostorGalaxyId` 从头到尾是 `null`（impostor 走了另一条路），需要重排查 |
| `SKY-PROFILE: … -> 程序化` 与残留并存 | 另行记录（与本记录分开） |

## 7. 踩坑教训（本 bug 最值钱的部分）

1. "看起来像没清干净"的现象，先分清是**没清**还是**清了另一份**（旧世界树 / 另一层实体）。
2. 一个收尾函数里"记账清了、资源没清"是典型的不对称：两个状态必须同生同死，
   否则后来的读者会把记账当真相。
3. **"别动别人的东西"不能写成"什么都不做"**。这里的网格是共用的：逼近占位把它整个换掉了，
   清场时"替它恢复原样"才是对的，"跳过"等于把占位当成了正常内容。
4. 收尾必须有日志。这段链路上每一步都有日志，唯独"清没清"没有 —— 于是现象出现时只能靠猜。

**如果只能留一句**：清场要么全清、要么全不清；半清之后没人再知道还剩什么。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-15 | 真机 | 跃迁到另一颗星系 | —（首次） | — |
| 2 | 2026-11-25 | 真机（用户口述，**未抓日志**） | 进入星系：贴脸 + 白光一闪之后 | 上次的修法是「占位改独立实体 + 清场三行」，**只覆盖了占了团成员层那一份**；而同一个星系的模型还有第二份来源 —— 疾驰档的船尾后掠 `GalaxyDepartureRig`（复用同一套 `GalaxyModelRig`，方向取船尾）。这两份实体互不知道对方存在，清场也只清自己那份 | 用户描述的是「**相同**星系模型从**后方**出现、再往**前方**远去消失」，比第 1 次多了"运动"与"后方"两个特征 ⇒ 更像后掠件（设计上就该出现）或换世界树后被重新解释的残留件（缺陷）。判据：抓 `WARP-APPROACH: 已清途中星系占位` / `GALAXY-DEPARTURE` / `WARP-SHEAR: 船尾星系后掠开始` 三行的时间戳与画面出现的时刻对齐 |

## 9. 未决 / 边界

- 真机人眼复测（§6），以及候选 D 是否独立成立。
- 同段日志顺带量出：光斑段每秒约 9.6 次重建贴片（`showVoidGalaxies` → `replaceWithMeshModel`），
  已单独记 [BUG-0104](BUG-0104-approach-impostor-rebuilt-every-frame.md)，并于同日修好
  （占位改独立实体 + 实体缩放 / 材质基色）。修完之后本记录的 §4.1 代码已删除，
  只剩 §4.2 的三行清场 —— 若日后有人把占位又改回"顶替团成员层"，本现象会**原样回来**。
- **第 2 次（2026-11-25）的结构性处置已落地（§4.3）**：不再逐件补"清哪一份"，
  改成按世界尺度拆场 —— 离开某级就销毁该级全部场景实体与资源，只留稳定 id 与派生种子。
  这样"同一颗星系有几份模型、各自归谁清"就不再是需要记住的知识点。
  见 [`changes/2026-11-25-world-scale-scene-teardown.md`](../changes/2026-11-25-world-scale-scene-teardown.md)。
- **复测判据（真机，下一次跨星系跃迁）**：
  ① 贴脸白闪之后窗口关闭那一帧，日志出现 `WARP-APPROACH: 模型已收起并释放`（**只一行**）；
  ② 窗口关闭之后**不再**出现该模型的摆位 / 曝光日志；
  ③ 人眼：白闪过后正前方 / 身后都不再有同款星系模型或贴片。
  三条全部满足才算「真机已验证」。
- **2026-11-25 会话：本机无真机可接**（只有模拟器 `emulator-5554`），复测**未执行**；
  另一条并行判据是"第 2 次描述的『同款星系从后方出现并向前远去』属于设计上的船尾后掠
  （`GALAXY-DEPARTURE` / `WARP-SHEAR: 船尾星系后掠开始`）还是残留件" —— 抓这三行的时间戳
  与画面出现的时刻对齐即可区分，不需要新增探针。
