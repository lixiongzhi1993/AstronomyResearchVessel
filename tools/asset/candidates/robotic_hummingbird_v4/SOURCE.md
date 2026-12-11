# robotanimator「Robotic Hummingbird V4」候选：来源、许可与加工记录

> 状态：**已加工成可入包的候选件，许可已核实（CC BY 4.0），未接线**（`CompanionSpec.ASSET_PATH`
> 仍指向生物蜂鸟 `hummingbird_aa_v3.glb`）。2026-12-10 负责人提出「有没有科幻的机械小鸟模型？当前翠鸟的
> 模型可能不太符合游戏的飞船科幻设定」后下载并指定采用本件。
> **换装决策（2026-12-10，负责人）**：本轮只保留记录，**切 `ASSET_PATH` 与「关于」页署名留到下一轮**一起做。
> 许可已不是阻塞项，别再把「许可未确认」当理由。
> 交付件本体在 `app/src/main/assets/companion/hummingbird_robot_v1.glb`，
> 本目录只放**附属道具备份件**。
> 选型与换装的完整口径见 [`docs/changes/2026-12-10-mechanical-companion-bird.md`](../../../docs/changes/2026-12-10-mechanical-companion-bird.md)。

## 1. 许可（**已核实：CC BY 4.0，可商用，须署名**）

> **下载包里没有 LICENSE 文件**：`docs/robotic-hummingbird-v4-camera-eyes-turbine.zip`
> 共 41 个条目（1 个 GLB + 40 张贴图），不含 LICENSE / README / 版权声明文本。
> Sketchfab 的许可**不在下载包里**，只挂在模型页面的 License 栏与公开 API 上。

| 项 | 值 |
| --- | --- |
| 原作品 | “Robotic Hummingbird V4 - Camera Eyes & Turbine” by **robotanimator** |
| 模型页 | <https://sketchfab.com/3d-models/robotic-hummingbird-v4-camera-eyes-turbine-bd0fbfd4494146b184fd44ae304f5bad> |
| 作者页 | <https://sketchfab.com/robotanimator> · 官网 <https://robotanimator.org/> |
| 许可证 | **CC BY 4.0**（Creative Commons Attribution 4.0 International） |
| 许可原文出处 | Sketchfab 公开 API：<https://api.sketchfab.com/v3/models/bd0fbfd4494146b184fd44ae304f5bad> → `license` 字段（`label: CC Attribution` / `slug: by` / `url: http://creativecommons.org/licenses/by/4.0/`） |
| 法律文本 | <https://creativecommons.org/licenses/by/4.0/legalcode> · **本地副本** [`LICENSE-CC-BY-4.0.txt`](LICENSE-CC-BY-4.0.txt)（18,657 B，2026-12-10 从 `/by/4.0/legalcode.txt` 拉取，离线可直接核对 §3(a) 署名条款） |
| 义务原文 | `requirements: "Author must be credited. Commercial use is allowed."` |
| 作者附加声明 | 模型描述写 **“CC BY 4.0 (No AI Training)”**；同时要求 **Credit: robotanimator.org**。本项目只做几何 / 材质加工，**不把该资产用于任何模型训练**，与这条声明不冲突 |
| 上游署名链 | 描述里写明 **“Rig/anim base: Animal Animator”**：骨架与 6 段动作基础来自 <https://animalanimator.com/>（其同类蜂鸟 / 蜻蜓模型亦按 CC BY 4.0 分发，要求 credit `AnimalAnimator.com`）⇒ 署名时一并写出更稳 |
| 版权行 | 页面底部 `© 2026, KitBash SF Operations LLC. All rights reserved.`（发行主体的公司名，署名文案里不必单独列，但要保留出处链接） |
| 获取日期 | 2026-12-10 |
| 是否改过模型 | **是**：删 5 个道具网格、292,870 面 → 18,336 面、34 材质 → 9、贴图 22 → 23（重编码降采样）、35 个网格节点并成 10 个、整体旋转 −90° 并缩放到最长轴 0.132 m、归位 TRS 挂到新增的静止包裹节点 `CompanionRoot` |

### 1.1 上架时必须给出的署名文案（可直接粘到「关于」页）

```text
Companion bird: "Robotic Hummingbird V4 - Camera Eyes & Turbine"
by robotanimator — https://robotanimator.org/
Licensed under CC BY 4.0 — https://creativecommons.org/licenses/by/4.0/
Modified: decimated, materials consolidated, retextured, rescaled.
Rig & animation base: Animal Animator — https://animalanimator.com/
```

CC BY 4.0 对改编件的要求是：**保留署名 + 标明做过修改 + 给出许可链接**。
上面这份文案逐项覆盖了这三点；不要删掉「Modified: …」那一行，否则会被读成"原样分发"。

