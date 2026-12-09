# 交接：座舱三件套对调 · 逃逸圈第 3 次 · 唱片机收藏入口 · 飞行音频（2026-12-09 09:20–15:00）

> 同一时段的另两份交接只覆盖 09:20 之前（抓握标定 / hud-4 换件），与本轮不重叠，无需要求接续者去读。
> 规格不抄这里：音频口径看 [`design/flight-audio.md`](../design/flight-audio.md)，
> 需求状态看 [`requirements/index.md`](../requirements/index.md)，缺陷看 [`bugs/README.md`](../bugs/README.md)。

## 1. 变更内容

| # | 做了什么 | 为什么 | 关键路径 |
| --- | --- | --- | --- |
| 1 | 座舱三件套**左右对调**（摇杆 → 右手 `x=+0.60`，推杆 → 左手 `x=−0.60`），两杆后移 30 cm（`z` −0.84 → **−0.54**），仪表台保持 `z=−0.98` | 开发人员第 1 条：对调后"仪表台单独前出"，两杆深度区间与仪表台不再相交（后缘 −0.73 < 两杆前缘 −0.674） | `cockpit/CockpitLayout.kt`、`placement/CabinPlacement.kt`（`DEFAULT_CONTROL_Z_M`）→ [`changes/2026-12-09-cockpit-controls-swap-and-pull-back.md`](../changes/2026-12-09-cockpit-controls-swap-and-pull-back.md) |
| 2 | **BUG-0145 第 3 次复现**（导航球上那条逃逸圈画反）：逃逸圈轴改由 `EscapeRingAxisMemo` 记账、`NavSphereRenderState` 用 `escapeAxisInSky` 反算后交给渲染态 | 前两次只修了飞行域与 T3 贴地域，**导航球这条消费端漏审**，多乘了一层实体旋转 | `navsphere/NavSphereRenderState.kt`、`tablet/PortholeEditorHost.kt` → [`bugs/BUG-0145`](../bugs/BUG-0145-ring-axes-frame-mismatch.md) §4.2 |
| 3 | **任务 O1 唱片机产品收藏入口**：宿主每帧挑「离地最低的行星 / 卫星」→ `MusicBoxSystem.updateNearbyBody` → 平板左列顶行「附近天体：X · 离地 h · [收藏]」→ 点一下走既有 `collect` | 原来只有 `music demo` 能造收藏体，平板空库提示写着"按「收藏」"却找不到按钮 | `musicbox/CollectRules.kt`、`musicbox/NearbyBodyText.kt`、`musicbox/adapter/NearbyCollectTarget.kt`、`musicbox/adapter/MusicBoxSystem.kt`、`tablet/navigation/*` → [`changes/2026-12-09-musicbox-nearby-collect-entry.md`](../changes/2026-12-09-musicbox-nearby-collect-entry.md) |
| 4 | **飞行音频全链路**：8 条全局音效（`SoundPool`）+ 行星系中央天体 BGM（平台 PCM 拉流 + `ObjectAudioComponent`，音源在天体方向 2 m） | 开发人员需求第 1–9 条；赛事"空间音频"一格本项为 0 | `sound/`（`SoundCue` / `SoundDirector` / `ShipCueRoute` / `SystemMusicSeed` / `adapter/*`）、`res/raw/sfx_*` → [`design/flight-audio.md`](../design/flight-audio.md)、[`changes/2026-12-09-flight-audio.md`](../changes/2026-12-09-flight-audio.md) |
| 5 | **地表飞船位置空间音频**通道（兜底给局域网联机）：`ShipCueRoute` 裁决舱内全全局 / 地表只有 起飞循环 · 起飞完成 · 降落 三条走空间音频、其余 `SILENT` | 开发人员：「同一个玩家只会有一处播放……预留给局域网联机使用的兜底功能，当前阶段实际用不上」 | `sound/ShipCueRoute.kt`、`sound/adapter/ShipSpatialCues.kt`、`content/SurfaceStage.kt` → `design/flight-audio.md` §4.5 |
| 6 | 素材口径**两次修正**：`sfx_takeoff_loop.wav` 由源 0–3.0 s 改 **1.0–3.0 s**（2.00 s）；`sfx_ship_start.ogg` 由前 5.0 s 改 **前 4.0 s** | ① 0–0.5 s 是淡入起音，循环回绕落在"静音→起音"上，每 3 s 像重新点火；② 开发人员明确改 4 s | `res/raw/`、`docs/music/SOURCE.md` |
| 7 | 修三处缺陷：地表音效播完不回收（**BUG-0332**）、BGM 渲染线程死后再不重启（**BUG-0333**）、调试直达后 BGM 静默零日志（**BUG-0334**）；另把地表素材缓存改为**按字节长度**失效 | 都是"跑通了但证据链断"的形态：状态行骗人 / 第二个系永远没音乐 / 无声失败 | `sound/adapter/ShipSpatialCues.kt`、`sound/adapter/StarMusicRig.kt`、`debug/command/*` |
| 8 | 文档记账：新建 `design/flight-audio.md`；`requirements/index.md` 两行回写（空间音频原"不排期"结论作废、O1 标已完成）；`notes-2026-12-09.md` 补第 3 轮；KB §6.3 补平台音频事实 | 避免"设计里没有音频"与"代码里已实现"各说各话 | 见上一列 |

