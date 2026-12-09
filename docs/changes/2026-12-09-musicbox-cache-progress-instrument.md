# 修改报告：唱片机收尾三件 —— 贴图配方缓存 / 生成进度 / 中心乐器落盘与设置页

- 日期：2026-12-09
- 触发：用户 2026-12-09 选择「唱片机收尾（O5 配方缓存 + O4 进度 + O3 乐器落盘）」
- 影响面：需求（`docs/requirements/tasks-2026-12-08-record-player.md` 的 O3/O4/O5）· 设计（`docs/design/celestial-music-box.md` §1 / §1.1 / §7.6 / §7.7 / §14 / §15）· 代码（`musicbox` 域与适配层、`settings`、`tablet/settings`、`TabletShell`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 性能口径 | 每次生成唱片都重新烘焙 albedo（1024×512）+ 封面（512×512），40 MB 音轨实测 62.1 s / 62.9 s 都在这一步 | 按**配方键**缓存编码后的 PNG / JPEG，同配方再生成直接读字节；`filesDir/musicbox/bake/`，上限 32 个文件 | [`perf/2026-12-08-record-build-cost.md`](../perf/2026-12-08-record-build-cost.md)；用户 2026-12-08 选定「配方级缓存」 |
| 2 | 交互反馈 | 生成期间只有一句「生成中…（N 首）」，60 s 内无法区分在烘焙还是卡死 | `MusicBoxRecordStore.build` 按 6 个阶段回调，平板提示行逐段换文案 | 用户 2026-12-09 选择 O4 |
| 3 | 设置项 | 中心乐器只是 `MusicBoxSystem.instrument` 内存字段，重启回钢琴，只能靠 `music instrument` 调试指令切 | 偏好键 `musicbox.instrument` 落盘（`settings/MusicBoxSettings` 唯一写者）；设置页「天体唱片机」组两行单选项 | 设计 §7.6；用户 2026-12-09 选择 O3 |
| 4 | 结构预算 | `HostBudgetRules` 记 531 函数，实测 532（`deployRecordPlayer` 从未入账） | 上调到 532，并在 `reason` / `nextSlice` 写明这个函数是谁、为什么不能搬走 | `HostBudgetTest` 红灯（2026-12-09 全量单测） |

## 2. 每条变更的展开

### 2.1 贴图配方缓存（O5）

- **原来的设计**：`MusicBoxRecordStore.build` 每次都调 `BodyBake.bakeAlbedo` + `encodePng`、`BodyBake.bakeIcon` + `encodeJpeg`。实测 40 MB 音轨 `光栅=62 149 ms / 读源=32 ms / 写盘=418 ms / 校验=254 ms`，98.8% 在烘焙。
- **新的设计**：
  - 键 = `SHA-256("cacheFormat=1|kind=<albedo|icon>|recipe=<BodyBakeSpec.recipeVersion>|width=…|height=…|appearance=<BodyDescriptorCodec.appearanceToJson>")`，纯函数在 `body/BodyBakeKey`。
  - 外观序列化**复用档案编码器**（`appearanceToJson` 由 `private` 改 `internal`），不手抄字段表；档案编码器本来就不含光照（统一固定光），与「反照率 = 无光照产物」口径一致。
  - 存储：`adapter/BodyBakeCache`，`filesDir/musicbox/bake/`；`albedo-<key>.png` / `icon-<key>.jpg`；写 `.tmp` 再 rename；空文件 / 读失败视为坏缓存删除重烘；按修改时间保留最新 32 个（反照率 + 封面共用预算）。
  - **存的是编码后的字节**，命中时不解码、不重烘，直接嵌容器。
- **为什么改**：同一颗天体重新生成（删除重来 / 换曲序 / 失败重试）得到的是完全相同的图；首次成本由「一配方一次」摊薄。
- **影响**：`MusicBoxRecordStore.build` 的三个烘焙调用改成缓存包装；`BodyDescriptorCodec.appearanceToJson` 可见性；`buildMs` 仍照实测量（含缓存读取时间）。
- **没覆盖的**：缓存**不会**在配方版本变化时主动删旧文件，只靠 32 个上限淘汰；模拟器上「二次生成」的逐段耗时未复测（首次成本数字仍出自 2026-12-08 报告）。

