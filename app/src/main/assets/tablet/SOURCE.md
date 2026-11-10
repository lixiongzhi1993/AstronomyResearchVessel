# SOURCE — 设置平板壳体资产

本目录只放**现役**资产。候选与生成中间产物留在 `tools/tablet/out/`，不放进这里。

| 文件 | 用途 | 状态 |
| --- | --- | --- |
| `tablet_shell.glb` | 设置平板的实体外壳（银色金属机身 + 背面葡萄徽记 + 边棱倒角） | **现役**（2026-11-08 接入） |

## 来源与许可

| 项 | 值 |
| --- | --- |
| 生成方式 | **程序化生成**（本项目脚本，非 AI、非第三方素材） |
| 生成脚本 | `tools/tablet/build_tablet_shell.py` · `tools/tablet/tablet_emblem.py` · `tools/tablet/gltf_build.py` |
| 复现 | `python tools/tablet/build_tablet_shell.py` |
| 许可 | 项目自建资产，随仓库分发；无署名义务 |
| 详细说明 | [`docs/resources/tablet/SOURCE.md`](../../../../../docs/resources/tablet/SOURCE.md) |

## 资产事实（`tools/tripo3d/validate_glb.py` 量得）

| 项 | 值 |
| --- | --- |
| 体积 | 156,948 B |
| 规模 | **258 三角面** · 2 图元 · **2 材质** · 1 贴图 1024²（带 alpha） |
| 包围盒 | `0.6240 × 0.4320 × 0.0120 m`（X × Y × Z），原点在几何中心 |
| 朝向 | 正面（面向玩家 / 挂 Compose 面板的那一面）为本地 **+Z**，正面平面 `z ≈ +0.0059` |
| sha256 | `5e7bb14ded3ea8eeeb7b5b432b8139ee463578d8050a81708e801ddcb1abea4f` |

## 尺寸必须与游戏代码一致

尺寸不是随手定的，是从 `SettingsTablet.kt` 反推出来的：

| 量 | 值 | 出处 |
| --- | --- | --- |
| 板全宽 | 0.624 m | 屏幕 760 dp × 0.8 mm/dp + 每边 8 mm 边框 |
| 板全高 | 0.432 m | 520 dp × 0.8 mm/dp + 每边 8 mm 边框 |
| 厚度 | 0.012 m | `BACKPLATE_THICKNESS_M` |
| 面板挂载面 | `z = +0.0059` | 面板在 `+0.007 m`，留 1 mm 间隙 |

**改 `SettingsTablet.kt` 里的 dp 尺寸、边框或厚度时，必须同步改 `tools/tablet/build_tablet_shell.py`
并重新生成本文件**，否则 Compose 面板会超出边框或缩在中间。面板不缩放模型：GLB 按真实米数出图。

## 正面为什么没有黑屏

平板正面 100% 被 Compose 面板盖住，所有页面底色都是不透明的 `TabletColors.appBackground`
（`#10151F`），**黑屏区域在游戏里一次都不会被看见**。所以模型正面就是金属机身面，
面板四周露出 8 mm 银色边框。原先那块独立黑屏面片（自材质 + 自圆角 + 0.1 mm 偏移）
已在 2026-11-08 移除，见 [`docs/changes/2026-11-08-tablet-shell-procedural.md`](../../../../../docs/changes/2026-11-08-tablet-shell-procedural.md)。
