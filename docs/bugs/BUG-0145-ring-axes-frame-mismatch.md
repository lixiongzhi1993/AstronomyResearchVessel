# BUG-0145：两条天空圈（逃逸圈 / 视界线）的方向与「天球用的是哪套基」不是同一个

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-19 |
| 最后更新 | 2026-12-09 |
| 状态 | **已修复**（飞行域 2026-11-19、T3 贴地域 2026-11-22、**导航球上的那条圈 2026-12-09**），模拟器数值 + JVM 锁双判据通过；真机未验证 |
| 复现次数 | 3（2026-11-19 用户截图 · 2026-11-22 用户截图 + 模拟器读数 · 2026-12-09 用户口述「导航球那圈画反了、朝向地面」） |
| 影响模块 | `universe`（`PortholeSpace`）/ `tablet`（组合根）/ `navigation` / `surface`（`GroundSkyOrientation`）/ `navsphere`（`NavSphereRenderState` / `NavSphereRig`） |
| 回归锁 | `SkyRingAxisTest`（5 条）· `NavSphereEscapeAxisTest`（第 3 次复现补，6 条）· `GroundSkyOrientationTest`「非极点处 enuFromBody 必须把天体三个轴向送回 ENU 基」· `AtmosphereSkyTest`「非极点锚点的ENU转Stage也必须等于地形旋转」 |
| 相关文档 | [BUG-0144](BUG-0144-world-horizon-ring-uses-atan-instead-of-asin.md) · [修改报告](../changes/2026-11-19-world-horizon-tangent-cone-correction.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「虚线跃迁逃逸圈方向在地下」「头顶天空有一圈粗的由圆形光点组成的圆圈」

| 关键词 | 说明 |
| --- | --- |
| `逃逸圈` / `干扰范围` / `虚线黄圈` / `escape ring` / `escape-cone` | 30° 半角、虚线 2 虚 2 空 |
| `视界线` / `圆点圈` / `beaded ring` | 128 个圆点，半角见 BUG-0144 |
| `RING:` / `ring status` / `轴` / `与上` | 只读取证指令的日志串 |
| `上Stage` / `地法线Stage` / `T3-DIAG` / `贴地覆盖` | T3 贴地域的两个"上"读数与天球基判据 |
| `导航球 轴` / `nav sphere` / `NavSphereRig` / `skyRotation` / `navRotation` / `逃逸圈画反了` | **第 3 次复现（2026-12-09）**：房间中央那颗球上的逃逸圈，另有一层实体旋转 |
| `land 5 2 23 10` / 地球 `23°N 10°E` / 撒哈拉 | 2026-11-22 复现用的落点（能进 T3，见 §8 第 2 行） |

**可观察的行为**：

- 贴地 / 着陆后，虚线逃逸圈出现在**脚下一侧**（穿进地面），而不是头顶。
- 圆点视界线出现在**天顶一侧**（见 BUG-0144，那条还有一半是角径公式的错）。

**不成立的行为**：

- 不是"圈没画出来"：`ring status` 两条圈的轴、半角都有值，画面里也确实有像素。
- 不是"逃逸方向算反"：`face escape` 执行后俯仰 = **+90.00°**（船头朝天顶），说明
  "背离天体"这个几何量本身是对的，**错的是把它画到哪儿**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`，`land 100`（地表上方 100 m，SUBLIGHT，T2 曲壳带）；`land 5 2` 仍被 100 m 地板夹住，**进不到 T3** |
| 前置 | 进入宇宙场景（冷启后要先 `adb shell input tap 1214 544`，见 KB C57） |
| 步骤 | 1. `ring status`；2. `surface attitude 0 0 0`；3. 再 `ring status`；4. `face escape`；5. 再 `ring status` |
| 触发概率 | 必现（读数确定） |

## 3. 根因

**一句话**：圈的轴向由**飞行姿态基**（`R = Δ·A⁻¹`）算出，但贴地时星空层已经整体换成
**ENU / 天体本体基**（`R_ground = StageFromENU ∘ ENUFromBody ∘ BodyFromSky`）——
两套基之间没有任何关系，于是圈与星空、与地形各错一个姿态角，落到地面一侧。

### 3.1 先纠正一条错误结论（上一轮）

上一轮把根因写成"顶点已经是 Stage 方向，实体又被 `rotatingEntities` 转了一次 ⇒ 多转一层"。
**这条不成立**：`PortholeSpace.applyRotation` 用的是
`TransformComponent.setQuaternion(rotation)`（**赋值**，不是乘），所以挂着 R 只生效一次；
`attach` 时那次 `applyRotation` 与每帧那次是同一个值，不会叠加。

本轮的实测也否定了"多转一层"：`face escape` 之后**圈心与准星重合**（`face escape` 把船头
摆到天球方向 `(0,0,1)`，`ring status` 同时报轴 `(0,0,-1)`，两者是同一个世界方向）。
若是多转一层，这两者会差 90°——上一轮观察到的正是这个 90°，但那是**把"天球方向"当成"世界方向"读**
造成的读数误判，不是渲染错的证据。

### 3.2 真正的两套基

- **轴的来源**：组合根用
  `SystemSkyFromCruise.stageDirectionOf(localDirection = 船位 − 天体中心, starStageDirection = starDir)`
  算方向。这个函数的文档写得很清楚：入参是"系内局部方向"，出参是**天球方向**
  （基由主星方向叉乘得到，`localBasisOf`）。名字里的 `stage` 是历史包袱，不表示它已到 Stage。
- **实际施加的旋转**：
  - 飞行域：`applySkyOrientation(skyRotation)`，`R = Δ·A⁻¹`（船体姿态）；
  - 贴地域：`setGroundSkyOrientation(GroundSkyOrientation.rotation(...))`，`R_ground` 是
    **当地 ENU / 天体本体**基（为了让"星星相对地平线不动"，R-T3-4）。
- 两条圈原先只认第一种。贴地时它既不对齐星空（星空已换成 `R_ground`），
  也不对齐地形（地形与 `R_ground` 共基），所以看起来"圈在另一个世界"。

### 3.3 为什么之前没发现

只有"亮起 / 收起"的开关日志（`WORLD-HORIZON: 视界线亮起 角半径=…`），没有方向断言：
角度对了错、方向反了都不报。

### 3.4 第 2 次复现的**真根因**（2026-11-22 找到，已修）

第二次复现时按 §9 的第 1 条继续查：圈的轴来自 `上Stage = look.enuToStage · ENU_up`，
而地形用 `地法线Stage = skyToStage · frame.up`，两者差 **49.9°**
（`arccos(0.644)`，`上Stage=(-0.203,0.644,0.738)` 与 `(0,1,0)` 的点积）。

差在 `GroundSkyOrientation.enuFromBody` 的方向约定：

```text
quatFromBasis(x, y, z) 把三个轴装成**列向量**（＝"局部轴 → 世界方向"）
⇒ quatFromBasis(east, north, up) 实际是 **ENU → 天体**
   而函数的契约（名字 / rotation 的复合顺序 / groundSkyLook 的共轭）都读作 **天体 → ENU**
```

于是 `groundSkyLook` 里的 `skyToStage * bodyToEnu.conjugate()` 复合出的是
`skyToStage ∘ (天体 → ENU)`，把"局部 ENU"当成了"天体"，整体差一个逆旋转。

**为什么 5 条旧锁一条都没拦住**：`AtmosphereSkyTest` 与 `GroundSkyOrientationTest`
的锚向都取 **+Z 极点**。那里 `up = (0,0,1)`，取逆与不取逆给出同一个结果
（`(0,0,1)` 转过去还是自己），所以两条实现都全绿。撒哈拉 23°N/10°E 上这个差是 50°。

**影响面**（同一个 `enuToStage` 喂出去的）：天空穹顶、体积云穹顶、太阳盘、逃逸圈轴。
星空层**恰好没事**：`rotation(look.enuToStage, enuFromBody, bodyFromSky)`
= `(skyToStage·M⁻¹)·M·B` = `skyToStage·B`，两个错互相抵消——这也是为什么只有
"圈与穹顶歪、星星看不出歪"。

## 4. 修复

**结构性**：把"天球方向 → 世界方向"收成一个纯函数，两条圈共用，且圈**永不**进旋转集合。

```kotlin
object SkyRingAxis {
    fun worldAxis(skyAxis, skyRotation, groundUpStage, groundSkyActive, awayFromBody): Vec3
}
```

| 域 | 结果 |
| --- | --- |
| 飞行（`groundSkyActive = false`） | `skyRotation · skyAxis`（与星空层同一条规矩，见 BUG-0034） |
| 贴地（`groundSkyActive = true`） | `+当地天顶`（逃逸圈）/ `−当地天顶`（视界线），与 `R_ground`、地形同一基 |
| `groundSkyActive` 但天顶未知 | 退回飞行域（不能画到空处） |

配套改动：

- `attachEscapeRingIfReady` / `attachWorldHorizonRingIfReady`：**删掉** `applyRotation` 与
  `rig.rotatingEntities += entity`，实体只挂 `skyAnchor`；
- 组合根新增 `ringWorldAxis(...)`，两处调用点各一行（`showEscapeRing` / `showWorldHorizonRing`）；
- `PortholeSpace.skyRingAxes()` 简化：只报**世界轴**（旧版的"基准轴 / 转后轴"两列现在恒等，
  留着会把下一个人再引向"多转一层"）；
- `PortholeSpace.isGroundSkyActive()`：贴地域的唯一判据（`groundSkyRotation != null`）。

**不变式**（已写进测试）：

> 贴地域的圈**与 `skyRotation` 无关**（换任何姿态，结果逐位相同）；飞行域**只乘一次**；
> 结果恒为单位向量、恒不返回零向量。

### 4.1 第 2 次复现的修复（2026-11-22）

一处代码 + 两条锁：

| 文件 | 改动 |
| --- | --- |
| `surface/GroundSkyOrientation.kt` | `enuFromBody` 末尾加 `.conjugate()`：`quatFromBasis` 装的是列向量（ENU → 天体），契约要的是天体 → ENU |
| `surface/AtmosphereSky.kt` | `groundSkyLook` 的共轭注释写清"这两个字不能省"及 49.9° 的实测 |
| `surface/GroundSkyOrientationTest.kt` | 新增「非极点处 enuFromBody 必须把天体三个轴向送回 ENU 基」 |
| `surface/AtmosphereSkyTest.kt` | 新增「非极点锚点的ENU转Stage也必须等于地形旋转」（锚向取 23°N/10°E 的真实落点） |

修完 `look.enuToStage` 才真的是 ENU → Stage，于是 `上Stage == 地法线Stage`，
圈的轴回到当地天顶；穹顶 / 云 / 太阳盘同时从歪 50° 归位。星空层数值**不变**
（§3.4 的两次抵消变成一次抵消加一次正乘，结果同为 `skyToStage·B`）。

### 4.2 第 3 次复现的修复（2026-12-09，**导航球上的那条圈**）

用户原话：「天体跃迁逃逸圈似乎画反了(当前朝向地面)」。这次窗外那条圈是对的，
翻下去的是**房间中央那颗导航球**上的那条 —— 项目里同一个逃逸圈有**三个**消费端，
前两次只修了窗外那个。

| 消费端 | 顶点坐标 | 谁把它转到 Stage |
| --- | --- | --- |
| 窗外圈 `PortholeSpace.showEscapeRing` | **Stage 方向** | 不再转（§4 已修） |
| 导航球实体 `NavSphereRig` | **天球方向** | 实体乘 `NavSphereRenderState.skyRotation` |
| 地平线预览 / 窗内侧镜像 | 同导航球 | 同导航球 |

旧代码把「天球方向」直接交给导航球，于是实体**又乘了一次** `skyRotation`：

```text
stage_direction = skyRotation · skyAxis          ← 实体做的
期望          = skyRotation · (skyRotation⁻¹ · stageAxis) = stageAxis
```

飞行域里这个错被"`skyRotation` 恰好就是飞行姿态"遮住一半，**贴地域完全暴露**：
贴地时 `skyRotation` 已经换成 `R_ground`（当地地平线基），而轴仍是飞行姿态基算出来的天球方向，
两次错叠加 ⇒ 船上仰 65° 时圈心被甩到地平线以下。

修法（两处纯函数 + 一处记忆）：

| 文件 | 改动 |
| --- | --- |
| `navsphere/NavSphereRenderState.kt` | `navSphereSkyRotation(flightRotation, groundOverride)`：取值口径与 `PortholeSpace.appliedSkyRotation` 同源；`NavSphereRenderState.escapeAxisInSky(stageAxis, skyRotation)`：把 Stage 轴换成天球坐标（`skyRotation⁻¹ · axis`），挂在伴生对象上 |
| `tablet/PortholeEditorHost.kt` | 窗外圈算出 Stage 轴时存进 `EscapeRingAxisMemo`；`updateNavSphere` 用 `escapeAxisInSky` 反算后交给渲染态；`ring status` 多打「导航球 轴 / 与地法线 / 旧口径」三列 |
| `tablet/EscapeRingAxisMemo.kt` | 两套基的上一帧记忆（`portholeStageAxis` / `navSphereSkyAxis`），只给读写与读数用 |

**不变式**（`NavSphereEscapeAxisTest` 锁住）：

> 导航球把它收到的轴乘回 `skyRotation` 之后，必须与窗外那条圈的 Stage 轴**逐位一致**；
> 贴地域两条圈都必须指向 `+当地天顶`，且**与飞行姿态无关**（换姿态偏差 < 0.01°）。

**为什么前两次没拦住**：§4 的不变式只写了"窗外圈与 `skyRotation` 无关"，
测试也只断言 `SkyRingAxis.worldAxis` 一个函数的输出；导航球那条从没有"两条圈同向"的断言，
而 `ring status` 当时只打窗外那条 —— 读数自证、锁也只锁一半。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `ring status`（`land 100`，姿态 0/0/0） | 逃逸圈 `轴=(0,1,0)`（背离天体=朝上）、视界线 `轴=(0,-1,0)`（指向天体=朝下） | `模拟器已验证` |
| `ring status`（`surface attitude 180 0 -180`） | 逃逸圈 `轴=(0,-1,0)`：**跟着飞行姿态翻**——这是飞行域的设计（星空层同样翻），不是本条缺陷 | `模拟器已验证` |
| `face escape` | 圈心与准星重合（轴 `(0,0,-1)` 与船头世界方向一致） | `模拟器已验证` |
| `SkyRingAxisTest` | 5 条纯函数锁全绿 | JVM |
| 贴地域（`天球旋转=贴地覆盖`） | **未测到**（`land 5` / `land 5 2` 都被 100 m 地板夹住） | `未验证` |
| **贴地域复测（2026-11-22，`land 5 2 23 10`，地球 23°N 10°E）** | **不通过**：`ring status` 报 `轴=上Stage=(-0.203,0.644,0.738)`（仰角 40°）、半角 30.0°、`与上=+1.000`；但同一帧 `T3-DIAG` 的 `地法线Stage=(-0.00,1.00,0.00)`，两者差 **49.9°**（`arccos 0.644`）；截图里**圈的全部像素都在地平线以下** | `模拟器已验证`（读数 + 逐像素） |
| JVM 锁（2026-11-22，修前 / 修后） | **修前两条新锁都失败**：`enuFromBody` 把天体天顶送到 ENU `(0.506,·,·)`（应在 +Z）；`enuToStage` 把 ENU 上转到 Stage `(-0.174,·,·)`（应等于 `skyToStage·up`）。**修后** `GroundSkyOrientationTest` + `AtmosphereSkyTest` + `LeveledShipAttitudeTest` + `SkyRingAxisTest` 全绿 | JVM |
| **修后贴地域复测（2026-11-22，重装后 `land 5 2 23 10` + `landing start`，T3 5 m）** | **通过**：`ring status` 报 `上Stage=(0.000,1.000,0.000)`、逃逸圈 `轴=(0.000,1.000,0.000)`、半角 30°；同一帧 `T3-DIAG` 的 `地法线Stage=(−0.00,1.00,−0.00)` ⇒ **两者逐分量相等**，`轴 · 地法线 = +1.000`。再 `face escape`（姿态转到朝天天顶）后 `上Stage` 与 `地法线Stage` **仍同为 `(0.03,0.72,0.69)`** —— 贴地域里姿态会同时转地形与天空，二者同步 | `模拟器已验证`（读数） |
| 修后画面 | 圈心落在**当地天顶**，30° 半角的下沿离地平线 60°：舷窗（朝地平线的窗口，垂直视场约 30°）里**不再出现**那圈黄虚线 —— 以前能在窗内看到，正是因为圈偏了 49.9° 才压到地平线附近 | `模拟器已验证`（截图 `p7-ring-fixed.png` / `p7-ring-zenith.png`） |
| 独立判据（2026-11-22 加 `与地法线` 之后） | `ring status` 报 `上Stage=(-0.000,1.000,-0.000)`、`地法线Stage=(-0.000,1.000,-0.000)`、`逃逸圈 轴=(-0.000,1.000,-0.000) 与地法线=+1.000` —— 判据不再自证（口径见 [修改报告](../changes/2026-11-22-surface-up-down-navigation-convention.md)） | `模拟器已验证` |
| **第 3 次复现复测（2026-12-09，`land 5 1`，金星，`天球旋转=贴地覆盖`）** | **通过**：`ring status` 报 `上Stage=(-0.000,1.000,-0.000)`、`地法线Stage=(-0.000,1.000,-0.000)`；`逃逸圈 轴=(-0.000,1.000,-0.000) 与地法线=+1.000`；**`导航球 轴=(0.000,1.000,-0.000) 与地法线=+1.000`**（修前这一列是 `-0.527` / `-0.027` 一类负值）；同一行 `旧口径(飞行姿态)与地法线=+0.391`，量化了缺陷形态 —— 旧代码会把圈甩到离天顶 **67°** 的位置 | `模拟器已验证`（读数） |
| 第 3 次复现的 JVM 锁 | `NavSphereEscapeAxisTest` 6 条：两条圈同向 / 贴地指向天顶 / 换姿态不偏 / 少转一次会差 >30°（把 `conjugate()` 去掉的那版 RED）/ 退化输入不抛 | JVM |

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.SkyRingAxisTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.horizon.WorldHorizonTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navsphere.NavSphereEscapeAxisTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.GroundSkyOrientationTest" --tests "com.spacetraveler.surface.AtmosphereSkyTest"
```

日志 / 指令判据：

1. `land 100` → `surface attitude 0 0 0` → `ring status`：`逃逸圈 轴=(0,1,0)`、`视界线 轴=(0,-1,0)`、
   **`导航球 轴=(0,1,0)`**（三列必须同向；导航球那列是第 3 次复现新加的独立判据）。
2. `face escape` → `ring status` 的逃逸圈轴与船头世界方向一致；截图里圈心与准星重合。
3. 贴地（T3，`天球旋转=贴地覆盖`）：`逃逸圈 与地法线=+1.000`、`视界线 与地法线=−1.000`、
   **`导航球 与地法线=+1.000`**，且**换姿态后仍成立**；同时 `上Stage` 与 `地法线Stage` 必须逐分量相等
   （两者不一致就是又有人在两条链里各算一份"上"，见 §9 与
   [修改报告](../changes/2026-11-22-surface-up-down-navigation-convention.md)）。
4. `ring status` 的 `旧口径(飞行姿态)与地法线` 修好后应为 `+0.391`（金星默认落点、65° 仰角那一类），
   **绝不能是 ±1.000**：它是"照旧代码画会歪多少"的对照列，恒等于 ±1 就说明整行又变成自证了。

## 7. 踩坑教训

1. **函数名会骗人**：`SystemSkyFromCruise.stageDirectionOf` 输出的是**天球方向**。
   "算方向的基"必须与"施加旋转的基"写在同一个函数的注释里，否则下一个人会拿名字当契约。
2. **先确认"转了几次"，再下结论**。`setQuaternion` 与"乘一个旋转"是两件事；
   上一轮没看 `applyRotation` 的实现就把根因写成了"多转一层"，整条修复方向都会歪。
   **可判定的做法**：用 `face escape` + `ring status` 做交叉读数，两者差 90° 才是多转一层的证据。
3. 贴地新增一套 `R_ground` 时，所有"按旧基算好的方向"都要重新审一遍 —— 这次只审了星空层，
   两条导航辅助圈漏了。
4. 调试摆位的默认姿态会把整片天球翻 180°，取证时必须先 `surface attitude 0 0 0` 再读数。
5. **对称点的测试等于没测**：这次的两条锁都取 `up = +Z`（极点），而"取逆 / 不取逆"
   在 `(0,0,1)` 上恰好相同 —— 写错方向也全绿。方向类函数必须再补一个**远离对称点**的用例
   （这里用真实落点 23°N/10°E），并且断言"**两个**消费端算出同一个量"
   （`enuToStage·ENU_up == skyToStage·up`），而不是各自自证。
6. **一个量有几个消费端，就要有几条同向断言**（第 3 次复现的教训）。逃逸圈有**三处**在画：
   窗外、导航球实体、地平线预览；前两次只锁了 `SkyRingAxis.worldAxis` 这一个函数的输出，
   于是"导航球那条多乘一次 `skyRotation`"能在两次修复之后继续存活。
   可判定的做法：判据写成「**A 端与 B 端指向同一个世界方向**」（`NavSphereEscapeAxisTest` 就是这么写的），
   而不是「A 端自己算得对」。
7. **贴地覆盖 `R_ground` 是一次全局换基**。每次新增"乘一个旋转"的渲染端（实体、Portal、镜像层），
   都要回答一次"这个旋转在贴地域还成立吗"。第 2 次复现漏了导航球，第 3 次才发现。

**如果只能留一句**：圈的方向 = 轴 × 旋转，轴和旋转必须来自**同一套基**；名字不算契约。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-19 | 模拟器（T2，`land 100`） | 视界线 / 逃逸圈同时亮起 | —（首次） | — |
| 2 | 2026-11-22 | 模拟器（**T3 贴地**，`land 5 2 23 10`，地球 23°N 10°E，`天球旋转=贴地覆盖`） | 着陆后从舷窗看地面：虚线逃逸圈的像素全部落在地平线以下、压在舱内床铺上 | **上次的修复只验了飞行域 / T2**：记录 §9 自己写着"T3 贴地域仍缺一次实测"，`SkyRingAxisTest` 的贴地域用例是"把传进来的 `groundUpStage` 原样返回"，测不到调用方**传错了哪个"上"**；而 `ring status` 的 `与上` 是拿同一个 `上Stage` 做比较，**自证恒等于 +1.000** | 本次第一次真正进到 T3（`land 5 2` 成功保持 `贴地覆盖`）。量出 `上Stage` 与 `地法线Stage` 差 **49.9°**；圈的下沿应在 `轴仰角 40° − 30° = 10°`，实际整圈在地平线下 ⇒ **圈的帧与地形的帧不是同一个**。根因见 §3.4（`enuFromBody` 少一层共轭），两条旧锁因锚点在极点而看不见 |
| 3 | 2026-12-09 | 模拟器（`land 5 1` 金星，`天球旋转=贴地覆盖`）；用户先在舱内看到「圈朝向地面」 | 用户口述：天体跃迁逃逸圈画反了、朝向地面。窗外那条读数正常，翻的是**导航球上的那条** | **前两次只锁了窗外那一个消费端**：`SkyRingAxisTest` 断言的是 `worldAxis` 的输出，`ring status` 也只打窗外那条；导航球实体自己**又乘了一次 `skyRotation`**，从没有"两条圈同向"的断言。飞行域里这个错被"`skyRotation` 恰好是飞行姿态"遮住一半，贴地域（`R_ground`）才完全暴露 | 本次第一次把导航球那条纳入判据：`ring status` 新增「导航球 轴 / 与地法线 / 旧口径」三列。修前导航球那列与地法线是负值（圈翻到脚下），修后 `+1.000`；同一行 `旧口径(飞行姿态)与地法线=+0.391` 给出缺陷形态的量化（离天顶 67°）。根因见 §4.2 |

## 9. 未决 / 边界

- **T3 贴地域的圈：已修复并现场复测通过（2026-11-22，见 §3.4 / §4.1 / §5）**。
  修复前的三条读数：
  1. 圈用的轴 = `上Stage` = `look.enuToStage · ENU_up` = `(-0.203, 0.644, 0.738)`；
  2. 地形/碰撞用的"上" = `地法线Stage` = `skyToStage · frame.up` = `(0, 1, 0)`；
  3. 星空层用的是 `GroundSkyOrientation.rotation(look.enuToStage, ...)`。
  修后 `enuFromBody` 按契约返回「天体 → ENU」，`look.enuToStage` 才是真的 ENU → Stage，
  第 1 与第 2 条逐分量相等（实测 `(0.000,1.000,0.000)` 与 `(0.03,0.72,0.69)` 两姿态下都相等）。
- **`ring status` 的 `与上` 仍不能作为判据**：它拿 `轴` 和 `上Stage` 比较，而轴就是从上 Stage 来的，
  恒等于 `+1.000 / −1.000`。**2026-11-22 已加 `地法线Stage` / `与地法线` 两列**（`skyToStage · 锚向`，
  独立推导），判据改成 `轴 · 正上方 = +1`（"正上方"的口径见
  [修改报告](../changes/2026-11-22-surface-up-down-navigation-convention.md) 与
  [`landing-and-terrain.md`](../design/landing-and-terrain.md) §4.1.0：
  **天体中心 → 玩家** = 正上方，**玩家 → 天体中心** = 正下方，只是导航方向，与渲染 / 天球无关）。
- `ring status` 的 `与上` 依赖 `lastGroundUpStage`，它只在 T3 分支里写；
  飞行域没有"天顶"这个人造量，所以那一列为 `n/a`（不是缺陷）。
- 真机 `未验证`。
