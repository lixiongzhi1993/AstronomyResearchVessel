# 光滑行星外观与舷窗复测 2026-12-15

最终模拟器 Debug APK 和本机包 SHA256 均为 8b62391e754fd924840327536d7ddc298e4c34f1d1ad37b5a23ca00e24e20dc3。包内 editor-asset.bundle 2344941 字节，ladder-asset.bundle 4832318 字节。定向 JVM 417 通过，Python 23 通过。取证见 artifacts/20261214-global。

- 最终进程 32503，普通 mesh-tracking 房间 11 墙 5 窗。last-jupiter / last-room / last-final 展示同一木星视角下 omni 开关往返。黄色轨道标记保留。普通房间可透过窗面看见天体，局部仍有家具和窗框，只代表此次布局。
- checked-earth-cap / global 为 23°N 10°E 两个高度，checked-mars-cap / global 为 12°S 70°W 两个高度。跨天体重访见 checked-*-return。last-south、last-uranus、last-neptune、last-haumea 为南侧土星、天王星、海王星、妊神星。旧截图与故障帧保留作对照，勿混用。详见 BUG-0393。
- 前一版进程 24431 使用谷神星测试 v1 极值 Seed 和独立倾斜环，见 clean-ceres、clean-saved-cap、final.log。测试目录已移出游戏读取路径。Python 生成缓存，游戏读取；未实现端内独立生成。
- verified-bindings.log 中模拟器单张球冠解码及创建纹理耗时约 16–17 秒。重访前一次 res 读到峰值 PSS 727 MB，包含其他游戏资源，无法单独推断显存。共享纹理由世界关闭时释放，尚无容量淘汰。真机离线未验。未修改 CDLOD 开关。
