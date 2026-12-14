# BUG-0148：降落后灰白地面翻到飞船上方（星空在下）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-19 |
| 最后更新 | 2026-12-14 |
| 状态 | 旧停靠档读入参考系已修，见 §11 |
| 复现次数 | **4**（前三次见 §8；第 4 次为真机跨版本读档） |
| 影响模块 | `tablet`（`PortholeEditorHost.installDebugLand` / `installDebugMoonAhead`）· `surface`（`GroundSkyOrientation.leveledShipAttitude`） |
| 回归锁 | `LeveledShipAttitudeTest`（3 条：4 个坐标为天顶都在 Stage +Y / 取逆的旧写法必须判失败 / 赤道落点天顶与锚向不差 180°） |
| 相关文档 | [BUG-0123](BUG-0123-surface-dark-and-flat-when-grounded.md) §10.4（同型：多乘一次 ENU 基会把地面翻到头顶）· [BUG-0138](BUG-0138-surface-direction-frame-mix.md)（同族：球心方向被两套消费者反向使用） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「如图3所示，飞船停靠降落天体后，发现灰白色地面在上方，并且刚开始低空飞行时
> 地面在下方，降落时画面突变，最终灰白色地面出现在飞船上方（左下角橘红色球体是3维星图模型的
> 微波背景辐射球壳，不要因为星图图像导致误判）」。

| 关键词 | 说明 |
| --- | --- |
| `地面在上方` / `翻到头顶` / `上下颠倒` | 用户口径 |
| `降落时画面突变` / `画面突然翻过来` | 触发时刻（降落动作，不是飞行中） |
| `灰白色地面` | 贴地地形 / 云层的配色观感（另见 BUG-0123） |
| `微波背景辐射球壳` / CMB | 用户明确排除：左下橘红球**不是**天体 |
| `T3` / `地形接管` / `T3-DIAG` / `窗外·上` | 判据与日志 |

**可观察的行为**：

- **低空飞行阶段**（离地 100 m 级、T2 曲壳带）：地面在下、天空在上，正常。
- **按下降落 / 自动下降到 5 m 的过程中**：画面**突变一次**；之后
  **灰白地表占满窗内上方**，星空与深空在下方，天体（橘红 CMB 壳）停在左下。
- **图3**（`.tmp-shots/bugs-2026-11-19/user-3-ground-above.jpg`）：地表与星空的分界是一条
  横穿画面的弧线，地表在弧线上侧；窗内另有竖直黄线与准星（与 BUG-0146 同批截图）。

**不成立的行为**（用来排除误解）：

- 不是"天体跑到脚下"：用户已说明橘红球是星图 CMB 壳，不是主星；
- 不是整屏黑 / 白：地形、星空、舷窗框都在；
- 不是"飞行中一直反的"：低空飞行段是正常的，**翻转与降落动作绑定**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（用户机） |
| 前置 | 已贴地（T2 曲壳带）、岩质天体、地形可用（`land` 之后地形接管条件满足） |
| 步骤 | 1. `land` 到低空（地面在下） 2. 驾驶台按「降落」（`surfaceMode = LANDING`，自动下降到 5 m） 3. 观察画面是否翻成"地面在上、星空在下" |
| 触发概率 | 必现（用户一次即出；本轮未实跑） |

## 3. 根因

**未定位（本轮不处理）。** 但有一条**高度可疑的路径**（代码阅读，未实测）：

### 3.1 嫌疑：跨 T3 门槛时 `StageFromENU`（`skyRotation`）被多乘一次 / 符号取反

- 飞行模式的地板是 **100 m**，而地球的 T3 接管上限是 **h ≤ 87.2 m**
  （`SurfaceDrawDistance.canUseTerrainBand`，见 [BUG-0138](BUG-0138-surface-direction-frame-mix.md) §5）；
- 降落模式的地板是 **5 m**（`SurfaceContactMode.LANDING.floorAltitudeM`），
  所以**只有"降落"这个动作会穿过 T3 门槛**，低空飞行永远停在 100 m 不进入 T3；
- `GroundSkyOrientation` 的朝向是三层复合 `R_ground = StageFromENU ∘ ENUFromBody ∘ BodyFromSky`，
  并且注释明确写着它与 `terrainRoot` 的旋转**是同一个** `skyRotation`；
