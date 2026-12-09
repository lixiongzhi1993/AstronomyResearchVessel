# 天体唱片机 · 完成任务与开放任务表（2026-12-08）

- 适用对象：**天体唱片机**（舱内装置）+ **唱片工作室**（平板 app）+ **天体唱片**（文件）
- 设计权威：[`docs/design/celestial-music-box.md`](../design/celestial-music-box.md)
- 命名来源：[`changes/2026-12-08-record-player-naming.md`](../changes/2026-12-08-record-player-naming.md)
- 口径：**"已完成"必须有证据**（单测 / 日志 / 读数 / 构建产物），指不到的写"未验证"。
  证据档位只用 `模拟器已验证` / `真机已验证` / `未验证`。
- 排序：按 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) 的三条原则
  （P1 模拟 → P2 画面状态 → P3 交互），同一原则内按"不做是否让功能不可达"排。

---

## 1. 已完成

| # | 结论 | 证据 | 档位 |
| --- | --- | --- | --- |
| C1 | 领域层纯函数与编解码（容器 / 清单 / 轨道 / 量化 / 跟随 / 铃铛 / 分段器 / 仲裁 / 档位 / 烘焙）全部落地并有回归锁 | `.\gradlew.bat :app:testDebugUnitTest` 全绿；`musicbox` 套件覆盖上述对象 | `模拟器已验证`（JVM） |
| C2 | 收藏链路可跑通：配方 → 烘焙 albedo 1024×512 + 图标 512×512 → `body.json` / `albedo.png` / `icon.jpg` 落盘 | `music demo` 走完整生产链路（收藏 → 加轨 → 生成 → 上轨）；`music bodies` 回读库内容 | `模拟器已验证` |
| C3 | 唱片工作室界面：左列表（图标 / 改名 / 眼睛）+ 右唱片编辑（曲目 / 加曲 / 生成 / 删除 / 播放模式） | 模拟器点完整流程：挑歌 → 加草稿 → 生成 → 上轨 → 播放；`UI_VERSION` 驱动的贴图刷新 | `模拟器已验证` |
| C4 | 「添加音乐」改应用内本机音乐列表，**不再拉外部 Activity**，Stage 不再被拆 | [BUG-0319](../bugs/BUG-0319-musicbox-add-music-crashes-stage.md)：`music pick` 报 2 首、`music pickadd` 成功入草稿，全程无 `onStop …SpatialStubActivity`、pid 不变 | `模拟器已验证` |
| C5 | 天体唱片容器：`.jpg` 多义容器读写、MediaStore 落盘、10 首 / 500 MB 限制、生成后校验 | 129 KB 音轨 → 518 KB 唱片；40.4 MB 音轨 → 42.7 MB 唱片，字节数与曲目数回读一致 | `模拟器已验证` |
| C6 | 天体唱片机：中心乐器（钢琴 / 琵琶）+ 12 轨道（11 cm 步长、1° 面量化）+ 缩略/放大 + 边界球 | `music orbits` **平台回读**三槽法线与天体轨迹逐项一致、空槽 `on=false`；`music demo` 摆 3 颗 | `模拟器已验证` |
| C7 | 缩略尺寸 11 档（1–6 cm）按半径定档并持久化，放大 / 播放恒 20 cm | `music sizes` 回读 3.0 / 3.5 / 4.5 cm 与档位一致 | `模拟器已验证` |
| C8 | 铃铛 + 10 条球面 HUD 带 + 三种播放模式的状态机与全局唯一播放 | `PlaybackSession` / `TrackSequencer` / `PlaybackArbiter` 单测；`music bell` / `grab` / `release` 可走 | `模拟器已验证`（逻辑） |
| C9 | **生成唱片路径加固**：未预期异常落 `Reason.UNEXPECTED`（不外抛 Main 协程）、同天体生成闸 `buildsInFlight`、开始日志 + 分段耗时日志、挂库/上轨/草稿各步 `runCatching` | 40.4 MB 音轨两次生成 PID 不变、无 `FATAL`、无 `onStop`；连点第二次被闸挡住 | `模拟器已验证` |
| C10 | 定名落地：`app_musicbox` / `musicbox_title` / `musicbox_disabled` / 平板页探针键改「唱片工作室 / Record Studio」 | `:app:assembleDebug` 成功；`aapt2 dump resources` → `() "唱片工作室"` / `(en) "Record Studio"` | `模拟器已验证`（构建产物） |
| C11 | **中心乐器即时抓握**（设计 §8.6）：握拳贴核心球当帧抓住、跟掌心（带偏移）、1.2 m 球面夹取、手腕旋转 1° 量化、**姿态只写 `corePivot`**（行星北极仍竖直）、松手停在当前位姿、抓着期间绕过 1 s 延迟跟随并在松手帧 `follower.reset` | `InstrumentGrabTest` 9 例；模拟器 `cabin hand`：`holding=true` → 中心跟到 `(0.30, 1.45, -1.60)`；腕 0°→90° ⇒ `pivot (0,0,1)→(1,0,0)`，再回 30° ⇒ `(0.50, 0.00, 0.87)`（绝对映射不叠加）；拉 2 m ⇒ 中心停在 `(1.19, 1.35, -1.60)`（距原点 1.199 m）；开掌后 `holding=false` 且 3 s 后位置/姿态未回弹 | `模拟器已验证`（真机手感未验） |
| C12 | **全息球手部抓握与放回**（设计 §7.3 / §7.4）：握拳 + 与球重叠当帧抓住、离开原位 ≥5 cm 才脱离为世界实体（材质从加色半透明切实体不透明）、<5 cm 松手回全息原位、松手在槽位 0.12 m 内 + 平板正面半球则重新吸附、`IN_PLAYER` 天体不给开全息 | 日志 `手捏到` / `全息脱离（≥5cm）-> TAKEN` / `music hologram` 的 `已拾取` 字段；模拟器：4 cm 不脱离、10 cm 脱离、放回后 `已拾取=无` 且全息重开、手在 1 m 外握拳不误抓、`music eye 故乡`（在轨）回 `在天体唱片机中` | `模拟器已验证`（5 cm 手感未验） |
| C13 | **铃铛手部交互**（设计 §9.4）：捏合或握拳在命中球内拿起、跟手拖动、松手按纬度吸带 + 经度定起播比例、落空回北极；判定顺序「全息球 → 铃铛 → 中心乐器」 | 日志 `手捏到铃铛 赤砂` → `铃铛吸附 赤砂 带=1 纬度=53.5° 起点=7%`（随后 `playing=9fd7be36` 起播）；另一条分支 `松手没吸到带 lat=14.6°` 且 `music orbits` 读回铃底回到北极 | `模拟器已验证`（真机手感未验） |
| C14 | **平板列表眼睛四态**（设计 §7.2）：`MusicBoxPreviewState`（`IN_LIBRARY` / `HOLOGRAM` / `TAKEN` / `IN_PLAYER`），必被拒的两态变灰、点了仍给拒因；上/下轨使 `uiVersion += 1` 让颜色即时更新 | `:app:compileDebugKotlin` + 全量单测通过；模拟器 `music eye` 的拒绝行与 `music hologram` 的 `已拾取` 行 | `模拟器已验证`（图标人眼未验） |

