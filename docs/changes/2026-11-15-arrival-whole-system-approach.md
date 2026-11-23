# 修改报告：抵达扑面改成「整个行星系一起铺面而来」

- 日期：2026-11-15
- 触发：用户反馈（真机截图 `Screenshot_1794749970.png`）+ 需求修正
- 影响面：需求 · 设计 · 代码（`navigation` / `universe` / `tablet`）

> 用户原文：「1. 如图所示，当前跃迁到行星系恒心附近，似乎在恒心在更高位置的外圈轨道，而不是在星系中央；
> 2. 跃迁到星系时，星系贴脸消失后，远处此星系起点处出现一个此星系的小模型/贴图，不符合视觉逻辑」
>
> 追问后的口径：「应该是整个行星系都画好，然后行星系铺面而来」

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正（到站第一眼） | 中心天体用 `SystemSkyLayout` 的**显示约定**（行星角距 1.6°–34° 等分）摊开，只有中心天体真球从远收回 | **中心天体 + 行星 + 轨道线共用同一个物理观测距**，从 `1.4 × 最外半长轴` 收到落点距，5 s 内整个行星系一起扑面 | 用户 2026-11-15：整个行星系都画好，然后铺面而来 |
| 2 | 设计修正（轨道线同源） | 抵达当帧就按**物理半长轴**画轨道线，而行星还在显示约定位置 | 轨道线与行星用同一份 `renderCruise` ⇒ 恒星永远在环心、行星连在自己的线上 | 同上（现象 1） |
| 3 | 实现修正（扑面驱动者） | `PortholeSpace.startStarArrivalApproach()` 只动中心天体一颗真球的距离 | 由 `PortholeEditorHost.advanceArrivalApproach()` 驱动**观测距**，三个消费者一起跟 | 同上 |
| 4 | 缺陷修复（进度死锁） | `PortholeSpace.updateStarAnimation()` 在 `starBody == null` 时早退，逼近进度停在 0 | 进度推进提到早退之前 | 本次自查（恒星半角 < 2° 时走 impostor，进度永远走不完） |

## 2. 每条变更的展开

### 2.1 到站第一眼：三样东西必须同源

**原来的设计**

- 行星系抵达走 `SystemSkyLayout.bodiesOf(system, centerDirection, observerDistanceAu)`：
  - 行星到主星的角距按半长轴**排序等分**在 `INNERMOST_OFFSET_DEG = 1.6°` … `OUTERMOST_OFFSET_DEG = 34°`；
  - 方位角用 `fnv1a64("$systemId/sky")`，抖动 40% 扇格。
- 同一帧 `refreshOrbitRings(cruise = dockedAt(落点距), …)` 画轨道线：
  - 半长轴（AU）在黄道面 `y = 0` 采样后投到天球；
  - 方位角用 `SystemSkyFromCruise.planetAzimuthRadians`（`systemId.hashCode()`，抖动 35% 扇格）。
- 两套排布的**方位函数都不是同一个**，角距口径也不同（等分 vs `a / d`）⇒ 抵达当帧起就是"天体一张图、轨道线另一张图"。
  落点距只有 0.018 AU 量级，物理投影会把整片轨道线投成绕船的大圆，而恒星按显示约定在 34° 内的"小扇形"中心 ⇒ 视觉上就是**恒星浮在环外、四周还箍着一圈线**。

**新的设计**

`ArrivalApproach`（新增，纯函数）给出观测距时间线：

```
d(p) = far × (near / far)^easeOut(p)        // far = max(1.4 × 最外半长轴, near × 2, 0.02 AU)
```

抵达当帧画 `far` 处的排布，之后 5 s（`APPROACH_SECONDS`）收到 `near`（落点距）。三样东西都拿同一份 `SystemCruiseState`：

| 内容 | 数据源 |
| --- | --- |
| 中心天体 + 行星 | `SystemSkyFromCruise.bodiesOf(system, renderCruise, dir)` |
| 轨道线 | `SystemOrbitRings.pathsOf(system, renderCruise, dir, …)` |
| 观测距 | `ArrivalApproach.observerDistanceAu(far, near, progress)` |

**为什么在对数空间插值**：起点几十 AU、终点 0.01 AU 量级，跨 3 个数量级。线性插值会让前 90% 的时间几乎不动、
最后两帧砸到脸上；对数插值 + 缓出才是"扑面"。

**为什么不能反过来（把轨道线也按显示约定画）**：显示约定只给了每颗行星**一个点**，没有"这条轨道多大"的定义。
要在 1.6°–34° 的等分角距下自造一套环半径，等于再造一个和物理无关的坐标系，而且到站后切回超巡时行星会整体跳位。