- 若在 T3 接管那一帧把这个旋转**再乘一次 ENU 基**（或把 `ENUFromBody` 的正负取反），
  地形与星空会**一起**转 180° ⇒ 正好是"地面在上、星空在下"的合成画面，
  与 [BUG-0123](BUG-0123-surface-dark-and-flat-when-grounded.md) §10.4 的教训同型。

### 3.2 次要嫌疑（同样未验证）

| 嫌疑 | 说明 | 反证 / 待查 |
| --- | --- | --- |
| `advanceLandingDescent` 改了船位却没有同步姿态 | 该函数只沿径向推船位（`SystemCruiseState`），不动姿态 | 若只改位置，不该产生 180° 翻转 ⇒ 更像"接管那一帧的旋转" |
| `SurfaceAttitude` 在 pitch ≈ ±90° 或 yaw ≈ 0/180 边界退化 | `basisOf` / `toShipAttitude` 的欧拉分解在边界会跳 | 需要 `surface attitude` 回读对比 |
| T2 → T3 的交接用错了外法线（`centerDirection` vs `outwardDirectionUnit`） | BUG-0138 的同族错误 | 需要 `surface where` 与 `T3-DIAG` 同帧读数 |

**为什么以前没发现**：之前的贴地验收都停在 `land 5`（会被 100 m 地板夹住，见 BUG-0145 §5），
**从来没真正跑进 T3 门槛以下**；降落模式（5 m）是 2026-11-19 才接线的，
它恰好是第一个会穿过 87.2 m 的产品路径。

### 3.3 已定位的根因（2026-11-20 第 2 次复现：调试摆位把 `A` 写成了 `A⁻¹`）

用户 2026-11-20 的补充判断「**怀疑是上下位置颠倒导致的图像不对**」是对的，
而且根因不在 T3 接管那一帧，而在**摆位姿态本身取逆了**。

摆位链路（`TerrainSurfaceRig.placeTerrainRoot` 与 `GroundSkyOrientation.rotation` 用同一个旋转）：

```
R = Δ · A⁻¹        // Δ = modelAttitude（本机标定为单位阵），A = shipAttitude（船体 → 天球）
R · upBody         // 当地天顶在 Stage 里朝哪儿
```

要"地面在脚下、天空在头上"，必须 `R · upBody = Stage +Y`。当 `Δ = I`：

```
R · upBody = A⁻¹ · upBody = +Y   ⇔   A · (+Y) = upBody   ⇔   A = aligning(+Y → upBody)
```

而修复前的 `installDebugLand` 写的是：

```kotlin
// 旧代码（错）：把「子点方向」送到 +Y，正好是 A 的逆
FlightQuat.aligning(from = subPointDirection, to = Vec3.UP)
```

它满足 `A · upBody = +Y`，于是 `R · upBody = A⁻¹ · upBody ≠ +Y`。设 θ 为 `upBody` 与 `+Y`
的夹角，可解出 `(R·upBody).y = cos 2θ`：

| 落点 | θ | `(R·upBody).y` | 观感 |
| --- | --- | --- | --- |
| 赤道（0N/0E、0N/180E） | 90° | **−1.00** | 整幕上下颠倒：地面在眼睛上方，星空在下方 |
| 撒哈拉 23N/10E | 67° | −0.69 | 地面被甩到侧下方（不像"翻转"，更像"地平线没了"） |
| 北美 40N/100W | 50° | −0.17 | 地面几乎侧向 |

**这解释了为什么"看起来像天空云层而不是太平洋"**：洋面落点（0N/180E）恰好是 θ = 90° 的
最坏情形，地形块被整块翻到眼睛上方，窗内朝下看全是天球下半球（天空色），
而真正的地面在头顶看不见。

`installDebugMoonAhead` 有同一处取逆（`aligning(from = DoubleVec3(0,0,-1), to = UP)`），一并修。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `GroundSkyOrientation.leveledShipAttitude(upBody)`：`aligning(+Y → upBody)`，把「贴地摆位要的 `A`」收成一个有注释的纯函数 | `surface/GroundSkyOrientation.kt` |
| 2 | `installDebugLand` 改用它（原来传 `subPointDirection → UP`，是它的逆） | `tablet/PortholeEditorHost.kt` |
| 3 | `installDebugMoonAhead` 改用它（同一处取逆） | `tablet/PortholeEditorHost.kt` |
| 4 | `T3-DIAG` 新增 `地法线Stage`：`R · upBody` 的直接读数，不经 ENU 复合链，用于一眼判定"地面朝哪儿" | `tablet/PortholeEditorHost.kt` |

