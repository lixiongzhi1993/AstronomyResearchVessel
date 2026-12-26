# BUG-0416 · 平板的本机视频权限按钮无响应

从多媒体浏览器进入本机视频，未授权时点击允许读取视频。空间面板的 Activity 可能是 SDK 的 SpatialStubActivity，旧代码找不到 LaunchActivity，按钮无法唤起系统请求。

LaunchActivity 只在前台保留弱引用，暂停即按实例清理。只有用户主动从面板请求时才可转交前台宿主，沿用原权限队列和结果回调。保留宿主生命周期检查，自动请求不通过该回退路径。

2026-12-20 在 QA100Perf 验证。系统对话框显示 AstronomyResearchVessel，请求 READ_MEDIA_VIDEO 一次。选择不允许后，日志显示 denied、retry=false、handler=true。没有授予媒体权限，未测试已授权的视频播放。

## 2026-12-26 沉浸播放回舱后再次复现

从普通入口冷启后，平板可通过前台启动窗口请求视频权限。若先进入 180° 网页视频，系统切换 Stage 时会结束启动窗口。回舱后只剩 SDK 的空间面板，原来的转交路径没有接收者。诊断包连续两次查询系统窗口都只看见窗口管理，日志记录 `inactive host`。冷启重进后，在同一测试实例上能正常申请。见[回舱窗口栈](../../artifacts/rc102-stability-1226/diagnose4/perf/ui2-activities.txt)与[原始操作](../../artifacts/rc102-stability-1226/diagnose4/perf/ui2.out)。

### 修复与复测清单

- 启动窗口仍在前台时继续串行申请。没有启动窗口时，只接受用户在活跃面板点击的本机视频或音乐权限，核对权限名和请求码，拒绝与取消都不会自动重弹。手、眼、空间和语音的自动请求没有进入此路径。
- 当前面板通过 [AndroidX ActivityResultRegistry](https://developer.android.com/reference/androidx/activity/result/ActivityResultRegistry) 接收结果。重复点击同一请求只保留一份。结果送达或面板销毁时注销回调，避免旧面板占用申请入口。
- 每次变更权限逻辑后，分别测试冷启授权、冷启拒绝、首次沉浸播放后回舱再申请、重复点击、销毁页面，不要只依赖授权标志。JVM 的 `PermissionQueueTest` 只覆盖串行与去重。SDK 销毁原宿主和系统弹窗须在设备上验证。

模拟器已验证回舱授权成功路径。`inspect5` 的 WEB10 从网页进入沉浸，返回后在当前面板请求一次，授权回调 `handler=true`，选中本机样片并实际播完。保留[回舱弹窗](../../artifacts/rc102-stability-1226/diagnose5/perf/ui8Prompt-ui.json)和[执行记录](../../artifacts/rc102-stability-1226/diagnose5/perf/ui8.out)。真机待验。
