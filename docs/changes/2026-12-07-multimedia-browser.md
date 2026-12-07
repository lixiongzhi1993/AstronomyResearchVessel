# 修改报告：平板多媒体 App 升级为「多媒体浏览器」（网页 + 流媒体播放 + 网页视频 3D 接管）

- 日期：2026-12-07
- 触发：用户需求补充（2026-12-07）+ 自查发现的两处平台事实（Compose `AndroidView` 不可用、`MediaDelegate` 没有 `onMediaAdd`）
- 影响面：需求 · 设计 · 代码（新增一级包 `browser`；`media` / `tablet` / `debug` 接线；`app` 清单不变）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 平板 app 叫「多媒体」，点开是一个**视频播放器**（本地 / 内置样例） | 平板 app 叫「多媒体浏览器」，点开在玩家眼前展开**浏览器窗口**；视频播放是它的一部分 | 用户 2026-12-07：「需要增加的是带视频播放功能的浏览器…当前你做的完全就只是一个本地播放器」 |
| 2 | 需求新增 | 无网页浏览 | 首页 = 地址栏 + 标签行 + 快捷卡片；标签行第一个**固定**为「流媒体播放」，不可删除 / 替换 | 用户 2026-12-07（附参考图）：「名字叫"流媒体播放"，此标签始终在第一位，不允许被替换」 |
| 3 | 需求新增 | 播放器只有内置样例与本机视频 | 「流媒体播放」内置页支持**本机视频 / SMB / WebDAV** 三种来源 | 用户 2026-12-07：「可以选择本机视频播放，可以添加 SMB 和 webdav 等网络磁盘播放视频」 |
| 4 | 需求新增 | 无 | 网页里的 `<video>` 自动发现，并给出**3D / 180° 3D / 全景**三个浮层按钮；点击后交给空间播放器 | 用户 2026-12-07：「播放网页视频时，会自动加载 3D 播放 / 180 度 3D 播放 / 全景播放等按钮」 |
| 5 | 交互口径 | —— | 网页视频**默认用网页自己的播放器播**；只有用户点浮层按钮才切到我们的播放器 | 用户 2026-12-07：「如果我们的播放器可以嵌入网页…否则默认使用网页播放器，用户点击悬浮按钮时再切」 |
| 6 | 技术选型 | —— | GeckoView **无头**承载：`GeckoSession` → `SurfaceRenderTexture.acquireSurface()` → 无光照矩形网格；**不用 Compose `AndroidView`** | 平台不支持 `AndroidView`；SDK 语料与模板均无该用法 |
| 7 | 技术选型 | —— | 页面视频探测走**内置扩展 + `sendNativeMessage`**，不等引擎回调 | GeckoView 136 的 `GeckoSession.MediaDelegate` 只有 `onRecordingStatusChanged`，没有 `onMediaAdd` |
| 8 | 结构新增 | —— | `BrowserWindowOwner` 进程级持有会话与引擎（60 s 回收）；「返回浏览」同地址同代**跳过重载** | 180° / 360° 必须换 Stage，窗口会重建；用户不能丢页面 |
| 9 | 稳定性 | —— | `GeckoProfilePrefs` 在 `GeckoRuntime.create` 前写 `user.js`（软件 WebRender + 关 WebGL），只在 x86 模拟器生效 | BUG-0294：模拟器 GL 编码器 `gfxstream_glcpp_preprocess` 必崩 |

## 2. 展开

### 2.1 为什么是「无头 Gecko + 纹理四边形」

平台没有 `AndroidView` 互操作，任何"把 View 塞进空间窗口"的方案都不成立。可行路径只有一条：
让引擎把页面画进 `SurfaceRenderTexture` 的 `Surface`，再把这张纹理贴到 3D 网格上。
输入反向走：窗口里的触摸 → 换算成纹理像素 → `MotionEvent` 注入 `GeckoSession`。
代价是"网页里的视频只能靠地址重新播一遍"（§2.3），收益是页面与窗口天然同在 Stage 里。

### 2.2 首页与固定标签

- `BrowserHomeTiles` 是纯数据 + 变换（移动 / 关闭 / 新增），其中「流媒体播放」是**不可变常量项**：
  它不在可关闭集合里，也不参与排序竞争（永远第 1）。
- `BrowserHomeTilesTest` 直接断言"无论如何操作，第 1 项都是它"。
- `BrowserAddress` 把地址栏输入分成"网址 / 搜索 / 内置页 / 空白"四类，
  解析结果可 JVM 断言（`BrowserAddressTest`）。

### 2.3 网页视频接管（为什么必须换地址重播）

网页的像素属于引擎自己的 Surface，平台没有"往别人 Surface 里插一层"的合成入口；
3D / 180° / 全景需要**逐眼**取半幅 + 球面投影，这是 `VideoMaterial` 的能力。
所以接管 = 页面负责"发现地址"，我们负责"用同一地址重新播一遍"。

- 探测：`content.js` 扫 `<video>`，报 `currentSrc` / 宽高 / 时长 / 归一化位置；
- 判定：`WebVideoOffer` 纯函数给出 `SUPPORTED / BLOB_SOURCE / NO_SOURCE / INLINE_DATA / UNKNOWN_SCHEME`
  以及一句面向用户的原因；
- 默认投影按地址猜（`180` / `360` / `sbs` / `tb`），**只做提示不做门禁**；
- 浮层按钮只在视频占视口 8% 以上时出现（广告与缩略图不贴）。