**不变式**（已由 `LeveledShipAttitudeTest` 锁住）：

> `Δ = I` 时，对任意落点 `u`（任意纬度经度、任意天体）：
> `leveledShipAttitude(u).conjugate().rotate(u) == Vec3.UP`（差 ≤ 1e-5）。
> 即"地形块与星空共用的那个旋转 `R`，必须把当地天顶送到 Stage `+Y`"。
> 取逆的写法必须让这条断言失败（第二、三条用例就是防止改回去）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 用户截图（图3） | 地表在上、星空在下 | 人眼证据（未取层读数） |
| `LeveledShipAttitudeTest`（3 条） | `R·天顶 = +Y` 在 4 个落点成立；取逆写法 `y < 0.5` 被判失败 | `JVM 已验证` |
| `T3-DIAG` 读数（太平洋 0N/180E，`land 5` + `landing start`） | `地法线Stage=(−0.00, 1.00, 0.00)`、`上Stage=(−0.00, 1.00, −0.00)`、雾饱和 1832 m | `模拟器已验证` |
| 俯视判据（`turn 0 -80 0`） | `窗外·上 = −0.967`（视线朝下看到地面，不是朝上看天） | `模拟器已验证` |
| 人眼对照（撒哈拉 23N/10E，5 m） | 下半窗是沙色地形、上半窗是天空，天地分界正常 | `模拟器已验证` |

**修复后仍未解决的**（另立记录，不是本条）：

- 洋面 5 m 悬停时窗内仍偏"天空色" —— 翻转已修，但**水面几何本来就不存在**，
  见 [BUG-0153](BUG-0153-ocean-surface-missing-so-window-is-haze.md)。
- `surface attitude` 调试指令自己的姿态合成与 `R = A⁻¹` 不一致（该指令回读会给出反向的
  `窗外·上`）。**2026-11-22 已修**（第 3 次复现，见 §10）。


## 6. 复测清单（每次编译后）