---

## 2. 未完成

### 2.0 交互缺口审计（2026-12-08，本轮定稿）

判据只问一句：**坐着/站着伸手，能不能把这件事做完，且做完时画面状态不打架。**

| 交互动作 | 现状 |
| --- | --- |
| 平板 app 里选天体 / 加曲 / 生成 / 删除 / 切模式 / 改名 / 开合全息 | ✅ 已有（C3 / C4），全息另受 C12 |
| 拿中心乐器（移动 + 转手腕） | ✅ C11 |
| 抓全息球 → 拖离成实体 → 放回 | ✅ C12（手感见 O6） |
| 捏铃铛 → 选带 → 起播 | ✅ C13（手感见 O12 / O11） |
| 列表里"这颗现在能不能开全息"一眼看出来 | ✅ C14（灰阶区分够不够见 O17） |
| **在舱内直接用手指点天体，让它放大到 20 cm** | ❌ 无路径（O18；现只有平板点选 / 调试 `music select`） |
| **同时放大两颗天体、各自计时** | ❌ 现为全局唯一焦点（O19，需拍板） |
| **把天体放进收藏库** | ✅ 平板「附近天体：X [收藏]」一行（O1，2026-12-09） |
| **把唱片机召唤出来 / 收起** | hud-4「天体唱片机」已接（2026-12-09）；唱片工作室按钮仍未做（O2） |
| **改中心的乐器（钢琴 / 琵琶）并从设置页进入** | ✅ 设置页「天体唱片机」组已接（O3，2026-12-09）；落盘 + 重启回读已在模拟器验过，那两行的人眼可见性未复核 |
| **生成 63 s 期间知道自己没卡死** | ✅ 阶段文案逐段更换（O4，2026-12-09，模拟器已验）；重复生成已从 51 s 降到 75 ms（O5） |
| **改名时空间键盘能用** | ❓ 未验证（O7） |

