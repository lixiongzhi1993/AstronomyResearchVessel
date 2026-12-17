# 0.8.1 发布候选包验证记录

2026-12-17，来源为开发人员的闪退与画质反馈、模拟器回放和 USB 真机日志。**结论为启动修复已验证，最终候选包全功能验收未完成。** 本文记录当时的文件，后续工作树有其他改动。发布流程见 [release 技能](../../.agents/skills/release/SKILL.md)。

## 启动与包体

本地核对的 0.8.0 与 0.8.1 Release 分别约 578.5 和 598.9 MiB。此前超过 800 MB 的文件是额外带 x86_64 的 Debug。两个原始 Release 均能在模拟器复现 GeckoView 初始化时的 `libxul.so` 崩溃，初版 0.8.1 连续复现 4 次。关闭 R8 的对照包能启动。保留 R8 并加入 [Gecko 保留规则](../../app/proguard-rules.pro) 后也能启动。证据支持 [BUG-0406](../bugs/BUG-0406-release-r8-geckoview-launcher-crash.md)，未发现包体减小导致启动崩溃的证据。

## 材质与真机验证

0.8.1 的 editor-asset.bundle 在材质索引中增加了 `Scenes/` 前缀。旧键在 Debug 和 Release 都会触发 `NO_ENTRY`。临时换入旧 bundle 的实验仅用于定位。已修正行星圆面、舷窗穹顶、房间遮挡、星系盘、地表和编辑器预览的引用。[材质检查器](../../tools/emulator/verify_material_paths.py) 检查实际 APK 的 bundle 存储方式和完整索引键。该候选包在 22 个索引项中命中全部 8 条产品引用。此检查需要单独运行。

