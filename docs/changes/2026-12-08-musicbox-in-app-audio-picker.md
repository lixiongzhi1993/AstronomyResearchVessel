# 修改报告：音乐盒「添加音乐」改为应用内本机音乐列表

- 日期：2026-12-08
- 触发：用户反馈（「编辑天体唱片会导致 app 闪退」→「点击添加音乐，依然 app 闪退」）
- 影响面：需求（交互入口形态）· 设计（§7.5 / §13 风险表）· 代码（`musicbox`、`platform`、`debug`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 「添加音乐」拉系统「文件」界面（`ACTION_OPEN_DOCUMENT`），结果经 `onActivityResult` 回传 | 面板内「本机音乐」列表（`MediaStore.Audio` + 运行时 `READ_MEDIA_AUDIO`），点一首直接进草稿 | 模拟器实测：拉外部 Activity 会让 Stage 桩 Activity 停止、窗口面销毁、用户被送回桌面（[BUG-0319](../bugs/BUG-0319-musicbox-add-music-crashes-stage.md)） |
| 2 | 交互修正 | 添加音乐 = 多个文件一次选中（`EXTRA_ALLOW_MULTIPLE`） | 一次加一首（列表逐行「＋」）；上限仍是 10 首 / 500 MB | 同上：应用内列表没有多选语义，且逐首加能当场看到草稿变化 |
| 3 | 需求明确 | 「可以从设备挑本地音频」未写清从哪里挑 | 挑的是**系统媒体库**里的音频（`IS_MUSIC != 0 OR DURATION > 0`），按最近添加倒序，列最多 20 首 | 分区存储下不能遍历 `/sdcard`；媒体库是本项目既有做法（`browser/adapter/LocalVideoLibrary`） |
| 4 | 实现删除 | `MusicBoxTrackPicker`（自建选择器入口 + `onActivityResult` 转发） | 整个对象删除，`LaunchActivity` 不再有 `onActivityResult` | 该对象唯一作用就是拉外部 Activity |
| 5 | 调试通道 | `music pick` = 重走"打开系统选择器" | `music pick` = 扫本机音乐并打印前几首；新增 `music pickadd <天体名>` = 用产品路径把第一首加进草稿 | 模拟器点不到空间窗口里的平板（KB C13），后门必须覆盖 `content://` 这条真实路径 |

## 2. 每条变更的展开

### 2.1 挑歌入口：系统界面 → 应用内列表

- **原来的设计**（`docs/design/celestial-music-box.md` §7.5 原文）：
  「`ACTION_OPEN_DOCUMENT`，`type = audio/*`，`EXTRA_ALLOW_MULTIPLE = true`；
  `LaunchActivity.onActivityResult` → `MusicBoxFilePicker`；每个 URI `takePersistableUriPermission`…」
- **新的设计**：见同文件 §7.5 现行条文（授权 → 扫 `MediaStore.Audio` → 面板内列表 → 点一首进草稿）。
- **为什么改**：2026-12-08 模拟器日志证明这条调用会把整个 Stage 打没 ——
  `onStop com.pico.spatial.ui.platform.stub.SpatialStubActivity` →
  `destroySurface … activityStopped` → `ContainerManager … reason reuseOrNewTask returnToHome`。
  进程没有死（`pidof` 有值、`exit-info` 无新记录），玩家看到的"闪退"是场景被拆掉。
- **影响**：`MusicBoxTrackPicker` 删除、`LaunchActivity` 瘦身、`MusicBoxPanel` 契约新增四个方法、
  `MusicBoxSystem` 新增本机音乐缓存与扫描、`AndroidManifest.xml` 增 `READ_MEDIA_AUDIO`。
- **没覆盖的**：列表翻页 / 搜索 / 按专辑分组；私有目录（`Android/data/...`）里的音频不列。

### 2.2 一次加一首

- **原来的设计**：多选，一次最多 10 首（草稿上限）。
- **新的设计**：每行一个「＋」，加完自动收起列表，草稿区立刻多一行。
- **为什么改**：应用内列表是本项目自己的面板，没有系统多选 UI；逐首加能让玩家当场核对
  「这首多长、进没进去」。上限与拒绝规则（`TrackImportRules`）完全沿用。
- **影响**：仅界面；领域侧零改动。
- **没覆盖的**：批量添加（将来若要，做成"长按多选"而不是恢复系统界面）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/celestial-music-box.md` §7.5 | 整节重写为应用内列表流程 + 失败分支 |
| `docs/design/celestial-music-box.md` §13 风险 4 | 标注「已否决」，指向 BUG-0319 |
| `docs/bugs/BUG-0319-…md` | 新建缺陷记录 |
| `docs/bugs/README.md` | 症状表 + 索引表各加一行 |
| `docs/changes/README.md` | 本报告的一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志（旧实现） | 点下去 `onStop` / `destroySurface` / `returnToHome` 三行齐现；进程未死 | `模拟器已验证` |
| 模拟器日志（新实现） | `music pick` → `本机音乐 2 首 -> TestToneA(0:03) \| TestToneB(0:03)`；`music pickadd 巨渊测试` → `已加入「TestToneA」（1/10，共 129 KB）`；全程无 `onStop …SpatialStubActivity`，pid 不变 | `模拟器已验证` |
| 单测 | `.\gradlew.bat :app:testDebugUnitTest` 全绿 | `模拟器已验证`（JVM） |
| 平板按钮点击（授权弹窗 → 列表 → 加歌） | 未由 Agent 亲手点过（`input tap` 打不到空间窗口） | `未验证` |

## 5. 未决问题

- 平板「允许读取本机音乐」按钮的人眼确认（含拒绝后再授权 / "不再询问"）。
- 真机上的列表排版与 20 首上限是否合适。
- 音乐盒是否需要"从别处导入音频文件"的入口（局域网 / 网络磁盘）；当前只列媒体库。
