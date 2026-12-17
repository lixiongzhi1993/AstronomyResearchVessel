# PICO Unity Release

先区分普通本地 Release 与 Vibe Lab。只有面向 Vibe Lab 才执行其专用预编译、导出与签名约定。不要运行天文科考船的调试指令或套用它的 R8、材质键、GPU 属性和测试数量。

## 工程基线

- 从 ProjectSettings/ProjectVersion.txt、Packages/manifest.json、锁文件、Android Build Profile、启用场景、自定义构建菜单与回调读取配置。备份 Assets、Packages 和 ProjectSettings，记录 Unity 自动写回。使用项目匹配的 Editor 和 Android 工具链，保留 PICO XR、Unity OpenXR 或 PICO Spatial 的实际 Loader、入口、SDK 和图形 API。
- 确认正式包名、版本递增、主场景及启动顺序。常规 Release 关闭 Development Build、Script Debugging、Autoconnect Profiler 和 Deep Profiling。特殊交付按选定配置构建，提交平台前另核对渠道要求。用 Android 实际配置生成 Addressables、AssetBundle 与 StreamingAssets。直接导出有可能绕过项目菜单，核对 catalog、哈希、大小写、远程地址、断网首启和资源依赖。
- 分别检查条件编译、IL2CPP AOT、反射、泛型、序列化、JNI、R8 与 Shader 变体裁剪。按证据定向保留类型或变体。检查运行时实际载入的 Quality 等级、渲染管线及 Renderer、XR 双眼、动态分辨率、注视点、Render Scale、MSAA、色彩空间、Mip、纹理压缩、灯光、阴影、反射和后处理。针对首次使用卡顿验证预热代价，不全量强制预热。

## Vibe Lab 专用

核对[中国大陆提交要求](https://developer.picoxr.com/document/distribute/pico-vibelab-requirements/)及当前官方 release-to-vibelab 插件中的 references/unity-android-export.md 和导出脚本。平台要求变化时以当前适用条款为准。以下是 2026-12 的检查基线。

1. Unity 6 或以上，6000.0 至少 6000.0.38f1。IL2CPP、仅 ARM64、targetSdk 35 或 36。Debug Symbols、Custom Keystore、AAB、Split APK 关闭。导出模板的 Release 可引用默认 debug 签名配置，Development Build 仍关闭。核实实际签名和调试标志。最终由平台签名。
2. 在工程外独立目录运行官方 Export-VibeLabAndroid 的预检和完整导出。云端输入为导出的 Android Gradle 仓库，技术栈 unity。按官方 Method B 核对 `:unityLibrary:buildIl2Cpp --rerun` 真执行，禁用任何 skipIl2CppBuild 属性。用 Unity 匹配的 Gradle 执行 `:launcher:assembleRelease`。
3. 在移除中间产物之前核验第一份 APK。按官方脚本保留 arm64-v8a/libil2cpp.so、处理 jni.srcDirs 和 IL2CPP 任务、清理 Il2CppOutputProject、生成 .vibelab-prebuilt.json。清理后第二次构建应显示 buildIl2Cpp SKIPPED，核对前后 APK 原生库名称、ABI 和各库 SHA-256。检查 ELF、ZIP 对齐和 16 KB 页警告。
4. 保留 gradle/ 和必要库模块。排除签名文件、凭据、local.properties、缓存与 APK。查漏掉的 .so 和大文件，单文件超过 100 MB 时排查，libil2cpp.so 超限联系平台。不要依赖 Git LFS 绕过。对最终待提交树的干净副本再次构建单一 APK，核对图标、Manifest、权限、实际签名和资源。保存本地验证产物到仓库外。

## 发布后全功能回归

依据启用场景、菜单、交互入口、需求和本次改动生成项目用例表。每个可用场景至少包含进入、核心互动、退出和再进入。覆盖新手引导、权限同意和拒绝、输入与追踪丢失、暂停恢复、存档、联网与断网、首次特效、远近材质、透明物体、双眼渲染、场景切换与持续运行。缺失功能注明不适用。只在沙盒测支付。

在支持该包 ABI 和 XR 模式的隔离 PICO 模拟器上安装最终文件，按主流程完成默认启动、逐项功能和画质性能对照。用普通用户能触发的流程验证，Unity EditMode、PlayMode、辅助包与 Profiler 数据另列。若模拟器仅支持另一 ABI 或缺少运行时能力，可用专用辅助包补充定位，明确原包的阻塞项，保留平台规定的提交 ABI。另列必须靠头显验证的项目。
