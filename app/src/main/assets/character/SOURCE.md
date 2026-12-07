# SOURCE — 角色模型资产

本目录只放**交付**资产。候选版本留在 `tools/tripo3d/out/`（已被 `.gitignore` 忽略），
避免下游把未采用的模型当现役接入。

| 文件 | 资产 id | 用途 | 状态 |
| --- | --- | --- | --- |
| `crew_member_v1.glb` | `character/crew_member/v1` | 舱内乘员角色：站立女性，身高 1.60 m | **已生成，未接线**（没有任何代码加载它） |
| `crew_member_rigged_v1.glb` | `character/crew_member/v1`（重定向版） | 同一位乘员 + 55 骨 + `idle / walk / run / jump` 四段片段 | 现存交付口径（1.00 m 模型 × `DISPLAY_SCALE`）；**重烘的输入件** |
| `crew_member_fp_rig_v3.glb` | 同上，第一人称重烘 | **现役**（`AvatarRig.ASSET_PATH`）：3 段蒙皮 + 6 块刚性臂链 + 4 个关节球 + 头锚点（9 868 面 / 1 材质 / 55 骨） | 已接线（2026-12-05） |
| ~~`crew_member_rigged_v2_first_person.glb`~~ | 同上，旧拆分 | **作废（2026-12-05 用户反馈"手被切下来"后删除）**：前臂远端 + 手烘成一只原点在手腕的挂件，前臂会绕腕摆 | 已删除 |

## `crew_member_fp_rig_v3.glb` 的来历

不是新生成的模型，是**初始件** `crew_member_rigged_v1.glb` 的离线重烘产物
（几何 / 材质 / 贴图 / 动画原样，只重新分配三角形归属并按关节枢轴组节点）：

```powershell
python tools/asset/build_avatar_fp_rig.py `
  app/src/main/assets/character/crew_member_rigged_v1.glb `
  app/src/main/assets/character/crew_member_fp_rig_v3.glb --verify
```

| 节点名 | 蒙皮 | 第一人称 | 第三人称 |
| --- | --- | --- | --- |
| `BodyCore`（躯干 / 髋 / 腿 / 裙 / 鞋） | 有 | 可见 | 可见 |
| `BodyArms`（肩 → 手整段） | 有 | **隐藏**（刚性链接管） | 可见 |
| `BodyHead`（头 / 脸 / 发） | 有 | **按距离**：眼离头心 < 0.50 m 才藏 | 一般可见 |
| `AvatarFpUpperArmL/R` | **无**（`skins = 0`） | 可见，枢轴 = **肩** | 隐藏 |
| `AvatarFpForearmL/R` | **无** | 可见，枢轴 = **肘**（挂同侧上臂下） | 隐藏 |
| `AvatarFpHandL/R` | **无** | 可见，枢轴 = **腕**（挂同侧前臂下），姿态 = VR 手映射数据 | 隐藏 |
| `AvatarFpJointShoulderL/R` / `AvatarFpJointElbowL/R` | 无 | 可见（球心在枢轴上，堵弯折楔口） | 隐藏 |
| `AvatarHeadPivot` | 无 | 无网格，运行时读平移算头心位置 | — |

三角形按"主导蒙皮骨"归属切分，总面数与 v1 一致（7 671 蒙皮 + 1 941 刚体链 + 256 关节球 = 9 868）。
节点名与父子关系都是运行时契约：改名必须同时改 `AvatarParts`，
见 [`docs/design/avatar-and-locomotion.md`](../../../../../docs/design/avatar-and-locomotion.md) §3.4。

## 生成记录

| 项 | 值 |
| --- | --- |
| 生成方式 | Tripo3D v3 `image-to-model`（图生模型），几何模型 `P2-20260801` |
| 预置 / 条目 | [`tools/tripo3d/presets/character.json`](../../../../../tools/tripo3d/presets/character.json) → `crew_member` |
| 参考图 | [`docs/resources/character/front.jpg`](../../../../../docs/resources/character/front.jpg)（用户 2026-11-15 提供的 5 张设定图之一，正面全身；其余四张未用于生成，原因见下） |
| 任务 id | `04446116-54bd-4be1-9574-55e0f3f66efe` |
| 种子 | `model_seed=1664177208` · `texture_seed=1664177215` |
| 生成日期 | 2026-11-15 |
| 消耗 | 120 credits（另有一次 8000 面上限的试产，共 240） |
| 规模 | 7,671 三角面 · 1 材质 · 1 贴图 1024² · 0 骨骼 / 0 动画 · 1 网格 |
| 交付件 | `crew_member_v1.glb` · 647,552 B |
| sha256 | `fccdeddad6219f3c5829c286c1e448e98d8e01916584b70b781fb9a745126b4a` |
| 许可 | Tripo3D 生成产物，按 Tripo 服务条款用于本项目；参考图由项目负责人提供，仓库内无第三方来源声明 |

### 交付件与 manifest 原稿的差别（只有贴图分辨率）