### 2.2 生成进度（O4）

- **原来的设计**：`buildRecord` 只写一次「生成中…（N 首）」。
- **新的设计**：
  - 新增 `record/RecordBuildStage`：`PREPARING → BAKING_ALBEDO → BAKING_COVER → READING_SOURCE → WRITING → VERIFYING`，声明顺序即时间顺序。
  - `MusicBoxRecordStore.build(..., onStage: (RecordBuildStage) -> Unit = {})` 在各段入口回调；回调发生在 IO 线程。
  - `MusicBoxSystem.showBuildStage` 投到主线程，且**只在该天体仍在生成时**更新 `lastBuildMessage` + `uiVersion`；`finally` 里清 `buildingFingerprint`，防止最后一段晚于「已生成」落地而卡在中间态。
- **为什么改**：60 s 的等待没有分段信息，玩家无法判断是不是卡死。
- **影响**：平板提示行文案；`buildRecord` 多两个私有成员（`buildingFingerprint` / `showBuildStage` / `stageMessage`）。
- **没覆盖的**：不做百分比进度条 —— 各段耗时随音轨大小与缓存命中变化很大，百分比只能编。

### 2.3 中心乐器落盘 + 设置页（O3）

- **原来的设计**（设计 §7.6 原文）：`instrument` 是内存字段，没有落盘、没有设置页；调试指令 `music instrument piano|pipa` 只能当前会话生效。
- **新的设计**：
  - `musicbox/MusicBoxInstrument`：取值口径唯一来源（`piano` / `pipa`），`normalize` 把大小写、空格、未知值统一归一（未知值回落钢琴，**不保留原样** —— 第三个名字没有资产路径）。
  - `settings/MusicBoxSettings`：`SharedPreferences`（`spacetraveler_settings`，键 `musicbox.instrument`）的**唯一写者**；`instrument` 是 Compose 状态；读写经一个 `Store` 接口，正式实现是 `SharedPreferencesStore`，JVM 单测注入内存实现。
  - `MusicBoxSystem.instrument` 改成 `MusicBoxSettings.instrument` 的只读代理；`setInstrument` 交给 `settings` 写盘，再决定是否重建已召唤乐器。`INSTRUMENT_PIANO` / `INSTRUMENT_PIPA` 常量改为引用 `MusicBoxInstrument`（不再两份字面量）。
  - 设置页：「天体唱片机」组（钢琴 / 琵琶两行单选项 + 一句说明），**仅 `host.musicBoxSystem != null` 时显示**；切换调 `MusicBoxSystem.setInstrument`。设置页读的是 Compose 状态，切完自己重组。
