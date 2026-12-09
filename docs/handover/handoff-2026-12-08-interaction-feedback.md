# 交接：真机第三轮收尾（停止调试 + 5 条建议 / 2 个问题落档 + 交互源口径修正）2026-12-08

- 会话主题：**收尾本轮真机调试**；把用户 5 条建议 + 2 个问题逐条落成需求 / 设计 / 缺陷记录，
  然后交接。用户明确要求「以上内容以及本轮未完成任务，**本轮会话不做处理**」。
- **本文件第二稿（06:17 后的用户修正）**：用户指出「我的对交互控制源的描述不准确，
  当前应该是开启**手眼控制源**，交互策略和逻辑参考官方资料」。
  ⇒ 上一稿里所有"当前只开放手势操作源 / `HAND` 单源"的写法**作废**，
  现行口径是 **眼手协同（Gaze-Pinch）为唯一开放源**；本文 §3.2 与 §4 已同步重写。
- 设备：PICO Space Pro（局域网 ADB `8020`，**已断开**，USB 侧当时不在线 ⇒ 未做 usb 还原，
  下次 `start` 会重设端口）。
- 证据目录：`E:\pico\SpaceTraveler\artifacts\device-logs\20261208-040551-r10-r13-bug0305-0307`
  （`host-logcat.log` 160.7 MB / `device-log-combined.log` 200 573 行 / `device-final-snapshot.log` / `device\`）
- 本会话代码改动：**只修 BUG-0313**（房间扫描降级判据 + 自愈重扫）；用户新提的 5 建议 / 2 问题
  **一行代码都没改**（第二稿只改文档）。

---

## 0. 先读这 6 条（新会话 5 分钟内必须建立的口径）

| # | 口径 | 一句话 |
| --- | --- | --- |
| 1 | **交互源 = 眼手协同（Gaze-Pinch）** | 注视选目标 + 食指拇指捏合确认。这是 Space Pro 的**默认**模式，不是"只用手的模式" |
| 2 | **"点哪块"由平台判，"够不够得到"由我们判** | 点击 / 拖动走平台 `detectSpatialTapGesture`（`GazePinch` / `DirectPinch` / `Poke`）；抓握体积与握拳走手部关节 + 自建壳 |
| 3 | **平台不开放注视 hover 细节** | 所以悬停高亮只能我们自算，但它**不得**用于判定"点了哪一行" |
| 4 | **平台 pinch 的激活范围不由 collider 决定** | 官方原话；要"手指真的碰到才算"必须 hand tracking + 应用自己做碰撞（KB 06 §4.7） |
| 5 | **抓握键是握拳，不是捏合** | 捏合归平台（点击 / 拖动），握拳归我们（抓握体积）。两者不抢同一个手势 |
| 6 | **星图 HUD 在模拟器"能用"是假绿灯** | 走的是 `chart ray` / `chart click` 调试注入，绕过了"真机上根本没有这条源" |

---

## 1. 变更内容

### 1.1 代码（只针对 BUG-0313）

| 文件 | 改动 | 为什么 |
| --- | --- | --- |
| `room/HostSurfaceRules.kt` | 新增 `hasHostableWall()` | 降级判据原来问 `walls.isNotEmpty()`（有没有墙），调用方需要的是"有没有**能承载**的墙"（门 / 窗 / >45° 坡面不算） |
| `room/adapter/RoomScanSources.kt` | 降级判据改 `scan.hasHostableWall()`，日志区分"没有墙"与"有墙但都不能承载" | 同上；实测网格只扫到一面 `DOOR(mesh)` 时降级没触发，平面检测（能给 5 面墙）根本没被问 |
| `tablet/RoomScanSelfHeal.kt` | 新建：`NO_WALL` 时按 6 s / 12 s / 18 s 退避自动重扫，READY 清零 | 房间扫描原来只在启动跑一次，失败态不自愈，而失败提示在平板里（玩家此刻看不到 UI） |
| `content/UniverseStage.kt` | 每帧调 `editor.tickRoomScanSelfHeal()`，放在 `if (editor.flight != null)` **外面** | 否则"没墙 ⇒ 无 flight ⇒ 不推进 ⇒ 永远不自愈"的死锁 |
| `HostSurfaceRulesTest` / `RoomScanSelfHealTest` | 新增 3 + 6 例 | 锁住"只有门不算可承载"与退避序列 |

### 1.2 文档（本段的主体）

| 文档 | 动作 |
| --- | --- |
| [`changes/2026-12-08-grab-volume-and-input-source-switch.md`](../changes/2026-12-08-grab-volume-and-input-source-switch.md) | 新建：8 条变更（抓握几何 / 覆盖 / 优先级 / 双手 / **交互源 = 眼手协同** / 星图手势 / 轮盘 / 缺陷）的口径与理由；§2.5 第二稿重写，含"首稿作废"的说明与三条官方依据 |
| [`design/grab-interaction.md`](../design/grab-interaction.md) | 新增 §2.1（抓握区域 = 模型外扩 1 cm 近似壳 + 13 件物品构型表）、**§1.4（为什么抓握键 = 握拳不与官方 pinch 冲突）**、§4.3（即时 > 自锁定）、§4.4（双手规则）；§5.6 平板命中行改为指向 §2.1 |
| [`design/interaction-standard.md`](../design/interaction-standard.md) | **§2.4 重写**：官方七条事实（F1–F7）、四类交互分工表、"点哪块归平台 / 够不够得归我们"、落点唯一（`targetEntity` 优先 → `position` 换算 → 行拆实体）、源开关的新含义、与 BUG-0307 的三条对应；§2.3 补"自建射线只做反馈"；准入闸 R6 源枚举更新 |
| [`design/immersive-star-map.md`](../design/immersive-star-map.md) | 新增 §10.1（食指触碰选中 / 单手平移 / 任意位置双手拉伸挤压 / 平移面板改轮盘 / 顺带修节拍门控）、**§10.1.1b（官方 Tap/Drag/Scale/Transform 能给什么）**、**§10.1.5（HUD 点击必须走平台眼手协同）** |
| [`bugs/BUG-0307`](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) | 第 2 次复现：次数 1→2、状态退回观察中、新增 §8.1（六条证据）、§8.2（H4–H8，**H8 = 行拆实体**）、**§8.3 官方口径** |
| [`bugs/BUG-0314`](../bugs/BUG-0314-immersive-chart-hud-not-interactable.md) | 新建：星图 HUD 不可交互（两处根因）；§4 修复顺序改为"点击走平台 `detectSpatialTapGesture`" |
| [`bugs/README.md`](../bugs/README.md) | 症状表 +1 行（星图 HUD）、扩写 BUG-0307 关键词；索引表 +BUG-0314、更新 BUG-0307 行 |
| [`requirements/notes-2026-12-08.md`](../requirements/notes-2026-12-08.md) | 第二段：§5 建议 S1–S5 + R15、§6 缺陷 D7/D8、§7 Agent 改进、§8 指向；**S5 按同日修正改写为眼手协同口径** |
| [`requirements/index.md`](../requirements/index.md) | 已定表 +1 行指针 |
| [`changes/README.md`](../changes/README.md) | 索引 +1 行 |
| [`glossary.md`](../glossary.md) | §15 新增四行（眼手协同 / 直接捏合 / Poke / 手部射线、平台落点 ↔ 自算射线、抓握键 ↔ 官方 pinch）；§16.1 新增"手势操作源 → 眼手协同"弃用行 |
| [`knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md`](../knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md) | 新增 **§4.7**：官方原文"pinch 激活范围不由 collider 决定" + "严格接触判定要用 hand tracking 自建"；`knowledge-base/CHANGELOG.md` 加一行 |
| `docs/handover/handoff-2026-12-08-interaction-feedback.md` | 本文件（第二稿） |

---

## 2. 开发总结（只写做过的验证）

| 项 | 结论 | 档位 |
| --- | --- | --- |
| BUG-0313 修复后，真机舱内运行时恢复 | `room status` = `相位=READY 墙=1 来源=sense://mesh-tracking`、`编辑器=已建(1 扇)`；`hud status` = `面板=2/4`、`实体=4/4`、`眼高=0.66m`；日志 `握拳开始（抓握）`、`抓住平板（即时抓握）`、`TABLET-GRAB: 距=50.0cm` | **真机已验证** |
| 望远镜装不上的原因回执 | 日志 `→ 3 s 后再试 · 望远镜放不下：最宽墙 2.20 m 已被舷窗占满 · 挪开舷窗或换更大的房间`（`InstallRetryGate` 生效，不再逐帧刷屏） | **真机已验证** |
| 平板抓握可用 | 用户口径"抓握手势在平板上验证可行" | **真机已验证**（人眼） |
| 平板**背面**抓不到 | 用户口径；根因 = 判据只认背板正面那一片 | **真机已验证**（人眼，未量化） |
| hud-4 眼追 | `HUD 平台点击 uv=(0.24,0.50)/(0.25,0.50)`；`EYE-RAY: 眼球 起点=(0.00,0.00,0.00) 方向=(0.00,0.00,-1.00)`；`hud status` 指针 74°/−30° vs 头视 43°/−24° | **真机已验证**（现象），根因**未定位**（H4/H5/H8 三条假设待判别） |
| 星图 HUD 不可交互 | 真机按不动；代码审计确认指向只有手柄 + `frame()` 被 `reprojectDue` 门控 | 真机已验证（现象）+ 读代码确认（根因） |
| 本轮全部新口径 | 5 建议 / 2 问题**一行代码未改** | **未实施** |
| 官方交互口径 | 本轮补齐官方原文（眼手协同默认、kind 过滤、hover 不开放、pinch 激活范围、自动切换） | **官方文档**（非实测） |
| JVM 全量单测 | `套=654 例=6061 失败=0 跳过=1`（`cleanTestDebugUnitTest` 后重跑，非缓存） | **JVM 已验证** |
| 索引校验 | `python tools/index/build_index.py --check` **退出码 0** | — |

