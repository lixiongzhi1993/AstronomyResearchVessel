# 修改报告 · 地球示例唱片随 APK 交付

- 日期为 2026-12-16。
- 开发人员要求将已筛选的音乐做成一张地球唱片，地球默认已收藏。已有地球时跳过，删除后不补回。
- 影响天体唱片的初始收藏、容器读取、Gradle 打包和素材署名。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 收藏 | 需要在天体附近收藏并自行制片 | 没有地球的收藏库加入地球和示例唱片 | 默认收藏及旧库保护要求 |
| 2 | 打包 | 只有玩家生成的本机文件 | 各 APK 包含一张自包含的地球唱片，附许可说明 | 10 首原曲随包交付要求 |
| 3 | Release 构建 | R8 报告 SMB 依赖缺失异常类型 | 只对 `java.rmi.UnmarshalException` 放行 | 开发人员确认采用 R8 的单类建议，保留运行时风险记录 |

## 2. 变更细节

### 2.1 初始收藏

[原设计 §3 和 §5.4](../design/celestial-music-box.md)规定附近收藏和每天体至多一张在册唱片。为适配后续从近地轨道开始的体验，首次读取收藏库时直接使用太阳系地球的身份。来源为 `Sol`、`地球`，种子 721619，半径 6371 km，缩略档位 5。

`MusicBoxPanelAdapter` 通过 `MusicBoxSystem.bodies()` 读取列表，打开平板即可触发装载。按指纹和原始来源查重，玩家备注不参与。已有地球的库保留原状。删除操作仍只摘下唱片，地球配方保留，之后可以自行制片。损坏的库文件不触发预设写入。本次不改开场、出生位置、自动播放或唱片机轨道。

### 2.2 构建和读取

[原设计 §5](../design/celestial-music-box.md#5-天体唱片文件格式)已有 JPEG 封面、曲目、清单和校验。新增 `generate<Variant>EarthRecord`，由 [BuildEarthRecord.java](../../tools/musicbox/BuildEarthRecord.java) 调用该变体的天体配方、封面投影、`RecordLayout` 和 `RecordImportGuard`。只读取[曲目表](../../tools/musicbox/earth-tracks.tsv)中的 10 份 MP3。时长来自完整解码的样本数，SHA-256 对应原始文件。作者和曲名随清单显示，完整许可说明同时写入容器的 `credits.md` 与 APK 的 `assets/musicbox/SOURCE.md`。

`RecordInput` 供本机文件和 APK 资源共用。首次读取不复制整张唱片。上轨后按原有流程写音轨缓存，10 首共 114,185,985 字节。播放模式单独保存在应用私有偏好中，删除预设同步清除。未修改飞行音效、中央天体音乐或外部导入流程。

### 2.3 Release 的 SMB 依赖

首次构建的 `missing_rules.txt` 只建议增加 `-dontwarn java.rmi.UnmarshalException`。按开发人员确认，在 [app/proguard-rules.pro](../../app/proguard-rules.pro) 中仅追加这一条。未关闭 R8，未扩大忽略范围，未修改 SMB 代码。详见 [BUG-0396](../bugs/BUG-0396-smb-release-r8.md)。

## 3. 文档同步

| 文档 | 内容 |
| --- | --- |
| [天体唱片设计 §5.6](../design/celestial-music-box.md#56-随包的地球示例唱片) | 默认收藏、跳过和删除规则、只读资源 |
| [飞行音频 §1](../design/flight-audio.md) | 预设只由天体唱片机播放 |
| [项目说明 §7](../../README.md#7-目录结构) | 构建入口和署名链接 |
| [音乐来源](../musics/SOURCE.md)和[随包许可说明](../../app/src/main/assets/musicbox/SOURCE.md) | 曲序、作者、发布页和许可 |

## 4. 验证

全量 JVM 单测共 7,082 项，7,081 项通过，0 项失败。默认跳过的 1 项为地表单帧光栅化性能测试。天体唱片相关 182 项全部通过，其中 3 项覆盖原曲和署名回读、已有地球识别、流式偏移读取。并行开发期间使用独立输出目录，测试编译时临时将 JVM 栈设为 8 MiB。交付包均使用标准包名 `com.spacetraveler`。Debug 已通过 APK v2 签名校验，Release 按要求保持未签名。模拟器验证使用独立测试包名，未覆盖原有存档。

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 独立测试包从空库启动 | 平板行数据只有一颗地球，10 首，折返循环，未播放。首次加载无唱片副本和音轨缓存 | 模拟器已验证 |
| 从 APK 回读并解包 | 10 首均被 Android MediaExtractor 识别为 MPEG 音频，MediaPlayer 静音起播后逐首确认进度前进 | 模拟器已验证 |
| 改名、切换模式并重启，再删除并立即退出 | 首次复测发现异步清理的模式残留。改为同步写入后再次验证，改名保留、模式清除、缓存清除、地球无唱片 | 模拟器已验证 |
| 在同一地球上用单曲重新制片、重新启动 | 自制唱片和随机模式保留，解包音轨和测试输入逐字节一致，预设未补回 | 模拟器已验证 |
| 从 Release、Debug 和独立测试包回读唱片 | 三包唱片及独立文件的 SHA-256 均为 `c914bab7d830751a14b540be2874a3adc1a920d8859d321d953eb290185f8553`，文件长 114,767,157 字节，10 首时长合计 2,978,847 ms。每首与原文件逐一比对哈希通过，署名完整 | 构建产物已验证 |
| 未签名 Release | `:editor-asset:verifyBundle :app:assembleRelease` 通过。APK 长 592,414,865 字节，SHA-256 为 `3db21a34ca994275c604bf1ca3b285678e949ec3b11d2761ab848f5c299dc742`。已核对 ZIP 的 CRC、单份未压缩唱片及签名缺失状态 | 构建产物已验证 |
| 空间材质 | 试构建跳过 `spatial_pack_task` 时漏掉产品材质，已弃用该包。最终构建执行完整打包，解包比对 `editor-asset.bundle` 与当次生成文件完全一致，无调试用 `ladder-asset.bundle` | 构建产物已验证 |
| 头显手势、空间音频听感和响度 | 未做真机测试。静音起播只验证解码与进度 | 未验证 |

## 5. 未决问题

默认收藏和打包策略已确认。近地轨道开场属于后续场景需求，本次仅完成地球收藏和示例唱片。

SMB 共享枚举依赖 `com.rapid7.client:dcerpc:0.12.13`。当服务端响应在返回码后还有多余字节时，`RequestResponse.unmarshal` 会尝试创建 Android 缺少的 `java.rmi.UnmarshalException`。单类规则只影响 R8 诊断，运行时仍可能产生 `NoClassDefFoundError` 并导致共享列表读取失败。未连接 SMB 服务器验证，后续替换或升级依赖时应复核并尝试移除该规则。
