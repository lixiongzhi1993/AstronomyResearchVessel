# 资料来源：`props/instruments`（水晶化的中心乐器：钢琴 / 琵琶）

- 采用日期：2026-12-08（用户指定这两件作为「天体唱片机的中心乐器」）
- 来源档位：**第 2 档「公开可商用素材」**（钢琴 Grab3D、琵琶 Mint，均 CC0 1.0）
- 原始下载件在 `tools/asset/out/candidates/`（该目录被 `.gitignore` 忽略，不进仓库），
  许可原文与检索记录见 [`tools/asset/out/candidates/SOURCE.md`](../../../../../tools/asset/out/candidates/SOURCE.md)
- 水晶化加工脚本：[`tools/asset/build_crystal_instruments.py`](../../../../../tools/asset/build_crystal_instruments.py)
- 材质口径与铃铛（`props/bell/SOURCE.md`）**完全同源**：`transmission 0.68` / `ior 1.55` /
  `volume thickness 0.15 m` / 无贴图，三件水晶摆在一起是同一套光学设定

## 一、工程内交付件

| 项 | 钢琴 | 琵琶 |
| --- | --- | --- |
| 工程内路径 | `app/src/main/assets/props/instruments/piano_crystal_v1.glb` | `app/src/main/assets/props/instruments/pipa_crystal_v1.glb` |
| 候选原件 | `grab3d_piano_light_crystal.glb` | `mint_pipa_crystal.glb` |
| 文件大小 | 1,261,652 B（1.20 MiB） | 1,714,296 B（1.63 MiB） |
| 三角面 | 15,606 | 19,534 |
| 顶点级包围球半径 | **1.3187 m**（球心 `(0, 0.9071, −0.2850)`） | **0.9572 m**（球心 ≈ 原点） |
| 装进 20 cm 球的缩放 | **0.0758** | **0.1045** |
| 朝向 | +Y 向上；琴凳节点 `grand-piano_bench` 可单独禁用 | +Y 向上；装配时绕 X 轴后仰 12° |

> 尺度换算与锚点的可执行定义在
> [`MusicBoxAssets`](../../../../../app/src/main/java/com/spacetraveler/musicbox/adapter/MusicBoxAssets.kt)，
> 本文只留依据：需求要求「乐器装进直径 20 cm 的球形空间」，所以缩放 = `0.10 / 包围球半径`，
> 并且**把包围球球心搬到公转圆心**（不是模型原点、也不是包围盒中心）。

## 二、出处与许可

| 项 | 钢琴 | 琵琶 |
| --- | --- | --- |
| 资产页 | <https://grab3d.com/models/music/grand-piano/> | <https://mint.gg/free-3d-models/pipa-lute> |
| 许可 | **CC0 1.0 Universal**，随包 `LICENSE.txt` 有原文 | **CC0 1.0 Universal**，站点页面声明 |
| 证据强度 | 强（随包许可文件） | 中（只有页面声明，无随包许可文件） |

## 三、已知边界

1. 两件都没有贴图（水晶颜色来自体积吸收），所以**不会**出现"贴图丢了变白模"的问题。
2. 模拟器上「透明 + 折射」的实际观感未验证（材质走 `KHR_materials_transmission`，
   与铃铛同一条通道）；本项目的验收只判**在不在画、位置对不对**，不判折射好不好看。
3. 钢琴的琴凳是独立节点，按需求**隐藏**（`MusicBoxAssets.PIANO_BENCH_NODE`）。
4. 缩放后乐器最小特征（琴键、弦）在 20 cm 球上只有毫米级 —— 这是需求给的尺寸，不是缺陷。