**影响**

- 新增 `navigation/ArrivalApproach.kt`（纯函数，8 条 JVM 锁）。
- `PortholeEditorHost.showArrivalOf` 换数据源；`advanceSystemCruise` 增加扑面分支；`showVoidExitOf` 清扑面状态。
- `PortholeSpace.updateStarAnimation` 的早退顺序调整（见 2.2）。
- 到站后不再调 `startStarArrivalApproach()`；`starApproachProgress` 只剩调试读数用途。

**没覆盖的**

- 扑面期间的**帧率**：轨道线按 12 格节流重建（`ArrivalApproach.RING_STEPS`），单次重建 79–95 ms 的实测值来自超巡路径，
  抵达赶面这条还没在真机上量过。
- 扑面期间玩家若升档离开，`advanceSystemCruise` 会因为 `location.systemId == null` 早退而把扑面挂起；
  下一次回到同一系统会继续。这条没有专门测试。

### 2.2 逼近进度不再依赖"有没有真球"

**原来的设计**：`updateStarAnimation()` 第一行 `if (starBody == null) return`，`advanceStarArrivalApproach()` 在它之后。
中心天体半角 < `SPHERE_STAR_MIN_HALF_ANGLE_DEG`（2°）时不建真球 ⇒ 进度永远停在 0。

**新的设计**：进度推进提到早退之前。`starApproachProgress` 现在只是"真球的距离曲线"这条旧通道的读数，
不再参与抵达判定（组合根改用 `arrivalApproachElapsedSeconds`）。

**为什么改**：旧实现把"扑面只动真球"当成了唯一路径，所以这个死锁被遮住了；一旦观测距成为扑面驱动者，
恒星在远处是 impostor 的那几秒就会出现"进度不动"的卡死。

### 2.3 （未做）跃迁抵达后残留小星系

用户报告的第二个现象还没定位。已确认代码里有一条**记账缺陷**：

```8722:8729:app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt
private fun clearWarpApproachImpostorIfNeeded() {
    if (warpApproachImpostorGalaxyId == null) return
    if (appliedSkyProfile != SkyProfile.VOID) {
        space?.clearVoidGalaxies()
    }
    warpApproachImpostorGalaxyId = null
    warpApproachImpostorKey = null
}
```

贴脸段一开始 `windowImpostorOf()` 返回 `null`，此时窗外仍是虚空档 ⇒ 记账被清、网格没清；换天时
`applySkyProfileNow` 会 `clearVoidGalaxies()`，所以静态推演**不足以**复现用户看到的现象。
需要一次真机 logcat（`WARP-SKY` / `SKY-PROFILE` / `GALAXY-DEPARTURE` / `WARP-APPROACH`）才能定根因；
本轮不改，记录在 [BUG-0103](../bugs/BUG-0103-galaxy-impostor-lingering-after-arrival.md)（观察中）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) §7.4 | 到站第一眼从「显示约定 1.6°–34°」改为「整个行星系物理扑面」，并写明三样东西同源的理由 |
| [`bugs/README.md`](../bugs/README.md) | 新增 BUG-0102 / BUG-0103 两行（症状表 + 索引表） |
| [`changes/README.md`](README.md) | 本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | `模拟器已验证` |
| `ArrivalApproachTest`（8 例） | 起点下限 / 两倍兜底 / 端点 / 单调 / 对数中点 / 非法输入 / 船位同构 全过 | `模拟器已验证` |
| `:app:testDebugUnitTest` 全量 | 通过（0 失败） | `模拟器已验证` |
| 模拟器 `installDebug` + 进空间 + `status` | 无异常；调试入口 `arrival` 落点 `(0, 0, −0.01811) AU` 正确 | `模拟器已验证` |
| 真实跃迁抵达后的扑面观感 | 模拟器没有"锁定别的星系再跃迁"的注入入口（BUG-0098 同一限制），**未拍到** | `未验证` |

## 5. 未决问题

1. 扑面起点的 `1.4 × 最外半长轴` 在紧凑系统（全部行星 < 0.01 AU）会撞上 `near × 2` 的兜底，
   那时整片轨道线在起点就已经很小 —— 观感上是不是还看得出"铺面而来"，需要真机人眼。
2. 扑面时长 5 s 与 `PortholeSpace.STAR_ARRIVAL_APPROACH_SECONDS` 同值，但两者现在是两条独立通道；
   是否要把旧的 `startStarArrivalApproach` 通道整个删掉，等观感定了再决定。
3. BUG-0103（残留小星系）待 logcat。
