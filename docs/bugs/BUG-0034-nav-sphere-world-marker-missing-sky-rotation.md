# BUG-0034 导航球上的逃逸圈少了天球旋转，与天空里那条圈指向不同

- 编号：BUG-0034
- 首次报告：2026-11-04（概念复核时自查发现，非用户报告）
- 模块：`navsphere`（`NavSphereRig` / `NavSpherePortalLayer`）· `universe`（天球）
- 状态：**已修复**（2026-11-04 S4，随 ADR-0015 落地；单测已绿，画面待真机人眼）

## 1. 现象

| 项 | 内容 |
| --- | --- |
| 关键词 | 导航球的圈和天空的圈不重合 / 圈指错方向 / 逃逸圈偏了 / 转向后圈跑了 / 圈不在那颗行星对面 |
| 可观察行为 | 同一轴、同一半角的两条逃逸圈：一条画在**天球层**（`PortholeSpace.showEscapeRing`，跟着天球一起转），一条画在**导航球**（`NavSphereRig` / `NavSpherePortalLayer`）。两者在 Stage 里的朝向相差一个天球旋转 `R`，所以**不重合** |
| **不成立**的行为 | ① 不是"圈太稀 / 虚线断"（那是 [BUG-0029](BUG-0029-escape-ring-dash-half.md)）；② 不是"锁定后样式不刷新"（[BUG-0031](BUG-0031-orbit-arc-locked-style-not-refreshed.md)）；③ 判定真假是对的 —— `isAimedAtRing` 的两个入参都在天球坐标里，**只有显示位置错** |

## 2. 复现条件

- 环境：任意（模拟器 / 真机）。
- 前置：进入某个天体的干扰范围，使 `lastEscapeAxisStageDirection != null`。
- 步骤：观察天球层那条圈与导航球那条圈（房间侧 / 窗外侧）是否指向同一方位。
- 必现程度：**必现**。开局 `A = IDENTITY`、`cabinFrame = IDENTITY`、`skyMount = skyMountFrame()`（≈ 150°），
  所以 `R = skyMount` 一开始就不是单位四元数 → **开局就错**，不需要先转向。

## 3. 根因

### 3.1 两条圈用了不同的坐标系（单独成立）

- 天球层那条：`PortholeSpace.attachEscapeRingIfReady` 把实体加进 `rig.rotatingEntities`，
  每帧被 `applySkyOrientation(rotation)` 写上 `R`。几何是按**天球方向**（`c`）建的
  ⇒ Stage 朝向 = `R · c`。**正确。**（`PortholeSpace.kt` 2511–2519）
- 导航球那条：`NavSphereRig.render` 给圈写 `Quat.identity()`
  （`NavSphereRig.kt` 90–95），`NavSpherePortalLayer.render` 同样写单位四元数
  （`NavSpherePortalLayer.kt` 176–181），而几何用的是同一个**天球方向** `c`
  ⇒ Stage 朝向 = `c`。**少了 `R`。**

`escapeAxisStageDirection` 虽然名字里有 Stage，实际是**天球方向**：它由
`SystemSkyFromCruise.stageDirectionOf(localDirection, starStageDirection = starDir)`
算出，而 `starDir` 取自 `cruiseStarDirection`（天球方向），基向量 `localBasisOf(starForward)`
也建在天球坐标里（`SystemSkyFromCruise.kt` 171–182）。判锥用它的逆
（`toLocalDirection(headingDirection())`）也印证两边都在天球坐标。

### 3.2 准星反而是对的（用于反证）

准星节点的四元数是模型姿态 `Δ`，几何朝向是局部 `−Z` ⇒ Stage 朝向 = `Δ · (−Z)`。
而飞船的船头在天球里是 `A · (−Z)`，换到 Stage 是 `R · A · (−Z)`；由恒等式 `Δ = R · A`
两者相等 ⇒ **准星落在正确位置**。同一份代码里准星对、圈错，说明问题是"漏乘 `R`"，
不是"整套坐标系搞反"。

### 3.3 为什么不影响"对不对得上"的判定

`isAimedAtRing(船头 = A·(−Z), 轴 = c, 半角)` 两参都在天球坐标，夹角正确；
而 `R` 是等距变换，`∠(Δ·(−Z), R·c) = ∠(A·(−Z), c)`。所以**判定真假与显示位置分离**——
这正是它长期没被发现的原因：`nav status` 的「逃逸圈=有」与「对齐」都正常。

## 4. 修复（已实施 2026-11-04 S4）

把"宇宙固定方向"的实体统一按 `R` 摆：

1. `NavSphereRenderState` 现在持有 `modelAttitude`（`Δ`）与 `skyRotation`（`R`）两个字段，
   组合根直接传 `SkyFlightRig.skyRotation(state, shake)`。
2. `NavSphereRig.render` / `NavSpherePortalLayer.render` 给**圈**写 `skyRotation.toSdkQuat()`，
   给**准星 / 锚点模型**写 `modelAttitude.toSdkQuat()`。几何仍用天球方向，不改。
3. 字段改名：`escapeAxisStageDirection` → **`escapeAxisUniverseDirection`**（它从来不是 Stage 方向）。

> 落地方式并入 [ADR-0015](../architecture/ADR-0015-delta-sky-rotation-split.md)（S4）：
> 拆分后渲染态里本来就有 `R`（`skyRotation`），不需要再"临时传一个天球旋转"。

**不变式**：同一轴的两条逃逸圈（天球层 / 导航球）在 Stage 里的朝向夹角必须为 0
——已写成单测：`∠(R·c, 球节点旋转 · c) ≈ 0`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 代码读证（两处写 `Quat.identity()` vs 一处写 `R`） | 坐标系不一致成立 | JVM 静态（读码） |
| 单测「圈的四元数 = `skyRotation`」 | `NavSphereLayerVisibilityTest` 已补，全绿 | `JVM 已验证` |
| 画面 | 模拟器截不到空间层（KB C20），需真机人眼 | `未验证` |

> 档位说明：单测只证明"渲染态把 `R` 交给了渲染端"；两条圈在真实画面里是否重合
> 仍需真机人眼，**不允许写成"已验证"**。

## 6. 复测清单（修完每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navsphere.*"
```

- 单测：`∠(天球旋转 · c, 球节点旋转 · c) == 0`（任意 `Δ` / `R`；`skyMount` 已删除）。
- 真机：进入干扰范围，看天球那条圈与导航球那条圈是否落在**同一个方位**上。
- 判据：把 `R` 转 90°（`turn 90 0 0`）前后各看一次；若两条圈始终重合，修复成立。

## 7. 踩坑教训

- **名字带 `Stage` 不等于量在 Stage 坐标里。** `escapeAxisStageDirection` 从头到尾都是天球方向，
  名字里的 Stage 是历史遗留。
- 同一份语义（"宇宙里的一个方向"）在两个渲染层里由两套代码摆位时，
  **必须有一条判据证明两者落在同一处**（这里就是"两条圈的夹角为 0"）。
  只验"圈存在、颜色对"会把这种缺陷全部放过。

> 如果只能留一句：**"世界固定"的东西，必须和世界一起转；只验"在不在"验不出它转没转。**