### 2.1 P3 交互（先做：不做则功能在产品里不可达 / 不可用）

| # | 任务 | 为什么要做 | 前置条件 | 验收判据 |
| --- | --- | --- | --- | --- |
| **O1** | **产品收藏入口** ✅ **已完成（2026-12-09）**：宿主每帧挑「离地最低的行星 / 卫星」→ `MusicBoxSystem.updateNearbyBody` → 平板唱片工作室左列表「附近天体：X [离地 h] [收藏]」→ 点一下入收藏库。判据唯一来源 `musicbox/CollectRules`（`altitudeAu ≤ max(20 R, 0.0005 AU)`）；档案装配在 `musicbox/adapter/NearbyCollectTarget`；离地文本 `musicbox/NearbyBodyText`（近处按米，避免 `100 m` 显示成 `0 km`）。见 [`changes/2026-12-09-musicbox-nearby-collect-entry.md`](../changes/2026-12-09-musicbox-nearby-collect-entry.md) | 原来只有 `music demo` 能造收藏体，平板空库提示写着"按「收藏」"却找不到按钮 | 可收藏判据纯函数（已有）；平板 UI 一行按钮；宿主把"当前最近天体"喂给面板 | **模拟器已验（2026-12-09，`land 5 1` 金星）**：`music nearby` → `附近天体=金星 离地=100 m 上限=121,036 km 可收藏=是`；`music collect` → `已收藏 金星（tier=5，直径=3.5cm）`，`music bodies` 列表出现该行；平板 `tablet music` 打开到 `路线=MusicBoxApp` + 截图 `.tmp-shots/musicbox-nearby-banner-2026-12-09.png`（那一行的人眼观感未复核） |
| **O2** | **召唤 / 收起**：玩家入口已改到 hud-4「天体唱片机」（2026-12-09）。唱片工作室右下按钮仍未做 | 没有产品入口时玩家无法把装置召到眼前 | — | 点 hud-4 → 日志 `MUSICBOX: 召唤 @ …` + 实体出现在前方 1.6 m；再点收起、轨道分配保留 |
| **O3** | **中心乐器设置落盘 + 设置页一段单选** ✅ **已完成（2026-12-09）**：`settings/MusicBoxSettings`（键 `musicbox.instrument`）+ 设置页「天体唱片机」组，`MusicBoxSystem.instrument` 改为只读代理。见 [`changes/2026-12-09-musicbox-cache-progress-instrument.md`](../changes/2026-12-09-musicbox-cache-progress-instrument.md) | 原来 `instrument` 只是内存字段，重启回钢琴，设置页也没有入口 | `settings/` 偏好键模式（照 `NavSphereSettings` 等） | **JVM 已验**：`MusicBoxSettingsTest` 5 例；**模拟器已验**：`music instrument pipa` → 存档 XML 出现 `musicbox.instrument=pipa` → `force-stop` 重启 → `music info` 仍 `pipa`；**未验**：设置页那两行的人眼可见性（仅截了图，见变更报告 §4） |
| **O4** | **生成唱片期间的进度反馈** ✅ **已完成（2026-12-09）**：`RecordBuildStage` 六段 + `lastBuildMessage` 逐段换文案 | 一张 40 MB 音轨要 **63 s**（见 O5），期间界面只有「生成中…（N 首）」一句，玩家无法判断是否卡死 | 分段日志已有（光栅 / 读源 / 写盘 / 校验），可把阶段位号喂给面板 | **模拟器已验**：生成期间 `music info` 的 `last=` 先报「生成中…（烘焙星球表面，最慢的一步）」，完成后换成「唱片已生成：…（1017 KB）」 |
| **O5** | **配方级缓存**：`(appearance, recipeVersion, 尺寸)` → 反照率 PNG / 封面 JPEG 落盘复用 ✅ **已完成（2026-12-09）**：`BodyBakeKey` + `BodyBakeCache`（32 个上限、`filesDir/musicbox/bake/`） | 实测 `光栅=62149ms` 占 98.8%；重复生成同一配方只需读字节。用户 2026-12-08 已选定这个方案 | 缓存目录 + 失效键（`recipeVersion`）+ 首次生成仍走现路径 | **JVM 已验**：`BodyBakeKeyTest` 6 例 + `BodyBakeCacheTest` 6 例；**模拟器已验**：干净基线第 1 张 51 443 ms（两项全未命中）→ 删唱片重做第 2 张 **75 ms**（两项全命中），见 [`perf/2026-12-08-record-build-cost.md`](../perf/2026-12-08-record-build-cost.md) §4.1 |
| **O6** | 全息球 5 cm 脱离 + 放回槽位的**真机手感**（交互逻辑见 C12，模拟器已验证） | 阈值是否"一抖就掉"、放回吸附是否容易 | 需要人手 / 真机（模拟器无手柄位姿，KB C13） | 人眼：偏离 <5 cm 弹回、≥5 cm 停住、放回 0.12 m 内重新吸附；过程中无"手在球上却没抓住" |
| **O7** | 改名对话框的空间 IME 行为 | 设计 §15 一直标 `未验证`；模拟器点不进空间面板 | 人眼 + 真机 | 键盘弹出时 Stage 不停、输入能提交、取消恢复原名 |
| **O17** | 眼睛图标 `TAKEN` / `IN_PLAYER` 的**强区分**（现只靠灰阶，字形与 `IN_LIBRARY` 同一个 `◌`） | 玩家分不清"可以开"与"点了会被拒" | C14 已落地；只差字形方案 | 人眼：不点也能看出这两个状态不可用 |
| **O18** | **舱内手指点选天体 → 放大到 20 cm + 保留 10 s**（原话 B-1 第 6 条第一句） | 现在的放大只来自平板列表点选 / 调试 `music select`；舱内直接伸手点天体没有任何路径，而设计 §7.4 已经把它写进"未被吃掉的手势才交给天体点选" | 需要 `MusicBoxSystem.feedHand` 增加"点选"分支（现只有 全息 / 铃铛 / 乐器，`MusicBoxSystem.kt:1627-1720`）；与抓握仲裁的去重口径要先定 | 模拟器：食指指尖碰天体当帧 → 日志 `MUSICBOX: 选中 …` + 直径 20 cm；10 s 不操作退回缩略档 |
| **O19** | 多颗天体可同时放大、各自 10 s（原话 B-1 尾段）—— **2026-12-08 23:5x 已拍板：保留"全局唯一焦点"，本条不做** | 原话允许多颗，但开发人员确认保留单焦点（理由：单控制手仲裁下多焦点会互相抢手） | — | 不需要实施；凭证见 [`changes/2026-12-08-record-player-scope-decisions.md`](../changes/2026-12-08-record-player-scope-decisions.md) §2.2 |

