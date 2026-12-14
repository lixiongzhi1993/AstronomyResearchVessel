# BUG-0389：贴地带船头正对目标，导航球光点偏出准星 19°（光点层跟着贴地覆盖换了基）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-14 |
| 最后更新 | 2026-12-14 |
| 状态 | **已修复**（模拟器已验证；真机人眼观感未验） |
| 复现次数 | **1**（负责人需求 1 报告） |
| 影响模块 | `navsphere` / `tablet` / `universe` |
| 回归锁 | `RibbonRefreshPolicyTest` · `NavSphereProbeTest`（贴地基读数） |
| 相关文档 | [`../design/nav-sphere.md`](../design/nav-sphere.md) §4「两类信息用两个旋转」· §12.6 · [BUG-0145](BUG-0145-ground-flips-above-ship-on-landing.md)（同一缺陷族）· [`../changes/2026-12-14-nav-target-dot-and-detour-waypoint.md`](../changes/2026-12-14-nav-target-dot-and-detour-waypoint.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「导航系统/导航球之间的联动，行星系下飞船准星朝向目标天体飞行时，目标光点不在准星环中间。」

| 关键词 | 说明 |
| --- | --- |
| `目标光点不在准星环中间` | 用户口径 |
| `光点偏出准星` `偏离准星` | 同义检索词 |
| `19.16` `targetSkyRotation` | 实测偏角 / 修复引入的字段 |

**可观察的行为**：

- 行星系内**贴地 / 低空**（飞行域喂的是贴地覆盖 `R_ground`）时，船头已对准锁定天体
  （`face body` 后航向误差 < 0.1°），球面光点却稳定偏在准星洞口外一侧；
- 同一台机、同一目标，**升到高空 / 离开贴地带**后光点立刻回到正中 —— 说明偏角与
  "当前用哪个天空基"有关，与目标几何无关；
- 实测球心夹角 **19.16°**（`NavSphereProbe` 的 `targetSkyRotation` 通道），
  是**常量**，不随时间漂移、不随转向变化。

**不成立的行为**：

- 不是视差（[BUG-0190](BUG-0190-nav-target-dot-off-reticle.md) 根因 A）：视差在 19° 离轴时只有约 −1.7°
  量级，且随离轴角变号；
- 不是转向死区（BUG-0190 根因 B）：判据读的是"球心夹角"，与自动驾驶输出无关；
- 不是光点方位烘焙不更新（BUG-0190 根因 C）：那个是"越飞越偏"，这个是"一直偏同一个角"。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`） |
| 前置 | 贴地 50 m（`land 50 2`），`log on`，`nav lock 4`（火星） |
| 步骤 | 1. `face body 4` 对准；2. 读 `ST-TRACE [NAV ]` 的 `球心夹角` / `光点` 两段；3. 起飞到视界外重读 |
| 触发概率 | 必现（贴地带恒偏 19.16°） |

## 3. 根因

**一句话**：贴地覆盖把**整个 `skyRotation`** 换成了 `R_ground`，而准星用的是
`Δ = R_flight · A`；目标光点层跟着 `skyRotation` 一起换基，于是与准星差出
`R_ground⁻¹ · R_flight` 那个固定转角。

- 根因（路径：`tablet/PortholeEditorHost.kt:buildNavSphereRenderState` → `navsphere/NavSphereRenderState.kt`）：
  `skyRotation = navRotation`，而 `navRotation = navSphereSkyRotation(R_flight, R_ground)`
  在贴地带返回 `R_ground`。光点顶点烘的是天球方向、实体乘 `skyRotation` ⇒ 画出来的方向是
  `R_ground · d`；准星朝向是 `R_flight · A · (−Z)`。船头对准目标时
  `R_flight · A · (−Z) = R_ground · d` 并不成立，偏角就是 `R_ground⁻¹ · R_flight`，实测 19.16°。

**为什么以前没发现**：逃逸圈那次（[BUG-0145](BUG-0145-ground-flips-above-ship-on-landing.md)）修的是
"按天球基摆的实体要用 `R_ground`"，只审了**窗外星空层与逃逸圈**；
目标光点与准星同属"按船姿基对齐"的一侧，但它们在同一个 `navRotation` 字段里，
**一个字段服务两个消费者**，修 A 的基就把 B 的基带坏了。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `NavSphereRenderState` 新增 `targetSkyRotation`（默认 = `skyRotation`，行为不变）；光点层、虚拟目标点、指向箭头的层旋转一律用它 | `navsphere/NavSphereRenderState.kt` |
| 2 | 组合根贴地带喂 `targetSkyRotation = latest.skyRotation`（`R_flight`），`skyRotation` 仍喂 `navRotation`（`R_ground`） | `tablet/PortholeEditorHost.kt` |
| 3 | 探针按 `targetSkyRotation` 算光点球面方位，读数里直接把这件事暴露出来 | `navsphere/NavSphereProbe.kt` |
| 4 | 窗外侧镜像层（默认不建）同步改用 `targetSkyRotation` | `navsphere/adapter/NavSpherePortalLayer.kt` |

**不变式**：

> 光点层与准星必须**同基**：`targetSkyRotation` 恒等于 `R_flight`（= `Δ` 里蕴含的那个旋转），
> 在贴地带也**不**跟着逃逸圈换基；只要 `∠(R_flight·A·(−Z), R_flight·d) = 0`，
> 画出来的光点就在准星洞口正中（残差只剩视差，见 BUG-0190 根因 A）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器贴地 50 m + `face body 4` | `球心夹角=0.00° 眼位夹角=0.03°（视差=+0.03°） 偏离=否` | `模拟器已验证` |
| 模拟器离开贴地带 | 光点仍居中（默认值路径未被改坏） | `模拟器已验证` |
| JVM | `RibbonRefreshPolicyTest` 全绿 | `模拟器已验证`（JVM 侧） |

**未验证的部分**：

- 真机上贴地带 19° 级偏角是否同样可见（模拟器读数成立，人眼观感未采）；
- 舷窗 **Portal 层**（默认不建立）也用 `targetSkyRotation`，但没有 A/B 条件验证。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navsphere.*"
```

日志判据：

- 贴地（`land 50 2`）+ 锁定 + `face body`：`ST-TRACE [NAV ]` 的 `球心夹角 ≤ 0.05°`，
  `眼位夹角` 只应体现视差（|差| ≤ 0.5°）；
- 若贴地带又出现 5° 以上的稳定偏角 ⇒ 回归，先查"谁把光点层旋转换成了 `navRotation`"。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **一个旋转字段不许服务两个基**：`skyRotation` 一旦被贴地覆盖改写，
   所有"按船姿基对齐"的消费者就都跟着错。正确做法是**按消费者拆字段**，
   并在设计文档里写清"哪一层吃哪个基"（已写进 `nav-sphere.md` §4）。
2. **贴地覆盖新增一套基时，要把"按旧基算好的方向"全部列一遍**——这是
   [BUG-0145](BUG-0145-ground-flips-above-ship-on-landing.md) 的教训，本次漏了光点层，
   说明"列一遍"必须列成**表**（现在表在 §4），而不是记在脑子里。
3. **"稳定偏一个固定角"要第一时间怀疑换基，而不是几何**：视差随离轴角变、烘焙漂移随时间变，
   常量偏角只能是"两个不同的基"。

**如果只能留一句**：准星用什么基，套在准星洞里的光点就必须用同一个基。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-14 | 模拟器 | 贴地 50 m + 行星系内对准锁定天体 | BUG-0145 只审了窗外层与逃逸圈；光点与它们共用 `skyRotation` 字段 | 首次定位到"字段服务两个消费者"，拆出 `targetSkyRotation` |

## 9. 未决 / 边界

- 指向箭头也改走 `targetSkyRotation`（它本来就吃 `Δ`，等价），因此这条修复实际上把
  "船姿基"这一侧全部收口到同一个字段；`NavSphereRenderState` 的文档要维持这个口径。
- 真机贴地带的人眼判据（19° 在 2K 舷窗上是否一眼看出）待真机验收时补。
