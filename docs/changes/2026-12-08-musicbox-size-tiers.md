# 修改报告：天体唱片缩略尺寸改为 11 档（1–6 cm），档位随唱片文件持久化

- 日期：2026-12-08
- 触发：开发人员反馈「当前感官效果较差」+ 新需求（2026-12-08 07:21 UTC，随后 07:25 UTC 补充）
- 影响面：设计 · 代码（`musicbox/body`、`musicbox/adapter`、`musicbox` 根、`debug/command`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 缩略唱片恒为 **1 cm** 直径 | 缩略唱片按**尺寸档位**取 1–6 cm（11 档，每档 +0.5 cm） | 开发人员 2026-12-08：「天体缩小时的尺寸改为最大直径 6cm……分为 11 个档位」 |
| 2 | 需求补充 | 档位只存在于运行时 | 档位写进**天体唱片文件**（`body.json` 的 `size` 段） | 开发人员 2026-12-08：「天体大小档位信息也需要保存在天体唱片文件内」 |
| 3 | 需求澄清 | （上一轮实现已按此做，但未写入文档） | 选中 / 放大 / 播放时**一律 20 cm**，与档位无关 | 开发人员 2026-12-08 07:25 UTC：「这里的档位是天体唱片缩小收起时的尺寸，选中放大/播放音乐时的尺寸依然按照需求设计20cm直径」 |
| 4 | 设计补充 | 无定档依据 | 半径可用 → 按 `log10(radiusKm)` 与 11 个锚点判档；半径非法 → 按 `fingerprint` 的 FNV-1a 64 哈希取模分档 | 开发人员 2026-12-08：「根据天文资料或者说生成天体的seed估算其质量或者体积的量级（如无资料，难以估算则使用随机数分档）」 |
| 5 | 调试入口 | `music info` 只打记账值 | 新增 `music sizes`：平台回读 `TransformComponent.scaleVector` 的实际直径 | 原则 2 判据需要「引擎里真的是这个尺寸」 |

## 2. 每条变更的展开

### 2.1 缩略直径 1 cm → 11 档 1–6 cm

- **原来的设计**（`docs/design/celestial-music-box.md` §9.1 原文）：
  「缩略 | **0.01 m** | 24 × 12 段贴图球 + 一圈淡自发光环」，`MusicBoxAssets.THUMBNAIL_DIAMETER_M = 0.010f`。
- **新的设计**：`D(tier) = 0.010 m + tier × 0.005 m`，`tier ∈ 0..10`。
  唯一判据 `BodySizeTier.displayDiameterM(focused, thumbnailDiameterM)`：
  收起按档位；选中 / 放大 / 播放恒 `0.200 m`。
- **为什么改**：1 cm 球在舱内几乎看不出是天体，"感官效果较差"；
  同时把真实天体的量级差带进视觉，木星一眼比月球大。
- **影响**：
  - `musicbox/body/BodySizeTier.kt`（新增，纯函数）；
  - `BodyDescriptor.size`（新字段，默认值由 `identity` 现算）；
  - `CollectedBody.size`（库内与唱片共用同一个 `estimate(...)`）；
  - `MusicBoxTurntableRig.applyRecordStates` 改走 `displayDiameterM`；
  - `MusicBoxSystem` 的 `OrbitRuntime` 增加 `thumbnailDiameterM`，`music info` 多打 `size=tierN/x.xcm`。
- **没覆盖的**：档位不参与命中半径放宽（`THUMBNAIL_HALO_RADIUS_M` 仍是固定 2 cm 光环），
  铃铛 / 球面 HUD 带按 20 cm 放大态设计，不受档位影响。

### 2.2 档位写进唱片文件

- **原来的设计**：`body.json` 只有 `identity / appearance / rings / model / bake` 五段（设计 §4.1）。
- **新的设计**：追加 `"size": { "tier": 5, "source": "radiusKm" }`。
  - 只存**档位**，不存直径：直径由档位派生，两处都存必然漂移；
  - 缺 `size` 段 = 旧档案，按 `identity.radiusKm` 现算（与新建天体同一条纯函数，不另写兜底）；
  - `tier` 越界**夹取**而不是拒绝整份档案（档位只影响缩略大小，最坏是大小不对；
    拒绝会让玩家"看不清一张能放的唱片"）。
- **为什么改**：唱片要能在玩家之间互相赠送（局域网联机预留），对方必须看到同一个大小。
- **影响**：`BodyDescriptorCodec`；`docs/design/celestial-music-box.md` §4.1 与 §9.1.1。
- **没覆盖的**：`manifest.json` 的清单层**不**重复档位 —— 它只是目录，档位的唯一真值是 `body.json`。

