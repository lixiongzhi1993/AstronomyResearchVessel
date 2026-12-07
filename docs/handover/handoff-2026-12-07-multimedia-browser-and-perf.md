# 交接 2026-12-07：多媒体浏览器落地 + 性能分析开工

- 分支：`feature/tiered-rendering`，提交 `9e6c552`（已推 `save/feature/tiered-rendering`）
- 本轮范围：① 把平板「多媒体」升级成「多媒体浏览器」（已交付、模拟器已验证）；
  ② 仓库提交与临时物清理；③ 需求 / 设计 / 缺陷 / 知识库 / 索引结账；④ 性能分析开工
- 索引校验：**已通过**（`python tools/index/build_index.py --check` 退出码 0，2026-12-07）

---

## 1. 本轮做了什么

| # | 内容 | 落点 |
| --- | --- | --- |
| 1 | 新增一级包 `browser`（纯领域 + `adapter/`）：Gecko 无头承载、首页、固定「流媒体播放」标签、SMB / WebDAV、网页视频接管判定 | `app/src/main/java/com/spacetraveler/browser/` |
| 2 | 平板 app 更名「多媒体浏览器」，点开在玩家眼前展开系统显示屏窗口 | `tablet/ui/TabletApps.kt`、`tablet/PortholeEditorHost.kt` |
| 3 | 内置 WebExtension `spacetraveler-video@local`：扫 `<video>`、贴 3D / 180° / 全景浮层按钮、`sendNativeMessage` 上报 | `app/src/main/assets/browser/extension/` |
| 4 | 调试指令组 `media …`（open / nav / browser / home / hub / webplay / back / pixels / status） | `debug/command/DebugCommandParser.kt` |
| 5 | 模拟器崩溃规避：`GeckoProfilePrefs` 在 `GeckoRuntime.create` 前写 `user.js`（软件 WebRender + 关 WebGL） | `browser/adapter/GeckoProfilePrefs.kt` |
| 6 | 文档结账：设计 / 修改报告 / 需求笔记 / BUG-0294 / KB C98 / 词汇表 / 索引 | 见 §5 |
| 7 | 提交 + `.gitignore` 补 `/.tmp_*`（此前 `.tmp_shots` / `.tmp_audit` / `.tmp_avatar_preview` 未被忽略） | `.gitignore` |

## 2. 已验证的判据（模拟器，2026-12-07）

| 判据 | 读数 |
| --- | --- |
| 打开窗口 + 首页 + 固定第 1 个标签 | 截图 + 日志；`BrowserHomeTilesTest` 锁"永远第 1" |
| 载入带 `<video>` 的页面 | `可接管=1 首条=http://10.0.2.2:8123/sample_180_sbs.mp4` |
| 接管 360° | `已建球面 顶点=2145 三角形=4096 半径=12.0m 半经度=180.0° 投影=全球 360` |
| 接管 180° 3D | `半经度=90.0° 投影=半球 180 3D` |
| 返回浏览不重载 | `BROWSER: 同一地址同一代，跳过重复加载（窗口重挂）` |
| 页面像素真进四边形 | `green.html` + `media pixels`：`平均亮度=147 亮格=149` |
| 连续 3 次加载带视频页面 | 主进程 pid 不变（2045）；`:gpu` 崩 2 次后由 Gecko 重拉（pid 3178） |
| 单测 / 索引 | `:app:testDebugUnitTest` BUILD SUCCESSFUL；`--check` 退出码 0 |

## 3. 未完成工作（按优先级）

1. **性能分析：第一轮测量已完成（模拟器）**，报告在
   [`docs/perf/2026-12-07-frame-budget-and-ablation.md`](../perf/2026-12-07-frame-budget-and-ablation.md)，
   开关表在 [`docs/perf/module-switches.md`](../perf/module-switches.md)。结论：帧体 6.8–16 ms、
   整机 CPU 12–20%（4 核不到 1 核）、宿主 GPU 3D 18–73%；卡顿来自"帧体 + 每帧交接"超过 16.7 ms
   （浏览器网页+视频：帧体 9.6 ms、帧间隔 25.1 ms；帧体压到 4.8 ms 后 55.8 fps）。
   **下一步按报告 §8**：`systemCruise`（2.1–8.5 ms，最大单项）→ `telescopeView` 降频 →
   `skyProxy` 隔帧 → 补 T3 / 沉浸 Stage 的帧统计。
