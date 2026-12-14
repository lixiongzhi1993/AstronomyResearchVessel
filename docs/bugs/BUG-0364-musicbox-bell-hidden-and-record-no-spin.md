# BUG-0364：看不到播放音乐的铃铛，天体唱片不转

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-11 |
| 最后更新 | 2026-12-11 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1 |
| 影响模块 | `musicbox`（`adapter/MusicBoxSystem`、`adapter/MusicBoxTurntableRig`、`playback`、`grab`） |
| 回归锁 | `PlaybackSpinTest`（6 例）· `RecordPickTest`（6 例） |
| 相关文档 | 设计 [`design/celestial-music-box.md`](../design/celestial-music-box.md) §8.5 / §9.4 · 修改报告 [`changes/2026-12-11-musicbox-bell-and-record-spin.md`](../changes/2026-12-11-musicbox-bell-and-record-spin.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「没有看到用于播放音乐的铃铛模型，天体唱片无自转」

| 关键词 | 说明 |
| --- | --- |
| `没有看到铃铛` / `铃铛模型` | 用户对铃铛的称呼；设计名词是「铃铛」（§9.4） |
| `天体唱片无自转` / `不会转` / `唱片不转` | 被放大的 20 cm 天体看起来静止 |
| `铃=隐藏` | `music orbits` 焦点行的平台回读串（修复后才有这一列） |
| `handbell_crystal_v1.glb` / `BELL_PATH` | 铃铛资产 |
| `setBellVisible` / `ensureBell` / `bellVisible` | 可见性写入 / 懒加载 / 平台回读 |
| `playbackFraction` / `SPIN_RAD_PER_SECOND` / `nextSpinRad` | 自转驱动 |

**可观察的行为**（谁、在什么操作下、看到什么；不要写"感觉不对"）：

- 舱内 `music summon` 召唤唱片机后，四张 3.5 cm 缩略唱片在各自轨道上公转。
- 站在唱片机前**用手指（捏合 / 握拳）点其中一颗缩略唱片**：没有任何反应 —— 不放大、北极上不出铃铛。
- 走平板 app 列表 / 调试 `music select` 走过的同一颗唱片：放大到 20 cm，
  但**刚召唤唱片机后第一次**选中时 `music orbits` 报 `铃=隐藏`，铃铛实体在树里却一个像素都不画。
- 播放器已经建好、但音频没有真的出声时（模拟器静音 / 起播前），被放大的天体自转**恒为 0°**。

**不成立的行为**（用来排除误解）：

- 不是"资产缺失"：`app/src/main/assets/props/bell/handbell_crystal_v1.glb` 在包内（109 792 B），
  `ensureBell()` 返回 `true`（资产能解析成实体）。
- 不是"铃铛位姿错了"：修复后 `music orbits` 的 `铃底 = 球心 + (0, 0.105, 0) m`，
  即半径 0.10 m 球体的北极表面 + 5 mm 悬浮，与设计 §9.4 一致。
- 不是"水晶材质完全不画"：同族水晶材质的中心乐器（钢琴 ↔ 琵琶）A/B 求差，
  紧贴乐器中心的 ±84 px 方框内 **16.6% 像素改变**（均值几乎不变），说明这套
  `transmission 0.68` 材质在模拟器上确实出画（4.1% 整幅 / 9.9% ±470 px 框内）。
  ⇒ 「看不到铃铛」的主因是**它根本没被显示**，不是"显示了但看不见"。
- 不是"公转没动"：`music info` 的 `phase` 一直在变；用户说的"不转"是**自转**（绕北极的转动）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`）+ 调试手 `cabin hand`；JVM 侧用纯函数锁 |
| 前置 | `music summon` 召唤唱片机（铃铛是懒加载，第一次选中才载 GLB） |
| 步骤 | 1. `music summon`，等轨道上有 4 张唱片 2. `cabin hand <唱片球心> 0 0 0 open` → 再 `fist` 3. 观察：无反应 4. 改走 `music select <id>`：`music orbits` 焦点行 `铃=隐藏` 5. `music play` 后立刻连读两次 `自转=`：恒为 0° |
| 触发概率 | 必现（根因 A 与 B 各自必现；C 在"播放器已建但未出声"时必现） |

## 3. 根因

**一句话**：三条独立缺陷同时在链路上 —— ①"用手点选唱片"这条入口没实现（铃铛只在放大唱片上出现，玩家走不到）；② `select()` 把可见性写在异步载入**之前**，那次 `true` 打在 `null` 上；③ 自转拿"播放器进度比例"当唯一真值，播放器存在但没出声时比例恒 0，天体被贴死在 0°。

### 根因 A：点选入口缺失（`MusicBoxSystem.feedHand`）

- 设计 §9.1 / 需求 B-1 #6：「玩家手指点击选中此天体时，此天体变大到原始尺寸 20 cm 直径」；
  2026-12-08 审计 D29 已把它标为「未实现、未登记」。
- 实现里 `feedHand` 只有「全息球 → 铃铛 → 中心乐器」三条分支，
  **没有任何分支处理"点缩略唱片"**；`select()` 的调用方只有平板 app 与调试指令。
- 于是从产品路径（手）出发，焦点永远不存在；而设计 §9.4 规定铃铛只在放大唱片上出现
  ⇒ 玩家必然"看不到铃铛"。

### 根因 B：可见性写入早于资产载入（`MusicBoxSystem.select` ↔ `MusicBoxTurntableRig.ensureBell`）

- `ensureBell()` 挂完实体后 **`loaded.enabled = false`**（设计：缩略时必须隐藏）。
- 旧 `select()` 直接 `rig?.setBellVisible(true)`，而 `setBellVisible` 内部是
  `bell?.enabled = visible` —— `bell` 还是 `null` 时**静默什么都不做**（Kotlin 的 `?.`）。
- 载入完成的那一刻不会再有人把 `enabled` 置回 `true` ⇒ 第一次选中必然隐藏。
- 这也是"用平板选过几次之后又好像能看到铃铛"的原因：第二次选中时 `bell` 已经非空。

### 根因 C：自转驱动把"有播放器"当成"在播放"（`MusicBoxSystem.advance` ↔ `MusicBoxTurntableRig.playbackFraction`）

- `playbackFraction()` 只要 `visual.player != null` 且时长 > 0 就返回
  `position / duration`；**暂停 / 未起播 / 平台静音时 position 恒 0 ⇒ 返回 0.0**（不是 `null`）。
- 旧 `advance()` 的判据是 `fraction != null` ⇒ 走 `spinRad = fraction × 2π` ⇒ **恒定 0°**。
- 缺一段"别的状态怎么办"的口径：设计 §8.5 只写了三种速度，没写
  ARMED / SWITCHING / 铃铛被抓 / 音频没声时的仲裁顺序。

**为什么以前没发现**：三条都没有平台回读 —— 铃铛只有 `hasBell`（"资产在内存里"），
自转只有本类记账的 `spinRad`（"我算了多少"），而不是 `Entity.enabled` /
`TransformComponent.quaternion`。判据全在"我以为写了"，没有人问"引擎里到底是什么"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯函数 `PlaybackSpin.nextSpinRad`：被抓 → 冻结；`ARMED`/`SWITCHING` → 冻结；`PLAYING` 且**音频真在响**且有比例 → `fraction × 2π`；其余 → 空闲自转 `+0.35 rad/s × dt` | `musicbox/playback/PlaybackSpin.kt` |
| 2 | 新增纯函数 `RecordPick.nearest` / `hitRadiusM`：按缩略档位直径 + 4 cm 余量、不低于 4 cm 下限做命中，排除当前焦点 | `musicbox/grab/RecordPick.kt` |
| 3 | `feedHand` 两条分支接上点选：未选中任何唱片时、已有一张时点另一张（排在铃铛之后，铃铛贴着球面会重叠） | `MusicBoxSystem.feedHand` / `pickRecordAt` |
| 4 | `select()` 先问 `hasBell`：没有就 `ensureBell()`，**等载入完成且焦点仍是这张**再 `setBellVisible(true)` + 摆北极 | `MusicBoxSystem.select` |
| 5 | 平台回读：`bellVisible()`（`Entity.enabled`）、`recordSpinDegrees()`（四元数 → 绕 +Y 角度）、`isAudioPlaying()`；`music orbits` 焦点行打印 `铃=` / `自转=`，`music info` 打印 `hand=` | `MusicBoxTurntableRig` / `MusicBoxSystem.focusGrabReadout` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> 焦点唱片存在时，`music orbits` 行必然同时出现 `铃=显示` 与 `自转=N°`，且
> 没有音频在响时 `N` 每秒约增加 **20°**（相邻两次读数差 ÷ 间隔 ≈ 0.35 rad/s）；
> 有音频在响时 `N` 单调跟随播放进度，且播放器暂停时不回退。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `PlaybackSpinTest` 6 例、`RecordPickTest` 6 例；`:app:testDebugUnitTest --tests "com.spacetraveler.musicbox.*"` 全绿 | `模拟器已验证`（JVM） |
| 调试手点选（产品链路） | `cabin hand -0.22 1.48 -0.29 … open` → `fist` ⇒ `music info` 出现 `focus=0edd835b`；`music orbits` 焦点行 `球心=(-0.221, 1.438, -0.683) 铃底=(-0.221, 1.543, -0.683) 铃=显示 自转=276° 北极=(0.00, 1.00, 0.00)` | `模拟器已验证` |
| 自转推进 | 同一焦点两次读数间隔 ≈2.05 s：`自转=199°` → `自转=240°`（41° / 2.05 s ≈ 20°/s，空闲自转） | `模拟器已验证` |
| 水晶材质出画 | `music instrument piano` ↔ `pipa` 两帧求差：整幅 4.14%，紧贴乐器中心 ±84 px 方框 16.6% 像素改变 | `模拟器已验证` |

**未验证的部分**（不许省略，没有就写"无"）：

- 2 cm 水晶铃铛在**舱内暗背景**下的辨识度（形体能不能一眼认出是铃铛）—— 需要人眼 / 真机；
  设计 §10 的材质降级 B/C 仍未实现，若真机上"看不见"再按那一节降级。
- 真机的手部点选命中率（掌心比指尖低 4–6 cm，4 cm 下限与余量是按模拟器调试手定的）。
- 空间音频"声源在天体内部"的人耳效果。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.musicbox.*"
```

人工 / 日志判据（无法 JVM 化时）：

- `music summon` → 等 4 张唱片上轨 → `cabin hand <球心> open` → `fist` → `music info` 应出现 `focus=`。
- `music orbits` 焦点行必须**同时**有 `铃=显示` 与 `自转=`；隔 2 s 再读，`自转` 增加 ≈40°。
- 等 10 s 无操作 → 日志 `MUSICBOX: 缩回 <名字>`，随后 `铃=隐藏`（缩略状态不许留铃铛）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **`?.` 会吞掉"写状态"的意图**：`bell?.enabled = true` 在 `bell == null` 时是合法的空操作，
   没有日志、没有异常。凡是"等资源到了再置可见"的地方，要么等，要么在回调里补一次。
2. **"没看见"要先查入口，再查渲染**：铃铛只在放大唱片上出现，而放大只能靠平板 / 调试指令触发 ——
   问题在"玩家走不到"，不在"画不出来"。先看设计规定它何时该出现，再看渲染。
3. **不要让"存在性"冒充"状态"**：`hasBell`（资产在内存里）≠ `bellVisible`（`enabled`，真的会画）；
   记账的 `spinRad` ≠ 引擎里的 `TransformComponent.quaternion`。
   本项目已经踩过多次（BUG-0075 的 `?.` 吞掉贴图绑定、BUG-0228 的"已建但 0 像素"），这是同一族坑。
4. **纯函数要吃掉"缺省状态"**：`fraction != null` 这种判据把"有播放器但没在响"混进"正在播放"。
   把仲裁写成一个 `when(state, grabbed, audioPlaying, fraction)` 的纯函数，才能单测覆盖。

**如果只能留一句**：给"等资源到了再显示"这类顺序问题补一次**平台回读**（`enabled` / 四元数），
否则"我以为写了"会一直冒充"已经在画"。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-11 | 模拟器 | 召唤唱片机后用手点缩略唱片 / 首次 `music select` | —（首次） | — |

## 9. 未决 / 边界

- 设计 §10 的材质三级降级（`music material auto\|unlit\|pbr`）**未实现**：本 bug 的
  「材质看不见」假设已被 A/B 排除，但真机若仍看不出形体，需要按那一节降级。
- 播放中的自转周期 = 曲目时长（设计 §8.5）。3–4 分钟的歌约 **2°/s** ——
  这是设计口径（铃铛位置代表播放进度），不是缺陷；若负责人认为"看起来像不转"，
  那是设计变更，需另写修改报告，不能在这里调。
- 调试手 `cabin hand <x> <y> <z>` 给的是**掌心**，而判定点取 `grabPointM`
  （握持腔中心），模拟器上实测比掌心**前移约 0.39 m**；给判定点坐标时要减掉这个偏移。
  这是调试手的合成几何问题，不影响真机（真实关节来自平台）。

