# 修改报告：栖杆缩到鸟的尺度 + 振翅声换真实录音并限 1 m 可闻

- 日期：2026-12-11
- 触发：负责人反馈（三条）：① 鸟的 STT 是否已集成（需要真机就暂缓）；② 鸟休息的横杆太大了，没有对应缩小；③ 飞行的嗡鸣声音量太大、应当靠近鸟 1 m 内才能听到、当前嗡鸣不像蜂鸟飞行声，要换更像的素材
- 影响面：设计（`design/hummingbird-companion.md` §6.1 / §10.2 / §14.1）· 资产（`props_perch_v1.glb`、`res/raw/sfx_bird_wing_hum.wav`）· 代码（`companion` 包的 `CompanionSpec` / `CompanionVoice` / `adapter/CompanionAudio` / `adapter/CompanionSystem`）· 工具（`tools/asset/extract_companion_props.py`、新增 `tools/asset/build_wing_hum.py`、`tools/asset/make_companion_sounds.py`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 资产尺寸 | 栖杆烘焙缩放 **0.5** ⇒ 0.148 × 0.186 × 0.562 m（杆长 = 鸟体长 4.3 倍） | 烘焙缩放 **0.175** ⇒ 0.052 × 0.065 × 0.197 m（杆长 ≈ 1.5 倍体长、杆顶 0.065 m） | 负责人「横杆太大了，没有对应缩小」 |
| 2 | 设计数值 | `PERCH_SIZE_M` / `PERCH_TOP_LOCAL_M` = 0.186 | `Vec3(0.052, 0.065, 0.197)` / `0.065` | 同上（尺寸是抓握壳与栖位的唯一来源） |
| 3 | 设计数值 | `PERCH_EDGE_MARGIN_M` = 0.10 m | **0.05 m** | 0.10 m 等于新杆长的半长，"小桌面永远放不下" |
| 4 | 声音素材 | `sfx_bird_wing_hum.wav` = 合成 96 Hz 谐波 + 7 Hz 颤音（1.8 s 级、听感像马达） | **真实蜂鸟振翅录音**（Freesound #101325 by Pooleside，CC BY 4.0）提调 ×3 + 无缝循环（1.8 s / 主频 266 Hz） | 负责人「当前的嗡鸣声不像蜂鸟飞行的声音，需要查找并替换更像的素材」 |
| 5 | 声音电平 | `WING_HUM_VOLUME = 0.35`，平台 `INVERSE_SQUARED` 衰减 | `0.16`，平台 `FIXED` 衰减 + **自算距离增益** | 负责人「音量太大」「靠近鸟 1 米内才能开始听到」 |
| 6 | 设计数值（新） | — | `WING_HUM_FULL_M = 0.45`、`WING_HUM_SILENT_M = 1.0`；`wingHumGain` / `wingHumVolume` | 同上（"1 m 外听不见"要写成可断言的纯函数） |
| 7 | 状态说明 | STT 未在文档里单独记状态 | `design/hummingbird-companion.md` §10.2 增一行：**未接、按指示暂缓**（文本端已通） | 负责人「如果需要真机，则暂缓」 |

## 2. 每条变更的展开

### 2.1 栖杆缩到鸟的尺度（#1–#3）

- **原来的设计**：`CompanionSpec.PERCH_SIZE_M = Vec3(0.148, 0.186, 0.562)`，来源是
  `tools/asset/extract_companion_props.py` 把展示场景的 `V3_LabPerch`（1.125 单位长）**按 0.5 缩放**后
  烘焙出的包围盒（`SOURCE.md` §9 原文"按 0.22（花）/ 0.5（栖杆）缩放"）。
- **为什么错**：0.5 是"看着像桌面摆件"随手定的，没有跟鸟的尺度对过。同一展示场景里鸟的
  bind pose 包围盒是 2.078 单位（喙→尾），鸟归到 0.132 m 时的缩放是 **0.0635**；也就是
  栖杆在原件里只有鸟体长的 0.54 倍（1.125 / 2.078），而 0.5 的烘焙缩放把它放大成了 **4.3 倍**。
