# 蜂鸟代理体：候选资产来源与加工记录

> 状态：**候选，未接线**（没有一行 Kotlin 加载它们）。选型结论见
> [`ADR-0033`](../../../docs/architecture/ADR-0033-hummingbird-companion.md) §2.1，
> 交互方案见 [`docs/design/hummingbird-companion.md`](../../../docs/design/hummingbird-companion.md)。
> 决定采用后再按 `model-generation` 技能第 7 步搬进 `app/src/main/assets/companion/`。

## 1. 许可（必须遵守）

| 项 | 值 |
| --- | --- |
| 原作品 | “Ruby Throated Hummingbird” by vinish.dev |
| 来源 | <https://vinish.dev/free-3d-models/parrots-and-tropical-birds> |
| 许可证 | **CC BY 4.0**（可商用，必须署名） |
| 署名文本（交付时必须出现在应用内「关于」或制作名单） | `"Ruby Throated Hummingbird" by vinish.dev (https://vinish.dev/free-3d-models/), CC BY 4.0` |
| 是否改过模型 | **是**：减面 + 贴图降采样（若最终采用，署名后补一句 `decimated`） |
| 获取日期 | 2026-12-08 |
| 文件内 `asset.copyright` | 已自带同一句署名（GLB JSON chunk 里可读到） |

## 2. 两个文件

| 文件 | 是什么 | 大小 | 面数 | 用途 |
| --- | --- | --- | --- | --- |
| `vinish_full.glb` | 原件，未改一个字节 | 2,320,960 B | 46,871 | 复现基准；重新加工只能从它出发 |
| `vinish_mid.glb` | **试做但未采用**（减面 0.20） | 1,121,460 B | 14,109 | 见 §6 的 A/B —— 14k 与 8.5k 画面**没有可测差别**，白花预算 |
| `vinish_final.glb` | 拟交付件（减面 0.055 + 贴图 1024） | 928,024 B | **8,513** | 拟交付件 |

派生命令（`@gltf-transform/cli@4.5.1`，可复现）：

```powershell
npx --yes "@gltf-transform/cli@4.5.1" simplify tools\asset\candidates\vinish_full.glb tools\asset\candidates\vinish_6k.glb --ratio 0.055 --error 0.003
npx --yes "@gltf-transform/cli@4.5.1" resize   tools\asset\candidates\vinish_6k.glb   tools\asset\candidates\vinish_final.glb --width 1024 --height 1024
```

`palette` 试过但**没有合并材质**（它只合并"无贴图的常数材质"，本件 7 个材质都带贴图）。
要真正降到 1 材质得自己做 UV 图集烘焙，**不在本轮范围**；7 个图元 = 7 个 draw call，
对一件主角道具可接受，但**属于对 ADR-0014「单材质」预算的偏离**，见 ADR-0033 §2.1。

## 3. 实测读数（2026-12-08，本机 Python + trimesh 解析）

| 项 | 读数 | 判据 |
| --- | --- | --- |
| 包围盒 | `0.1318 × 0.0522 × 0.0730 m` | 真实蜂鸟翼展 13 cm —— 与项目「米」单位天然对齐 |
| 底面 | `y = 0` | 可直接落地/落台面，不必补偏移 |
| 轴向 | Y 上，模型面朝 +Z | glTF 惯例 |
| 骨骼 | **52**（预算 ≤72 ✓） | 命名有语义：`Head` / `Neck1` / `Neck2` / `Jaw` / `Wing_Arm_L/R` / `Prim1..5` / `Sec1..5` / `Ter1..2` / `Tail_L1..R3` |
| 每顶点权重 | 4（`JOINTS_0` / `WEIGHTS_0`） | 平台只取 top4，正好 |
| 片段 | 6 个：`Idle 3.2 s` / `Walk 0.5 s` / `Peck 1.8 s` / `Call 1.6 s` / `Fly **0.1 s**` / `Glide 3.0 s` | `Fly` 0.1 s = 10 Hz 振翅，正好是蜂鸟 |
| `Call` 的通道 | 51 条**只有 rotation** | 同时动 `Jaw`（张嘴）与翅膀收拢 ⇒ 是「栖停说话」姿态，不是「飞行中说话」 |
| 材质 / 贴图 | 7 / 7 张 JPEG（合计 157,320 B） | **贴图本身就小**：`Plumage` 512²、`Feather` 256²、`Leg` 256²（GLTFLoader 读回实测）—— 这是"不够精致"的主要来源，`resize --width 1024` 只能降不能升，所以派生件仍是 512² |
| 每图元面数 | Plumage 15,007 / Feather 21,808 / Leg 5,296 / Eye_Dark 1,768 / Beak 1,224 / Claw 936 / Eyelid 832 | 减面把 46,871 砍到 8,513（**−82%**），羽毛轮廓是首当其冲的损失项 |
| 蒙皮是否保留 | `skins=1` / `joints=52` / 6 段动画全在 | 减面没破坏绑定与动画（逐项解析确认） |

## 4. 这件资产**没有**的东西（不要以为漏拷贝了）

