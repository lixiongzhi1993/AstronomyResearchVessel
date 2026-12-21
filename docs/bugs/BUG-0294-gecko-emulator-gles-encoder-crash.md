# BUG-0294：打开带 `<video>` 的网页就崩 `gfxstream_glcpp_preprocess`（模拟器 GL 编码器）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-07 |
| 最后更新 | 2026-12-21 |
| 状态 | 观察中。主进程保留，部分含视频的页面会使 `:gpu` 进程崩溃，由 Gecko 重拉。 |
| 复现次数 | 3 轮（同一轮可多次复现） |
| 影响模块 | `browser`（只发生在本项目的 Gecko 内嵌浏览器；本项目的其它 Stage 不受影响） |
| 回归锁 | 无 JVM 锁（崩溃在模拟器 GL 编码器，JVM 表达不了）；复测判据见 §6 |
| 相关文档 | `docs/changes/2026-12-07-multimedia-browser.md`、`docs/design/multimedia-browser.md`、[`docs/knowledge-base/pico-emulator/05-observed-limits.md`](../../knowledge-base/pico-emulator/05-observed-limits.md) |

## 1. 现象

| 关键词 | 说明 |
| --- | --- |
| `Fatal signal 11`, `SIGSEGV`, `SEGV_ACCERR` | 崩溃形态 |
| `libGLESv2_enc.so`, `gfxstream_glcpp_preprocess`, `GL2Encoder::s_glShaderSource` | 崩溃点（模拟器 guest 侧 GL 编码器） |
| `Renderer` 线程, `com.spacetraveler:gpu`, `Process … has died` | 崩的是哪个进程、哪条线程 |
| 浏览器闪退, 打开视频网页就退, 页面加载到一半没了 | 用户能感受到的形态 |

**可观察的行为**：

- 在浏览器窗口里加载任意带 `<video>` 的页面（含内置测试页 `assets/browser/testpage.html`），
  Gecko 开始合成 / 上传视频帧时，进程收到 `SIGSEGV`；
- 崩溃栈固定：`#00 gfxstream_glcpp_preprocess+47` ← `#01 GL2Encoder::s_glShaderSource+2509`
  ← `#02 libhoudini.so`（ARM 代码经 Houdini 调 guest GLES，再由 gfxstream 转宿主）；
- 未做规避时**主进程**（`com.spacetraveler`）被打死，浏览器窗口所在的 Stage 一起没了。

**不成立的行为**（排除误解）：

- 不是 Gecko 自身的算法错误：同一 GeckoView 版本在真机 GPU 上不会走这条路径；
- 不是页面内容的问题：换成只有 `<video>` 标签、无脚本的最小页面同样必现；
- 不是内存不足（无 `LowMemory` / OOM 日志），也不是 Java 异常（无 `FATAL EXCEPTION`）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（x86_64 guest + ARM Houdini + gfxstream GL 转发到宿主 RTX 4060） |
| 前置 | 打开浏览器窗口，Gecko 已就绪 |
| 步骤 | 1. `media open` → 2. `media nav http://10.0.2.2:8123/testpage.html`（带 `<video>`）→ 3. 等页面加载 |
| 触发概率 | 必现（每次加载带视频的页面一次） |

## 3. 根因

**一句话**：模拟器的 guest GL 编码器（gfxstream）在 `glShaderSource` 的 GLSL 预处理里越界读写，
而 Gecko 只要走 GL 合成 / 视频帧上传就会调到它 —— 与本项目代码无关。

- 根因 A（模拟器侧，`/vendor/lib64/libGLESv2_enc.so`）：
  `gfxstream_glcpp_preprocess` 读取着色器源码时越界（`SEGV_ACCERR`），
  这是模拟器图形栈的缺陷，guest 侧无法修。
- 根因 B（Gecko 侧，进程拓扑）：
  WebRender / 视频帧上传走 GL 时，**主进程**也会调用 `glShaderSource` ⇒ 崩溃直接把宿主应用打死。
  改成软件 WebRender 后，主进程不再持有 GL 绘制路径，崩溃被限制在 `:gpu` 辅助进程里，
  Gecko 会重拉该进程，页面加载继续。

**为什么以前没发现**：项目此前没有任何组件把网页引擎嵌进来，GL 编码器只在
"大段着色器源码 + Houdini" 这个组合下才暴露。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 在 `GeckoRuntime.create` **之前**写 profile 的 `user.js`：`gfx.webrender.software=true`、`gfx.webrender.software.opengl=false`、`webgl.disabled=true`；首次安装时自建 `profiles.ini` 指到固定目录，保证第一次启动就生效 | `browser/adapter/GeckoProfilePrefs.kt` · `browser/adapter/BrowserEngineHost.kt` |

**不变式**（修复后必须一直成立）：