第 4 次：`HeadingFrameBridgeTest` 必须同时覆盖旧 BODY 停靠档、再存 SKY 后重读、
歧义档默认 SKY。实机覆盖安装后核对同一落点 `surface where` 的翻滚与俯仰，不能只看 DOCKED。

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.*" --tests "com.spacetraveler.navigation.*"
```

模拟器判据（**任一次贴地摆位都必须看**）：

```powershell
adb -s emulator-5554 logcat -c
curl.exe -s "http://127.0.0.1:8766/cmd?c=land%205%202%2023%2010"     # 撒哈拉 5 m
curl.exe -s "http://127.0.0.1:8766/cmd?c=landing%20start"
# 判据 1：T3-DIAG 的 地法线Stage 必须是 (0, 1, 0)（±0.02），不是 (0, -1, 0)
# 判据 2：上Stage 的 y 必须 ≈ +1
# 判据 3：俯视 turn 0 -80 0 之后 窗外·上 必须为负（朝下看到地面）
python tools/emulator/shot.py .tmp-shots/bug0148/sahara5.png --burst 6 --hide-panels
# 人眼：窗口下半是地面、上半是天空
```

取证图（用户提供，已复制进工作区）：`.tmp-shots/bugs-2026-11-19/user-3-ground-above.jpg`

## 7. 踩坑教训

1. **"100 m 地板"掩盖了 T3 路径**：所有贴地验收都在 100 m 上做，而 T3 门槛是 87.2 m
   ⇒ 真正的 T3 合成旋转**从未被这个动作覆盖过**。新增"降落模式"等于第一次打开这条路径。
2. 看到"地面在上方"先取 **`窗外·上` + `天球旋转`** 两个读数，再决定是地形、天空还是姿态；
   不要先调材质（图3 的"灰白"很容易把人引到配色上去）。
3. 地形与星空共用 `skyRotation`：**翻转一定是两者一起翻**。若只有一边翻，问题在别处。

**如果只能留一句**：`R = Δ·A⁻¹` 里 `A` 的 `from`/`to` 写反，会造成"整幕上下颠倒"，
而代码上只差一个参数顺序——只能用「看 `R·天顶` 等不等于 `+Y`」的断言拦。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-19 | 模拟器（用户机） | 低空 → 按降落 → 自动下降到 5 m | —（首次） | — |
| 2 | 2026-11-20 | 模拟器 | `land 5 2 0 180`（太平洋）→ `landing start` 到 5 m | ① 上一次只记了现象、没有取 `地法线Stage` 这类直接读数，把嫌疑放在"T3 接管那一帧多乘一次 ENU"上，而真正错的是一行姿态构造；② 没有任何断言检查 `R·天顶` 的方向，`GroundSkyOrientationTest` 只锁 ENU 基本身 | 用户补了一句"怀疑上下颠倒" ⇒ 直接算 `R·upBody`，一眼看出 `y = cos 2θ = −1` |
| 3 | 2026-11-22 | 模拟器（本轮） | 贴地后执行 `surface attitude 0 20 0`（调试指令），画面变成"天空在下、地面在上" | ② 号修复只覆盖了 `leveledShipAttitude` 这一条写 `A` 的路径；`surface attitude` 走的是**另一条**（`SurfaceAttitude.toShipAttitude`），它把三轴送进 `SystemSkyFromCruise.stageDirectionOf`（系内局部 +Z→主星），与贴地世界「按 `R` 摆天体固定系几何」的口径差一层旋转。当时 §9 把这条写成"独立缺陷、暂不修"，等于把它排除在回归范围外 | 摆平（`0 0 0`）实测 `地法线Stage=(-0.00,-0.69,-0.72)`；`land 5` 同时刻仍是 `(0,+1,0)` ⇒ 一眼把锅定位到该指令的双向换算 |
| 4 | 2026-12-14 | 真机 B3110 | 地球停靠旧包覆盖安装后恢复 | 旧锁只验摆平、调试指令和新档往返，旧档未标姿态参考系 | 船位不变，翻滚 0° → 179.76°，根 Y 从 −5.00 变为 +4.98 m |

## 10. 第 3 次复现（2026-11-22）：`surface attitude` 走了另一条姿态链

### 10.1 现象

贴地（撒哈拉 23N/10E，5 m，`landing start` 已着陆）后执行 `surface attitude 0 20 0`，
用户截图里"天空在下方、地面在上方"。`T3-DIAG 地法线Stage=(-0.00,-0.90,-0.44)`。

### 10.2 与第 1/2 次的分界（同一现象、不同代码路径）

| 写 `A` 的入口 | 写入的包含义 | 第 2 次修好后 | 本轮修前 |
| --- | --- | --- | --- |
| `land` / 摆平段（`GroundSkyOrientation.leveledShipAttitude`） | 船体 → **天体固定系** | ✅ `地法线Stage=+Y` | ✅ 仍正确 |
| `surface attitude`（`SurfaceAttitude.toShipAttitude`） | 三轴先过 `stageDirectionOf`（系内局部 → 天球） | ❌ 未被覆盖 | ❌ `地法线Stage=-0.9Y` |

决定性的对照实验（同一时刻、同一落点）：

```
land 5      → 地法线Stage = (0.00, 1.00, 0.00)   ✅
surface attitude 0 0 0 → 地法线Stage = (-0.00, -0.69, -0.72)   ❌
```

### 10.3 根因

`R = A⁻¹` 摆的是**天体固定系**里的几何（地形块 / 太阳盘 / 云穹，见 `T3-DIAG` 的 `地法线Stage`
就是 `R·frame.up`）。而 `toShipAttitude` 旧实现把 `basis` 三轴送进
`SystemSkyFromCruise.stageDirectionOf(dir, starStageDirection)` —— 那是「系内局部（+Z 指向主星）
→ 天球」，与天体固定系差一个任意旋转 `M`。于是写进去的是 `R = basis⁻¹·M⁻¹`，
`R·当地天顶` 被多转一层。同时**读回**（`currentSurfaceNavigationSnapshot`）也套了它的逆，
两条错互相抵消 → 指令"回读正常、画面颠倒"，这正是第 2 次修好后仍能漏过去的原因。

### 10.4 修复

1. `SurfaceAttitude.toShipAttitude(basis)`：直接在**天体固定系**里组装
   `quatFromBasis(right, up, -forward)`，删掉 `starStageDirection` 参数（唯一调用点同步改）。
2. `currentSurfaceNavigationSnapshot`：按模式分两条 —— 地形态（`terrainSurfaceRigBodyLabel != null`）
   直接读 `A·FORWARD`；飞行态（`A` 是船体 → 天球）仍走 `localDirectionOf`。
3. `surface attitude` 的回读追加**独立判据**：`地法线Stage` 与 `与+Y夹`，不再只看 `measure`
   （`measure` 与写入同源，可能一起错）。

### 10.5 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SurfaceAttitudeTest.摆平姿态必须把当地天顶送到Stage正上方`（5 个航向、非极区落点） | 通过 | `JVM 已验证` |
| `SurfaceAttitudeTest.船头始终落在Stage负Z且俯仰翻滚只让地面倾斜`（5 组 h/p/r） | 通过 | `JVM 已验证` |
| 模拟器 `surface attitude 0 0 0` | 读数 `航向=0 俯仰=0 翻滚=0`、`地法线Stage=(0,1,0)`、`与+Y夹=0.00°` | `模拟器已验证` |
| 模拟器 `surface attitude 90 0 0` | 读数 `航向=90 俯仰=0 翻滚=0`、`与+Y夹=0.00°` | `模拟器已验证` |
| 模拟器 `surface attitude 0 20 0` / `45 0 25` | `与+Y夹=20.00°` / `25.00°`，读数与指令一致 | `模拟器已验证` |
| 人眼（撒哈拉 5 m 白天、`surface attitude 0 0 0`） | 画面上部 B−R>0（天空）、下部 B−R<0 暖色（地面），天地顺序正确 | `模拟器已验证` |