2. **真机**：网页渲染 / 视频接管 / 沉浸播放 / 触摸与指针 / 性能数字全部 `未验证`
   （需开发人员明确授权真机调试）。
3. `blob:` 源（MSE 流媒体站）不能接管 —— 地址层硬限制，不做。
4. 模拟器 `:gpu` 每次加载带视频页面崩一次（BUG-0294，模拟器缺陷）；长时播放是否丢帧未量化。

## 4. 注意事项 / 踩坑（下一轮别再踩）

- **模拟器 GL 编码器必崩**（KB C98）：任何嵌入第三方渲染引擎的尝试，先确认它的 GL 绘制路径
  能落进**子进程**。判据看 `Fatal signal` 的 `pid` 属于哪个进程，而不是"有没有崩过"。
- **启动期偏好只能走 profile 的 `user.js`**：`GeckoView:SetDefaultPrefs` 在 gfx 初始化之后才生效。
- **平台没有 `AndroidView`**：网页只能渲进 `SurfaceRenderTexture` 再贴 3D 面；
  网页像素无法"插一层覆盖"，所以 3D / 180° / 全景只能靠地址重播。
- **GeckoView 136 的 `MediaDelegate` 没有 `onMediaAdd`**：视频探测必须靠扩展，等引擎回调是等不到的。
- **索引探针是人写的词**：`--seed` 的占位不能直接交付；`files.md` 的表格按 `| 路径 | 探针 | 职责 |`
  三列，脚本改写时别把列拼串（本轮踩过一次 `| | 探针 |`）。
- **临时目录**：`.tmp_*` 已在 `.gitignore`；`.tmp-*`（连字符）此前就有规则。新目录用哪种前缀都能被忽略，
  但别再往仓库里送截图。

## 5. 本轮产出文档

| 文档 | 内容 |
| --- | --- |
| `docs/design/multimedia-browser.md` | 浏览器现行设计（载体 / 会话 / 首页 / 内置页 / 接管判定 / 调试通道 / 边界） |
| `docs/changes/2026-12-07-multimedia-browser.md` | 修改报告（9 条变更 + 5 条未决） |
| `docs/bugs/BUG-0294-gecko-emulator-gles-encoder-crash.md` | 缺陷记录（含复测清单与"崩在哪个进程"判据） |
| `docs/knowledge-base/pico-emulator/05-observed-limits.md` | 新增 **C98**，`CHANGELOG.md` 追加一行 |
| `docs/requirements/notes-2026-12-07.md` | 需求清单（性能分析两条已结账，指向 `docs/perf/`） |
| `docs/perf/2026-12-07-frame-budget-and-ablation.md` | 本轮性能报告：五场景帧预算 / 执行顺序 / 消融 / 缺口 |
| `docs/perf/module-switches.md` | 逐模块开关表 + 耦合捆绑 + 消融纪律 |
| `docs/glossary.md` | §6.4 新增「多媒体浏览器 / 流媒体播放（标签）/ 网页视频接管 / 浮层按钮」 |
| `docs/index/{files,modules,symbols}.md` | `browser` 包 33 文件行 + 2 条功能链路 |

## 6. 快速上手（下一个人第一件事）

```powershell
# 装包（模拟器已在跑时）
.\gradlew.bat :app:installDebug
# 打开浏览器 / 导航 / 看状态
.\tools\debug\send-command.ps1 "media open"
.\tools\debug\send-command.ps1 "media nav http://10.0.2.2:8123/testpage.html"
.\tools\debug\send-command.ps1 "media status"
# 全量单测与索引
.\gradlew.bat :app:testDebugUnitTest
python tools/index/build_index.py --check
```
