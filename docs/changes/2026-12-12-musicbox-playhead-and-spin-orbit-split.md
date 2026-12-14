# 修改报告：天体唱片的唱针 / 进度填色 / 搓唱片，以及自转与公转分开冻结

- 日期：2026-12-12
- 触发：开发人员真机实测反馈（本轮 6 条问题里的第 4、5、6 条）
- 影响面：需求 · 设计 · 代码（`musicbox/playback`、`musicbox/geometry`、`musicbox/adapter`、`docs/design`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 铃铛吸到某条带时，经度取"当前自转相位"，放哪儿都一样 | **落点经度即播放起点**；同一条带上重放 = 按落点反算进度（搓唱片） | 用户 2026-12-12 第 4 条 |
| 2 | 新增能力 | 带上没有任何播放进度显示 | 当前曲目带上用**极淡半透明绿**覆盖已播弧度（`2π·p`） | 同上 |
| 3 | 需求修正 | 带只在铃铛被拿起时显示，放上后隐藏 | 播放中**只显示当前那条带**（分界线隐藏）+ 进度填色 + 该带曲名 | 用户 2026-12-12 第 5 条 |
| 4 | 需求修正 | 焦点冻结（选中即停）：自转与公转同时停 | 自转按"焦点且非播放"停；**公转只在铃铛被拿起时停** | 用户 2026-12-12 第 6 条 |
| 5 | 行为修正 | `ARMED` / `SWITCHING` 中捏起铃铛不取消待起播 / 待切歌 | 捏起即回 `SELECTED` 并停音频，**取消**这次起播 / 切歌 | 同上（"捏起时暂停等待操作"） |
| 6 | 行为修正 | 唱片的起点与进度在缩回后仍残留（下次选中会误判成"搓唱片"） | 缩回 / 放回北极都清起点与填色 | 自查（与第 4 条同一口径） |

## 2. 每条变更的展开

### 2.1 落点即起点 + 搓唱片

- **原来的设计**（`docs/design/celestial-music-box.md` 旧 §9.6）：
  `seekMs = (longitude / 360°) × duration`，但实现里 `placeBellOnBand` 用的是
  `runtime.spinRad` 当经度 —— 等于"无论放到哪，都吸到当前自转相位"。
- **新的设计**：见同文档新 §9.6 / §9.7。核心三条：落点即起点 `λ₀`；同带重放
  `p = wrap(λ₀ − λ_drop) / 2π`；换带 / 北极清起点。
- **为什么改**：用户原话「铃铛放置在哪个经度，哪个位置即为此音乐的播放位置」。
  旧实现下"放哪儿都一样"，表现为"放置铃铛的位置是固定的，导致播放不顺利"。
- **影响**：`musicbox/adapter/MusicBoxSystem.kt`（`placeBell` / `placeBellOnBand` /
  `updatePlayhead` / `applyEffects`）、`musicbox/playback/PlayheadMath.kt`（新增纯函数）、
  调试指令 `music bell <带> <经度比例>` 的第二个参数语义变成"落点经度比例"。
- **没覆盖的**：落地后没有"拖动铃铛沿带搓"的连续手势（现在是"拿起 → 落下"两次离散步）。

### 2.2 进度填色

- **原来的设计**：无。带只是曲名条。
- **新的设计**：独立的球面带弧实体（`SphericalBandGeometryFactory.createArc` 生成部分球面），
  材质 `rgb(0.36, 0.95, 0.55)`、不透明度 0.18、`depthWrite = false`（不与球面争深度）。
  扫角 `2π·p`，起点端在唱针、终点端在 `λ₀`。
- **为什么这么画**：唱针（铃铛）世界固定，起点随盘转；"已播"就是两者之间的盘面扇区。
  几何按 `自转 + 带文字滚动` 旋转（`setPlayArcSpin`），唱针端才始终压在铃铛下方。
- **影响**：`musicbox/adapter/MusicBoxAssets.kt`（`createBandProgressMaterial` /
  `unitSphereBandArcMesh`）、`MusicBoxTurntableRig`（`setBandProgress` / `hideBandProgress` /
  `setPlayArcSpin` / 弧的量化桶）。
- **没覆盖的**：填色弧按 `PROGRESS_BUCKET_RAD` 量化重建（不是逐帧重建网格），
  所以极慢的曲目上进度是"每 2° 一跳"，不是逐帧平滑；观感上分辨不出。

### 2.3 播放中只显示当前带

- **原来的设计**：`带只在铃铛被拿起时出现，放置后隐藏`。
- **新的设计**：`setBandsSolo(bandIndex)` —— 十条带里只留当前那条（分界线随之消失），
  另加进度填色；拿起铃铛时 `setBandsSolo(null)` 恢复十条全显（挑带视图）。