- **新的设计**：烘焙缩放 **0.175**（≈ 2.75 × 0.0635）：杆长 0.197 m、杆高 0.065 m、杆宽 0.052 m。
  这是一个取舍 —— 完全按原件的 0.54 倍体长（≈ 0.071 m）会小到抓不住、也看不出是个"栖架"，
  所以放大到 1.5 倍体长，仍在同一量级。
- **连带改的**：`PERCH_TOP_LOCAL_M`（栖位高度）0.186 → **0.065**、`PERCH_SIZE_M`（抓握壳半尺寸的来源）、
  `PERCH_EDGE_MARGIN_M` 0.10 → 0.05。**没有改**：花（负责人未提，0.210 × 0.319 × 0.184 保持原样）、
  抓握语义（栖杆仍是自锁定 3 s，花仍是即时）、`PerchRig` 的运行期变换（尺寸全部烘焙在 GLB 里）。
- **影响**：`CompanionPropShapesTest` 的硬编码半长断言 0.281 → 0.0985（同时说明它是尺度守卫）。

### 2.2 振翅声换素材（#4）

- **原来的设计**：`make_companion_sounds.py` 里合成 —— 96 Hz 基频 + 5 个谐波，叠 7 Hz 颤音与一点
  噪声层。理由写在脚本里是"零许可 + 可无缝循环 + 可控长度"。
- **为什么改**：只有 6 个谐波、几乎无 300 Hz 以上成分，听感是"低转速马达"，不是翅膜振动的
  "嗡嗡"。这是**素材档位不够**，不是参数问题（压低音量只会变成"小声的马达"）。
- **新的设计**：按 `asset-sourcing.mdc` 第 2 档检索可商用素材，取 Freesound #101325
  `hummer02b.wav`（Pooleside，**CC BY 4.0**，鸟在离麦 2 英尺处悬停采蜜）。加工链固化成
  `tools/asset/build_wing_hum.py`：取 45.0–51.0 s → 30 Hz 高通 → 重采样 ×3 提调 → 0.2 s 等功率
  交叉淡化 → 归一峰值 0.5。体检：主频 266 Hz、接缝跳变 0.008、调幅深度 0.72、100–300 Hz 占 0.91。
- **为什么提调 ×3**：录音基频约 37 Hz，头显小喇叭放不出来；×3 后基频 111 Hz、二次谐波 222 Hz，
  谐波关系仍是真实的，同时落在能重放的频段。
- **许可**：CC BY 4.0 要求署名 —— 署名文案已写进 `app/src/main/assets/companion/SOURCE.md` §10，
  与 §8.1 的鸟模型署名一起在"关于"页落地（**尚未落地，见 §5 未决 1**）。
- **影响**：`make_companion_sounds.py` 删掉 `wing_hum()` 与它在 `SOUNDS` 里的登记（否则有人跑一次
  脚本就会把新素材盖回合成声），脚本头注释写明改由谁产出。

### 2.3 振翅声电平与 1 m 可闻（#5–#6）

- **原来的设计**：`WING_HUM_VOLUME = 0.35`，音源组件的 `distanceAttenuationMode = INVERSE_SQUARED`，
  `soundRadiusLevel = 0.45`，注释写"鸟离开两三米就基本听不见（未真机验证）"。
- **为什么改**：① 0.35 太响；② `INVERSE_SQUARED` 与 `soundRadiusLevel` 的**曲线语义都没有官方文档**
  （`docs/knowledge-base/pico-emulator/06-api-surface.md` 明写"未核实"），所以"1 m 外听不见"这条
  需求**没法用平台参数表达**，也没法断言。
