# 特殊天体上轨、带环唱片与表面贴图审查

2026-12-16 · 根据[开发人员本轮三项要求](../requirements/notes-2026-12-16.md#天体收藏特殊天体与星环)整理。涉及 `musicbox`、`tablet`、`store`、`star` 和 `surface/adapter`。旧设计引用以提交 `99a0560` 为准。

## 1. 变更清单

| 项 | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 收藏与交互 | 附近收藏排除了中心天体，手动上轨依赖唱片 | 中心天体与伴星可收藏。中子星、黑洞无唱片也可上轨，保持缩略尺寸 | 开发人员要求 1、2 |
| 2 | 星环 | 设计预留环带字段，模型只显示球体 | 收藏快照、唱片和封面保留星环 | 开发人员要求 2 |
| 3 | 贴图审查 | 4K 行星素材与致密天体表面的适用范围未分清 | 已查明白矮星和中子星的飞行与收藏图源，未更换 4K 生成算法 | 开发人员要求 3 |

## 2. 行为与依据

### 2.1 收藏与选片

旧设计 §3.1.1 的附近候选限于「行星与卫星」。[附近天体档案](../../app/src/main/java/com/spacetraveler/musicbox/adapter/NearbyCollectTarget.kt)和[商店收藏卡](../../app/src/main/java/com/spacetraveler/tablet/StoreHost.kt)现在使用相同的中心天体与伴星身份。普通恒星、白矮星、行星可制片，卫星沿用原有能力。

开发人员指出，中子星射流会挡住铃铛，黑洞透镜会干扰字和铃铛。收藏模型缩短射流，黑洞只画暗球和吸积盘。舷窗效果保持原样。选中这两类收藏时，平板右侧只有「特殊天体无法制作唱片」。握拳可以从全息位置拿出、换轨或收回，掐捏不改变焦点。

[制片判定](../../app/src/main/java/com/spacetraveler/musicbox/CollectRules.kt)按天体类别执行，改名无效。制片与挂接唱片时都检查资格，[导入校验](../../app/src/main/java/com/spacetraveler/musicbox/record/RecordImportGuard.kt)返回 `BAD_BODY`。[播放器](../../app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxSystem.kt)上轨时跳过这两类天体的音频会话，明确指定它们播放时直接拒绝，不会误播其他唱片。未覆盖外部文件导入界面及头显手势验收。

### 2.2 星环归档与显示

旧设计 §4.2 写明「`rings` 本轮只存不画」。开发人员要求可从收藏和唱片认出原来的有环天体。[收藏烘焙](../../app/src/main/java/com/spacetraveler/musicbox/adapter/BodySurfaceBaker.kt)读取外观包或内置环图，[环图采样](../../app/src/main/java/com/spacetraveler/musicbox/body/BodyRing.kt)保留颜色和透明度，[档案](../../app/src/main/java/com/spacetraveler/musicbox/record/RecordSurface.kt)携带环带几何及像素。[附属模型](../../app/src/main/java/com/spacetraveler/musicbox/adapter/BodyAttachment.kt)随球体缩放。旧档缺图时尝试从本机环图或配方补显示，不改原唱片。缺少可恢复素材的旧档无法保证还原原貌。

### 2.3 白矮星和中子星的 4K 审查

[离线工具](../../tools/planet-textures/README.md)处理行星素材。[中心天体表面](../../app/src/main/java/com/spacetraveler/universe/CenterBodySurface.kt)为白矮星和中子星选用 `SMOOTH_COMPACT`，颗粒强度和黑子覆盖率为零。飞行视向圆面默认由 [StarSurfaceDisc](../../app/src/main/java/com/spacetraveler/star/StarSurfaceDisc.kt)生成 512 × 512 图，近表面按观察位置采样。[收藏烘焙](../../app/src/main/java/com/spacetraveler/musicbox/body/StellarBake.kt)复用光谱颜色，两者使用 512 × 256 全球图。红矮星走普通恒星路径，矮行星走行星路径。用户要求审查，本次未新增 4K 素材或更改离线算法。

## 3. 文档同步

| 文档 | 更新 |
| --- | --- |
| [天体唱片设计](../design/celestial-music-box.md) | 收藏身份、制片资格、图源、档案兼容、选片及播放行为 |
| [商店设计 §4.2](../design/store.md#42-天体收藏卡结构图选天体页) | 中心点和伴星命中、收藏卡适用距离 |
| [ADR-0031 §2.6](../architecture/ADR-0031-celestial-music-box-module.md#26-收藏轨道与唱片的身份边界) | 收藏、轨道和音频文件分开标识的原因 |
| [唱片任务表](../requirements/tasks-2026-12-08-record-player.md) | C16、C17 记录实现证据，O1 更新入口，O9、O18 只保留未完成的验收 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 独立应用包 Debug 构建与 JVM 测试 | 该次构建 7081 项通过、0 失败、1 项需显式开启的性能测试跳过。`musicbox` 182 项全部通过，含特殊天体拒绝制片和导入、手势分配、环图回读与损坏数据拒绝 | 模拟器已验证 |
| 附近收藏与商店卡 | 黑洞系用附近入口收到主星，收藏卡收到中子星和白矮星伴星。太阳、白矮星和土星成功制片。中子星与黑洞的加曲和制片均被拒绝 | 模拟器已验证 |
| 平板截图、握拳搬移与 `music sizes` | 选中中子星后右侧仅有提示。黑洞和中子星上轨后直径各 1.50 cm，曲目数为零。指定选中特殊天体时焦点仍在土星 | 模拟器已验证 |
| 进程重启、重新召唤 | 土星、中子星、黑洞恢复到原先的 1、3、4 号轨道，分别绑定星环、射流和吸积盘 | 模拟器已验证 |
| 土星唱片解包和尺寸回读 | 封面可见星环。档案与唱片的 `ringArgb` 一致，直径由 4.50 cm 放大至 20.00 cm 再缩回，均绑定环模型 | 模拟器已验证 |
| 真实掐捏与立体遮挡 | `RecordPickTest` 已验证球心命中时的手势分配。模拟器合成捏合未稳定选中普通唱片，尚不能证明整条手势链路。模型绑定也不能代替双眼遮挡检查 | 未验证 |

## 5. 未决问题

- **O9** 需要在缩略和放大两种尺寸下确认前后环与球体遮挡正确。
- **O18** 需要用普通唱片作对照，在头显上确认掐捏中子星和黑洞时焦点、大小和铃铛不变，握拳仍能搬移。
