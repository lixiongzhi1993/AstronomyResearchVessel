# BUG-0275：烘赛璐璐把角色脸烘坏（睫毛/眼线变黑块、肤色发灰）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-05 |
| 状态 | 已修复 · 资产换回母本材质（工具护栏已加），真机未验 |
| 复现次数 | 1（2026-12-05 用户看正面取景后报告） |
| 影响模块 | `tools/asset`（资产管线，不在运行时代码里） |
| 回归锁 | 无 JVM 测试；判据是"底模与母本同光栅化出图逐像素相同"（见 §5） |
| 相关文档 | [修改报告 §6](../changes/2026-12-04-avatar-shibu-retarget-and-toon.md) · `tools/asset/out/character/SOURCE.md` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「正面脸部效果被破坏，如果无法很好地修改材质，则直接使用原模型」

| 关键词 | 说明 |
| --- | --- |
| `脸部效果被破坏` | 用户口径 |
| `睫毛变成黑块` / `眼线盖住眼睛` / `眉毛变粗块` | 最显眼的形态 |
| `肤色发灰` / `脸发脏` / `脸没有原来的粉色` | 第二显眼的形态 |
| `发片变白板` / `头发是硬块` | 同一根因在头发上的表现 |
| `toonify` / `toonify_avatar.py` / `赛璐璐` / `色阶` / `KHR_materials_unlit` | 检索用 |

**可观察的行为**：

- 用 `tools/asset/preview_avatar_views.py` 或任意 glTF 渲染器打开 `sendagaya_shibu_v3_toon.glb`，
  正面看：眼线 / 睫毛 / 眉毛是**实心黑色块**，完全盖住眼睛；脸颊与额头是**灰白**，没有母本的粉色；
  头发前片是**不透明白板**，发缝消失。
- 同一套几何、同一视角打开 `sendagaya_shibu_v1.glb`（图集版）或母本 `sendagaya_shibu_source.vrm`，
  脸是正常的。

**不成立的行为**（用来排除误解）：

- 不是"重定向把脸扭坏了"：v3 的脸部顶点位置与 v1 逐字节相同（v3 只改贴图与材质字段）。
- 不是"贴图被降采样糊了"：v3 的三张图集仍是 1024²，与 v1 同尺寸；变黑的是**透明度丢了**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | JVM / 离线（纯 Python 工具，不需要模拟器） |
| 前置 | `sendagaya_shibu_v2_rigged.glb`（或任何 17 材质、带 `KHR_materials_unlit` 的 VRM 导出版） |
| 步骤 | 1. `python tools/asset/toonify_avatar.py <v2> out.glb --bands 3 --emissive 0.55` 2. 用任意渲染器看正面 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：烘色阶的脚本把贴图当 RGB 处理，alpha 整条丢了；而这份模型本来就已是
`KHR_materials_unlit` 的赛璐璐观感，再乘一层明暗＝第二遍上影。

### 根因 A（`toonify_avatar.py: read_texture` + 写出）：丢 alpha

`Image.open(...).convert("RGB")` 把 RGBA 压成 RGB，重新编码 PNG 时 alpha 通道不存在了。
材质字段里的 `alphaMode` 仍是 `BLEND` / `MASK`，但贴图没有 alpha ⇒ 所有"靠透明度出形状"的
部件变成满覆盖的实心块：

| 材质 | `alphaMode` | 原贴图 | 丢 alpha 后 |
| --- | --- | --- | --- |
| `FaceEyelash` / `FaceEyeline` / `FaceBrow` | BLEND | 1024×256 RGBA | 整片黑色矩形盖住眼与眉 |
| `EyeIris` | MASK | 1024×512 RGBA | 虹膜方形块 |
| `Hair_01` / `Hair_02` | MASK (512×1024) | 发片镂空 | 白板 |
| `HairBack` | BLEND | 1024×1024 | 实心 |

**这条能单独造成现象**，不需要根因 B 成立。

### 根因 B（`toonify_avatar.py: band_of` 全体适用）：重复上影

母本 17/17 材质都挂 `KHR_materials_unlit` —— VRoid 在 MToon 里已经把明暗（脸颊阴影、
发丝分层、衣褶）画进了贴图。脚本再按面法线乘三档 `N·L`，等于给画好的画再盖一层灰：

- 脸的肤色纹理本身含粉色阴影，乘 0.55/0.78 后变成灰白；
- 眼睛高光、虹膜的细节被压暗，眼白也不再是纯白。

**这条也能单独造成"脸发灰"**，但不会让睫毛变黑块。两条同时成立时，观感最差。