### 2.2 P1 / P2（机制与画面状态）

| # | 任务 | 为什么要做 | 前置条件 | 验收判据 |
| --- | --- | --- | --- | --- |
| **O8** | **导入 / 赠予 / 替换（P8）** | 需求第 3 条的核心目的之一是"赠予"；`RecordImportGuard` 已写好但没有入口 | 文件格式已自包含（C5）；需要一条拿外部 `.jpg` 的路径（**不能**用 `ACTION_OPEN_DOCUMENT`，BUG-0319） | JVM：`RecordImportGuard` 拒绝用例全绿；模拟器：导入一张自产唱片 → 标签页出现同一 `contentHash`、提示"已拥有"不重复导入 |
| **O9** | 星环渲染（`body.json` 已存，未画） | 有环天体（土星类）现在看起来是裸球 —— 画面状态缺一块 | 透明排序与 1–6 cm 缩略的遮挡关系要先定 | 截图：带环天体在缩略 / 放大两种尺度都能看到环、不穿透本体 |
| **O10** | 三模式连播逐段取证 | 折返 `1→2→3→4→5→4→3→2→1` 与切歌 2 s 停转只在单测里成立 | `music play` + 长音轨 | 日志：连续两次越界都反向、切歌动画期间无音频重叠 |

### 2.3 真机验收（**需要开发人员当轮明确授权**，不授权不做）