| 缺什么 | 后果 | 方案 |
| --- | --- | --- |
| **金属度 / 粗糙度贴图**（7 个材质全部 `metallicRoughnessTexture` 为空，`metallic=0`） | 整只鸟一个粗糙度：`Plumage 0.75` / `Feather 0.62` ⇒ 只有漫反射，**没有羽毛该有的高光走向** | 自建 MR 贴图（羽毛 0.40–0.50、喙 0.20、眼 0.05），或换资产 |
| `sheen` / `iridescence` / 羽色 `clearcoat`（只有 `Beak` 与 `Eye_Dark` 带 `KHR_materials_clearcoat`） | 红喉（gorget）是**平涂红色**，没有结构色随角度变化 | glTF 侧可加 `KHR_materials_iridescence` / `sheen`；**PICO 引擎是否吃这两个扩展未验证** |
| 眼睑**骨**（眼睑网格有：`Eyelid` 图元 416 顶点 / 832 面，权重挂在 `Head` 上；但 52 关节里没有眼睑骨，也没有 morph target） | 眨眼只能靠"整体动眼睑网格"，没有可控自由度 | 见 ADR-0033 §2.2 D2c：先按"不可见"处理（13 cm 模型在 2 m 外，2 mm 眼睑 < 1 px）；真要做得加骨 + 重刷权重 |
| 单独的「转头」片段 | 悬停时不能只转头 | 见 ADR-0033 §2.2 D2b：烘焙 `FlyLookL/R/Down`（= `Fly` 全通道 + `Head` 四元数增量），脚本可做、**未实现** |
| 根运动（root motion） | 位移全在代码里积分 | 这正是我们要的：位置只由 `companion` 的运动学写（第一性原理 §四） |

## 5. 更高保真的替代候选（2026-12-08 新查到，未采用）

| 项 | 内容 |
| --- | --- |
| 作品 | **Hummingbird – Rigged, 6 Animations (Open Bill)** by Animal Animator |
| 来源 | <https://sketchfab.com/3d-models/hummingbird-rigged-6-animations-open-bill-d9b448ac1025485e843d54bebf35390a> |
| 许可 | **CC Attribution 4.0**（Sketchfab 官方 API 读到 `license.label=CC Attribution`、`license.url=creativecommons.org/licenses/by/4.0/`、`isDownloadable=true`） |
| 规格（API 读数） | **52,622 三角面** / 26,673 顶点 / **6 段动画** / 58 骨 / 2K PBR / 10.9 MB GLB |
| 制作方式 | 真实**摄影测量扫描**（195 万面）→ 重拓扑 17,328 四边形 → 手工绑骨与权重 |
| 6 段动画 | Hover Idle（2 s 无缝循环、每振翅 10 帧、124° 扫掠）/ 前飞 / 栖停待机 / 起跳 / 降落 / 采蜜 —— 六段首尾相接 |
| 「Open Bill」的含义 | 喙**张开**变体 ⇒ 天然适合"说话"表现，不必依赖 `Call` 片段 |
| 为什么还没用 | ① Sketchfab 下载要登录（本机无凭据，Agent 取不到）；② 52,622 面对一件 13 cm 伴随体远超预算，需减面到 12–15k；③ 61 个 mesh shell 会变成 61 个 draw call，必须并材质/UV 图集 |

> 结论：**"更漂亮的蜂鸟"确实存在，而且许可干净**，但它要人工下载 + 一轮资产加工（减面 / 并材质 / 验骨预算），
> 不是"换个文件"就完事。取舍见 ADR-0033 §2.1。

## 6. 减面档位 A/B（2026-12-08，同一机位 / 同一 `Fly` 姿势 0.03 s）

查看器里把三档放在同一相机（`center + (0.16, 0.09, 0.22)`）、同一姿势截图，逐像素统计鸟体区域：

| 档 | 面数 | 亮度均值 | 高光像素（>200） | 饱和度均值 | 暗部（<40） | 细节方差（拉普拉斯） |
| --- | --- | --- | --- | --- | --- | --- |
| 拟交付件 | 8,513 | 104.0 | 1.42% | 0.269 | 15.7% | **915** |
| 试做 | 14,109 | 102.7 | 1.97% | 0.283 | 16.6% | **884** |
| 原件 | 46,871 | 88.3 | **2.97%** | **0.302** | **4.1%** | **2,921** |

读法：

1. **14k 不值得** —— 细节方差 884 vs 915（还略低），说明 8.5k→14k 没有找回被削掉的羽毛细节，
   却多付 66% 面数。想变精致必须回到 4 万面量级，那是"换档"不是"微调"。
2. 原件在**三个维度都比派生件好**：高光多一倍（1.42%→2.97%）、饱和度高（0.269→0.302）、
   暗部只有 1/4（15.7%→4.1%，说明羽毛之间的缝隙阴影保住了）。这解释了"不够精致"的观感来源。
3. 减面固然是"不够精致"的一个原因，但**不是唯一**：见 §3 的贴图 512² 与 §4 的缺 MR 贴图。

> 结论：**减面不是可调的旋钮**（8.5k 与 14k 同档），要么接受现档，要么换更高保真的资产。