---

## 3. 未完成工作（下一轮按此顺序做）

### 3.0 动手前的三条官方前提（不遵守一定走回老路）

1. **不要把"眼追不准"当成"要自己重写一套指向"**：眼手协同的注视射线由平台给，
   我们能调的只有"怎么用平台给的 `SpatialTapValue`"（落点换算、行拆实体、kind 过滤）。
2. **不要用 `detectSpatialPointerEvent` 或 `SpatialModelView` 之外的路径去接点击**：
   这块的官方入口就是 `detectSpatialTapGesture` + `targetedToEntity`；
   一个 `pointerInput` 只能放一个空间手势（多个会互相消费，官方明写）。
3. **`HAND_TRACKING` 权限**：`app/src/main/AndroidManifest.xml` 目前**没有**
   `com.picovr.permission.HAND_TRACKING`，且必须**运行时申请** + 处于 **Full Space**。
   抓握 / 握拳 / 剑指都依赖它（KB 06 §5）。这是下一轮接真实手部输入的第一道门。

### 3.1 先修"眼追为什么点不中"（BUG-0307 第 2 次复现，**已达强制补锁门槛**）

1. 补读数：`EYE-RAY` 每 N 帧打一次位置 / 方向；`EyeRaySource` 加零值拒用计数（H4）。
   **注意**：这条射线只用于悬停反馈，修它是为了高亮不乱跳，不是为了把点击修准。