`blob:`（MSE 流媒体站）**不能接管**：地址是页面内部的 MediaSource，平台播放器取不到。
这不是待办，是地址层的硬限制；UI 上必须写清原因，避免用户反复点。

### 2.4 「流媒体播放」内置页与网络磁盘

- 本机：`MediaStore.Video`（Android 13+ 要 `READ_MEDIA_VIDEO`，不是免权限）；
- SMB：`smbj`（Apache-2.0）——Windows 共享 / NAS 默认形态；
- WebDAV：`PROPFIND` 列目录 + `Range` GET 读字节（坚果云 / Nextcloud 一类）；
- 播放器只认 `http(s) / file / content`：网络磁盘文件由 `RemoteMediaProxy` 起本机 HTTP 代理
  （`127.0.0.1`，支持 `Range`）后再交给播放器；
- 凭据存本机 `SharedPreferences`（JSON），不进日志、不进仓库。

### 2.5 Stage 切换与「返回浏览」

- 180° / 360° 由 `MediaStageTransition` 执行 `closeStage(UniverseStage) → openStage(MediaImmersiveStage)`；
- `BrowserWindowOwner` 在进沉浸前记下"来源页 + 历史位置 + 会话"；
- 返回时窗口重建，`GeckoBrowserEngine.loadIfNeeded` 判"同地址同代"直接跳过 ⇒ 页面不重载、列表不丢；
- 引擎空闲 60 s 才回收，避免"来回切两次就重新起引擎"的冷启动开销。

### 2.6 模拟器稳定性口径（BUG-0294）

模拟器 guest GL 编码器在 `glShaderSource` 的 GLSL 预处理里越界，**每次加载带 `<video>` 的页面必崩**。
未规避时崩在**主进程**（宿主应用直接闪退）；把 `gfx.webrender.software=true`、
`gfx.webrender.software.opengl=false`、`webgl.disabled=true` 写进 profile 的 `user.js`
（必须在 `GeckoRuntime.create` 之前，`GeckoView:SetDefaultPrefs` 太晚）之后，
主进程不再持有 GL 绘制路径 ⇒ 崩溃被限制在 `:gpu` 子进程、由 Gecko 重拉。

**验收口径因此改成**："3 次加载后主进程 pid 不变、`Fatal signal` 的 pid 只落在 `:gpu`"，
而不是"没有崩溃"——后者在模拟器上做不到。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/multimedia-browser.md`](../design/multimedia-browser.md) | 新增：浏览器现行设计（载体、会话、首页、内置页、接管判定、调试通道、未做） |
| [`docs/design/media-player-app.md`](../design/media-player-app.md) | 指向本报告：播放器现在是浏览器的**一层形态**，入口改为「多媒体浏览器」 |
| [`docs/bugs/BUG-0294-gecko-emulator-gles-encoder-crash.md`](../bugs/BUG-0294-gecko-emulator-gles-encoder-crash.md) | 新增缺陷记录 + `docs/bugs/README.md` 症状表 / 索引表两行 |
| [`docs/knowledge-base/pico-emulator/05-observed-limits.md`](../knowledge-base/pico-emulator/05-observed-limits.md) | 新增 **C98**（平台事实：模拟器 GL 编码器崩溃 + 进程隔离口径），`CHANGELOG.md` 追加一行 |
| [`docs/index/modules.md`](../index/modules.md) | 新增一级包 `browser` 一行 + 「网页视频 3D 接管」链路一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | BUILD SUCCESSFUL（新增 `browser` 5 个测试类全绿） | `模拟器已验证`（JVM） |
| `python tools/index/build_index.py --check` | 退出码 0 | `模拟器已验证` |
| 模拟器：`media open` | 窗口在玩家眼前展开，首页 + 固定第 1 个标签「流媒体播放」+ 快捷卡片 | `模拟器已验证` |
| 模拟器：`media nav http://10.0.2.2:8123/testpage.html` | 扩展注入成功，上报 `可接管=1 首条=…/sample_180_sbs.mp4` | `模拟器已验证` |
| 模拟器：`media webplay 360` / `media webplay 180` | 分别建出整球 / 半球网格（2145 顶点 / 4096 三角形 / 12 m 半径 / 半经度 90–180） | `模拟器已验证` |
| 模拟器：`media back` | 回浏览器，日志 `同一地址同一代，跳过重复加载（窗口重挂）`，页面与列表状态保留 | `模拟器已验证` |
| 模拟器：`media hub` / `media home` | 两个原生页可来回切，无崩溃 | `模拟器已验证` |
| 模拟器：`media nav green.html` + `media pixels` | `平均亮度=147 亮格=149` ⇒ 页面像素真的写进了 3D 四边形 | `模拟器已验证` |
| 模拟器：连续 3 次加载带视频页面 | 主进程 pid 不变；`:gpu` 崩 2 次后重拉（BUG-0294） | `模拟器已验证` |
| 真机 | 未做（需开发人员授权真机调试） | `未验证` |

## 5. 未决问题

1. **`:gpu` 进程每次加载崩一次**（模拟器缺陷，不可修）：长时播放是否丢帧 / 音画不同步未量化。
2. **`blob:` 源不能接管**：主流流媒体站（YouTube 等）都属于这一类；要支持只能做"抓帧 + 自建 MSE 解码"，
   代价与本项目范围不符，暂不排期。
3. **网页浮层按钮的命中**由扩展侧 DOM 完成；平台射线直接点"网页坐标"的通用通道未做。
4. **真机验收**：网页渲染、视频接管、沉浸播放、指针与触摸全部 `未验证`。