## 2. 开发总结

**已验证（模拟器 `emulator-5554`，档位 = 模拟器已验证）**

| 项 | 读数 / 判据 |
| --- | --- |
| 座舱布局 | `cockpit status`：`throttle@(-0.60,0.40,-0.54) joystick@(0.60,0.40,-0.54) console@(0,0.40,-0.98)` |
| 逃逸圈（导航球那条） | `ring status`：`上Stage=(-0.000,1.000,-0.000)`、`地法线Stage=(-0.000,1.000,-0.000)`、`逃逸圈 轴=… 与地法线=+1.000`、**`导航球 轴=(0.000,1.000,-0.000) 与地法线=+1.000`**；对照列 `旧口径(飞行姿态)与地法线=+0.391` |
| O1 收藏入口 | `land 5 1` 金星：`music nearby` → `附近天体=金星 离地=100 m 可收藏=是`；`music collect` → `已收藏 金星（tier=5）` |
| 8 条全局音效（通道 + 事件） | `landing start` → DOCKED 那帧 `SOUND: play cue=landing`；`landing takeoff` → `takeoffLoop` → `stop` + `play takeoffEnd`；`lever 0.5→0.9` → `play cue=shipStart`；`tier` 换档 → `warpUpshift` / `downshift`；`bh` 换系 → `warpArrival` |
| BGM 全链路 | 渲染 80.9 s → `起播 system=BH-Test`；`已喂` 12.2 s 内增长 12.2 s（= 平台按实时拉 PCM）；换系 `bh` 再渲 59.1 s 起播，线程 tid 变化 |
| 地表空间音频通道 | `sound ship takeoffloop` → `ObjectAudioComponent` 挂上（`volume 1.0` / `INVERSE_SQUARED`）、`loadFromStorage success`、`Entity.PlayAudio … isValid 1`；`avatar travel 8` 后音源跟**飞船**不跟玩家（`最近=10.64 m 仰角=+17°`）；`board` 后释放 |
| 播完回收 / 缓存失效 | `landing` 起播 → 6.22 s 后 `SOUND-SHIP: 播完`（素材 6.02 s）；把设备缓存改成 12,345 B 后冷启动 → `缓存素材已更新 takeoffLoop（旧 12345 → 新 384078 字节）` |
| 包内素材 | `sfx_ship_start.ogg` 4.00 s / 60,127 B；`sfx_takeoff_loop.wav` 2.00 s / 384,078 B |
| JVM | 全量 `:app:testDebugUnitTest`：**709 套 / 6,532 例，失败 0、错误 0、跳过 1** |
| 索引 | `python tools/index/build_index.py --check` 退出码 **0** |

**未验证**