2. 真机 A/B：同一按钮分别用**眼手协同（注视 + 捏合）**与**自算眼球射线投影**去点，
   记录两次 `uv.v`；若两者一致而动作行仍偏，说明问题在"我们求行的方式"，直接做 H8。
3. `hud status` 的 `指向=` 到底是 `注视` 还是 `手柄`；有没有 `CTRL-RAY: 右手` 出现（H5）。
   若有 ⇒ `HudPointerSource.AUTO` 的"手柄 > 眼球 > 头显"顺位要按 §2.4 删掉。
4. **H8（优先做）**：把 hud-4 的 8 行拆成 8 个独立小四边形，各自挂
   `CollisionComponent` + `InteractableComponent`，看平台是否直接给到行；
   对比"同一批点击下 `targetEntity` 与 `uv` 反推行是否一致"。
   ⇒ 若一致，`uv` 反算退化为兜底，误点行这一类现象结构性消失。
5. 让玩家做一次系统眼追校准后复跑（H7）。应用侧无法校准，只能提示。
6. 修的时候**必须同时补两条纯函数锁**：`eyeRayUsable(pose)`（零值 / 退化拒用）、
   `tapLandingResolve(targetEntity, positionM, panelPose)`（落点唯一化：实体优先、米制 `uv` 兜底），
   否则第 3 次一定会再来。

### 3.2 交互源收敛为"眼手协同"（建议 5 的结构性解法，**口径已修正**）