**为什么以前没发现**：验证只看了三件事——材质数、烘焙覆盖率、three.js 四视图缩略图。
覆盖率是"画到了多少纹素"，与 alpha 无关；四视图缩略图把脸压到 40 px，看不出睫毛变黑块。
判据里缺了"与母本同一视角逐像素/放大对比"这一条。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 资产换回母本材质（不作二次加工）：`sendagaya_shibu_v4_rigged_source_materials.glb` | `tools/asset/prepare_avatar_base.py`（新） |
| 2 | 烘色阶脚本全程 RGBA，alpha 原样写回 | `tools/asset/toonify_avatar.py` |
| 3 | 遇 `KHR_materials_unlit` 材质直接跳过并打印名单；全跳过则报错退出、指路 `prepare_avatar_base.py` | 同上 |
| 4 | 作废产物移入 `archive/2026-12-04/rejected/`，文件名带 `_rejected` | — |

**不变式**：

> 任何"改材质"的资产管线，输出与母本在同一视角、同一光栅器下**逐像素相同**（未改动材质时），
> 或者差异必须能被一句可复现的理由解释。alpha 通道与 `alphaMode` 必须同进同出。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 图集贴图 `mode` 检查（v1 vs v3） | v1/v2 三张图集是 `RGBA`，v3 同样三张是 `RGB` ⇒ alpha 丢失被确证 | 离线已验证 |
| 材质扩展检查 | 母本 17/17 材质带 `KHR_materials_unlit` ⇒ 二次上影的前提成立 | 离线已验证 |
| v4 底模 vs 母本 VRM 四视图逐像素 | 平均绝对差 **0.000**、最大差 **0**（front 与 head 两视图） | 离线已验证 |
| 护栏生效 | `toonify_avatar.py` 对 v4 底模直接退出码 1，打印 17 个被跳过的 unlit 材质 | 离线已验证 |
| 引擎内 `KHR_materials_unlit` 是否生效 | **未验证**（资产还没接进 APK） | 未验证 |

**未验证的部分**：

- 引擎是否尊重 `KHR_materials_unlit`。若不尊重，模型会按 PBR 受光（偏暗但结构正确），
  需要接进 APK 后实测一次。

## 6. 复测清单（每次改资产管线后）

```powershell
# 1) 底模必须与母本同观感（两视图各跑一次，平均绝对差应为 0）
python tools/asset/preview_avatar_views.py tools/asset/out/character/sendagaya_shibu_v4_base_source_materials.glb .tmp_avatar_preview\v4base
python tools/asset/preview_avatar_views.py "tools/asset/out/character/archive/2026-12-04/sendagaya_shibu_source.vrm" .tmp_avatar_preview\src

# 2) 材质数量与贴图通道检查（mode 必须是 RGBA 或与母本一致）
python tools/asset/prepare_avatar_base.py "tools/asset/out/character/archive/2026-12-04/sendagaya_shibu_source.vrm" .tmp_avatar_preview\_check.glb

# 3) 护栏：对 unlit 模型跑烘色阶必须报错退出，不能产出文件
python tools/asset/toonify_avatar.py tools/asset/out/character/sendagaya_shibu_v4_base_source_materials.glb .tmp_avatar_preview\_should_not_exist.glb
```

人工 / 日志判据：

- 正面取景下，睫毛 / 眼线 / 眉毛必须是**细线**，不能是实心块；头发前片必须能透出发缝。
- 任何"输出贴图"的脚本，跑完要抽一张 PNG 读 `mode`：源是 RGBA 就必须是 RGBA。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"改材质"的验证只看缩略图会漏掉最贵的那部分**。脸占全身不到 5% 面积，缩略图里
   睫毛变黑块只是"眼睛有点深"。判据必须是正面放大 + 与母本同视角对比。
2. **透明度是材质的一部分，不是贴图的附属品**。碰 `alphaMode` 材质的任何图像处理，
   第一步先把 alpha 单独取出来，最后一步再合回去。
3. **先问"这个模型需不需要它"**。`KHR_materials_unlit` 就是"我已经是平涂"的声明；
   给 unlit 模型烘明暗，与给黑白照片再上一层滤镜一样，只会更脏。
4. **工具该有护栏**。能自动判断"这批材质不适合处理"时，就报错退出，
   不要生成一个"看起来跑通了"的废件。

**如果只能留一句**：改材质脚本先保 alpha、再判 unlit，验证一律正面放大对比母本。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | 离线（用户看正面取景） | 对 `v2_rigged.glb` 跑 `toonify_avatar.py --bands 3` | —（首次） | — |

## 9. 未决 / 边界

- 引擎侧未验（见 §5）。
- 如果将来确实要赛璐璐：正确路线是自建着色器（要解决逐像素 alpha 与蒙皮），
  不是二次烘贴图；这条路尚未评估。