> 在模拟器上连续加载 3 次带 `<video>` 的页面，`pidof com.spacetraveler` 不变，
> logcat 里 `Fatal signal` 的 `pid` 只出现在 `:gpu` 子进程、不出现在主进程。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器：连续 3 次 `media nav` 到带视频页面 | 三次 `browser nav` 全部回执成功，主进程 pid 2045 全程不变；`:gpu` 进程崩 2 次后由 Gecko 重拉（新 pid 3178 在场） | `模拟器已验证` |
| 模拟器：确认 `user.js` 真被读到 | 用自建 `ua.html`（读 `navigator.userAgent`）验证 profile 级偏好生效（`UA=override-ok`） | `模拟器已验证` |
| 模拟器：试关媒体 GPU 解码 | `media.gpu-process-decoder=false` + `media.hardware-video-decoding.enabled=false` **不能**减少崩溃，已回退不设 | `模拟器已验证` |

**未验证的部分**：

- 真机：真机 GPU 驱动不存在这条编码器缺陷，`GeckoProfilePrefs` 只在 x86 模拟器上生效，真机行为 `未验证`；
- `:gpu` 进程反复重拉对长时播放的影响（是否丢帧 / 音画不同步）`未验证`。

## 6. 复测清单（每次编译后）

人工 / 日志判据（无法 JVM 化）：

```powershell
.\tools\debug\send-command.ps1 "media open"
.\tools\debug\send-command.ps1 "media nav http://10.0.2.2:8123/testpage.html"   # 连跑 3 次
adb -s emulator-5554 shell pidof com.spacetraveler
adb -s emulator-5554 logcat -d | Select-String "Fatal signal", "has died"
```

- 主进程 pid 三次读取必须一致；
- `Fatal signal` 行的 `pid` 必须对应进程名里带 `:gpu`，不得是 `com.spacetraveler` 本体。

## 7. 踩坑教训

1. **"模拟器有 GPU" 不等于 "GL 路径可用"**：硬件在场，但 guest 的 GL 编码器有缺陷；
   凡是"能不能走 GL"的判断，都要以模拟器实测为准。
2. **进程拓扑是资源**：Gecko 把 WR / 视频解码放进 `:gpu` 子进程，等于给崩溃加了一层隔离；
   宿主应用是否存活，取决于主进程有没有 GL 绘制路径，而不是"有没有崩过"。
3. **启动期偏好只能走 profile**：`GeckoView:SetDefaultPrefs` 在 Gecko 起来之后才生效，
   `gfx.*` 早已读过；`GeckoRuntimeSettings` 没有任意偏好入口，`user.js` 是唯一时机。

**如果只能留一句**：模拟器上的网页引擎崩溃，先看崩溃的是**哪个进程**——`:gpu` 崩是噪音，主进程崩才是事故。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-07 | 模拟器 | 加载带 `<video>` 的页面 | —（首次） | — |
| 2 | 2026-12-21 | QA101Perf，上轮 v1.0.1 | 含视频页面 | 模拟器编码器同栈 | 首次与文字页对照后均复现，PID 28682、32311。见[签名包与辅助包报告](../testing/v1.0.1/report.md)。 |
| 3 | 2026-12-21 | QA101Perf，修复分支 | 两种关键帧间隔的本地视频网页 | 模拟器编码器同栈 | 两个 Perf 构建共 3 次，PID 6619、8202、12955。最终包原片网页没有重现，短间隔片网页重现。本地直放两片未重现，主进程可回舱。见[专项复测](../testing/v1.0.1-followup/README.md)。 |

## 9. 未决 / 边界

- `:gpu` 进程在部分视频页面加载时仍会崩溃。先隔离驱动与设备差异，保留现有渲染路径。改用页面位图流会影响滚动与视频性能，待审核。
- 本记录只覆盖模拟器；真机请在 `real-device-debug` 授权后复测并回填「真机已验证」。

## 10. 2026-12-21 · 分离预载和网页恢复

[对照矩阵](../testing/v1.0.1-render/browser.csv)及[专项报告](../testing/v1.0.1-render/README.md)。webB 的显式预载页在同进程和独立冷启各触发一次 GPU 子进程 SIGSEGV，主进程仍可接管播放。延迟 x86 模拟器未播放 MP4 直链的显式 metadata 预载后，webC、webLast、webDiag 三轮未见相同信号。webC 有一次内容进程回收，返回网页失败。webLast、webDiag 均可完成三次接管和返回。保留原渲染后端，未覆盖任意网站及头显。

webFinal 有两次独立的 GeckoRuntime 冷启失败，窗口未创建，相关页面不能计作通过。已在初始化失败处补记完整异常栈。继续跟踪，不能用主进程存活、页面进度或未实际打开网页的运行判定修复。

补充复验见[冷启记录](../testing/v1.0.1-render/gecko-cold.csv)。独立冷启第三次复现，GeckoView 136 在已恢复前台时注册监听，立即调用 onResume，Gecko 线程的 Handler 仍为空。试过 Application 内提前创建，遇到原生 SIGABRT 后撤回。最终在 LaunchActivity 的 super.onCreate 返回后创建共享运行时。8 次冷启均就绪，另有两次正常进舱和 webCheck 的三次接管及返回成功。一例网页需重新挂接。此项不作为解决 GPU 崩溃的证据。