- **为什么改**：设置项不落盘就是「每次进游戏都要重设」；设置页是需求里已登记、长期挂账的入口。
- **影响**：`MusicBoxSystem` 构造期新增 `MusicBoxSettings`（读一次偏好，与 `OperationGuideSettings` 同一模式）；`SettingsAppScreen` 签名新增两个参数；`TabletShell` 调用点传 `host.musicBoxSystem?.instrument`；中英文各 4 条文案；`HostBudgetRules` 未增（组合根仍是借既有 `musicBoxSystem` 句柄）。
- **没覆盖的**：乐器选择只影响外观，不改任何播放 / 轨道判定；真机上「切换是否即时重建」未验。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/celestial-music-box.md`](../design/celestial-music-box.md) | §1 文件树新增 5 个文件与 `settings/` 段；2026-12-08 校正注里「`MusicBoxSettings.kt` 不存在」作废；§1.1 `SettingsAppScreen` 改为已接线；§7.6 重写（落盘 + 设置页 + 归一化）；新增 §7.7（进度阶段 + 缓存键 / 目录 / 命中 / 淘汰）；§14 补 5 个测试类；§15 两条「未实施 / 未落盘」改成已实施并注明未复测项 |
| [`perf/2026-12-08-record-build-cost.md`](../perf/2026-12-08-record-build-cost.md) | §4 标题标「#2 已实施」；补实施记录，并新增 §4.1 模拟器复测（51 443 ms → 75 ms） |
| [`changes/README.md`](../changes/README.md) | 新增本行索引 |
| [`requirements/tasks-2026-12-08-record-player.md`](../requirements/tasks-2026-12-08-record-player.md) | 第 1 节「现在能不能用」两行改 ✅；O3 / O4 / O5 三条补「已完成（2026-12-09）」与已验证 / 未验判据 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过（唯一警告是 `SettingsAppScreen` 既有的恒真判断，与本轮无关） | 模拟器已验证（构建） |
| 新增 `MusicBoxInstrumentTest`（4 例） | 全绿：默认 / 大小写空格 / 未知值回落 | 模拟器已验证（JVM） |
| 新增 `BodyBakeKeyTest`（6 例） | 全绿：同配方同键、确定性、种子 / 配方版本 / 尺寸 / 产物种类换键、64 位小写 hex | 模拟器已验证（JVM） |
| 新增 `BodyBakeCacheTest`（6 例） | 全绿：命中不重烘、封面与反照率分开、失败不落盘、空文件自愈、目录自动创建、超 32 淘汰 | 模拟器已验证（JVM） |
| 新增 `MusicBoxSettingsTest`（5 例） | 全绿：默认钢琴、坏值回落、写穿、同值不写、重构保留 | 模拟器已验证（JVM） |
| `:app:testDebugUnitTest` 全量 | **BUILD SUCCESSFUL**（6475 例，1 跳过；含 `HostBudgetTest` 上调 532 后通过） | 模拟器已验证（JVM） |
| 模拟器运行「生成唱片 → 看提示行进段 → 二次生成命中缓存」 | 已跑（2026-12-09，`docs/emulator` 冷启动 + `installDebug` + `musicbuild` 调试通道）：进度行按 `烘焙星球表面 → …` 逐段推进；第 1 张 51 443 ms（albedo/icon 均未命中），第 2 张 **75 ms**（albedo 读 10 ms / icon 读 2 ms）。数字见 [`perf/2026-12-08-record-build-cost.md`](../perf/2026-12-08-record-build-cost.md) §4.1 | 模拟器已验证 |
| 乐器选择过进程重启 | 已跑：`music instrument pipa` → `run-as cat shared_prefs/spacetraveler_settings.xml` 见 `<string name="musicbox.instrument">pipa</string>` → `am force-stop` + 重新进门 → `music info` 仍 `instrument=pipa`。设置页切换到同一写路径（`SettingsAppScreen → host.musicBoxSystem?.setInstrument`），组行渲染需人眼确认：[`musicbox-settings.png`](../../.tmp-shots/verify/musicbox-settings.png) | 模拟器已验证（落盘 / 回读）；设置页组行显示**未验证** |

## 5. 未决问题

- ~~二次生成的实际提速没有在模拟器上量~~ → 已量（51 443 ms → 75 ms，见 §4）。容器写入仍随音轨大小线性增长。
- 缓存键包含 `BodyBakeSpec.recipeVersion`，而该常量由人工在改着色公式时 +1；漏 +1 会吃旧图 —— 目前只靠注释约束（`BodyDescriptor.kt` 已有同样提醒）。
- 设置页「天体唱片机」组的两行是否真的出现在平板上，只有截图没有人眼复核；本轮验证的是「设置页能打开、不抛异常、写路径与调试指令一致」。
- 设置页的音量 / 舒适暗角仍不显示（项目零音频、平台无后期管线），与本轮无关。
- `deployRecordPlayer` 的入账是补记（功能在之前已落地，预算漏登 1 个函数）；它随 `FrameContext` 搬进 `tablet/MusicBoxHost` 的欠账仍在 `HostBudgetRules.nextSlice`。