**本轮新增的锁**（第 3 次复现 ⇒ 按规则必须补）：两条 `SurfaceAttitudeTest` 用例 +
`surface attitude` 回读里的 `地法线Stage` / `与+Y夹` 行。以后出现"天地颠倒"，
先看这一行，不必再靠截图猜。

## 9. 未决 / 边界

- 与 [BUG-0123](BUG-0123-surface-dark-and-flat-when-grounded.md) §10.4（"多乘一次 ENU 基把地面翻到头顶"）
  **形态同族但不是同一个根因**（那次是地形块偏移，这次是姿态构造取逆）。两条记录都保留。
- "灰白色地面"本身是另一个观感问题（地形配色 / 云），本条只负责"上下颠倒"；
  洋面那种"整窗天空色"已单独立 [BUG-0153](BUG-0153-ocean-surface-missing-so-window-is-haze.md)。
- **`surface attitude` 调试指令自身不一致**（2026-11-22 已修，见 §10）：它按"飞船上姿态 + 地平"
  合成，旧实现把三轴送进星向局部映射，回读出来的 `窗外·上` 与 `R = A⁻¹` 的贴地摆位对不上。
  修复后回读自带 `地法线Stage` / `与+Y夹`，取证优先看这两项。
- 图3 里竖直的黄色线未判定（与 BUG-0146 §9 同一条待查）。

## 11. 第 4 次：旧停靠档未标参考系

`applyRestoredFlightScene` 一律以 SKY 解释保存轴，旧包却可能直接存了 BODY。按
[停靠锁死](../design/landing-and-terrain.md) 的「姿态保持落地那一刻的贴地姿态」，
仅在 `advanceRestoreDocked` 恢复成功时，由 `SurfaceHeadingFrameHost.isLegacyDockedBody`
比较两种解释下的上轴与本帧落点天顶。只有 SKY 不满足、BODY 满足降落摆平门槛（5°）时，
才以原四元数恢复 BODY；不改船位、航向或滚转分量，不在飞行和正常降落期间推断。
若均满足或均不满足，不能消歧，保持 SKY。新档仍统一写 SKY，见 [BUG-0375](BUG-0375-near-surface-flight-heading-frame-inversion.md)。

真机已验证：2026-12-14 03:13:48.096，B3110 日志 `停靠旧档仅 BODY 满足摆平，按体固轴恢复`，
同一时间 `DOCKED` 地球 5.000 m。`surface where` 航向 2.49°、俯仰 0°、翻滚 0°，
与旧版存档前一致；根 Y 从 +4.98 m 恢复到 −5.00 m。本次没有用调试命令写真机姿态。
模拟器已验证：100 m 摆平地法线 Y=+1，正常下降至 5 m、起飞回 100 m；`face escape` 后
首次与稳定回读的窗外和导航球逃逸圈均与地法线点积 +1.000。
