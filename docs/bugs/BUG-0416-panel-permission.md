# BUG-0416 · 平板的本机视频权限按钮无响应

从多媒体浏览器进入本机视频，未授权时点击允许读取视频。空间面板的 Activity 可能是 SDK 的 SpatialStubActivity，旧代码找不到 LaunchActivity，按钮无法唤起系统请求。

LaunchActivity 只在前台保留弱引用，暂停即按实例清理。只有用户主动从面板请求时才可转交前台宿主，沿用原权限队列和结果回调。保留宿主生命周期检查，自动请求不通过该回退路径。

2026-12-20 在 QA100Perf 验证。系统对话框显示 AstronomyResearchVessel，请求 READ_MEDIA_VIDEO 一次。选择不允许后，日志显示 denied、retry=false、handler=true。没有授予媒体权限，未测试已授权的视频播放。