- 真机一切听感（响度平衡、BGM 与音效比例、发射点方位、渐入渐出、起飞循环接缝、`shipStart` 4 s 够不够）。
- 模拟器**不出声**：`SoundPool` 与空间音频总线的出声行为未实测，所以"模拟器没听到"不构成判据。
- BGM 渲染耗时只有模拟器数字（59–86 s / 系，4 核 + JIT），真机未测。
- 地表音源半径 `SOUND_RADIUS_LEVEL = 1.0` 未标定。
- 座舱三件套真机手感、O1 横幅那一行人眼排版、BUG-0145 真机。

## 3. 未完成工作

1. **真机音频验收**（前置：开发人员本轮明确说"上真机"；按 `real-device-debug-start` 开 8020 链路）。
   判据顺序：先听 8 条音效是否响 → 再听 BGM 是否从中央天体方向来 → 最后量"多近算响"来定 `SOUND_RADIUS_LEVEL`。
   结论回写 `design/flight-audio.md` §7（把 `未验证` 改成 `真机已验证` 或写明差异）。
2. **音量设置页做不做**：等第 1 项定下听感后再拍板（当前只有 `StarMusicRig.MASTER_VOLUME = 0.55`）。
3. **真机 BGM 渲染耗时**：若明显慢于模拟器，"抵达前预生成"的时间窗要重新算（预触点见 `design/flight-audio.md` §5）。
4. **起飞循环交叉淡化**（可选）：开发人员只要求剪掉前 1 s，未提接缝咔哒；真要消除瞬时跳变需另做等长交叉淡入淡出。
5. **座舱三件套 / O1 横幅 / BUG-0145 真机复测**：都属于"模拟器数值通过、人眼或手感未验"。

## 4. 注意事项

1. **模拟器不出声，判据只能看日志**：`SOUND: play cue=…`、`SOUND-SHIP: …`、`STAR-MUSIC: 起播 …`。
   不要把"没听到"写成"没接上"，也不要把日志通过写成"出声正常"。
2. **素材缓存按字节长度失效**：换了音频文件**但字节数与旧文件完全相同**时不会刷新。
   改素材时顺手看一眼长度（`sfx_cruise.ogg` 与 `sfx_takeoff_end.ogg` 当前都是 83,046 B，别拿它们互相顶替）。
   真要强制刷新：设备上删 `cache/ship-cues/` 或改文件名。
3. **不要用运行时定时停播去"缩短"音效**：一律改素材长度（定时停播会切掉尾部残响）。
4. **`sound ship` 只服务地表兜底通道**：舱内 8 条全局音效**没有** `audio play` 调试指令，
   取证要靠真实飞行事件（`lever` / `tier` / `landing` / `bh`）。别为了取证去加一条绕过 `SoundDirector` 的旁路。
5. **方向类函数必须两个消费端算出同一个量**（BUG-0145 三次复现的共同教训）：
   改天球 / 地法线 / 导航球任一基座后，`ring status` 的三列（逃逸圈 / 视界线 / 导航球）必须逐列同向。
6. **测试锁要避开对称点**：`up = +Z` 这类极点上"取逆 / 不取逆"结果相同，写错也全绿；
   方向类用例必须再加一个远离对称点的真实落点。
7. **索引结账时机**：本轮所有代码改动已落定，索引已在最后一步重生成并通过 `--check`；接续者若再改代码，需重跑。

## 5. 不要做

- ❌ 用模拟器数字填真机性能结论（BGM 渲染耗时、首次出声延迟都属这类）。
- ❌ 为了让 BGM "马上有声"而在 `tryStart` 前加 `delay()` 或塞静音缓冲（违反原则 1：不许用假状态掩盖缺失）。
- ❌ 把地表飞船音效接进单机产品路径——它是联机兜底，单机接进去与"同一玩家只响一处"冲突。
- ❌ 改 `SoundDirector` 的判定去迁就素材长度（素材是它的一部分，不是反过来）。
- ❌ 修 `NavSphereRenderState` 的方向时只改一处消费端就收工（见注意事项 5）。