两次覆盖安装保留应用数据。ARM64、versionCode 3、R8 开启、正式证书签名，第二次在独立输出目录重新编译，两次 APK 与第二次安装后 base.apk 的 SHA-256 均为 `45085B8010BF2A5FFE0C3652283C2FC9C88462B6FC3AF2796E41326ACBE5188F`。两次都临时选用 Lite，预热开始后还原属性。设备默认策略见 [ADR-0026 §12](../architecture/ADR-0026-external-planet-disc-via-surface-shader.md#12-行星材质按进程选择2026-12-17)。

| 北京时间 | 日志证据 | 能确认的范围 |
|---|---|---|
| 22:23:33 首轮 | 预热 20,308 ms，22:23:53.502 圆面接管，半角 42.23°，随后绑定反照率贴图 | 在该近景实际启用 Lite。至 22:28:28 应用和运行时进程未重启 |
| 22:40:21 重编后 | 预热 103 ms，目标半角 0.00°，远景贴片仍在绘制 | 仅证明预热和启动成功。没有在相同近景复验，不能据此推断首次编译变快 |

## 性能与覆盖范围

- **真机。** 22:25:16 和 22:25:31 两次帧体耗时 176、149 ms，分别有 171、143 ms 落在 `ST/galaxyDeparture`。点云完成后仍有网格创建与挂载，尚未分段确认开销。没有真机同场景前后对照，画质等效、Low 改善及 Full 长时间稳定性均未验证。
- **模拟器诊断包。** 已抽查全球图回退、Lite 接管、地球及木星外观和 HUD。地球约 33 秒窗口内 1,030 个回调间隔，1% Low 14.3、0.1% Low 12.0，超过 50 ms 有 21 次，超过 100 ms 为 0 次。口径见[帧调度 §13](../design/frame-scheduling.md#132-诊断包的滚动低帧读数)。这些数值只描述应用回调。
- **早期对照包。** 关闭 R8 的诊断副本执行 60 组主用例并分批补测，关键断言 44/46。E2 后出现纹理关闭中断与进程退出。F3 对准后补测锁定太阳，S03 超巡全停仍待复核。与[同日另一批 Debug 基线](emulator-1217/report.md)分开计数。
- **最终候选包。** 19 组定向单测共 127 项通过。未对该哈希执行完整的模拟器用户流程。新技能对历史记录的离线审计仅检查覆盖缺口，不能补足该项。

本机原始材料在 `.tmp/release081-check/` 下，含 `checks.csv`、`headset-lite.log`、`headset-lite-latest.log`、`litefinal/responses.jsonl` 与 `rebuild-usb-20261217-223306/`。这些临时文件不随文档分发。

## 跃迁放大真机测试包

2026-12-17 单独构建的 `artifacts/release/SpaceTraveler-v0.8.1-warp150-arm64-v8a.apk` 用于[星系与团的跃迁测试](../changes/2026-12-17-warp-150.md)。包名 `com.spacetraveler`，版本 0.8.1（3），ARM64，开启 R8，共 628,025,153 字节。签名证书与前一版真机测试包相同。

| 核对项 | 证据与结论 |
| --- | --- |
| 离线检查 | APK v3 签名、16 KiB 原生库对齐和 1,706 个条目的 CRC 通过。`editor-asset.bundle` 未压缩，8 条材质路径均在 22 项索引中命中。 |
| 真机覆盖安装 | 23:51:17 在 PICO B3110 上执行保留数据的覆盖安装，返回 `Success`。包管理器报告 `installed=true`，首次安装时间仍为 21:19:12。 |
| 安装后回读 | 本地 APK 与真机 `base.apk` 的 SHA-256 均为 `8c9d0a35615ab12e7b44b912ad9ffec15f3c8336be8a04408a25e5eb3b61b8d6`。 |

**待验范围。** 当时模拟器由其他会话占用，未在模拟器运行此包。上文早前版本的启动、画质和帧率结果仅适用于各自的包。本次已核对安装，尚未验证此包的冷启动、存档读取、实飞换天、双眼观感或性能。

## 2026-12-18 临时 Release 测试包

2026-12-18 单独构建的 `artifacts/release/SpaceTraveler-v0.8.1-1218-tmp-arm64-v8a.apk` 用于测试工作区当前改动（HUD-5 性能监测、行星光照、天体遮挡、星图搜索输入条）。基线 `f030195` 的脏工作区，包名 `com.spacetraveler`，版本 0.8.1（3），ARM64，开启 R8，共 628,062,017 字节，SHA-256 `653f3da40b791d2207016bdfb61fa6333ddf0be4a45c8238ee59b954969450b4`。签名证书与既有 Release 密钥一致（`CN=SpaceTraveler`，SHA-256 `fde22218…`）。

| 核对项 | 证据与结论 |
| --- | --- |
| 资源与构建 | `verify_bundle.py` 通过；`:app:assembleRelease` 成功。构建期间并行会话将 `ChartSearchIme.kt` 改名为 `ChartInputStrip.kt`，APK 编译于改名之前，映射类名为 `ChartSearchImeKt`。 |
| 全量单测 | 7221 项：1 失败、1 跳过。失败项 `SpatialInputRulesTest > 每块自绘可点面都按标准链路接入`，报 `星图搜索输入条：平台面板不需要自建可命中体积`：新登记的 `chart.input`（`SYSTEM_PANEL`）与已迁移的 `chart.hud` 同在 `starmap/immersive/adapter/`，该目录含 `setSurfaceInteractive(`。未修改源码。 |
| 离线检查 | v3 签名、`zipalign -c -P 16 4` 通过；1,706 个 ZIP 条目 CRC 通过；`editor-asset.bundle` 未压缩；22 项索引中 8 条材质路径命中。 |
| 模拟器 | **未测。** `emulator-5562` 当时由另一会话占用（前台 `com.spacetraveler.skyqa`），且只有单个 AVD，未抢占。 |

**待验范围。** 冷启动、存档读取、画质切换、航行、着陆、第二轮诊断回放与帧统计均未在本包执行。证据与映射在 `.tmp-release1218/`。