## 2. 源件结构（`python tools/asset/build_hummingbird_robot.py --report`）

| 项 | 读数 |
| --- | --- |
| 文件 | `Robotic_Hummingbird_Mars_Pollinator_v3.glb`，39,206,208 B（37.4 MB） |
| 网格 / 三角面 | 40 / **328,906** |
| 材质 / 贴图 | 50 / 31 |
| 骨骼 | **80**（`skins[0].joints`，`HummingbirdRig`） |
| 动画 | **6 段**，与 `CompanionClip` 的枚举名**逐字一致**：`01_Hover_Idle_Loop` / `02_Forward_Flight_Loop` / `03_Perched_Idle_Loop` / `04_Takeoff` / `05_Landing` / `06_Flower_Feeding` |
| 每段通道 | 244 条（82 个节点 × 旋转/位移/缩放 + 6 条 morph 权重） |
| morph | 1 个图元（`V4_FluidPulse`）带 **4 个**目标（`Pulse_0..3`），由 6 段片段驱动 |
| 道具 | `V3_LabPerch` / `V3_MarsFlower` / `V3_FlowerStem` / `V3_LabPod` / `V3_FlowerCore`，合计 **36,036 面** |
| bind pose 包围盒 | 2.078 × 1.225 × 1.701 m（X = 喙→尾、Y 上、Z = 翼展），喙朝 **+X** |

## 3. 附属件备份：`props_perch_flower_v1.glb`

负责人明确要求「鸟停歇的横杆」与「采蜜用的花模型」**不要删，留着备用**。所以道具没有丢进垃圾桶，
而是单独烘成一个静态件（`--stage props`）：

| 项 | 读数 |
| --- | --- |
| 文件 | `props_perch_flower_v1.glb`，5,533,248 B（5.28 MB） |
| 三角面 | **36,036** |
| 材质 / 贴图 | 16 / 9 |
| 内容 | 栖木（`V3_LabPerch`）、火星花（`V3_MarsFlower` + `V3_FlowerStem`）、花液舱（`V3_LabPod`）、花芯（`V3_FlowerCore`） |
| 做法 | 删掉鸟的 35 个网格节点 → 去掉 `skins` / `animations`（道具是静物，bind pose 就是原位）→ `prune` 清掉鸟的材质贴图 |
| 用途 | `06_Flower_Feeding` 片段要有一段"停上去 / 采蜜"的场景时，直接拿它当布景；也可以给栖停交互（`03_Perched_Idle_Loop`）当落点 |

> 原件与压缩包都还在（`docs/robotic-hummingbird-v4-camera-eyes-turbine.zip`），
> 这个备份件是**去掉鸟之后**的版本，省掉 25 MB 无关贴图。

## 4. 加工流水线（可复现）

```powershell
python tools\asset\build_hummingbird_robot.py --report       # 只报源件结构
python tools\asset\build_hummingbird_robot.py --stage props  # 只出栖木 + 火星花备份件
python tools\asset\build_hummingbird_robot.py                # 全流程，写 assets/
```

六个步骤与每一步的判据（脚本里都带断言，不通过直接抛）：

| 步 | 做什么 | 关键参数 / 理由 |
| --- | --- | --- |
| 1 | 删 5 个道具网格节点 + `prune` | **不删父骨骼** `prop_perch` / `prop_flower` / `flower_core_pulse`：删骨头会打乱 `JOINTS_0` 下标与 `inverseBindMatrices` |
| 2 | `weld` → `simplify` | `--lock-border false` 是**必须**的：羽毛 / 翼膜是带边界的大片薄壳，锁定边界时 66 k 面的羽毛只降到 34.5 k，总面数卡在 62 k 降不下来（实测） |
| 3 | 并材质 | 23 个常数色材质 → 1 个 `mech_palette`（底色 / 粗糙度+金属度 / 自发光各一张 512² 图集，UV 钉在格心）；4 个透明材质 → 1 个 `mech_glass`（64² RGBA 图集带各自 alpha） |
| 4 | 并图元 | 133 个 primitive 按「材质 + morph」合成 10 个，35 个网格节点 → 10 个（draw call = 10） |
| 5 | 贴图重编码 | 羽毛底色 1024²、其余 512²，JPEG 4:4:4（法线 / ORM 开色度下采样会出现"光斑跟着羽枝跑"） |
| 6 | 归位 | 绕 +Y **−90°**（喙 +X → +Z）、最长轴 0.132 m、底面 `y = 0`、水平居中；TRS **写在新增的静止包裹节点 `CompanionRoot` 上**，不动原根 `HummingbirdRig` |