| # | 项目 | 判据 |
| --- | --- | --- |
| **O11** | 水晶材质三件套（钢琴 / 琵琶 / 铃铛） | 能认出形体；不行按设计 §10 退 B / C 档 |
| **O12** | 铃铛铃口 2 cm + 10 条 HUD 带可读 | 人眼：带上的曲名能读、铃铛能捏住 |
| **O13** | 空间音频（声源在天体内部） | 人耳：靠近/远离有距离衰减、只有一张唱片在响 |
| **O14** | 1 cm 缩略唱片可辨识 | 人眼：舱内正常距离能看出是唱片 |
| **O15** | 生成 63 s 在真机 CPU 上是多久 | 真机 `MUSICBOX: 生成分段 …` 读数（**不得**用模拟器 63 s 推断） |
| **O16** | 「唱片工作室」5 字在主屏图标下的排版 | 人不截断、不换行、不比「多媒体浏览器」小到读不出 |

---

## 3. 明确不做 / 不在本轮范围

| 项 | 原因 |
| --- | --- |
| 局域网联机送唱片 | 不在本轮范围；文件格式已能承载（自包含 + 谱系 + 哈希） |
| 轨道碰撞 | 负责人已定"不做碰撞"，靠"新选中即取消旧选中"避免穿插 |
| 相邻轨道 1 cm 唱片与 20 cm 放大唱片的视觉穿插 | 同上，已接受 |
| 把 `musicbox` 包 / 类名改成 `RecordPlayer*` | 代码名不是产品名；改名只产生 diff 与索引大改，见定名报告 §2.2 |

---

## 4. 与其它文档的关系

| 内容 | 权威位置 |
| --- | --- |
| 现在是什么（数值 / 状态机 / 判据） | [`design/celestial-music-box.md`](../design/celestial-music-box.md) |
| 从什么改到什么、为什么 | [`changes/2026-12-08-celestial-music-box.md`](../changes/2026-12-08-celestial-music-box.md) 等 4 份；本轮交互与抓握壳见 [`changes/2026-12-08-grab-shell-envelopes-and-record-player-interaction.md`](../changes/2026-12-08-grab-shell-envelopes-and-record-player-interaction.md) |
| 定名 | [`changes/2026-12-08-record-player-naming.md`](../changes/2026-12-08-record-player-naming.md) |
| 生成耗时数字 | [`perf/2026-12-08-record-build-cost.md`](../perf/2026-12-08-record-build-cost.md) |
| 添加音乐闪退 | [BUG-0319](../bugs/BUG-0319-musicbox-add-music-crashes-stage.md) |
| 名词口径 | [`glossary.md`](../glossary.md) §6 · §15 · §16.2 |