| 项 | manifest 原稿 `out/character/crew_member/v1.glb` | 交付件 `crew_member_v1.glb` |
| --- | --- | --- |
| 贴图 | 4096×4096（2.89 MB） | **1024×1024**（0.62 MB） |
| 三角面 / 包围盒 | 7,671 / `0.2095 × 0.9995 × 0.2651 m` | 完全一致 |
| sha256 | `b817662b8686c1091705ac45e46e6dec3f5dad1d1c05cebd6cdb8140b9895a66`（manifest 记录） | `fccdedda…` |

做法是本地降采样，**不新起 Tripo 任务、不扣额度**：

```powershell
python tools/tripo3d/extract_texture.py tools/tripo3d/out/character/crew_member/v1.glb `
  docs/resources/character/crew_member_albedo.jpg
# 用 Lanczos 把上面那张缩到 1024×1024，再写回（几何逐 accessor 校验不变）
python tools/tripo3d/replace_texture.py tools/tripo3d/out/character/crew_member/v1.glb `
  <1024 的图>.jpg tools/tripo3d/out/character/crew_member/v1_tex1024.glb
```

`docs/resources/character/crew_member_albedo.jpg` 是 **4096² 的原贴图母版**（2.6 MB），
将来要重画 / 重新降采样都从它出发，不用重新生成模型。

## 为什么只用了正面那一张参考图

用户给了 5 张图（正面全身、背面全身、正面近景、正面中景、侧面半身）。它们**不是正交视图组**：

| 判据 | 实测 |
| --- | --- |
| 画面裁剪比例 | 第 3 张是胸像近景（非白像素宽占比 0.89），第 5 张裁到大腿（0.41），第 1/2 张是全身（0.27 / 0.29） |
| 视角一致性 | 第 5 张是 3/4 侧前视角，不是正交侧视；四张正面的构图尺度互不相同 |

`multiview-to-model` 要求同一尺度、同一机位的正交视图，拿这组图融合会把比例算错。
所以走单张 `image-to-model`，选**正面全身、白底、双臂自然下垂**的第 1 张
（轮廓最干净、四肢没有被遮挡）。

## 导入参数（工具算出，不要手算）

| 项 | 值 |
| --- | --- |
| `scale` | **1.6008**（模型自身高 0.9995 m → 目标 1.60 m） |
| `pivot_bottom_offset_m` | **0.8001**（原点在几何中心，缩放后要在 Y 上抬这么高才落在脚底） |
| 原始包围盒 | `0.2095 × 0.9995 × 0.2651 m`（X × Y × Z） |
| 目标身高 | 1.60 m |

## 朝向

- 模型**面朝本地 +X**（判据：脚趾在 `x ∈ [+0.03, +0.10]`、脚跟 `x ≈ −0.03`；裙摆左右跨度在 Z 轴 0.265 m、前后只在 X 轴 0.183 m；头部后脑发量在 −X 端）
- 本项目 Stage 约定「−Z 为正前方」，所以导入后绕 **Y 轴 +90°** 即可让角色正视房间前方（与 `hull_v1.glb` 的机头处理相同）
- 不要设 `export_orientation` 重新生成：Tripo 文档明确警告后续还有后处理任务时会静默产出错误朝向

## 已知偏差（交付件仍存在）

| 项 | 实测 | 影响 |
| --- | --- | --- |
| 贴图偏暖 | albedo 通道均值 `R160 G144 B139`（参考图前景 `R162 G151 B152`），p90 亮度 212（参考 238） | 白发与白衬衫在受光下偏米灰，不是纯白。属于 Tripo 贴图烘焙的色偏，未做本地色阶修正 |
| 贴图只有 1024² | 从 4096² 降采样 | 脸与眼睛的细节受限；若观感不足再回退 2048² 并实测显存 |
| 静态 | 0 骨骼 / 0 动画 | 只能整件摆放。要做姿态变化得走 [ADR-0014](../../../../../docs/architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.3 的有机形变例外（≤72 骨 / 4 权重） |
| 面部精度 | 7,671 面按全身分配，五官靠贴图表达 | 近距离（<0.5 m）看会显扁；舱内摆位建议 ≥1 m |
| 对称性 | 挎包与刘海本就左右不对称（参考图如此） | 不要按"对称件"处理 |

## 取证与四视图

`docs/resources/character/views/` 是查看器导出的正交四视图（图里 `front` = 相机在 **+X**，
所以 `front-*.png` 就是角色正面；`right/left` 是两侧，`back` 是背面）。两套材质：

- `*-texture.png`：带贴图，人眼看观感
- `*-clay.png`：中性灰素模，看拓扑与明暗关系

复现：`python tools/tripo3d/tripo.py view --asset character/crew_member`，页面点「导出四视图」。

## 相关记录

- 变更报告：[`docs/changes/2026-11-15-character-crew-member-asset.md`](../../../../../docs/changes/2026-11-15-character-crew-member-asset.md)
- 预置与预算口径：[`model-generation/SKILL.md`](../../../../../.cursor/skills/model-generation/SKILL.md)
- 资产许可：[`asset-sourcing.mdc`](../../../../../.cursor/rules/asset-sourcing.mdc)