> **为什么必须套包裹节点**：本件 6 段片段每段都带 `HummingbirdRig` 的 translation /
> rotation / scale 通道（18 条），把归位 TRS 写在它身上会被播放第一帧覆盖回源件值
> —— 表现是「统计写着 13.2 cm、画面却是 2 m」。完整判据见
> [BUG-0346](../../../../docs/bugs/BUG-0346-animated-root-overwrites-baked-placement.md)；
> `verify_final` 现在会断言「场景根不得出现在任何动画通道目标里」。

## 5. 交付件读数（`app/src/main/assets/companion/hummingbird_robot_v1.glb`）

| 项 | 读数 | 判据 |
| --- | --- | --- |
| 三角面 | **18,336** | ≤ 20,000（角色例外）✓ |
| 网格 / 图元 | 10 / 10 | draw call 10（原件 40 网格 / 160 图元）✓ |
| 材质 | **9** | 目标 ≤ 2 **偏离**，见 §6 |
| 贴图 | 23 张，编码后 **1.87 MB** | ≤ 8 MB ✓ |
| 骨骼 | **80** | ADR-0014 建议 ≤ 72 **偏离**（运行时上限 1024），见 §6 |
| 每顶点权重 | 4 | 平台只取 top4 ✓ |
| 片段 | 6 段（名字未改） | 与 `CompanionClip` 逐字一致 ✓ |
| morph | 4 个目标保留，权重通道同步改挂到新节点 | `06_Flower_Feeding` 的呼吸脉动依赖它 ✓ |
| 包围盒 | **0.108（翼展）× 0.078（高）× 0.132（喙→尾）m**，底面 `y = 0` | 与上一件同口径（最长轴 0.132 m）✓ |
| 朝向 | 喙朝 **+Z**、+Y 上 | 与 `CompanionSpec.MODEL_YAW_OFFSET_RADIANS = π` 一致，**不用改代码** ✓ |
| 场景根 | `CompanionRoot`（92 个节点里的最后一个，index 91），**不在任何动画通道目标里** | 归位 TRS 的唯一宿主；原根 `HummingbirdRig` 仍被 18 条 TRS 通道驱动 ✓ |
| 文件 | 4,378,208 B（4.18 MB） | 其中贴图 1.87 MB，其余是 80 骨 × 6 段的关键帧数据 |

## 6. 两处已记录的偏离

| 偏离 | 现在 | 为什么接受 | 什么时候必须回头改 |
| --- | --- | --- | --- |
| 材质 9 个（目标 1–2） | `mech_palette` / `mech_glass` / `V4_Gauge` / `V4_PCB` / `V4_Carbon` / `V4_Feather` / `V4_TailFeather` / `V4_TailGlass` / `V4_WingMembrane` | 剩下 7 个都带**平铺**贴图（PCB 26×26、Carbon 17×17 次平铺），并进图集必须重做 UV 展开 —— 不是调参数能解决的。10 个 draw call 对一只 13 cm 的伴飞体可以接受 | 真机读数证明伴飞体是 GPU 瓶颈时，先砍 `V4_PCB`（内舱，几乎看不见）与 `V4_Gauge`（仪表盘 4 个三角面） |
| 骨骼 80（建议 ≤ 72） | 80 根 | 6 段动作是逐骨 k 帧的，砍骨 = 重新烘焙全部片段；80 < 1024（运行时上限），只多 8 根 | 真机出现蒙皮采样开销或 `Skeletal Animation Count` 报警时 |

## 7. 还没验的

| 项 | 为什么没验 | 怎么验 |
| --- | --- | --- |
| 画面对不对（观感） | 伴飞体**还没接线**（`HummingbirdRig.load` 没有任何调用点），模拟器里召唤不出来 | 接线后 `BIRD:` 日志 + 截图。**离线已验**（2026-12-10，three.js 查看器）：`CompanionRoot.scale = 0.0635`、`Box3` 0.082 × 0.0707 × 0.1274 m、主体占画面 4.7%；同目录 `preview_iso/side/front.png` 是查看器导出的三视图 |
| 6 段动作在 PICO 引擎里播得对不对 | 同上 | 接线后逐段 `playAnimation`，看日志 `BIRD: 播放片段=…` 与画面 |
| 减面的形变是否可接受 | 减面把表面积从 6.25 压到 5.24（−16%，源单位）——羽毛卡片随边界塌缩变薄 | 人眼看 `preview_mech_*.png` 与原件对比；不可接受就把面数上限抬到 30 k 重跑（脚本一个参数） |
| 10 个 draw call / 23 张贴图的真机成本 | 模拟器数字不能当真机预算 | 真机 `Skeletal Animation Count` + 帧时间 |
