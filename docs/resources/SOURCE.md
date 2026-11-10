# SOURCE — `docs/resources/` 下的飞船模型

| 文件 | 来源 | 许可 | 说明 |
| --- | --- | --- | --- |
| `shipland.glb` | 项目负责人自建（SubCraft v0.2.1 导出，`asset.generator = SubCraft`） | 自有资产（`asset-sourcing.mdc` 第 1 档） | 起落架**放下**构型。1 node / 1 mesh / 1 primitive，7,515 三角面、1 材质、3 张 2048² 贴图（BaseColor + ORM + Normal），包围盒 **1.000 × 0.347 × 0.813 m**，机头 **+X**、Y 向上、原点在包围盒中心 |
| `shipland_rigged.glb` | 本地派生（`tools/tripo3d/rig_landing_gear.py`，Blender 5.4 无头） | 同上（派生自 `shipland.glb`） | 同一份几何 + **4 根骨 + 两段动画**。`manifest` id `starship/shipland_rig/v1`，`task_type=derived`、`credits=0`、sha256 见 manifest |
| `shipfly.glb` | 项目负责人自建（SubCraft 导出） | 自有资产 | 舱内**锚点模型**现役资产，机身 0.19 m 那一套；详见 [`starship/SOURCE.md`](starship/SOURCE.md) 与 [`changes/2026-11-06-anchor-model-shipfly-glb.md`](../changes/2026-11-06-anchor-model-shipfly-glb.md) |

## `shipland_rigged.glb` 的骨架与动画

| 项 | 值 |
| --- | --- |
| 骨 | `hull_root` · `gear_nose` · `gear_main_L` · `gear_main_R`（共 4 根；后三根挂 `hull_root`） |
| 权重 | 硬权重：每顶点 1.0 只归一根骨（机械件不做过渡带） |
| 动画 | `gear_retract`（放下 → 收起）· `gear_deploy`（收起 → 放下，逐帧反向） |
| 时长 / 帧率 | 各 **2.0 s** / 24 fps / 49 帧 / 每骨 9 个关键帧 |
| 动作 | 前起落架绕 glTF Z 转 −95°；左右主起落架绕 glTF X 转 ±95°；同时沿 glTF +Y 抬 0.06 m |
| 枢轴（m） | `nose (+0.3478, −0.0408, −0.0011)`；`main_L (−0.0045, −0.0335, +0.1561)`；`main_R (−0.0057, −0.0335, −0.1557)` |
| 导入缩放 | 读 `manifest.json` → `assets["starship/shipland_rig/v1"].spatial`，**不要**在代码里另写 |

- 朝向与 `shipland.glb` 一致：本地 **+X 是机头**，导入船体（前进方向 −Z）需绕 Y 右乘 **+90°**（与 `starship/hull` 同一规则，见 `ShipAnchorModelSpec`）。
- 复跑命令（0 额度，需要本机 Blender）：

  ```powershell
  & "E:\blender-5.4.0-release\blender.exe" --background --factory-startup `
    --python tools/tripo3d/rig_landing_gear.py -- `
    --input docs/resources/shipland.glb `
    --output docs/resources/shipland_rigged.glb `
    --verify-dir tools/tripo3d/out/landing_gear/verify `
    --report tools/tripo3d/out/landing_gear/report.json `
    --asset-id starship/shipland_rig/v1
  ```

- 未验证项：观感人眼验收、PICO 模拟器 / 真机播放、贴图 2048² 是否符合一体机预算。详见
  [`changes/2026-11-07-landing-gear-skeleton-animation.md`](../changes/2026-11-07-landing-gear-skeleton-animation.md) §5。