| 步骤 | 动作 | 落点 |
| --- | --- | --- |
| 1 | 删掉 `HudPointerSource.AUTO` 的"手柄 → 眼球 → 头显"顺位；改为"平台派发为准" | `tablet/PortholeEditorHost.hudPointerCandidate` |
| 2 | 点击统一走 `detectSpatialTapGesture`，并按 `InteractionKind` 过滤：接受 `GAZE_PINCH` / `DIRECT_PINCH` / `POKE`，拒绝 `RAY_BASED_PINCH` / `POINTER` / `UNKNOWN` | 各可点面的 `Modifier.pointerInput` |
| 3 | 自算射线（`EyeRaySource` / `HmdPoseSource` / `ControllerRaySource`）**降级为只喂悬停**，并在命名 / 注释里写死这一点（`HoverRay` 之类），防止下一个人又拿去判点击 | `interaction/` + 三处宿主 |
| 4 | 新增 `interaction/InputSourceSwitch`（枚举 `GAZE_PINCH` / `DIRECT_PINCH` / `POKE` / `RAY_BASED_PINCH` / `POINTER` / `HEAD_GAZE`），默认只开前三个；消费方问"允许哪些 kind"，不判断设备存在与否 | 新文件 + 组合根一行 |
| 5 | 准入闸 R6 落地：每个可交互面登记 `source` 与"判定方 = 平台 / 自建" | `architecture/SpatialInputRules` |
| 6 | 退化：眼追 / 手部授权失败时**不自动换源**，点击类降级成"可见但点不动 + 提示"，抓握类降级成"抓不动 + 读数说明原因" | 各宿主 |

### 3.3 抓握几何改造（建议 1–3）

- `GrabCatalog` 每个部位登记**凸体近似构型**（§2.1 表），手球与外扩 1 cm 的壳相交即命中；
- 平板去掉"只认正面那一片"的距离场（这是"背面抓不到"的直接原因）；
- 选部位处实现"即时优先于自锁定"（否决旧的"取最近"）；
- **口径**：这一整套是官方的"严格物理接触判定"路径（KB 06 §4.7），必须自建；
  不要试图用平台的 pinch 代替。

### 3.4 双手规则（建议 4）

- 左手接入与右手同一条判据（`CabinFistKeys` 已是每侧一个）；
- 单手一次一件；同件双手 → 后到者接管、松手交回；有双手语义的（星图）不接管；
- 调试读数加"当前控制手"。

### 3.5 沉浸星图（R15 + 问题 2）

- 拆 `ImmersiveStarMapHost.frame()`：指向 / 悬停 / 光标**每帧**，重投影按节拍（BUG-0314 §3.2）；
- **点击**：走平台 `GazePinch`（`SpatialTapValue` → `performHudAction`），不要自己对 `EyeRaySource` 判；
- **选中结构**：优先用平台 `Poke`（`targetEntity` 直接给结构）；不行再自算食指指尖距离；
- **平移 / 拉伸挤压**：可用官方 `detectSpatialDragGesture` / `detectSpatialScaleGesture` /
  `detectSpatialTransformGesture`（注意 `dragAmount` 是**像素**，要 `convertPxToMeter`），
  或自建手部关节路径；**同一时刻只准一条**，不许两者同时写 `panM` / `scaleFactor`；
- 平移面板十字四键 → **轮盘**（方向 + 半径连续、15% 圆心死区、可斜向），写路径仍是 `dragChartBy()`。

### 3.6 上一轮遗留（与本次不重叠）

- [BUG-0305](../bugs/BUG-0305-cabin-grab-never-enters-hit-test.md) 已修，仍需真机复验"侧面 / 背面"；
- 望远镜「每面墙都被舷窗占满」时的**放置引导**已做到 hud-4 页脚；
  是否需要"允许挪走舷窗后自动重装"未定；
- hud-4 双列改版、虚影包络口径（[2026-12-08 报告](../changes/2026-12-08-placement-ghost-envelope-and-surface-rules.md)）仍未实施。

---

## 4. 注意事项（踩坑 / 容易改错的地方）

1. **"模拟器能点"是假绿灯**：星图 HUD 在模拟器上 `chart ray` + `chart click` 全通，
   是因为调试注入绕过了"源是否存在"这一段（真机唯一会失败的地方）。以后验收必须写清
   "用了调试注入没有"。
2. **注释承诺要能被代码证明**：`advanceStarMap` 注释写"指向点必须每帧跟手"，代码却把
   `frame()` 包在 `if (reprojectDue)` 里。看到这种不一致，以代码为准，并当成缺陷记录。
3. **多源并存 ≠ 多一种选择**：`hud pointer=AUTO`（手柄 > 眼球 > 头显）+ 平台眼手落点，
   一共四条链路。任何一条给坏数据，体感都是"眼追不准"，但根因完全不同 ——
   这正是 §3.2 要把它们按"判定方"切开的原因。
4. **不要把平台的 pinch 当成"够到了"**：平台激活半径不读我们的 collider（KB 06 §4.7），
   "平台说点中了"与"我们的手球没碰到壳"可以同时成立。
5. **hover 细节平台不给**（隐私）：任何"看哪一行亮哪一行"的实现都是我们自算的近似，
   所以它天然不能当判定证据；判据只能是 `targetEntity` / 换算后的 `position`。
