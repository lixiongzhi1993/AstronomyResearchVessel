# 多媒体浏览器（平板 App「多媒体浏览器」）

> 现行设计。变更历史见 [`docs/changes/2026-12-07-multimedia-browser.md`](../changes/2026-12-07-multimedia-browser.md)。
> 播放器与沉浸投影的载体设计见 [`media-player-app.md`](media-player-app.md) 与
> [`2026-12-06-media-panoramic-immersive.md`](../changes/2026-12-06-media-panoramic-immersive.md)。
> 名词口径见 [`docs/glossary.md`](../glossary.md)。

## 1. 入口与窗口

- 平板首页的 app 叫 **「多媒体浏览器」**（`TabletAppId.MEDIA`），不是"多媒体"——它已经是浏览器。
- 点开 = `PortholeEditorHost.openMediaScreen()` 打开系统显示屏窗口
  `WindowContainer(MediaPanelSpec.WINDOW_ID = "MediaScreen")`，位置在玩家眼前。
- 窗口的拖动 / 缩放 / 最小化 / 关闭一律走**系统 chrome**，本项目不画抓手点（平台没有窗口位姿 API，自绘把手拖不动窗口，见 KB §2.1）。
- 浏览器页、首页、「流媒体播放」页、视频播放器**共用同一个窗口**，由窗口内容根 `BrowserHostPage` 按 `BrowserMode` 四选一。

## 2. 页面渲染：Gecko 无头 + 3D 四边形

平台不支持 Compose `AndroidView`，所以 GeckoView 不"挂在"任何 View 树上：

1. `BrowserEngineHost` 在应用级创建唯一的 `GeckoRuntime`（`GeckoProfilePrefs` 先写 `user.js`，见 §10）；
2. `GeckoBrowserEngine` 持有 `GeckoSession` + `SurfaceRenderTexture`，`acquireSurface()` 得到 `Surface`，
   `GeckoDisplay.surfaceChanged(SurfaceInfo)` 把页面画进去；
3. `BrowserQuadRig` 把这张纹理贴在一个**无光照**矩形网格上（尺寸 = 窗口内容区，米制）；
4. `BrowserPageLayer` 在同一个位置放一张**透明输入层**，`BrowserInputBridge` 把手指事件转成 `MotionEvent` 交给引擎。

页面只画在网格上，所以网页视频**不能**被平台"插一层覆盖"；需要 3D / 180° / 全景时，只能靠地址重新播一遍（§6）。

## 3. 进程级所有者：活过 Stage 重建

- 播放 180° / 360° 必须换 Stage（`UniverseStage` → `MediaImmersiveStage`，一次只允许一个 Stage）。
  窗口会被销毁重建，但**用户不该丢页面**。
- `BrowserWindowOwner` 是进程级单例：持有 `BrowserSessionState` + `GeckoBrowserEngine`，
  窗口重挂时复用；空闲 60 s 才回收引擎。
- `GeckoBrowserEngine.loadIfNeeded(url, generation)`：**同地址同代直接跳过**，
  所以「返回浏览」不会重新加载、列表与页面状态都还在。
- `detachSurface()` 只断开纹理，不销毁会话。

## 4. 首页与标签行

- 结构：一行大字标题 + 搜索框 + 标签行 + 快捷卡片网格（照用户给的参考图）。
- 标签行**第一个标签永远是「流媒体播放」**，不可删除、不可替换（`BrowserHomeTiles` 纯函数锁，`BrowserHomeTilesTest` 断言）。
- 地址栏输入由 `BrowserAddress` 解析：像网址就打开，否则当搜索词；内置页（`about:` / `hub`）单独识别。

## 5. 「流媒体播放」内置页

原生 Compose 页（不是网页），三种来源汇成一个视频列表：

| 来源 | 读取方式 | 说明 |
| --- | --- | --- |
| 本机视频 | `MediaStore.Video`（`LocalVideoLibrary`，`MediaPermission` 负责运行时权限） | Android 13+ 需要 `READ_MEDIA_VIDEO`，"免权限"不成立 |
| SMB | [`SmbClient`](../../app/src/main/java/com/spacetraveler/browser/adapter/SmbClient.kt) 使用 `smbj`（Apache-2.0）访问共享，`listShares` 通过 Kotlin 实现的 `SmbShareEnumerator` 和 `ShareNdr` 读取共享及备注 | 默认隐藏特殊共享，可直接登录主机、共享或子目录。禁止枚举时手动填写路径。已移除 Rapid7 依赖，见 [BUG-0396](../bugs/BUG-0396-smb-release-r8.md) |
| WebDAV | `WebDavClient`（`PROPFIND` 列目录 + 带 `Range` 的 `GET` 读字节） | 坚果云 / Nextcloud 一类 |

- 网络磁盘凭据存在本机 `RemoteDriveStore`（`SharedPreferences` + JSON），不上传。
- 平台播放器只认 `http(s):// / file:// / content://`，所以网络磁盘文件先由
  `RemoteMediaProxy` 起一个**本机 HTTP 代理**（`http://127.0.0.1:<port>`，支持 `Range`），再交给播放器。
