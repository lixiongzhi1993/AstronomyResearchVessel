---
name: model-generation
description: >-
  用 Tripo3D API 生成飞船部件 / 舱内道具 / 采集标本等静态 GLB 模型，并按一体机预算校验。
  在需要新增或替换 3D 美术资源、调整生成风格、排查生成失败或模型超标时使用。
---

# 模型资产生成（Tripo3D）

> **先读**：生成是兜底，不是默认。资产获取优先级与许可合规见
> [`.cursor/rules/asset-sourcing.mdc`](../../rules/asset-sourcing.mdc) ——
> 先复用 / 程序化，再找公开可商用素材，两者都拿不到、或用户明确要求时才调用本工具。

## 本项目**不该**用 Tripo 生成的东西

先看这张表，可以省下大量额度：

| 东西 | 该怎么做 | 依据 |
| --- | --- | --- |
| 星空、星系、行星、行星地表 | **程序化生成**（自研算法） | [ADR-0002](../../../docs/architecture/ADR-0002-universe-generation.md) |
| 舱壁、舷窗、地板等**大结构** | **Spatial Editor / USD**，或程序化 | 要贴合真实房间、要精确尺寸，生成模型对不上 |
| 2D 图标、UI 元素 | Compose 矢量绘制 | 位图在空间 UI 里不可控 |
| 字体、音频 | 走资产许可白名单 | 与本工具无关 |

**Tripo 的适用面是**：有机形态、不对称、手搓 USD 很费劲、又必须存在的**装饰性静态部件**。
例：座椅、控制台外壳、管束、灯具、储物柜、舱内小物、外星采集标本。

> 例外：**飞船整机（外部外形）**可以用 Tripo —— 它不需要贴合真实房间，是纯装饰性主体。
> 用户明确要求时生成，按整机预算（≤8,000 面、单材质、一张贴图）与 `starship` 预置。

## 尺度与预算（不可协商）

本项目**按真实房间尺度（米）**，不是桌面小摆件。CAD 尺度错一个数量级，装进房间就是灾难。