### 2.3 放大 20 cm 与档位解耦

- **原来的设计**：`FOCUS_DIAMETER_M = 0.200f` 与 `THUMBNAIL_DIAMETER_M = 0.010f` 并列两个常量。
- **新的设计**：`BodySizeTier.FOCUSED_DIAMETER_M = 0.200f` 是唯一真值，
  `MusicBoxAssets.FOCUS_DIAMETER_M` 引用它；判定收在 `displayDiameterM` 一处。
- **为什么改**：开发人员明确「档位只影响收起时」。分散写 `if` 会让"放大后按档位缩水"重新长出来。
- **影响**：`MusicBoxAssets`、`MusicBoxTurntableRig`；`MusicBoxSizeTierTest` 锁住"11 档放大都是 20 cm"。

### 2.4 定档算法

- **锚点**（半径 km）：0.5 / 5 / 50 / 300 / 1500 / 6371 / 25000 / 70000 / 150000 / 350000 / 700000，
  即在 `log10` 上大致等距 —— 真实天体在半径上极度聚集，等分会把地球与木星压进同一档。
- **判据**：取相邻锚点在 `log10` 上的中点，落在哪一半就是哪一档（等价于按体积立方根判）。
- **兜底**：`radiusKm <= 0` / NaN / ∞ → `tierFromSeed(seedOf(fingerprint))`。
  用**稳定哈希**而不是真随机：同一颗天体删除唱片后重新生成必须还是同一档，
  否则画面状态违反原则 2（"同一块东西"）。
- **为什么用半径不用质量**：档案里有 `radiusKm`，质量在本项目从未计算。
  体积 ∝ R³、质量 ∝ 密度 × R³，同一档内密度差最多一个数量级，**对方指数量级没有影响**。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/celestial-music-box.md` §4.1 | `body.json` 结构追加 `size` 段及解码规则 |
| `docs/design/celestial-music-box.md` §9.1 | 两种尺度的表：缩略改为「1–6 cm 按档位」，放大标注「与档位无关」 |
| `docs/design/celestial-music-box.md` §9.1.1（新增） | 11 档表、公式、定档依据、持久化位置、唯一判据 |
| `docs/design/celestial-music-box.md` §9.2 / §9.9 / §8.4 / §10 / §15 | 「缩回 1 cm」统一改成「缩回各自档位」；未决项改成「1–6 cm 可辨识度」 |
| `docs/changes/README.md` | 追加本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `MusicBoxSizeTierTest`（新增 10 例） | 11 档等差 1.0→6.0 cm；11 颗代表天体落预期档；半径单调；非法半径退回种子档；同种子同档且 1000 个种子覆盖全 11 档；放大恒 20 cm；收起夹在 1–6 cm | `JVM 已验证` |
| `MusicBoxBodyTest`（扩到 10 例） | `size` 段 JSON 往返相等；缺 `size` 段按半径现算得 tier 5 / 3.5 cm；`tier=99` 夹取到 10 且不拒绝整份档案 | `JVM 已验证` |
| `:app:testDebugUnitTest` | BUILD SUCCESSFUL；`MusicBox*` 5 个类 63 例 0 失败（Body 10 / Orbit 15 / Playback 13 / Record 15 / SizeTier 10）；`HostBudgetTest` 2 例通过 | `JVM 已验证` |
| 模拟器 `music demo` + `music sizes`（平台回读 `TransformComponent.scaleVector`） | 地球 3.50 cm / 火星 3.50 cm / 月球 3.00 cm / 木星 4.50 cm，与记账值逐条相等 | `模拟器已验证` |
| 模拟器 `music play` → `music sizes` | 播放中的故乡 **20.00 cm**，其余三颗保持 3.50 / 3.00 / 4.50 cm | `模拟器已验证` |
| 模拟器 `music stop` → `music sizes` | 故乡回到 3.50 cm（缩回自己的档位，不回到统一 1 cm） | `模拟器已验证` |

## 5. 未决问题

| 项 | 说明 |
| --- | --- |
| 1 cm 底档的舱内可辨识度 | 有 2 cm 光环兜底，但**未做真人可辨识验证**；若底档仍然看不见，加大光环或把底档抬高到 1.5 cm 需要开发人员决定 |
| 密度加权 | 若以后要按"质量量级"而不是半径定档，需要先有密度字段；当前方案已能满足"看起来分得出大小" |
| 唱片打包器 | `body.json` 的实际写出路径（唱片打包）尚未实现，本轮的持久化是"档案层已带 `size` 且可往返" |