- **新的设计**：
  - 两个音源都用 `FIXED`（平台不做距离衰减）；
  - 振翅声的电平每帧由 `CompanionVoice.wingHumVolume(耳到鸟背距离)` 写给播放器：
    `0.45 m` 内满量程、`1.0 m` 处为 0，中间 smoothstep（两端斜率为 0，进出 1 m 不会"啪"一下）；
  - 音量写到 0 时**不停播放器**（stop/play 会有咔哒），真正的开关仍是"在不在飞"；
  - 音量写入门限 0.01（鸟悬停时音量不变，不必每帧写一次）。
- **影响**：`CompanionAudio.advance(headM, backM, humVolume)` 新增第三个参数；音源组件的 `volume`
  改为 1.0（电平完全由播放器侧决定，避免"组件音量 × 播放器音量"的语义不确定）。

### 2.4 STT 状态（#7，仅记录，不改代码）

- **现状**：文本这一端是通的 —— `CompanionCommand` 从"STT 最终文本 / 调试注入 / AI 回执"三条来源
  解析指令，模拟器 `bird say 啾啾，过来` 能走完全部指令；缺的是**把麦克风语音变成文本**那一段。
- **为什么暂缓**：平台 STT（`com.pico.platformservice.speechtotext`）要实时麦克风与系统语音服务，
  模拟器给不了，只能真机；负责人明确"如果需要真机，则暂缓"。
- **接进来要做什么**：新增一个文本生产者（STT 适配层）把最终文本喂给 `CompanionCommand.parseIntent`，
  领域层一行不改。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/hummingbird-companion.md` | 新增 **§6.1**（脚本驱动的两类环境声：挂点 / 触发 / 可闻范围 / 电平 / 素材 + 两条实现口径）；§10.2 增 STT 行；§14.1 表里栖杆尺寸与留白改成新值 |
| `app/src/main/assets/companion/SOURCE.md` | §9 包围盒与缩放说明改成 0.175；新增 **§10** 振翅声的来源、许可、加工链、体检读数 |
| `docs/changes/README.md` | 本报告一行索引 |
| `docs/index/` | 新增文件 `tools/asset/build_wing_hum.py`、新符号 `CompanionVoice.wingHumGain` / `wingHumVolume`（见本轮索引结账） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/asset/extract_companion_props.py` + 包围盒直读 | 栖杆 0.0515 × 0.0652 × 0.1969 m、底面 `y=0`；花仍是 0.2099 × 0.3193 × 0.1843（未被牵连） | 模拟器已验证（数值） |
| `python tools/asset/build_wing_hum.py --check` | 1.8 s / 主频 266 Hz / 接缝 0.008 / 调幅 0.72 / 100–300 Hz 占 0.91 | 数值已验证（**听感未验证**，见 §5） |
| `:app:testDebugUnitTest --tests "com.spacetraveler.companion.*"` | 全绿（含新增 3 例距离门控锁 + 悬停距离锁） | JVM 已验证 |
| 模拟器实机观感（栖杆大小 / 鸟落上去的比例） | 见下"取证" | 待补 |

## 5. 未决 / 没覆盖的

1. **署名还没进应用**：鸟模型（§8.1）与振翅录音（§10）都是 CC BY 4.0，"关于"页至今没有 —— 打包
   前必须补，否则不满足许可条款。
2. **音色有没有变"像蜂鸟"只能人耳拍板**：AI 不得以解码 / 试听作为验收依据，本报告只给了来源与
   频谱读数（基频 / 谐波 / 调幅深度）。若人耳仍嫌不像，下一个候选是 Freesound #852879（48 kHz 24 bit
   原始录音）或把 `PITCH_FACTOR` 调大。
3. **`soundRadiusLevel = 0.2` 的语义仍未核实**：它不再承担距离衰减，只影响平台把声源画多大，
   真机上若有异常（例如变成 0 就听不见）优先怀疑它。
4. **花没有一起缩小**：负责人只提了横杆；花 0.319 m 相对 0.132 m 的鸟同样偏大，若也要缩，改
   `extract_companion_props.py` 里花的 `scale = 0.22` 与 `FLOWER_SIZE_M` 即可（连带 `FLOWER_HEAD_LOCAL_M`）。
