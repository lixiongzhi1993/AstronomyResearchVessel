# 修改报告 · 长关键帧视频的定位与续播

2026-12-26 的 v1.0.2 复验再次出现定位后进度倒退，涉及 `media` 的解码、窗口和沉浸显示。

## 1. 变更清单

| 项目 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- |
| 解码与定位 | CypressMediaPlayer 单参数定位 | Android MediaPlayer 指定 SEEK_CLOSEST | [BUG-0427](../bugs/BUG-0427-media-long-gop.md) |
| 空间画面 | VideoPlayerComponent 直接持有播放器 | 两个 VideoComponent 共用一个 SurfaceRenderTexture | [PICO 视频组件](https://developer.picoxr.com/document/spatial-sdk/use-video-component/) |

## 2. 设计与依据

原[播放器设计](../design/media-player-app.md)使用平台内置播放器。长间隔样片暂停定位到 4200 ms 时报告成功，实际续播一秒后只有约 1100 ms。冷启独立复测得到同样结果。

新实现按 [Android 精确定位接口](https://developer.android.com/reference/android/media/MediaPlayer#SEEK_CLOSEST)选择目标附近的实际帧。应用在主线程创建解码器、异步准备，按实例校验回调。保留片源选择、进度、音量、隐藏与关闭语义。暂停定位后读取解码器，续播时继续按实际进度刷新。拖动跳转可能需要额外解码，等待时间取决于关键帧分布。

`MediaVideoOutput` 让窗口与球面复用一个跨场景的视频输出。只切换投影时保留播放器和现有位置。更换片源或关闭时先移除场景材质引用，再释放解码器、Surface 和全局纹理。保留左右、上下和单目投影以及原有球面网格。

## 3. 文档同步

[媒体播放器](../design/media-player-app.md)更新了归属、回调、定位和关闭流程。[缺陷记录](../bugs/BUG-0427-media-long-gop.md)给出了长短间隔对照及单关键帧色标片的判定方法。

## 4. 验证

本机 JVM 状态机用例通过。模拟器按缺陷记录复测定位与画面。设备特有的解码格式、空间音效与双眼画质仍需头显确认。
