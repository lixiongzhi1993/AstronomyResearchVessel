# 矩形传送门门框（交付件：`portal_frame_slim_v1.glb`）

**交付的就是瘦身版**（`portal_frame_slim_v1.glb`）。标准版只留在 `tools/tripo3d/out/` 作备查，
**不进 `assets/`**——两版同时躺在交付目录里会让下一个接线的人不知道该加载哪个。

| | **交付：瘦身版** | 备查：标准版（不进 assets） |
| --- | --- | --- |
| 工程副本 | **`portal_frame_slim_v1.glb`（922 KB）** | —（只在源资产目录） |
| 源资产 | `tools/tripo3d/out/portal/portal_frame_slim/v1_sym_fitted.glb` | `tools/tripo3d/out/portal/portal_frame/v1_sym_fitted.glb` |
| sha256 前 16 位 | `077c4823feec363a` | `75b0bea6bd58d379` |
| Tripo 预置条目 | `portal_frame_slim` | `portal_frame` |
| 面数 | 7,968 | 7,750 |
| 包络（X 宽 / Y 高 / Z 厚） | 1.700 × 2.200 × **0.300 m** | 1.700 × 2.200 × 0.550 m |
| 净开口（中高处，沿厚度轴无遮挡） | **1.190 × 1.911 m** | 0.638 × 1.815 m |
| 侧梁宽 | **0.255 m / 侧** | 0.531 m / 侧 |
| 上梁 / 下门槛 | 0.165 / 0.124 m | 0.385 / 0.000 m |
| 素材来源 | Tripo `text_to_model`（`portal_frame_slim`）+ `align_portal.py` 归位 | Tripo `text_to_model`（`portal_frame`）+ 同一套归位 |

- 生成方式：**Tripo3D `text_to_model`** 出形体 + 本地归位 `python tools/tripo3d/align_portal.py`
  （切半镜像 / 朝向 / 尺度 / 贴图降采样 / 抽自发光）
- 生成日期：2026-11-29
- 许可：Tripo 生成、项目自用；无第三方素材、无第三方贴图 → 无署名义务
- 状态：**已交付、已通过预算校验、未接线**（没有任何 Kotlin 代码加载它）
- 索引：两个已选定资产的路径 / 尺寸 / 朝向速查见 [`../ASSETS.md`](../ASSETS.md)

## 为什么是 Tripo（推翻了「先程序化」的结论）

| 依据 | 原文 / 数字 |
| --- | --- |
| 用户明确要求 | 2026-11-29「依旧改为tripo生成，要求有科技感」 |
| 程序化版本被否 | 程序化放样（`tools/asset/build_portal_frame.py`，316 面）在模型查看器里**侧面边框有明显接缝**，用户截图指出「如图所示，侧面边框有缺陷」 |
| `asset-sourcing.mdc` 第四节 | 「对某个具体资产说『生成一个 X』」或「改用 Tripo 生成」属**明确要求**，跳过复用 / 程序化档 |

## 为什么要有瘦身版

标准版的净开口只有 **0.638 m 宽**——正面的白梁看着 0.36 m，但内壁往里收，实际能穿过的宽度不到 0.64 m，
用户判定「边框太厚了」。瘦身版把侧梁从 0.531 m 降到 **0.255 m**、净开口抬到 **1.190 m**，
厚度同时从 0.55 m 压到 0.30 m（"画框"式浅框，不再是深隧道）。

## 坐标与贴图

| 项 | 约定 |
| --- | --- |
| 轴心 | 底面中心：`min y = 0`、X 居中、Z 居中 |
| 朝向 | 正面朝 **−Z**、`+Y` 向上（导入后不需要绕 Y 旋转） |
| 材质 | 1 个 PBR；底色 **1024² JPEG(q88)** + 自发光 **1024²**（从底色按 `B > R+15 且 B > G+15` 抽紫像素，扩散 2 px） |
| `emissiveFactor` | `[1, 1, 1]`（glTF 倍率上限 1.0；没写 `KHR_materials_emissive_strength`） |
| 对称 | 顶点最大镜像误差 **0.000 mm**（切半 + 镜像，确定性对称） |
| 校验 | `tripo.py validate --max-triangles 8000 --max-texture 1024` 两个都 **PASS** |

## 已知限制（不要当成缺陷重新修一遍）

