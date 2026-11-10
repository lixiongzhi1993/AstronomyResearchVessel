# BUG-0046：贴图绘制画布指到金属度图，画上去「等于没改」

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-06 |
| 最后更新 | 2026-11-06 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `tools/blender-glb`（工具，非 app）；间接触及 `starship` 资产 |
| 回归锁 | `python tools\blender-glb\selftest.py` 第 7/8 步（画布名必须落在 `roles=['base_color']` 的那张）；`gui_selftest.py` 第 5 步走同一条 `_painted_texture` 路径 |
| 相关文档 | [修改报告：仅贴图导出](../changes/2026-11-06-glb-texture-export-mode.md) |

## 1. 现象（关键词优先，写用户原话）

> **本轮没有用户原话**：接入「仅贴图」导出时自查发现（要按角色挑贴图，才注意到画布是按节点顺序挑的）。

| 关键词 | 说明 |
| --- | --- |
| `image_paint.canvas` | 出问题的设置点 |
| `TEX_IMAGE` | 旧代码挑选依据 |
| 金属度 / roughness / metallicRoughness | 可能被误指的那张图 |
| 画了没变化 | 用户视角的现象：涂完导出，模型外观没变（因为涂的是 MR 图） |

**可观察的行为**：

- 导入带两张贴图的模型（`hull/v1_mr.glb`：底色 + MR）时，旧代码取材质里
  **第一个** `TEX_IMAGE` 节点当画布；节点顺序不由语义保证，可能拿到 MR 图。
- 在 MR 图上涂色不会改变外观（MR 的 G/B 通道只影响金属度与粗糙度），
  而且会**破坏**这两条通道，属于静默毁数据。

**不成立的行为**（用来排除误解）：

- 不是「贴图没内嵌」：两张图都在 GLB 里，`read_slots` 能正常列出。
- 不是「画布没设置」：canvas 确实被设置了，只是设到了错的那张。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | Blender 5.4 / `tools/blender-glb/blender_bridge.py` |
| 前置 | 模型的材质里有多张 `TEX_IMAGE`，且底色不是第一个节点 |
| 步骤 | 1. 用工具打开 `v1_mr.glb` 2. 看 `image_paint.canvas` 是哪张 |
| 触发概率 | 取决于 Blender 导入时的节点顺序；`v1_mr.glb` 实测底色恰好在前面，属**潜在**缺陷 |

## 3. 根因

**一句话**：`_enter_paint_mode` 用「材质里第一个 TEX_IMAGE 节点」代替「底色彩图」，
而两者没有必然关系。

- 根因 A（`blender_bridge.py:_enter_paint_mode`）：遍历节点取第一个 `TEX_IMAGE`
  就 `break`，没有任何角色判断。
- 根因 B（同文件）：旧代码只看 `obj.data.materials[0]`，多材质模型上看不到其余材质的贴图。

**为什么以前没发现**：项目此前的资产只有一张贴图（`hull/v1.glb`），
「第一张」必然就是唯一的底色图，缺陷被数据结构掩盖。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `_trace_image()`：沿节点链（Separate Color / Normal Map / Map Range）往上追到真正的 `TEX_IMAGE` | `blender_bridge.py:_trace_image` |
| 2 | 新增 `_image_roles()`：按 Principled BSDF 的 Base Color / Metallic / Roughness / Normal / Emission 槽位给贴图打角色 | `blender_bridge.py:_image_roles` |
| 3 | `_enter_paint_mode` 优先选角色为 `base_color` 的贴图，并遍历全部材质槽 | `blender_bridge.py:_enter_paint_mode` |

**不变式**（修复后必须一直成立的那句话）：

> 进入贴图绘制模式后，`image_paint.canvas` 所指贴图的角色必须包含 `base_color`，
> 除非模型根本没有底色彩图（此时应明确不进入绘制模式）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| Blender 内实测（`hull/v1_mr.glb`，两张贴图） | `canvas=Color_8b09…`，`canvas_roles=['base_color']`，`object_mode=TEXTURE_PAINT` | `真机已验证`（本机 Blender 5.4 实测） |
| 角色表 | `Color_8b09… → ['base_color']`、`Image_1 → ['metallic_roughness']` | `真机已验证` |

**未验证的部分**：

- 没有用「底色节点排在 MR 之后」的模型做反向验证（项目内暂时没有这种资产）；
  判据本身是「按角色选」而不是「按顺序选」，不依赖顺序。

## 6. 复测清单（每次改桥接脚本后）

```powershell
# 源码级：真启动 Blender，第 7/8 步专门验「画布是底色图」
python tools\blender-glb\selftest.py --blender <blender.exe> --glb tools\tripo3d\out\starship\hull\v1_mr.glb

# 走按钮那条路径：工作线程里 _painted_texture 取的必须是底色图
python tools\blender-glb\gui_selftest.py --blender <blender.exe> --glb tools\tripo3d\out\starship\hull\v1_mr.glb

# 冻结后：同一件事由 --selftest 的第 4 步（export_images）间接覆盖
out\BlenderGLB.exe --selftest --blender <blender.exe> --glb <带两张贴图的模型.glb>
```

日志 / 人眼判据：

- `selftest.py` 打印 `[8] paint_mode OK  画布=<名字>`，该名字必须在 `export_images`
  的返回里带 `roles=['base_color']`。指到 `Image_1`（MR 图）就是回归。
- 必须用**带两张贴图**的模型跑（`v1_mr.glb`）；只有一张图的模型验不出这个缺陷。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **「节点顺序」不是语义**。任何按「第一个 / 最后一个」挑关键数据的代码，
   都是在赌上游的排序，换个资产就会静默错。
2. 多贴图资产是这类缺陷的试金石：只要项目开始出现第二张图，所有
   「取第一张」的地方都要重新审一遍。
3. 静默毁数据比崩溃更糟：涂错图不会报错，只会让「导出后没变化」这种玄学现象出现。

**如果只能留一句**：按角色挑贴图，不要按节点顺序挑。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-06 | Blender 5.4 本机 | 材质有多张 `TEX_IMAGE` | —（首次） | — |

## 9. 未决 / 边界

- 角色判定只覆盖 Principled BSDF 的五个常规槽位；用了自定义节点组（NodeGroup）
  且内部才连贴图的材质会追不到（`_MAX_NODE_DEPTH=5` 且只走 `node.inputs`）。
  这类材质会让 `_export_images` 漏图，表现为「Blender 里没有可导出的贴图」。