6. **`self-heal` 必须挂在 `flight != null` 外面**：房间扫描失败时正是 `flight == null` 的时刻，
   把自愈放进那个 `if` 里等于永不执行（BUG-0313 的死锁形态）。
7. **抓握判据不要写进 `HAND_RADIUS_M`**：外扩 1 cm 是**物体侧**的量，手半径 5.5 cm 是**手侧**的量，
   混在一起会让"够不到"与"太灵敏"两种现象同时出现且都无法单独调。
8. **一个 `pointerInput` 只能一个空间手势**：多个 `detectSpatial*` 会共享事件流并互相消费，
   表现为"只有一个手势生效"（官方明写）。
9. **系统手势优先级最高**：看自己掌心 → Home，捏合时长还分两态。自定义手势要避让，
   长按类要有进度反馈，系统手势激活时应用内容应暂停或静止。
10. **本机 8020 端口的收工顺序**：先 `test-session -Action finish` 再 `wifi-debug -Action stop`；
    本次 USB 侧不在线，`stop` 只断了 TCP，**adbd 可能仍在监听**，下次 `start` 会重设。

---

## 5. 不要做

- ❌ 把"星图 HUD 在模拟器能用"当成功能已可用
- ❌ 只改眼追的阈值 / 容差就宣布修好（复现 2 次，必须做 A/B 与单一源，并补纯函数锁）
- ❌ **把"当前开放源"写成"只开手势 / `HAND` 单源"**（本轮已犯过一次，官方默认是眼手协同）
- ❌ 自己拿 `EyeRaySource` 去判"点了哪个按钮 / 哪一行"（那不是平台判据）
- ❌ 用平台 `DirectPinch` / `GazePinch` 去实现"1 cm 外扩壳抓握"（激活半径不可调）
- ❌ 新抓握几何只改平板一件（用户要的是**所有模型**同一口径）
- ❌ 把"即时优先"写成各 rig 里的 `if`
- ❌ 用 `delay()` 或"每帧都重建"去绕过星图 HUD 的节拍问题
- ❌ 本轮就动手实现这 5 建议 / 2 问题（用户明确要求下一轮再做）

---

## 6. 本会话末次验证读数

```text
python tools\index\build_index.py --check
[ok] 索引校验通过            EXIT=0（唯一 [warn] 是 TierTargetKind.kt 无声明，既有）

.\gradlew.bat :app:cleanTestDebugUnitTest :app:testDebugUnitTest
BUILD SUCCESSFUL in 35s
套=654 例=6061 失败=0 跳过=1
```

设备收工状态（如实记录）：

```text
test-session -Action finish : 宿主机日志 160,708,450 B / 设备侧 5 个滚动文件合并 200,573 行
wifi-debug -Action stop     : disconnected 192.168.31.124:8020
                              USB 侧不在线，跳过 usb 还原（下次 start 重设）
adb devices                 : 只剩 emulator-5554；无 IP:8020
adb forward --list          : 空（无残留 8766 转发）
```

---

## 7. 关键文件速查（下一轮打开就能改）

| 想改什么 | 文件 |
| --- | --- |
| 交互源开关（新） | `app/src/main/java/com/spacetraveler/interaction/`（已存在目录，本轮未动） |
| HUD 指向候选 / `AUTO` 顺位 | `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt`（`hudPointerCandidate`） |
| 自算眼球射线（只做悬停） | `app/src/main/java/com/spacetraveler/tablet/EyeRaySource.kt` |
| 手柄射线（受开关约束） | `app/src/main/java/com/spacetraveler/hud/adapter/ControllerRaySource.kt` |
| 四屏 HUD 点击路由 | `app/src/main/java/com/spacetraveler/hud/HudInventory.kt`、`hud/adapter/HudPanelAdapter.kt` |
| 抓握清单（壳构型） | `app/src/main/java/com/spacetraveler/interaction/GrabCatalog.kt`（同目录） |
| 握拳键（每手一个） | `app/src/main/java/com/spacetraveler/tablet/CabinFistKeys.kt` |
| 星图 HUD 指向 / 点击 | `app/src/main/java/com/spacetraveler/starmap/immersive/adapter/ImmersiveStarMapHost.kt` |
| 星图手势领域层（纯函数） | `app/src/main/java/com/spacetraveler/starmap/immersive/ImmersiveGesture.kt` |
| 准入闸（R1–R6） | `app/src/test/java/com/spacetraveler/architecture/SpatialInputRules.kt` |
| 手部追踪权限 | `app/src/main/AndroidManifest.xml`（缺 `com.picovr.permission.HAND_TRACKING`） |