- 点列表项 = 直接进 `PLAYER` 形态；投影按文件名猜（见 §6 的约定），用户可在控制条上换。

### 5.1 SMB 登录与目录浏览

以下条目均已实现，来源见[会话清单](../requirements/notes-2026-12-17.md#smb-登录与目录浏览)。

| 来源 | 行为 | 实现 |
| --- | --- | --- |
| 开发人员 | 共享和子目录都用整行点击进入。名称、备注和箭头同排，长文本单行省略，无备注时显示「文件夹」或「隐藏共享」。 | [FolderRow](../../app/src/main/java/com/spacetraveler/browser/adapter/BrowserHubPage.kt) |
| 开发人员 | SMB 表单只保留「登录」和「取消」两个提交区操作。登录时先读取目标，成功后保存原地址并打开，失败保留表单且不覆盖原记录。下次点「浏览」从保存位置进入。WebDAV 仍用「保存」。 | [AddDriveForm](../../app/src/main/java/com/spacetraveler/browser/adapter/BrowserHubPage.kt)、[RemoteDriveStore](../../app/src/main/java/com/spacetraveler/browser/adapter/RemoteDriveStore.kt) |
| Agent 改进 | 主机地址先列共享。进入共享后把首段作为共享名，剩余部分作为共享内路径，播放代理也使用该共享。直接填写共享或子目录时以该地址为根，无需枚举共享。「上一级」最多返回保存位置。 | [browseLocation](../../app/src/main/java/com/spacetraveler/browser/RemoteDrive.kt)、[RemoteBrowseView](../../app/src/main/java/com/spacetraveler/browser/adapter/BrowserHubPage.kt) |
| Agent 改进 | 登录首屏复用验证时读到的目录。剪贴板也接受仅含主机的 SMB 地址，仍拒绝含账号密码、查询参数或片段的地址。 | [DriveBrowser](../../app/src/main/java/com/spacetraveler/browser/adapter/BrowserHubPage.kt)、[importDriveAddress](../../app/src/main/java/com/spacetraveler/browser/RemoteDrive.kt) |
| 代码核对 | 新增相同协议和规范化地址的磁盘会提示编辑原记录。编辑时更换地址会清空旧的起始子路径。 | [AddDriveForm](../../app/src/main/java/com/spacetraveler/browser/adapter/BrowserHubPage.kt)、[create](../../app/src/main/java/com/spacetraveler/browser/adapter/RemoteDriveStore.kt) |

## 6. 网页视频探测与接管

### 6.1 谁探测

内置扩展 `spacetraveler-video@local`（`assets/browser/extension/`）：

- `content.js` 扫描 `<video>`（含 `MutationObserver` 新出现的），取 `currentSrc` / 宽高 / 时长 /
  元素在视口里的**归一化位置**（0..1，左上角 + 宽高），并注入 3D / 180° 3D / 全景三个浮层按钮；
- 按钮点击 → `runtime.sendNativeMessage` → `background.js` → 宿主 `BrowserVideoBridge` →
  纯数据 `WebVideoReport` → `WebVideoOffer`；
- **为什么必须靠扩展**：GeckoView 136 的 `GeckoSession.MediaDelegate` 只有 `onRecordingStatusChanged`，
  没有 `onMediaAdd`。等引擎回调是等不到的。

### 6.2 能不能接管（纯函数，JVM 可断言）

`WebVideoOffer.takeover` 四类拒绝 + 一类支持：

| 判定 | 形态 | 给用户的说法 |
| --- | --- | --- |
| `SUPPORTED` | `http(s)://` / `file://` / `content://` | —— 显示三个投影按钮 |
| `BLOB_SOURCE` | `blob:`（页面用 MSE 拼接，多数流媒体站的常规形态） | 网页自行拼接，无法交给空间播放器；可在页面里正常观看 |
| `NO_SOURCE` | 没有 `currentSrc` | 没拿到地址 |
| `INLINE_DATA` | `data:` | 平台播放器收不了 |
| `UNKNOWN_SCHEME` | 其它 scheme | 打不开 |

- 纯音频（`hasVideoTrack=false`）不给投影入口；宽高比未知退回 16:9。
- 浮层按钮只在视频**足够大**（视口 8% 以上）时贴出来，避免缩略图与 1 px 广告。
- 默认投影按地址猜（`180` / `360` / `sbs` / `lr` / `tb`）：**只做提示，不做门禁**。

### 6.3 接管后

`BrowserPlaybackRequest(url, projection, title)` 一路传回 `BrowserHostPage`，
切到 `PLAYER` 形态；若投影是 180° / 360°，由 `MediaStageTransition` 关 `UniverseStage`、
开 `MediaImmersiveStage`，一个 `CypressMediaPlayer` 同时喂窗口预览面与球面。

「← 返回浏览」回到**点视频的那一页**（`BrowserWindowOwner` 记着来源页与历史位置），
不重新加载、不丢状态。

## 7. 输入与指针

- 手指事件：`BrowserInputBridge` 把窗口里的触摸位置换算成纹理像素，转 `MotionEvent`（含滚动）。
- 手柄射线：由平台的指针光标统一画（`.cursor/rules/pointer-cursor.mdc`），本项目不另画。
- 平板上的嵌套输入（窗口里再点 Compose 控件）与网页输入互斥，由 `BrowserMode` 决定当前消费者。

### 7.1 交互形态（2026-12-07 重构）

三条规则都按"空间屏上手指会抖"来定，不按桌面 Web 的习惯：

| 规则 | 具体 | 数据来源 |
| --- | --- | --- |
| **三态反馈** | 可点区域必须有可见的**按下态**（常态 → 按下换底）。悬停态交给 Spatial UI 自带默认效果：平台不向应用提供注视 hover 细节（KB `pico-spatial-runtime/06` §4.4），**自定义悬停提亮未做** | `BrowserChrome.kt` 的 `collectIsPressedAsState` |
| **命中区 ≥ 32 dp** | 标签关闭按钮这类小图标的**可点范围**放大到 32 dp，视觉尺寸不变（画多大判多大由 `interactive-affordance.mdc` 管，这里是"判得比画的大"的允许例外） | `BrowserTabChip` |
| **影院模式** | `BrowserSnapshot.chromeVisible=false` 收起导航栏 + 标签行，只留网页；角落里留一个唤回小块（点击恢复）。调试读数 `media browser` 的 `导航=收起(影院)` | `BrowserSessionState.setChromeVisible`、`BrowserDebugHandle` 的 `theater` |

窗口形态的播放控制条（`MediaControlBar`）与沉浸态共用同一个纯状态机 `MediaBarState`，
只是时限不同：**播放中 3 s 无交互自动收起**（`MediaBarSpec.WINDOW_AUTO_HIDE_SECONDS`），
收起后右下角留 `MediaBarSummonChip` 作为唤回入口，点它 = 召唤；按下任一控制条按钮时 `keepAlive()` 重置倒计时。
**未接入**：窗口形态的"射线悬停保活 / 拖动进度条保活"（`tick()` 的 `pointerOnBar` / `draggingTrack`
在该调用点仍传 `false`）——窗口里的控制条是 2D Compose，拿不到平台 hover 细节；
沉浸态的保活由 `MediaImmersiveBarRig` 自己的射线命中提供，不受此限制。
也**不允许**"点视频画面任意处唤回"：那块画面是 3D 实体，2D 层收不到它的点击。


## 8. 调试通道

`media` 指令组（`debug/command/DebugCommandParser`）：

| 指令 | 作用 |
| --- | --- |
| `media open` | 打开浏览器窗口 |
| `media nav <url>` | 导航到地址（含 `http://10.0.2.2:...` 的内置测试服务） |
| `media browser` / `media home` / `media hub` | 切到网页 / 首页 / 流媒体播放页 |
| `media webplay <flat\|flat-sbs\|3d180\|360>` | 把当前探测到的网页视频按指定投影接管 |
| `media back` | 从沉浸播放返回浏览器 |
| `media pixels` | 读引擎合成结果的亮度统计（截图抓不到空间层时用它证明"页面真画出来了"） |
| `media status` | 一行状态（模式、地址、探测结果、投影、阶段、控制条显隐、导航栏是否收起） |
| `media source <url>` | 绕过网页直接把地址交给播放页（模拟器加载带 `<video>` 的页面会崩，见 BUG-0294） |
| `media theater on\|off` | 影院模式：收起 / 恢复导航栏与标签行 |

## 9. 模拟器验收过的形态（2026-12-07）

| 项 | 结论 |
| --- | --- |
| 打开窗口 + 首页 + 固定标签 | ✅ 截图与日志 |
| 载入带 `<video>` 的页面 | ✅ 扩展注入、`可接管=1 首条=…` |
| 接管到 360° / 180° 3D | ✅ `已建球面 顶点=2145 三角形=4096 半径=12.0m 半经度=90/180` |
| 返回浏览不重载 | ✅ `同一地址同一代，跳过重复加载（窗口重挂）` |
| 极简页直接出像素 | ✅ `平均亮度=147 亮格=149`（`green.html`） |

## 10. 模拟器特有约束

见 KB `pico-emulator/05-observed-limits.md` **C98**：模拟器 guest GL 编码器在 `glShaderSource`
的 GLSL 预处理里必崩。**必须**在 `GeckoRuntime.create` 之前把

```
gfx.webrender.software = true
gfx.webrender.software.opengl = false
webgl.disabled = true
```

写进 profile 的 `user.js`（`GeckoProfilePrefs`），让主进程不持有 GL 绘制路径。
这样崩溃只落在 `:gpu` 子进程、由 Gecko 重拉，宿主应用与页面加载不受影响。

## 11. 未做 / 边界

- 页面里的 WebGL / Canvas 3D 在模拟器上不可用（`webgl.disabled`），真机不受影响；
- `blob:` 源（MSE 流媒体站）不能接管，这是地址层的硬限制，不是待办；
- 视频浮层按钮的命中由扩展侧 DOM 负责，没有做"平台射线直接点网页坐标"的通用通道；
- 真机上的播放器 / 沉浸 / 网页渲染全部 `未验证`（需开发人员授权真机调试）。