- **为什么改**：用户第 5 条原话。十条带同显时相邻带的边缘就是分界线，播放中它们既无信息
  也挡进度填色。
- **影响**：`MusicBoxTurntableRig.setBandsSolo` / `setBandsVisible`（隐藏时顺带收掉填色）。

### 2.4 自转 / 公转冻结拆成两条判据

- **原来的设计**（旧 §8.5 的 2026-12-11 注）：`SelectionFreeze.isFrozen` 一条判据同时管
  自转与公转（"选中放大且非播放 ⇒ 两个都停"）。
- **新的设计**：保留 `isFrozen` 管自转，新增 `freezesOrbit(recordId, focused, bellGrabbed)`
  管公转 —— **只看铃铛是否在手里**。
- **为什么改**：用户第 6 条原话。旧口径下自动切歌（`SWITCHING`）期间公转也停，
  铃铛没法沿轨道飞到新歌的带上。
- **影响**：`musicbox/playback/PlaybackSpin.kt`（`SelectionFreeze.freezesOrbit`）、
  `MusicBoxSystem.advance`（公转用 `freezesOrbit`、自转仍用 `isFrozen`）。
- **没覆盖的**：未被选中、正在播放的另一张唱片的行为不变（继续公转 + 按进度自转）。

### 2.5 捏起铃铛取消待起播 / 待切歌

- **原来的设计**：`onBellGrabbed` 只在 `PLAYING` 时停音频并回 `SELECTED`；
  `ARMED` / `SWITCHING` 下只标记 `bellGrabbed`，2 s 到点仍会起播 / 切歌。
- **新的设计**：`ARMED` / `SWITCHING` 捏起同样回 `SELECTED` + `StopAudio`。
- **为什么改**："捏起铃铛 = 玩家要重新挑位置"；铃铛在手里却自动起播，观感是"拿起来自己响了"，
  切歌时更严重（会把铃铛从玩家手里挪到下一首的带上）。
- **影响**：`musicbox/playback/PlaybackSession.onBellGrabbed`；JVM 用例
  `PlaybackSessionTest`（起播等待 / 切歌等待各一条）。

### 2.6 缩回清起点

- **原来的设计**：`Shrink` 只删会话、藏铃铛，不动"起点"。
- **新的设计**：`Shrink` 同时 `clearSongStart`（起点 / 带号 / 填色）。
- **为什么改**：缩回后再次选中是一条**新会话**，若起点残留，首次落带会被误判成"搓唱片"。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/celestial-music-box.md` §8.5 | 冻结表拆成自转 / 公转两条；补 2026-12-12 修订注 |
| `docs/design/celestial-music-box.md` §9.5 | 带的可见性三档（挑带 / 播放 / 隐藏） |
| `docs/design/celestial-music-box.md` §9.6 / §9.7 | 整节重写为"落点即起点 + 搓唱片 + 唱针 + 填色" |
| `docs/design/celestial-music-box.md` §9.8 | 切歌动画补"公转不停"与"局部经度归 0 = 新歌起点" |
| `docs/bugs/BUG-0329` | 追加复现第 2 次与本轮的单一持有者闸 |
| `docs/bugs/BUG-0370` | 新增：快速拖动时抓握丢失（句柄必须保持到手势退出） |
| `docs/bugs/BUG-0371` | 新增：曲名文本上下颠倒（球面带 UV 的 v 轴） |
| `docs/changes/README.md` | 本轮一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | — |
| `:app:testDebugUnitTest`（全量 7055 例） | 通过 | — |
| `PlayheadMathTest`（10 例） | 通过：进度 / 环绕 / 世界-本地往返 / 唱针世界不动 | JVM 已验证 |
| `PlaybackSessionTest`（6 例） | 通过：起播、暂停、取消起播 / 切歌、自动切歌、回北极 | JVM 已验证 |
| `PlaybackSpinTest`（新增 2 例） | 通过：公转只认铃铛在手里；切歌时自转停、公转不停 | JVM 已验证 |
| 模拟器 / 真机画面 | 填色弧方位、只显示当前带、搓唱片手感 | **未验证** |

## 5. 未决问题

1. **填色弧与带文字滚动的关系**：带文字按设计独立缓慢滚动，而填色弧跟着自转。真机上会不会
   出现"文在动、弧不动"的割裂感，需要人眼看一次。
2. **搓唱片的连续手势**：当前是"拿起 → 落下"，落下瞬间要跳时间。是否需要"抓住铃铛沿带拖动
   实时预览进度"（需要音频 seek 节流），留给下一次交互评审。
3. **`SWITCHING` 中捏起铃铛后的落点语义**：同一条带上重放会按"上一首的起点"反算进度，
   可能落在接近曲尾的位置。是否需要"上一首已播完时按新起点处理"，等真机手感确认。