| 项 | 值 | 原因 |
| --- | --- | --- |
| 舱段部件高度 | 0.9–2.0 m（见预置） | 要与真实家具、门洞对得上 |
| 舱内小道具 | 0.05–0.3 m | 掌上/台面尺度 |
| 三角面 | 部件 ≤ 8000 / 道具 ≤ 3000 | 一间房同时可见约 20 个部件 |
| 材质数 | 1 | draw call 与显存 |
| 贴图 | ≤ 1024 | 移动级 SoC 显存 |
| 骨骼 / 动画 | **默认不允许**（静态部件）；只有**有机形变**（生物 / 角色 / 软管束）例外，见 [ADR-0014](../../../docs/architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.3：需先证明程序化 / tween 做不出来，且 ≤72 骨骼 / 4 权重 / 蒙皮 ≤15，校验时显式 `--allow-skin`。**2026-11-07 追加例外**：随模型一起交付的飞船起落架收放（4 骨硬权重 + 两段片段），用 `tools/tripo3d/rig_landing_gear.py` | 蒙皮缺陷（权重不一致撕裂）只能人眼发现，本项目无真机 |
| 轴心 | 底部中心 | 要能按真实地面 / 台面落位 |

> ⚠️ **面数预算是估的，不是量的**。真机拿到 Space Pro 之后要实测再调。
> 调之前不要为了"更好看"往上加，见 `README.md` 第 8 节第 8 条。

风格锁定在预置里，不靠每次手写 prompt。

## 工作流

```
Task Progress:
- [ ] 0. 判定输入类型（参考图 / 纯文本 / 已有模型），选对应路径（见「生成路径」）
- [ ] 1. 选预置与条目（必要时改预置）
- [ ] 2. dry-run 检查 prompt 与参数
- [ ] 3. 先生成 1 个，看预览图 + 自动打开的模型查看器
- [ ] 4. 通过质量门后批量生成
- [ ] 5. 校验 + 更新 manifest
- [ ] 6. 落地（assets 副本 + SOURCE.md + 需求表登记）
```

**1. 选预置**

```bash
python tools/tripo3d/tripo.py presets
```

预置在 `tools/tripo3d/presets/`：

| 预置 | 内容 | 尺度 |
| --- | --- | --- |
| `ship` | 舱段部件：控制台、座椅、舱门框、舱壁板、管束、储物柜 | 0.9–2.0 m |
| `props` | 舱内小物：杯子、花盆、星图仪、日志本、采集标本 | 0.05–0.3 m |
| `starship` | 整机外形：飞船外壳 / 舱内锚点模型共用一份几何 | 12 m（整机）· 0.19 m（锚点模型） |
| `character` | 人形角色（舱内乘员）：单网格、单材质、静态不带骨骼 | 1.4–1.9 m（默认 1.6 m） |
| `companion` | 伴飞生物（AI 伙伴的实体化身）：写实有机体、静态不带骨骼 | 按真实生物尺寸（蜂鸟 0.132 m） |

新条目优先加进已有预置，不要新开文件；只有风格确实不同（例如"外星生物遗骸"）才新建。
`character` 就是因此单独成组的：它是风格化半写实人形，与 `ship` / `props` 的低模工业风不同。
`companion` 同理：写实标本摄影风（羽毛/毛发要有单根细节），与 `character` 的动漫半写实不同。

**模型版本与成本差 5 倍，先选对版本再试产**（2026-12-09 从官方价格表核到）：

| 模型 | 文本 → 3D（标准贴图 / 精细贴图） | 适用 |
| --- | --- | --- |
| `v3.1-20260211`（= 价格表的 **H3.1**） | **20 / 30 credits** | 有机体、细节多的表面（羽毛、布料褶皱）；本项目实测 19,652 面/30 credits |
| `v3.5-20261108`（= **H3.5**） | 40 credits（preview 价） | 同上，未在本项目试过 |
| `P2-20260801` | **110 / 120 credits** | 硬表面、要四边形原生拓扑 |

> 一个数字记住：**同一个 prompt，H 系列比 P 系列便宜 3.7–5.5 倍**。
> 试产有机体（鸟、兽、植物）时不要沿用 `ship`/`props` 预置里的 P2 默认值。

**角色（人形）的四条实测口径**（2026-11-15，`character/crew_member/v1`）：

| 事实 | 结论 |
| --- | --- |
| P2 的面数会超过请求值约 **1.8%** | 预置默认 `face_limit=7500`（要 8000 就给 7500；实测 8000 → 8,148 面超预算，7500 → 7,671 面） |
| 图生模型的贴图是 **4096²** | 交付前本地降采样到 1024²（`extract_texture` + Lanczos + `replace_texture`，几何逐 accessor 校验不变），**不新起任务、不扣额度** |
| **多角度的角色设定图通常不是正交视图** | 判据是画面裁剪比例与非白像素宽占比；景别不同（全身 / 胸像 / 裁到大腿）就只能走**单图** `image-to-model`，走 `multiview-to-model` 会把比例算错 |
| 模型默认**面朝本地 +X** | 导入前绕 Y 轴 +90° 对齐 Stage 的 −Z 正前方；朝向判据写在 `app/src/main/assets/character/SOURCE.md` |


**2. dry-run（不花钱）**

```bash
python tools/tripo3d/tripo.py batch --preset ship --only console --dry-run
```

确认 prompt 里的主体描述没有歧义：避免细长杆件、避免"透明玻璃"、避免文字与 logo。

**有参考图时用 `--image`（图生模型）**：接口是 `image-to-model`，**不接受 prompt /
negative_prompt**（工具会按白名单过滤参数）。参考图优先干净背景；本项目已有绿幕渲染。

```bash
python tools/tripo3d/tripo.py generate --preset starship --item hull --seed 320644193 --dry-run
```

参考图也可以写进预置的 `items[].reference_image`（相对仓库根目录），命令行 `--image` 覆盖它。
图生模型的几何**不由 prompt 决定**，prompt 只用于 manifest 记录与派生 seed —— 换个说法就会换 seed、
换模型；要复现固定造型用 `--seed`。

**3. 单个试产**

```bash
python tools/tripo3d/tripo.py generate --preset ship --item console
```

产出来到 `tools/tripo3d/out/ship/console/v1.glb` 与 `v1_preview.png`。

**4. 质量门（必须看预览图）**

拒绝条件：

- 有细长杆件（天线、支架、把手）变形或断裂
- 结构穿孔、面片翻转、法线朝内
- 表面是照片质感而非色块面
- 明显倾斜、悬浮、底部不平
- 形态与真实家具无法对位（例如座椅高度做成 2 m）
- **飞船整机**：左右不对称、比参考图明显更短更宽（用户要"修长干练"时尤甚）、
  长度轴与 `target_axis` 不一致（工具会报 warn）

不合格时换变体，不要手改网格：

```bash
python tools/tripo3d/tripo.py generate --preset ship --item console --variants 3
```

**5. 批量 + 校验**

```bash
python tools/tripo3d/tripo.py batch --preset ship --variants 2
python tools/tripo3d/tripo.py validate "tools/tripo3d/out/ship/*/v*.glb"
python tools/tripo3d/tripo.py manifest
```

`validate` 报 FAIL 的资产不要进 `editor-asset`；要么降 `face_limit` 重生成，要么丢进 `float` 用例。

> `validate` 的参数要显式给：默认按最紧预算（3,000 面 / 1,024 贴图）判，
> 整机会被误判 FAIL。整机用 `--max-triangles 8000 --max-texture 2048`。

**6. 看模型（自动打开，别只看预览图）**

`generate` / `batch` 成功后**默认自动打开模型查看器**，页面上直接看刚生成的那一个：

```bash
python tools/tripo3d/tripo.py view                          # 看 manifest 里最新生成的
python tools/tripo3d/tripo.py view --asset starship/hull    # 看指定资产（可省略版本号）
python tools/tripo3d/tripo.py view --path <任意.glb>        # 看磁盘上任意文件
python tools/tripo3d/tripo.py generate ... --no-view        # 批量/脚本里关掉自动打开
```

查看器是 [`tools/model-viewer/`](../../../tools/model-viewer/README.md)：拖动旋转、滚轮缩放，
左上读面数，能切「光照 / 网格」、调光色亮度、换背景色。

- 预览图（服务端渲染）只给一个角度，**判不出三角剖分与背面**；线框模式是发现「内部空壳 /
  面片翻转 / 顶点塌陷」的唯一低成本手段
- 面数读数与 `validate` 同口径，可直接跟预算对比
- 「网格」模式看拓扑，「光照」模式看贴图有没有错位、接缝是否连续
- 查看器**不能替代真机**：颜色与 PBR 观感仍要进模拟器 / 真机确认（见 SKILL 顶部档位约定）

**7. 落地到工程（不做这步等于没生成）**

| 动作 | 要求 |
| --- | --- |
| 复制进 assets | `app/src/main/assets/<category>/<name>_v<N>.glb`（走 [ADR-0014](../../../docs/architecture/ADR-0014-3d-asset-format-and-skeleton.md) 路径 A） |
| 放来源说明 | 同目录 `SOURCE.md`：生成任务 ID、预置、许可（PICO 平台内使用）、局部朝向与需要的旋转 |
| 核对哈希 | 副本的 sha256 必须与 `manifest.json` 一致；不一致说明复制错文件 |
| 登记需求 | `docs/requirements/index.md` 写一行「资产已生成，未接线」，未接线时必须留这条 |
| 清理临时产物 | 试产产生的对比图 / 压瘦图 / 临时脚本全部删掉，只留入选的那一份 |

**批次产出的每个变体都要人眼看**：`--variants 3` 得到三份几何，选中哪个是判断，不是随机。

## 生成路径：先判输入是哪种

**同一个概念一次只走一条路径，不要混着试**——混用会让 manifest 里的
`prompt` / `source_image` / `seed` 与实际造型对不上，下次没法复现。

| 输入 | 接口 | 何时用 | 现状 |
| --- | --- | --- | --- |
| **参考图** | `image-to-model` | 已有外观设定图、渲染图、绘稿 | ✅ **已验证**（2026-11-05 整机 `starship/hull/v1`） |
| **现有模型要更精致** | `multiview-to-model` + `models/texture` | 形体已对、只是脏 / 糊 / 暗，要重做同一艘船 | ⚠️ **2026-11-06 被否决**（`hull/v2` 指标更好但观感更差，见路径 C 顶部的否决记录） |
| **只改贴图（形体不动）** | 本地 `extract_texture` / `replace_texture` | 脏 / 暗 / 金纹位置不对 / 颜色不对，但形体认可 | ✅ 工具已验证（往返测试几何与 UV 不变）；**优先走这条** |
| **重新画一套涂装** | `models/texture`（`tripo.py retexture`）+ 本地 `regrade_albedo.py` | 整套配色要换（底色/装饰色），手工改图不划算 | ✅ 已跑通（`hull/v15` → `v15_regrade`，20 credits）；**色相必须本地锁，提示词控不住**，见路径 C0R |
| **在 3D 里手绘涂装 / 贴细线** | 外部绘制软件：SubCraft（当前）/ Blender | 要在曲面上画直线、字标，2D 改图做不到 | ✅ SubCraft 路线已实测，见路径 C0W |
| **现有模型的小改** | 本地顶点形变 | 起落架收起、天线放倒、去掉凸起 | ✅ 工具已验证（`retract_gear.py`）；**但产出必须人眼验收** |
| **构造能写死的机械件**（严格角度 / 分色 / 可换图的面板） | **本地程序化** `tools/asset/build_telescope.py` | 目镜必须 90° 朝上、支架灰黑筒身纯白、屏要能换图 —— 提示词改两轮还不对 | ✅ 已验证（2026-11-30 望远镜 v2）；判据见路径 D++ |
| **纯文本** | `text-to-model` | 没有参考图，只有文字描述 | ⚠️ 接口可用，仅试产过；实测易超面数、对称性差 |
| **只改面数 / 贴图 / 格式** | `decimate` / `convert` | 不改造型 | ⚠️ 未验证（路径 E） |
| **已有模型要绑骨 / 加动画** | **本地 Blender 无头脚本** `tools/tripo3d/rig_landing_gear.py` | 机械件收放（起落架这类） | ✅ 已跑通（2026-11-07，`shipland_rigged.glb`）。**Tripo 的绑骨只对生物拓扑开放**：机械件 `rig-check` 返回 `riggable=false`；鸟/兽返回 `riggable=true` + `rig_type=avian`（2026-12-09 实测，0 credits），但 **avian 没有 retarget 预设**（官方文档：请求默认动作返回 422），所以「云端绑骨能出，动作出不来」，自定义动作仍然只能本地做 |

### 路径 A：参考图 → 整机（已验证，可直接照做）

完整步骤与判据如下。2026-11-05 的 `starship/hull/v1` 就是按这条路走出来的。

**A0. 先判「参考图到底是什么」——不要假设是双视图**

参考文献里写「2 张视图」时，先验证它们是否真是一组正交视图（如侧视 + 俯视）：

```python
# 判据：两图尺寸是否一致、逐像素差、轮廓 PCA 的第一主轴方向是否不同
# 同侧两次渲染 → 差异集中在光照/接缝，轮廓主轴几乎重合
# 真正交视图 → 轮廓的主要延伸方向差约 90°
```

| 结论 | 走哪个接口 |
| --- | --- |
| 同一角度的两次渲染 | **单图 `image-to-model`**，选细节更清楚的那张 |
| 真正交视图（侧 + 俯 / 侧 + 前） | `multiview-to-model` |
| 只有一张图 | 单图 `image-to-model` |

> 本次实测：`01.png` / `02.png` 是**同一侧视角的两版渲染**（绿幕，光照与接缝不同），
> 不是正交双视图。若当时按「双视图」走 multiview，几何会按错误视角融合，白烧额度。

**A1. 预置要写全四件事**

`presets/starship.json` 是模板，改条目即可（不要新建预置文件）：

| 字段 | 为什么要写 |
| --- | --- |
| `model` / `face_limit` | P2 + 8000；整机预算见「尺度与预算」 |
| `reference_image` | 相对仓库根的参考图路径；命令行 `--image` 可覆盖 |
| `target_axis` | **横放飞船的长度轴**。本项目实测是本地 `x`，不是 `y`/`z` |
| `size_targets_m` | 一份几何多用途：`exterior` 12 m、`anchor_model` 0.19 m |

**A2. dry-run 必须看到「无 prompt 泄漏」**

图生模型接口**没有** `prompt` / `negative_prompt`，多传一个字段就 400。工具按白名单过滤，
dry-run 里 `params` 应只含 `model/face_limit/texture/pbr/texture_seed/model_seed/...`。

**A3. 单条试产 → 记下 seed → 再决定要不要换**

```bash
python tools/tripo3d/tripo.py generate --preset starship --item hull --seed 320644193
```

- 图生模型的几何**不由 prompt 决定**，但 seed 决定采样结果；换说法会换 seed、换模型
- 要复现固定造型必须显式 `--seed`
- 复现不出来时不要怀疑模型，先核对 manifest 里的 `model_seed` 与 `source_image.sha256`

**A4. 质量门（数字优先，人眼兜底）**

整机基线（2026-11-05 实测，可作为下次的参照）：

| 判据 | 基线 | 怎么量 |
| --- | --- | --- |
| 三角面 | ≤ 8,000（本次 7,775） | `tripo.py validate --max-triangles 8000` |
| 材质 / 贴图 | 1 / 1 张（本次 2048²） | 同上；贴图超 1024 会 WARN |
| 最长轴 = `target_axis` | 本地 `x`（本次 0.9995 m） | 工具在最长轴不一致时给 warn |
| 长高比 | ≥ 2.2（本次 2.88；侧视 2.34） | `size_m[长度] / size_m[高度]` |
| 俯视镜像 IoU | ≥ 0.95（本次 0.98） | 俯视投影二值图左右翻转后算交并比 |
| 顶点镜像吻合 | ≥ 90%（本次 94.2%，容差 0.6% 最长边） | 顶点反射后最近邻距离分布 |
| 人眼 | 无细长杆件断裂、无穿孔、喷嘴居中、无明显倾斜 | 预览图 + 查看器线框模式 |

> 「修长干练」这类要求必须落成可判定的数字（长高比、长宽比），否则每次都要靠嘴争。
> 用户说「不要短且胖」时，先量这三个比，再决定改预置还是换参考图。

不合格时：换 seed（同图）、换参考图、或收窄 `face_limit` **重新生成**。
**不要手改网格**——手改的模型不进 manifest，下次无法复现。

**A5. 多候选必须留对比表**

试产 N 个候选时，每一个都记下来（图源 / seed / 面数 / 三个比例 / 对称 / 结论）。
本次 5 个候选共 550 credits，最终选 `01.png` + seed 320644193。对比表写进回复或交接文档，
否则下一次会重新试一遍。

**A6. 收尾**

按上面「7. 落地到工程」做：assets 副本、`SOURCE.md`（含局部 +X 为船头、需 +90° yaw 才能对齐
机身 −Z 前进方向这类朝向信息）、需求表登记、删临时文件。

### 路径 B：纯文本 → 模型（接口可用，未验证成型）

- 与路径 A 的唯一差别是**不带 `reference_image`**，`prompt` 参与几何生成
- 面数与对称**明显更难控**：实测同样的风格后缀，纯文生成得到 8,408 面、镜像吻合 85%，
  超出整机预算且对称不足
- 因此：`face_limit` 必须留余量（要 8,000 就给 7,000 起试），质量门里的比例与对称判据
  一条都不能省
- 若用户同时给了参考图，**优先走路径 A**：图生模型的形体可控性高得多

**2026-11-29 在载具（`vehicle/hover_*`）上补测三条**（P2-20260801，face_limit 7,000）：

| 事实 | 数字 |
| --- | --- |
| 单次成本 | 含贴图 **110 credits**，`--no-texture` 只省 10（100） |
| 面数控制 | 7,030–7,120 面，**都在请求值 7,000 附近**，没有超预算 |
| 镜像对称 | **都不达标**：顶点镜像吻合 0.8% / 3.0% / 5.5%，俯视镜像 IoU 0.58 / 0.81 / 0.86 |
| 比例 | 长/宽 1.00 / 1.39 / 1.44（参考 1.95），长/高 1.79 / 3.32 / 2.95（参考 4.36） |

结论：**文本路径给不出"对称 + 比例对"的整机**，提示词里写 `strict bilateral symmetry`、
`左半是右半的镜像`、把 `asymmetric / one sided / half model` 放进负面词，都只把 IoU 从
0.58 抬到 0.86。要交付就得**本地切半镜像**（0 额度）：沿 x=0 裁掉一半、保留面数较少的一半、
把 UV 一起插值后镜像拼回、再按目标长/宽/高非均匀缩放。实测可做到顶点镜像 100%、
俯视镜像 IoU 0.99，面数落到 5,334。代价：**形体族仍是 AI 给的**，镜像只是消掉不对称。

⚠️ 本地切半会改拓扑（面数、顶点序都变），**必须作为 derived 资产单独登记**，
不要覆盖原 `text_to_model` 记录，否则 manifest 里的 seed 就与磁盘上的几何对不上了。

### 路径 B 的收尾一步：归位（`align_vehicle.py`）

纯文本 / 图生整机的**朝向与尺度都是随机的**，交付前统一走一个脚本，别在 Editor 里手调：

```powershell
python tools/tripo3d/align_vehicle.py tools/tripo3d/out/vehicle/<name>/v1.glb `
    --out tools/tripo3d/out/vehicle/<name>/v2.glb --yaw-source auto --length 4.6 `
    --asset-id vehicle/<name>/v2 --derived-from vehicle/<name>/v1
```

- **判机头不靠眼睛**：沿机身轴切片看另一水平轴的跨度 —— 单调递减 ⇒ 该轴是机长、收尖端是尾部；
  再核对「上表面暗色玻璃质心」落在哪一侧，两判据一致才旋转。
- 旋转到 **机头 −Z**、+Y 向上、底面 `y=0`、左右前后居中；等比缩放到目标机长。
- **坑**：旋转角写成 `atan2(−v.x, −v.z)` 会把机头转到 **+Z**（前后颠倒）。正解 `atan2(v.x, −v.z)`
  （2026-11-29 实测，现已在代码注释里锁住）。
- 贴图在同一个命令里降到 1024² 并重编码成 JPEG（2048² 一定超预算，降完 1.6 MB → 238 KB）。

### 路径 C0：只换贴图（最轻、不扣额度，优先试这条）

适用：**形体已经认可**，只是贴图脏 / 暗 / 金纹位置不对 / 颜色不对。

```powershell
# 取出内嵌贴图（Tripo 产物是 GLB 内嵌 JPEG）
python tools/tripo3d/extract_texture.py <模型.glb> docs/resources/<category>/<name>_albedo.jpg

# 手工改完（Photoshop / Krita / Aseprite 都行），装回去
python tools/tripo3d/replace_texture.py <模型.glb> <改好的图> tools/tripo3d/out/<...>/retouch.glb

# 看效果，满意再把 retouch.glb 作为新变体登记
python tools/tripo3d/tripo.py view --path tools/tripo3d/out/<...>/retouch.glb
```

**在 Blender 里直接画的话不用手敲这两条**：`tools/blender-glb` 的窗口里，
把「导出 GLB…」右边的下拉框选成「仅贴图（几何不动）」，点导出即可 ——
它会让 Blender 把画好的贴图存成 PNG，按材质槽位认出 GLB 里对应的那张，
只替换图片字节后写出**完整** `.glb`（默认 `<原名>_tex.glb`），并逐 accessor 校验几何未变。
走的是与 `replace_texture.py` 同一份实现（`tools/tripo3d/glb_texture.py`）。

#### 路径 C0R：让 Tripo 重画涂装 + 本地锁色（要花额度）

适用：形体认可，但**整套配色要重做**（换底色/换装饰色），手工改图不划算。

```powershell
# 1) 只重画贴图：上传本地 GLB → models/texture → 落盘，几何不重建（20 credits / detailed）
python tools/tripo3d/tripo.py retexture --glb app/src/main/assets/starship/hull_v1.glb `
  --variant 16 --texture-quality detailed --prompt "<涂装提示词>" --dry-run
python tools/tripo3d/tripo.py retexture --glb app/src/main/assets/starship/hull_v1.glb `
  --variant 16 --texture-quality detailed --prompt "<涂装提示词>" --min-credits 100

# 2) 锁色板（Tripo 控制不了色相，必须这一步）
python tools/tripo3d/extract_texture.py tools/tripo3d/out/starship/hull/v16.glb out\v16_albedo.jpg
python tools/tripo3d/regrade_albedo.py out\v16_albedo.jpg out\v16r_albedo.jpg

# 3) 写回（只替换图片字节，逐 accessor 校验几何未变）
python tools/tripo3d/replace_texture.py tools/tripo3d/out/starship/hull/v16.glb `
  out\v16r_albedo.jpg tools/tripo3d/out/starship/hull/v16_regrade.glb
```

**提示词只负责「纹样」，不负责「颜色」。** 实测（2026-11-06，v11–v15 共 5 次）：

| 写法 | 结果 |
| --- | --- |
| 在正向提示词里写 `no yellow tint` / `no blue cast` | 反而更黄 / 更蓝 |
| 写「底色覆盖 88%、金 7%」 | 金纹直接消失（面积比例会压掉装饰） |
| 只写「灰白 + 金 + 暗红」不带负面色彩词 | 色相仍随机漂（蓝灰 / 近白 / 米黄都出现过） |

可用的提示词骨架（只描述**纹样与构图**，颜色交给 `regrade_albedo.py`）：

```
matte <材质词> body with fine even grain, neighbouring panels differing by one shade;
gold leaf ornament clearly readable at a glance: gold pinstripe borders following each panel,
one long gold band along each flank, gold rings around the engine nozzle;
a few deep red accent bands near the tail; slim silver hairlines near the cockpit;
strict bilateral mirror symmetry with every ornament mirrored across the centerline;
crisp razor sharp line art, hard clean edges, fine high frequency detail, flat evenly lit albedo;
no dirt, no grime, no rust, no weathering, no blur, no soft focus, no text, no logos
```

验收（三条都是硬指标，别只看图）：

| 判据 | 命令 | 红线 |
| --- | --- | --- |
| 底色中性 + 明度 | `regrade_albedo.py` 打印的 `body_grey` 占比 | ≥70%，且 R=G=B |
| 金 / 红占比 | 同上打印的 `gold` / `wine_red` | 金 5–15%，红 ≤5% |
| 左右对称 | `view_stats.py` + 正面/背面渲染左右镜像相关 | ≥0.90 |

> 实测教训：`models/texture` 产出的贴图**仍是 4096**（超本项目预算），
> 想进 assets 还要决定接受还是 `convert --texture-size 1024`（另扣额度）。

#### 路径 C0S：用模板笔刷（Stencil）盖「贴纸」

适用：要在贴图上加**精确的细直线 / 徽记 / 船名**。手绘做不到 ——
笔刷是圆形软衰减，画的细线必然一头粗一头细，4096 贴图上 1 px 偏差就是 1 cm。

素材已备好（透明 PNG，程序化生成，可换参数重出）：

```powershell
python tools/tripo3d/make_stencil_decals.py       # 金/银各 2 种粗细 + 2 种字体的船名
```

文件与逐步骤操作见 [`docs/resources/starship/decals/README.md`](../../../docs/resources/starship/decals/README.md)。

**快捷键与直觉相反，别记错**（官方手册 `sculpt_paint/brush/texture.html` 原文）：

| 操作 | 键 |
| --- | --- |
| 移动贴纸 | **右键拖** |
| 缩放 | `Shift + 右键拖`（拖时按 `X`/`Y` 锁单轴） |
| 旋转 | `Ctrl + 右键拖` |
| 改纹理蒙版而非纹理 | 上述操作按住 `Alt` |

三条硬要求：

| 要求 | 值 | 不这么做的后果 |
| --- | --- | --- |
| Brush → `Hardness` | 1.0 | 边缘被圆形软衰减刷糊，金属线变「雾状条纹」 |
| Brush → `Color` | 纯白 | 画笔色与贴纸色**相乘**，灰色会把金压暗 |
| 纹理 `use_alpha` | 开（默认） | 关掉后透明区被当实色涂成方块 |

> **Stencil 没法规避对称问题**：它是屏幕空间投影，不是模型空间镜像；
> Texture Paint 的 `Symmetry → X` 只镜像笔刷位置，对 Stencil 采样无效。
> 要左右对称得从正上方贴着视口中线盖两次章。

#### 用 Blender 在 3D 模型上直接画（不认 UV 也能画）

⚠️ **GLB 打不开的通用原因：用了 `File > Open`。** `Ctrl+O` 只认 `.blend`，
文件列表里根本不会出现 `.glb`。**把路径当参数传给 exe 一样不行** —— Blender 把参数当
`.blend` 解析，直接报「在文件 xxx.glb 中文件格式不支持」。正确入口是
**`File > Import > glTF 2.0 (.glb/.gltf)`**。
（双击资源管理器里的 .glb 也不会调 Blender，Windows 会交给别的程序。）

```powershell
# 首选：带界面的小工具（可打包成 exe 分发，说明见 tools/blender-glb/README.md）
python tools\blender-glb\app.py
# 打包：powershell -ExecutionPolicy Bypass -File tools\blender-glb\pack.ps1
#      -WithBlender -BlenderDir <Blender 目录> 会连 Blender 一起做成便携包

# 老入口：放在 Blender 安装目录里（%~dp0 才能找到同级 blender.exe）
E:\blender-5.4.0-release\打开GLB并编辑.bat
# 拖 .glb 上来 = 打开该文件；拖 .blend 上来 = 按普通工程打开

# 仓库内别名，只转发，不重复实现
tools\tripo3d\open-in-blender.cmd
```

⚠️ **老入口不可移植**：那个 `.bat` 里写死了
`E:\SpaceTraveler\tools\tripo3d\blender_paint_setup.py` 与现役飞船的绝对路径，
只把 `blender-5.4.0-release` 目录压缩到别的电脑是跑不起来的。
要分发请用 `tools/blender-glb/`（exe + 可选 Blender 副本，`-WithBlender` 会放
`portable\` 便携标记，把 config 留在包内）。

启动器做的事（`tools/tripo3d/blender_paint_setup.py`）：导入 → 删默认 Cube/Light/Camera
→ 视口切成 Material Preview 并取景 → 把 `image_paint.canvas` 指到内嵌贴图 → 切 Texture Paint。

| 约束 | 为什么 |
| --- | --- |
| 只改了贴图 → 用窗口里下拉框的「仅贴图（几何不动）」 | 它以原始 GLB 为底稿只替换图片字节，几何逐字节保留；完事后还会逐 accessor 校验 |
| 改了网格（倒角、削结构）→ 用「模型+贴图（完整导出）」 | `File > Export > glTF` 会重排顶点、重算法线，几何就变了；窗口版至少会先明示代价 |
| 完整导出后回 `validate_glb.py` 复核面数 / 尺寸 / 贴图 | 完整导出不保证预算 |
| 手工存图那条路：`Image > Save As` 存 PNG，再交给 `replace_texture.py` | 与「仅贴图」等价的命令行做法，保证几何 / UV 一个字节不动 |
| Texture Slots 里必须选中那张 Image | 不选的话画笔新建一张空白图，画完才发现笔触没落在 albedo 上（窗口版已按材质槽位自动选 `base_color`，见 [BUG-0046](../../../docs/bugs/BUG-0046-paint-canvas-picks-wrong-texture.md)） |

Blender **5.4** 的 API 变动（写脚本时会踩）：

| 位置 | 5.4 的写法 |
| --- | --- |
| `shading.studio_light` | 改成 `.exr` 名（`studio.exr`），旧的 `paint.sl` 直接抛 enum 错误 |
| `bpy.ops.screen.screenshot` | 不再接受 `full` 参数 |
| `Material.use_nodes` | 已弃用（Blender 6.0 移除），改用 `material.node_tree` |
| `view3d.view_selected` | 没有选中物体时不取景，视口停在启动默认距离（1 m 的船看着只有 5% 大） |
| 导出贴图像素 | 用 `image.save(filepath=…, format="PNG")`（4.x+ 支持 `filepath` 关键字）。实测与原始 JPEG 解码**逐像素相同**（`max diff = (0,0,0)`）|
| ❌ 不要用 `image.save_render()` 导贴图 | 它会过场景色彩管理（AgX / Filmic 视图变换），颜色整体改变，写回 GLB 后整船偏色 |
| 判断「哪张是底色」 | 不能取材质里第一个 `TEX_IMAGE`：多贴图模型（底色 + MR）会选错。要沿 Principled BSDF 的 `Base Color` 输入往上追（中间常隔 `Separate Color` / `Normal Map`），见 `blender_bridge._trace_image` |

#### 路径 C0W：用 SubCraft 画涂装（不想学 Blender 时的当前路线）

2026-11-06 实测跑通：**GLB 直接导入 → 在 3D 上画 → 导出带贴图的整模**。
完整逐步操作见 [`docs/resources/starship/subcraft-workflow.md`](../../../docs/resources/starship/subcraft-workflow.md)，
本节只讲**怎么选、代价是什么、哪里会踩空**。

**先看选型表，别先装软件**（这一格省过一次真实的浪费）：

| 工具 | 能直接开 `.glb`？ | 结论 |
| --- | --- | --- |
| Blender + [`tools/blender-glb`](../../../tools/blender-glb/README.md) | ✅ | 能做，但界面复杂；细直线/字标要靠 Stencil，见上一节 |
| **ArmorPaint（源码 `main`，C 重写版）** | ❌ **只有 `.obj` / `.blend`** | **否决，不要再编译一遍**。见下面的坑 |
| **SubCraft v0.2.1** | ⚠️ 几何/UV 进得来，**内嵌贴图被丢弃** | 当前选定，代价见下 |

> **判一个绘制工具能不能用的第一件事，是读它导入器的格式分支，不是看官网功能列表。**
> ArmorPaint 的文档/宣传里有 glTF，但 `main` 分支的 `path_mesh_formats()` 只有
> `obj`/`blend`（`base/sources/iron_path.c`、`paint/sources/io/import_mesh.c`），
> 解析库移植了、导入器没接。本次为此 clone 源码 + 下便携 LLVM 编译成功，然后才发现根本打不开 glb ——
> glTF 支持只在老版 Haxe 0.9 的 `import_gltf` 插件里。

**SubCraft 五步（第 2、3 步漏掉任一，看到的就是白模 —— 那不是你点错了）**

1. `New project from a model…` 导入 GLB，`Resolution 2048`、`Template PBR`、单 texture set
2. **看到纯白模型是预期行为**：`crates/mesh/src/import.rs` 的 `load_gltf` 写的是
   `let (doc, buffers, _images) = gltf::import(path)`，`_images` 被丢弃 —— 见
   [BUG-0048](../../../docs/bugs/BUG-0048-subcraft-glb-import-loses-texture.md)。不要去怀疑导入参数
3. 抽原 albedo 铺底：`python tools/tripo3d/extract_texture.py <glb> docs/resources/<cat>/<name>_albedo.jpg`，
   再从 Layers 工具栏的 image 按钮 `Import texture set as a fill layer…` 导入。
   **文件名必须含 `albedo`/`basecolor`/`color`**，否则分类器（`crates/assets/src/texture_maps.rs`）跳过
4. **fill layer 不能画**（会报 `only paint layers can be painted`）：在它**上方**建 paint layer（`Ctrl+Shift+N`）
5. 导出，两条路自己选：

| 导出方式 | 操作 | 产出 | 代价 |
| --- | --- | --- | --- |
| 只导贴图（**默认走这条**） | `Ctrl+Shift+E` → 只勾 Base Color → 再 `replace_texture.py` 贴回原 GLB | 原 1.3 MiB / 原 4096² 不变 | 两步，但几何逐 accessor 可验证 |
| 场景导出整模 | `Ctrl+Shift+E` 窗口**最底部**：格式选 `GLB (single file)` → `Export model + textures` | 单文件、贴图内嵌，几何**实测未变**；文件名 = 网格名，要别的名字就导出后改名 | 见下三条 |

场景导出实测（`lxz01.glb` → 导出件，2026-11-06）：**几何不变，但有三个代价**。

| 项 | 结果 |
| --- | --- |
| 几何 | 三角形 7515 一致、POSITION 包围盒逐位相同；顶点 9294→9296（UV/法线接缝拆分，不是重建） |
| 贴图分辨率 | **降到贴图集分辨率**（2048），原 albedo 是 4096 |
| 材质因子 | 写成 `metallicFactor=1.0 / roughnessFactor=1.0` + ORM 贴图（glTF 标准），原文件是 `metallic=0 / roughness=0.9` 且无 ORM |
| 体积 | 5.34 MiB（三张 PNG）vs 原 1.30 MiB（单张 JPEG）—— **别直接塞进一体机包** |

> **坑：`Export` 窗口比屏幕高时，最底部那行（场景导出）会被裁掉且不能滚动。**
> 本次窗口 977 逻辑点 > 屏幕可用高度，最大化后按钮才出现。找不到导出按钮先想这条，不要以为版本不支持。

> **不打开界面也能核对工程内容**：`.subcraft` 就是个 zip —— `manifest.json`（`schema_version` / `writer`）、
> `document.json`（`texture_sets` → `layers`，每条含 `content.type` = `paint` / `fill`）、
> `mesh.bin`、`resources/<uuid>.png`。本次靠它确认「四条图层、albedo 那条是 fill」，
> 不必去截屏数面板。自动保存副本在 `%LOCALAPPDATA%\SubCraft\recovery\<session>\autosave-NNNN.subcraft`。

**驱动它的方式**：SubCraft 是 egui 自绘界面，UIA 读不到按钮。用
[`tools/ui-auto`](../../../tools/ui-auto/README.md)（Windows 自带 OCR 取坐标 + 注入点击/按键）可以把它跑成全自动，
本次就是用这套完成导出的。**这类自动化不许盲点**：每次点击前先 OCR 确认该坐标确有目标文字。

#### .glb 双击关联：能注册，但最后一步必须手动

```powershell
powershell -ExecutionPolicy Bypass -File tools\blender-glb\associate_glb.ps1          # 安装
powershell -ExecutionPolicy Bypass -File tools\blender-glb\associate_glb.ps1 -Undo    # 撤销
# tools\tripo3d\associate_glb.ps1 现在只是转发到这里（旧文档引用仍可用）
```

关联目标是 `BlenderGLB.exe`（`pack.ps1 -InstallTo <Blender 目录>` 会把它放到
`blender.exe` 旁边）。双击 `.glb` = 启动该 exe → 它拉起 Blender → 导入该文件 → 进绘制模式。
exe 带位置参数即可完成这套动作，`--opensmoke <glb>` 是这条路径的自检入口。

| 事实 | 结论 |
| --- | --- |
| `HKCU\Software\Classes\.glb` 能改成我们的 ProgID | ✅ 可以，`HKCR` 立刻生效 |
| `FileExts\.glb\UserChoice` | ❌ **删不掉**：带哈希校验 + ACL，`reg delete` 返回 `Access is denied`（实测 Build 26200） |
| 后果 | 若 UserChoice 指向一个**已卸载**的 AppX，双击会弹系统的「选取应用」框 |
| 正确做法 | 注册 `Applications\BlenderGLB.exe` + `SupportedTypes\.glb` + `OpenWithProgids`，用户选一次并勾「始终使用」；脚本自动打开 `ms-settings:defaultapps?fileExtension=.glb` 减少点击 |
| 取证方式 | 那个「选取应用」框与设置页都是 XAML 表面，**GDI 截图全白**，只能查注册表 |

**不要**用 SetUserFTA 之类破解 UserChoice 哈希的做法：算法随 Windows 版本变，写错会让
关联彻底失效，收益只是一次点击。也不要再用 `rundll32 shell32.dll,OpenAs_RunDLL`：
Windows 11 上实测不弹窗、静默返回。

| 约束 | 为什么 |
| --- | --- |
| 只替换图片字节，顶点 / UV / 材质因子一律不动 | 这是唯一能保证「不像原来那艘船」不会发生的改法 |
| 长宽比必须与原来一致 | 比例一变 UV 就拉伸 |
| 尺寸可以改（2048→1024） | 顺带把贴图预算压下来，不用另花额度 |
| 改完必须 `validate` + 查看器看 | 图贴错（拿错文件）只靠肉眼看模型才能发现 |

⚠️ **albedo 之外没有 metallic / roughness 贴图**（Tripo 产物通常 `metallicFactor=0`、
`roughnessFactor=0.9`）。所以「金色不够亮」光改 albedo 做不到真金属感；要金属质感得
另做 metallic-roughness 贴图或换材质，那已经超出「换张图」的范围。

#### 路径 C0+：补 metallic-roughness 贴图（工具已备，**先读实测结论**）

```powershell
# 自动按金色色相抠掩码 → 生成 MR 图（G=roughness、B=metallic）→ 接进材质（factor 置 1）
python tools/tripo3d/add_metallic_roughness.py <模型.glb> <输出.glb> --map-out <mr.png>
# 自动抠不准时喂手涂黑白掩码（白=金色，尺寸必须与贴图一致）
python tools/tripo3d/add_metallic_roughness.py <模型.glb> <输出.glb> --mask <mask.png>
```

2026-11-06 在 `starship/hull/v1` 上实测：**收益很小**。

| 版本 | 金属覆盖 | 高光占比 >0.80 | 结论 |
| --- | --- | --- | --- |
| 初版 | 0 | 2.12% | — |
| 保守阈值 | 0.28% | 2.20% | 看不出差别 |
| 放宽阈值 | 1.12% | 2.16% | 看不出差别 |

原因：金纹在贴图里又细又灰（占 0.25% 像素、饱和度中位 0.07），金属度没面积可作用。
**先决条件**：albedo 里的金线已经够宽、够饱和，补 MR 图才有意义。

两条必须记住的工程约束：

| 约束 | 为什么 |
| --- | --- |
| 接 MR 图后 `metallicFactor`/`roughnessFactor` 必须置 1.0 | glTF 是「因子 × 贴图」，留着 0/0.9 会把贴图乘没（工具已处理） |
| 判断金属必须开查看器的「环境反射」 | 金属没有 IBL 只会被直射光点一下，其余全黑，一定误判成「贴图做坏了」 |

### 路径 C：已有模型 → 更精致的重建（⚠️ **2026-11-06 被否决，先读下面这段再用**）

> **否决记录**：2026-11-05 按本节做出 `starship/hull/v2`，量化指标全绿
> （侧视 `goldRatio` 0.002→0.074、仰视 `p05V` 0.149→0.208），但用户 2026-11-06 判定
> **整体观感不如初版**并回退到 `hull/v1`。原因：素模四视图只能表达轮廓，
> 凹槽、环带高低差、面板分块在重建里被平滑；贴图按新几何重画后金线不再嵌在原来的凹槽里。
> 详见 [`docs/bugs/BUG-0044`](../../../docs/bugs/BUG-0044-starship-rebuild-worse-than-v1.md)。
>
> **用之前必须满足**：
> 1. 用户明确接受「形体可能变化」，或明确说「重新做一艘」；
> 2. 只想要「更亮的涂装 / 补金纹」时**不要走本节**——那只是贴图问题，走
>    `models/texture` 单独重贴（不动几何），或用查看器确认问题面后再定；
> 3. 产出后必须**同角度并排**给人看，不能只报指标。

适用：用户看着现有模型说「贴图脏 / 细节糊 / 棱角不分明」，要的是**同一艘船做得更好**，
而不是换一艘。Tripo 没有「模型进、模型出」的接口，所以走
**四视图 → 多视图重建 → 重新贴图**两段式。

**C1. 导出素模四视图（本地做，不花额度）**

```bash
python tools/model-viewer/serve.py --port 8000      # 起查看器
# 浏览器打开 http://127.0.0.1:8000/viewer/index.html?path=<你的.glb>
```
页面控制台里：

```js
// 只要几何：素模（中性灰）。旧贴图再脏也不会被抄进新模型
await window.__modelViewer.exportMultiviews({ outputDir: 'docs/resources/<category>/views', materials: ['clay'] })
```

- 四视图的**光照挂在相机上**（光源随视角转），四张图明暗关系一致。否则 Tripo 会把明暗
  差异当成形体差异，重建出歪的模型
- 每张图按内容裁到 6% 边距。不裁的话机头方向只占画面 8%，重建出来的比例会偏
- 「导出四视图」会在同目录顺手出一张 `bottom-*.png`，**只用于人眼查底部，不要上传**

**C2. 重建几何 + 重新贴图**

```bash
python tools/tripo3d/tripo.py reconstruct --item hull --variant 2 \
  --front .../front-clay.png --right .../right-clay.png \
  --back  .../back-clay.png  --left  .../left-clay.png \
  --model v3.1-20260211 --face-limit 8000 --geometry-quality detailed \
  --texture-quality standard --texture-alignment geometry \
  --texture-prompt "<见下面的涂装提示词>"
```

| 参数 | 为什么这么填 |
| --- | --- |
| `--front/right/back/left` | 只有 `front` 必填，但**只给一面会丢背面**；四面给全，侧视轮廓才对 |
| `--geometry-quality detailed` | 重建的锐度开关。`standard` 会把棱线抹圆，正是要修的毛病 |
| `--texture-alignment geometry` | 贴图按几何对齐。不填会出现「贴图与面板缝错开」的错位感 |
| `--pbr` | ⚠️ 实测反而更差：金纹被拍平成白色（goldRatio 0.075→0.000），背光面出现 p05≈0.035 的死黑，体积从 0.95 MB 涨到 4.7 MB（3 张 2048 贴图）。**除非项目真要金属度/法线，不要开** |

**涂装提示词要写「多、少、多宽、不许什么」**，只写「精致美观」无效。可用的模板：

```
clean aerospace livery, large flat pearl-white ceramic panels with off-white light grey tones,
thin narrow champagne-gold trim strips only along panel edges, gold lines about two centimetres wide,
small gold accents, mostly white surface, bright even albedo, crisp dark seam lines,
no large gold areas, no dirt, no grime, no rust, no scratches, no weathering, no smudges, no text, no logos
```

- **「面积约束」比形容词管用**：`thin narrow ... only along panel edges` + `mostly white surface`
  把金色压回线条；只说 `gold trim` 会得到整块金色（实测 goldRatio 31.8%）
- **负面词要写具体脏东西**：`dirt / grime / rust / scratches / weathering` 逐个点名，
  比 `no dirt` 一个词覆盖得全
- 提示词必须**存进 manifest**（`--texture-prompt` 已自动记录），否则下次说不清 v2 为什么比 v1 白

**C3. 验收用数字，不要只用眼睛**

```bash
python tools/model-viewer/view_stats.py docs/resources/<category>/views/*-texture.png
```

> ⚠️ **数字只用来定位问题，不用来下判决**。2026-11-06 的教训：`hull/v2` 四个指标全绿却被
> 用户否决，因为指标不描述「还是不是原来那艘船」。**判决必须是新旧同角度并排人眼比对**，
> 并写清「哪一面、哪一处」不如旧版。

| 指标 | 用途（定位，不是判据） |
| --- | --- |
| `meanV` / `p05V` | 底面 `p05V` 低于 0.15 → 该面确实暗；v1→v2 实测 0.149→0.208 |
| `gold` | 侧面 3%–10% 说明有金纹且不喧哗；低于 1% 是丢了，超过 20% 是糊成金块 |
| `sharp` | ⚠️ **不可跨资产直接比**：脏贴图的高频噪点会拉高 Laplacian 方差，v1 反而比 v2 高。只在**同一次导出、同一光照**下比 |

导出图必须**同一次会话、同一套光照**才可比：背景色从 0xf2f2f2 改成 0x8f8f8f 之后，
旧图要用 `--background f2f2f2` 才能正确抠出模型区域。

### 路径 D：已有模型的派生变体（已验证，零额度）

适用：**同一造型的小改**——起落架收起、天线放倒、去掉某个凸起。
不要为此重跑重建（会把整机重算、白烧额度），也不要用裁切面（见下面的坑）。

```bash
python tools/tripo3d/retract_gear.py tools/tripo3d/out/starship/hull/v2.glb \
  tools/tripo3d/out/starship/anchor/v1.glb \
  --asset-id starship/anchor/v1 --derived-from starship/hull/v2
```

原理：在**原网格顶点**上沿 Y 做纵向压缩（`--pivot-y` 以上不动，以下按 `--squash` 压回），
几何 / UV / 贴图全部沿用，所以不花额度、不破面、比例与母资产完全一致。

| 坑 | 后果 | 正确做法 |
| --- | --- | --- |
| 用裁剪平面切机腹 | 模型底部变成一条**硬直线**（实测侧视轮廓被削平 60% 长度），看着像被锯掉 | 用压缩，不用裁切 |
| 一次性整圈压 | 机身被压扁、出现腰缩 | 用 `--rear-fins` / `--front-skid` 按 x 区间与 \|z\| 分别给区域 |
| 权重在区间边界跳变 | 腹部出现台阶与折痕 | 所有边界都走 smoothstep；`fade` 不要小于 0.05 m |
| 法线不回填 | 压缩处光照是错的（棱线发亮 / 面片发暗） | 只回填**被移动过**的顶点法线，未动的保留原法线以免抹平面板缝 |

**派生变体也必须进 manifest**：`--asset-id` 会写 `task_type=derived`、`derived_from`、
`credits=0`，并算好 `spatial_variants`。派生资产的 `task_id` 为空是正常的，不要补假 id。

> 要**会动**的起落架（不是压成收起姿态的那一份静态几何）用 `tools/tripo3d/rig_landing_gear.py`：
> 4 骨硬权重 + `gear_retract` / `gear_deploy` 两段 2.0 s 片段，同样是 0 额度、0 Tripo 任务。
> 两者的区别：`retract_gear.py` 只改顶点（一份静态几何），`rig_landing_gear.py` 改的是骨架与关键帧（一份能播的资产）。

#### 路径 D+：机械关节要"能转"时 —— 拆两件，别绑骨（2026-11-30 已验证）

被问「给个会转的镜筒 / 舱门 / 机械臂，加骨骼绑定」时，先看这条，不要直接开 Blender：

| 事实 | 出处 | 后果 |
| --- | --- | --- |
| 机械刚性关节**不许**用骨骼（起落架是单独立例，明写不推广） | ADR-0014 §2.3 | 加骨骼要先开例外 |
| 写关节 `TransformComponent` **不出画**，只有 `playAnimation` + `setTime` 采样才改姿态 | KB `06-api-surface.md` §7.5（模拟器实测） | 带骨骼的关节只能用"线性片段当角度旋钮" |
| Tripo 的绑骨对机械件返回 `riggable=false`（生物件才 `true`） | 技能 §「已有模型要绑骨」 | 骨骼路线必须本地装 Blender |

做法：一套几何拆成「固定件 + 转动件」两个 GLB，转动件的原点烘到关节，运行时
`TransformComponent` 转那一根轴。示例 `tools/tripo3d/split_telescope.py`（望远镜）：

```powershell
python tools/tripo3d/split_telescope.py tools/tripo3d/out/ship/telescope/v1.glb `
  --out-dir tools/tripo3d/out/telescope --stem telescope --height 1.60 --radius-limit 0.115 `
  --asset-id-mount telescope/mount/v1 --asset-id-tube telescope/tube/v1 `
  --derived-from ship/telescope/v1
```

它体现了三个可复用的判据，换别的机械件时照抄思路而不是照抄参数：

1. **判转动件的轴**：转动件（镜筒）是绕自身轴线半径近似恒定的回转体 ⇒ 用上半身 PCA 主轴，
   并**把 Y 分量清零**（寻星镜 / 叉架会带出几度仰角，不清零筒壁会被切出斜口）。
2. **别用连通块分件**：Tripo 产物合并顶点后仍有几十个连通块，分不出"镜筒"和"支架"。
3. **镜像面必须过轴线，不能过包围盒中心**：按包围盒切会切在筒壁侧面（实测 764 / 7,059 面、
   转动件判据零命中）。

**关节区间要量不要猜**：逐 10° 用射线奇偶判据（两个不共线方向都判"在内"才算）查转动件
有没有扎进固定件；v1（Tripo 版）实测 −70°…+70° 安全、+80° 起尾部扫进立柱、−80° 起前端扫到三脚架；
v2（程序化版，见下）实测 −40°…+70°。

#### 路径 D++：构造语义能写死时，直接程序化建，别生成（2026-11-30 望远镜 v2）

被要求「造型要专业 + 某个零件必须朝某个方向 + 分色 + 加一块能换图的屏」时，先判断这几条
**是不是能写成常量**。能写，就不要再调提示词：

| 信号 | 例子（望远镜 v2） | 为什么生成物做不到 |
| --- | --- | --- |
| 有严格角度 / 朝向 | 目镜必须与筒轴 90° 朝上（90° 天顶镜） | 提示词 `eyepiece points up` 出来的是随机斜筒 |
| 有分色要求 | 支架灰黑 `(0.105,0.112,0.122)`、筒身白漆 `(0.885,0.895,0.905)` | 同一提示词三次能出三种色相 |
| 有"可换图的面" | 控制屏 0.186×0.112 m 独占图集一格 + 自发光 | 生成物里没法新增独占材质的区域 |
| 同一处已改过两轮还不对 | v1 支架缺件 / 叉架退化成鞍座 / 三脚架偏细 | 生成是重新掷骰子，不是改这一处 |

做法：`tools/asset/build_telescope.py` 是可抄袭的骨架 —— `Builder`（四边面 + 轴对齐盒 +
任意轴圆柱 / 圆台 / 矩形梁）+ 4×4 格图集（每格一种材质，圆柱侧面按格平铺）+ 单材质导出 +
自带验收（面数 / 包围盒 / 镜像误差 / 软光栅四视图）+ `--check-pitch`（与 `split_telescope.py`
共用射线奇偶判据）。三份 GLB（支架 / 镜筒 / 屏幕）各 1 材质、1024² 贴图，合计 3,186 面。

**什么时候仍然要用 Tripo / 找素材**：有机形体（生物、手作器物、雕花）别程序化；
能用第 0–2 档拿到的也先用（见 `asset-sourcing.mdc`）。程序化的代价是**脚本要自己维护**，
所以只在"构造可以一句话说清、且已经改了两轮还不对"时才切。


### 路径 E：只改面数 / 贴图尺寸 / 格式（接口可用，未验证）

| 需求 | 命令 | 代价 |
| --- | --- | --- |
| 降面数 | `tripo.py decimate --input <task_id/file_token> --face-limit N` | 新任务，消耗额度 |
| 改贴图尺寸 | `tripo.py convert --input ... --texture-size 1024` | 新任务，消耗额度 |
| 换格式 | `tripo.py convert --input ... --format GLTF/FBX/...` | 新任务，消耗额度 |

- 这些命令吃的是**远端 task_id / file_token**，不是本地 GLB；本地已有 GLB 要先 `upload`
- 尺寸对齐**不要**用 `convert`：那会消耗额度；`manifest.spatial` 已经算好缩放与底部偏移

### 路径 F：有机生物（伴飞鸟 / 小兽）——**2026-12-09 实测：形体够、翅膀不够**

适用：需要一个**静态**生物模型（摆件、标本、AI 伙伴的化身），之后要不要绑骨另说。
实测输入：`companion/hummingbird_ruby/v1`（红喉蜂鸟，纯文本，H3.1，30 credits，2.6 min）。

| 项 | 实测 | 判断 |
| --- | --- | --- |
| 面数控制 | 请求 20,000 → 实际 **19,652**（-1.7%） | ✅ H3.1 不超预算 |
| 材质 | 1 个材质、`pbr=true` 出 **3 张 4096²**（albedo JPEG / ORM JPEG / NormalGL PNG） | ✅ 比 P 系列默认只出 albedo 强；但 GLB **11.5 MB**，必须本地降采样 |
| 左右对称 | 顶点镜像吻合 **89.0%**（容差 0.6% 最长轴） | ✅ 生物的对称性够用（硬表面整机只有 0.8–5.5%） |
| 翅膀结构 | **整片"冲浪板"**：没有分离的初级/次级飞羽，羽毛只是画在贴图上 | ❌ 于是"羽毛随气流抖动 / 扇翅时的开合"这类动画根本无法表达 |
| 尾羽 | 融合成一块，无独立羽片 | ❌ 同上 |
| 眼睛 / 喙 | 眼睛是贴图上一块暗斑（无法单独转动/眨眼），喙细长但**没有上下喙分件**（不能张嘴说话） | ❌ 见 ADR-0033 的 D2b/D2c 判据 |
| ORM 通道 | R(AO)=254.7 全白、**G(roughness)=211（≈0.83，方差小）**、**B(metallic)=7（≈0.03）** | ❌ 等于"均匀哑光"；蜂鸟虹彩需要低粗糙度 + 角度相关高光，这张图给不出 |
| 贴图色度 | albedo 平均亮度 84.6、饱和 0.29（同机位扫描件约 116 / 0.30） | ⚠️ 颜色在，但整体偏暗偏灰 |

**结论（写进方案的判据，不用再试一遍）**：

1. 只要"**会动**的生物"，**Tripo 这条路走不通**：它能给你一个像样的静态鸟，但翅膀是一整片，
   所以扇翅/羽毛开合都只能是整体刚体摆动，读起来像纸片。这一轮的实际选择是
   用**扫描件**（AnimalAnimator CC-BY，58 骨、6 段、2K PBR、真飞羽几何）。
2. 要试 Tripo 生物，**先看翅膀/尾巴/眼睛/喙是不是分件**：这三处是"能动"与"是个雕塑"的分界。
   判据是顶视图 —— 分件能看到一根根羽轴，整片只能看到画上去的横条纹。
3. `pbr=true` 对有机体的收益是**normal + ORM 存在**，但 Tripo 写的 roughness 几乎是常数，
   所以"金属感/虹彩"仍然要自己做（`add_metallic_roughness.py` 或按法线分半球改 roughness）。

## 复盘：哪些事当初是临时做的，现在已经写进技能

2026-11-05 生成 `starship/hull/v1` 时，除调用 API 之外还做了一批**技能里没写**的活。
它们每次都必要，所以已全部并入上面的路径 A / 第 6、7 步，不再靠临场发挥：

| 当初临时做的 | 现在写在哪 | 不做会怎样 |
| --- | --- | --- |
| 判定两张图不是正交双视图，才没走 multiview | 路径 A0 | 走错接口，白烧额度、几何错乱 |
| 5 个候选逐一登记面数 / 比例 / 对称 | 路径 A5 | 下次重新试一遍，credits 重复消耗 |
| 用 IoU + 顶点镜像量化「对称」 | 路径 A4 判据表 | 「看起来对称」无法验收，也无法比较变体 |
| 量「修长」的长高比 / 长宽比 | 路径 A4 判据表 | 只能靠嘴争，改不出目标形体 |
| 生成后自己起浏览器看模型 | 第 6 步 + `tripo.py view` | 只看服务端预览图，判不出拓扑缺陷 |
| 复制进 assets、写 `SOURCE.md`、核对哈希 | 第 7 步 | 资产只躺在 `out/`，等于没生成 |
| 在需求表登记「已生成未接线」 | 第 7 步 | 下一个人以为已经接好了 |
| 删掉压瘦图 / 对比图 / 临时脚本 | 第 7 步 | 仓库堆试验残留，分不清哪份是入选稿 |
| 直接把新资产覆盖进 `assets/` | 路径 C 顶部 + `manifest.status` | 被否时要回退，且容易回退错文件 |

2026-11-05 重建 `starship/hull/v2` 时又临时做了一批，同样已并入：

| 当初临时做的 | 现在写在哪 | 不做会怎样 |
| --- | --- | --- |
| 用查看器的离屏渲染导出正投影四视图（光照挂相机、按内容裁切） | 路径 C1 | 用截图当输入，透视与暗角会被抄进几何 |
| 反复推敲涂装提示词（面数面积约束 + 具体污渍负面词） | 路径 C2 | 金色糊成整块（实测 31.8%）、底面发黑 |
| 导出图在同一次会话、同一光照下重拍再比指标 | 路径 C3 | 跨会话比亮度 / 锐度，结论是错的 |
| 想让机腹凸起消失先试了裁切平面 | 路径 D 的坑表 | 底部被削成硬直线，看着像锯断 |
| 派生变体单独登记 manifest（`task_type=derived`） | 路径 D 末段 | 下游以为它有云端 task_id，追溯断链 |

2026-11-06 `hull/v2` 被回退时暴露的问题：

| 当初临时做的 | 现在写在哪 | 不做会怎样 |
| --- | --- | --- |
| 用 `view_stats` 四项指标当作「修好了」的判决 | 路径 C3 顶部 + BUG-0044 | 指标全绿但观感更差，做完一整条流水线才被否 |
| 没有把「新旧同角度并排」列为必做步骤 | 路径 C3、BUG-0044 §6 | 说不出「哪一面不如旧版」，也就没法针对性修 |
| 直接在 `app/src/main/assets/` 覆盖现役资产 | `SOURCE.md` 与 manifest 的 `status` | 一旦被否要回退，且容易回退错文件 |
| 没先试「只换贴图」就整机重建 | 路径 C0 | 本来一次手工改图能解决的事，花了 50 credits 还退化 |

2026-11-06 换绘制工具、导出整模时暴露的问题：

| 当初临时做的 | 现在写在哪 | 不做会怎样 |
| --- | --- | --- |
| 先 clone + 编工具链把 ArmorPaint 编出来，才去验证它能不能开 glb | 路径 C0W 选型表 | 白编译一遍（还下了便携 LLVM）才发现 `main` 分支只认 `obj`/`blend` |
| 把「导入后是白模」当成自己点错了 | 路径 C0W 第 2 步 + BUG-0048 | 反复重导、乱调导入参数、怀疑分辨率选错 |
| 以为「场景导出一定会重建几何」，所以只考虑贴图回填 | 路径 C0W 的导出对照表（已逐项实测） | 要么多绕一道回填，要么反过来把 5.34 MiB 直接塞进一体机包 |
| 靠肉眼估 egui 按钮坐标 | [`tools/ui-auto`](../../../tools/ui-auto/README.md)（OCR 取真坐标） | 点偏、点错、把窗口状态改坏 |
| `Export` 窗口里找不到场景导出按钮就以为不支持 | 路径 C0W 的「窗口被裁且不可滚」坑 | 白白放弃整模导出，退回到只能导贴图 |
| 导出件只核了面数就宣布完成 | 路径 C0W 的三条代价表（分辨率 / 材质因子 / 体积） | 分辨率与体积悄悄劣化，接进包才发现 |

还有四条**判断**是当初靠临场想的，现在固化成规则：

1. **参考图优先于文本**：同一概念只要手上有图，就走 image-to-model。
2. **换 seed 不换说法**：要新造型先换 seed；换 prompt 在图生模式下只会换 seed，不会更可控。
3. **尺寸对齐不花额度**：缩放与底部偏移都在 `manifest.spatial`，不用 `convert`。
4. **工具选型先读导入器，不看功能列表**：能不能直开 `.glb` 是硬门槛，先在源码里找到格式分支
   （`path_mesh_formats()` / `SUPPORTED_EXTENSIONS`）再谈别的。编译一个大软件的代价远高于读一个函数。

## 预置怎么改

`presets/*.json` 的字段分工：

- `style_suffix`：**全局风格**。改这里等于改所有同类资产，慎改；一次性实验用新预置文件
- `negative_prompt`：排除照片感、细长件、透明材质、文字水印——这几类是最贵的失败
- `height_m`：真实世界高度（米），工具据此算导入缩放
- `face_limit`：按类别给死，不要逐条微调
- `items[].subject`：只写**主体**（形态、结构、朝向），不要重复风格词

写 subject 的规则：先写整体形态，再写结构分解，最后写摆放姿态。
例：`a compact ship control console, a sloped top panel with a few flat square screens, a thick base cabinet, standing on the floor`。

> ⚠️ **`style_suffix` 目前是占位**。本项目的美术风格**尚未定**（见
> [`docs/design/README.md`](../../../docs/design/README.md)）。
> 现在这套是"低模风格化"，只保证技术上可用。
> 风格一旦确定，**只改两个预置文件里的 `style_suffix` 一处**，然后按 `dedupe_key` 重跑。
> 改风格前先跟用户确认，不要自己推进。

## API 事实（会踩坑的地方）

- **站点**：国际站 `https://openapi.tripo3d.ai/v3`（文档 `developers.tripo3d.ai`），
  国内站 `https://openapi.tripo3d.com/v3`（文档 `developers.tripo3d.com`）。
  两套账号体系，Key 不能跨区；工具默认**先试国际站、再试国内站**，用 `TRIPO_BASE_URL` 可锁定
- **代理**：国内网络直连 `openapi.tripo3d.ai` 不通（DNS 污染）。工具按
  `TRIPO_PROXY` → `HTTPS_PROXY` → **Windows 系统代理** 的顺序取代理；
  `TRIPO_PROXY=none` 强制直连。`urllib` 自己不读系统代理，是工具读注册表补的
- **Key**：必须是 `tsk_` 开头。`tcli_` 是 client_id，不能鉴权（工具会直接拦下来）
- **`model` 必填**：`text-to-model` / `image-to-model` / `multiview-to-model` 都必须显式传几何模型
  （`P1-20260311` / `P2-20260801` / `v3.x-…`）。不传就是 `400 code=1004`，
  所以 `--dry-run` 阶段就拦（`_validate_task_params`）
- **`negative_prompt` ≤ 255 字符**：超长直接 `400 code=1004`（2026-11-29 实测：243 字符通过、
  260 字符被拒）。负面词要挑最贵的几类，不要堆同义词
- **`face_limit` 区间**：P1 50–20,000；P2 三角面 48–50,000、`quad=true` 时 48–25,000。超区间同样 400
- **异步**：创建任务拿 `task_id`，轮询 `GET /tasks/{task_id}`；间隔 2 s，全局限速 1 req/s
- **创建任务的 POST 不重试、不换区**：5xx 与超时都可能「已接单但回包丢了」，重发会扣两次额度。
  只有 429 会重试；其它情况工具报错并要求先去控制台核对任务记录
- **下载窗口**：`output.model_url` 只有 5 分钟有效期，工具会立即下载。不要手动复制链接延后取
- **seed**：`model_seed` / `texture_seed` 已记录在 manifest，同样的值能复现同一个模型。改风格时保留 seed 可以只换风格不动造型
- **贴图分辨率**：P 系列 `standard` 实测是 **2048×2048**，超过本项目 1024 的预算，`validate` 会 WARN。
  要么接受（内存代价待实测），要么 `convert --texture-size 1024`（另扣额度）
- **朝向**：不要设 `export_orientation`。文档明确警告：后续还有后处理任务时设置它可能静默产出错误朝向。朝向差异在 Spatial Editor 导入侧处理
- **不要**为了对齐尺寸去调 `convert`（会产生新任务、消耗额度）。尺寸与底部偏移已经算在 manifest 的 `spatial` 字段里

## 成本纪律

- 任何会产生任务的命令，先 `--dry-run`
- 单次批量不超过 6 个条目；先看 1 个的预览
- 已存在的资产按 `dedupe_key` 自动跳过，别用 `--force` 试运气
- `--min-credits 500` 兜底，避免额度被打空
- 每次任务结束记录 `credits_consumed`，`manifest` 可看累计

## 产物契约

`tools/tripo3d/manifest.json` 是资产唯一事实来源。新增或替换资产后：

1. 不要手改 manifest 里的 `params` / `sha256`（会破坏可复现性）
2. `spatial.scale` 与 `spatial.pivot_bottom_offset_m` 由工具计算，导入时直接读
   （字段名是 `spatial` 不是 `unity`——本项目没有 Unity）
3. **一份几何多个用途**时看 `spatial_variants`（例如 `exterior` 12 m / `anchor_model` 0.19 m）；
   `target_axis` 写清按包围盒哪一轴量（飞船长度轴可能是本地 X，不一定是 Z）
4. 同一个 `id` 重新生成会覆盖记录，旧文件被新文件替换

接入侧（**以 [ADR-0014](../../../docs/architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.2 为准**）：

- **当前走路径 A**：模型放 `app/src/main/assets/…`，运行时 `Entity.load("asset://…")`
  （`editor-asset/` 模块与 Spatial Tools 插件**都还不存在**，不要照旧文档去建）
- **路径 B（将来）**：`editor-asset/src/main/res3d/...`，构建期由 `Spatial Tools` 编成 `.bundle`；
  触发条件只有"需要在编辑器里摆位 / 调材质 / 用 Timelines"
- 保持 GLB 不转格式（glTF 与 USD 都以米为单位，尺度天然对齐）
- 按 `spatial.scale` 缩放、按 `pivot_bottom_offset_m` 抬升
- 贴图压缩到 ASTC，关闭 Read/Write
- 部件数量按"一间房同时可见"控制，不要做成海量实例

## 首次使用

本工具是从 `CivilizationSandbox` 共享过来的，**没有带凭据**：

```powershell
Copy-Item tools/tripo3d/.env.example tools/tripo3d/.env
# 填三行：TRIPO_API_KEY（tsk_）、TRIPO_CLIENT_ID（tcli_）、按需 TRIPO_PROXY
python tools/tripo3d/tripo.py doctor
```

`doctor` 会对两个站点各发一次真实鉴权请求，输出「Key 属于哪个站点 / 额度多少 / 走哪个代理」。
**先让它退出码 0，再考虑生成。**

当前位置（2026-11-05）：Key 属**国际站**、额度 **4890**、经系统代理 `127.0.0.1:7897`。
额度与网络状态见 [`tools/tripo3d/README.md`](../../../tools/tripo3d/README.md)，
那里才是会随充值/换 Key 更新的地方，本文不重复数字。

## 相关文件

- 工具说明与命令清单：[`tools/tripo3d/README.md`](../../../tools/tripo3d/README.md)
- 模型查看器（生成后自动打开）：[`tools/model-viewer/README.md`](../../../tools/model-viewer/README.md)
- 视图质量体检（暗 / 脏 / 糊 的量化）：[`tools/model-viewer/view_stats.py`](../../../tools/model-viewer/view_stats.py)
- 派生变体（起落架收起这类局部形变）：[`tools/tripo3d/retract_gear.py`](../../../tools/tripo3d/retract_gear.py)
- 机械关节拆件（支架 / 镜筒这类"会转的件"）：[`tools/tripo3d/split_telescope.py`](../../../tools/tripo3d/split_telescope.py)
- 程序化建构造件（严格角度 / 分色 / 可换图面板）：[`tools/asset/build_telescope.py`](../../../tools/asset/build_telescope.py)
- 只换贴图：[`tools/tripo3d/extract_texture.py`](../../../tools/tripo3d/extract_texture.py) · [`replace_texture.py`](../../../tools/tripo3d/replace_texture.py) · [`glb_texture.py`](../../../tools/tripo3d/glb_texture.py)（GUI 与命令行共用的实现）
- 带窗口的贴图替换入口：[`tools/blender-glb/README.md`](../../../tools/blender-glb/README.md)（「仅贴图」导出模式）
- 用 SubCraft 画涂装的完整步骤：[`docs/resources/starship/subcraft-workflow.md`](../../../docs/resources/starship/subcraft-workflow.md)
- 驱动 egui / 自绘界面的软件（OCR + 注入点击）：[`tools/ui-auto/README.md`](../../../tools/ui-auto/README.md)
- 资产许可与优先级：[`asset-sourcing.mdc`](../../rules/asset-sourcing.mdc)
- API 官方文档（国际站，当前 Key 所属）：https://developers.tripo3d.ai/zh/docs
- API 官方文档（国内站）：https://developers.tripo3d.com/zh/docs