1. **没有碰撞体**：站立判定仍按平面内距离算，与现有传送门同一条理由。
2. **门洞里没有"另一个世界"**：想要门后是另一处场景必须靠 Port（`PortalComponent`）。
3. **中缝是镜像面**：正面留一条竖直的贴图对称缝（几何连续、无缺口）。
4. **有 0.124 m 门槛**：跨进去要抬脚；觉得高可以把门洞下沿的梁压到 0.06 m 重跑归位（0 credits）。
5. **未在引擎里渲染过**（`未验证`：模拟器 / 真机）：观感只在离线预览 + 模型查看器里确认过。
6. **标准版不在交付目录**：它是瘦身版之前的候选（净开口只 0.638 m），源文件留在
   `tools/tripo3d/out/portal/portal_frame/`，要对比就在模型查看器里按路径打开，别往 `assets/` 拷。

## 额度

Tripo 余额 **945 → 285**（本次会话实际扣费 **660**，其中本目录两个保留版本各 110：
`portal_frame` v1 + `portal_frame_slim` v1 = **220**；其余 440 花在被弃用的候选与早期试产上，
逐条见 `tools/tripo3d/manifest.json` 的 `credits` 字段）。本地归位 **0 credits**（可无限重跑）。

## 复现

```powershell
# 1) Tripo 出形体（110 credits / 次；同 prompt + 同 seed 命中 manifest 去重、不重复扣费）
python tools/tripo3d/tripo.py generate --preset portal --item portal_frame_slim --dry-run
python tools/tripo3d/tripo.py generate --preset portal --item portal_frame_slim --no-view

# 2) 本地归位（0 credits）：切半镜像 + 正面 −Z + 1.70×2.20×0.30 m + 贴图 1024² + 自发光
python tools/tripo3d/align_portal.py tools/tripo3d/out/portal/portal_frame_slim/v1.glb `
    --out tools/tripo3d/out/portal/portal_frame_slim/v1_sym_fitted.glb `
    --side minus --height 2.20 --width 1.70 --max-depth 0.30

# 3) 校验 + 查看
python tools/tripo3d/tripo.py validate tools/tripo3d/out/portal/portal_frame_slim/v1_sym_fitted.glb --max-triangles 8000 --max-texture 1024
python tools/tripo3d/tripo.py view --path tools/tripo3d/out/portal/portal_frame_slim/v1_sym_fitted.glb
```

---

# 地表传送出口台（交付件：`teleport_pad_v1.glb`）

出舱后脚下那块 1 m 见方的传送出口台。**与原门框是两个独立资产**，不要混为一件。

| 项 | 值 |
| --- | --- |
| 工程副本 | `app/src/main/assets/portal/teleport_pad_v1.glb`（**671,096 B**） |
| 原始资产 | `docs/传送出口.glb`（893 KB，5,948 面 / 9 mesh / 9 材质 / 4 贴图，水平 9.14 × 8.93 m） |
| sha256 前 16 位 | `0322e000336258a1` |
| 面数 / 材质 | **2,801 面 / 9 材质**（原始 5,948 面） |
| 包络（X 宽 × Y 高 × Z 深） | **1.000 × 0.1659 × 0.9776 m** |
| 水平最大半径 | **0.506 m**（对角线方向） |
| 贴图 | 1×1024² PNG（法线，由 2048² 降采样）+ 3×JPEG（底色 / 两张自发光） |
| 轴心 | 底面中心：`min y = 0`、X/Z 居中 |
| 朝向 | 无需额外旋转（导入直接用） |
| 作者 / 来源 | **DevPoly3D** — <https://sketchfab.com/DevPoly3D>，作品 "Sci-Fi Platform / Teleporter Pad–Unity & Unreal"，<https://sketchfab.com/3d-models/sci-fi-platform-teleporter-padunity-unreal-ec178b39b6da429ea8d5a26f0981be77> |
| 许可 | **CC BY 4.0** — <https://creativecommons.org/licenses/by/4.0/>（署名义务见 `docs/asset-attribution.md`） |
| 修改 | 减面（5,948 → 2,801）、法线贴图 2048² → 1024²、整体缩放到水平最大边 1.0 m、底面归零、X/Z 居中 |
| 加工脚本 | `tools/asset/process_teleport_exit.py`（可重跑） |
| 状态 | **已交付、已接线**（`EgressHatchRig` 加载；未做引擎内观感验收） |

## 尺寸口径

用户要求"水平大小压缩到 1 平方米范围内"。取**最大水平边 = 1.0 m**：
X ∈ [−0.500, +0.500]、Z ∈ [−0.4888, +0.4888]，水平外接矩形 **1.000 × 0.9776 m² ≤ 1 m²**，
最大水平半径 0.506 m。弹窗退出半径 `EgressPrompt.EGRESS_EXIT_RADIUS_M = 0.51 m` 就是按它定的
（站在台子外沿以内才显示，走出外沿即消失）。

## 复现

```powershell
python tools/asset/process_teleport_exit.py
```
