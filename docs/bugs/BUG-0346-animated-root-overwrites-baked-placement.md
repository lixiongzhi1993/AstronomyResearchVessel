# BUG-0346：机械蜂鸟「统计写着 13 cm，画面却是 2 m」——归位 TRS 写在被动画驱动的根节点上

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10 |
| 状态 | 已修复（离线查看器已验证；PICO 引擎内 `未验证`，资产尚未接线） |
| 复现次数 | 1（负责人让打开模型查看器时，自查发现） |
| 影响模块 | 资产工具链 `tools/asset/build_hummingbird_robot.py`；产物 `app/src/main/assets/companion/hummingbird_robot_v1.glb` |
| 回归锁 | 构建期断言：场景根节点不得出现在任何 `animation.channels[].target.node` 里（`verify_final` 直接抛），见 §4 |
| 相关文档 | [`tools/asset/candidates/robotic_hummingbird_v4/SOURCE.md`](../../tools/asset/candidates/robotic_hummingbird_v4/SOURCE.md) · [`docs/changes/2026-12-10-mechanical-companion-bird.md`](../changes/2026-12-10-mechanical-companion-bird.md) |

## 1. 现象（关键词优先）

> **触发**：负责人说「打开模型查看器」，打开后自查发现（不是负责人报告的画面 bug）。

| 关键词 | 说明 |
| --- | --- |
| `统计写着 13.2 cm，画面却是 2 m` / `整屏被模型填满` / `只看到内壁` / `worldScale 1` | 现象描述 |
| `HummingbirdRig` / `CompanionRoot` / `normalize_placement` / `animation.channels` / `target.node` / `0.0635353` | 代码与读数检索串 |
| `尺寸 10.8 × 7.8 × 13.2 cm`（查看器统计） vs `1.945 × 1.448 × 1.901 m`（three.js `Box3`） | 两条互相矛盾的读数 |

**可观察的行为**：

- 查看器状态栏写「尺寸 10.8 × 7.8 × 13.2 cm」，但画面里模型把整幅画布填满（把材质换成纯红
  后，**100% 像素都是红**）——相机按 13 cm 取景，实际几何是 2 m，等于站在鸟体内侧看内壁。
- three.js 侧读数：`HummingbirdRig.scale = [1,1,1]`、`position = [0,0,0]`，根骨骼
  `getWorldScale() = [1,1,1]`，`Box3.setFromObject(root)` = **1.945 × 1.448 × 1.901 m**。
- GLB 二进制里节点 80（`HummingbirdRig`）写的确实是
  `scale = 0.0635353` / `rotation = (0, −0.7071, 0, 0.7071)` / `translation ≈ (−0.001, 0.0329, 0.002)`
  —— 文件对、加载后不对。

**不成立的行为**（排除误解）：

- 不是查看器缓存：`/api/open?path=…` 现取的字节里 `scale` 就是 0.0635。
- 不是查看器自己又缩放了：`viewer/app.js` 只会 `scene.add(gltf.scene)`，没有任何 `root.scale` 写入。
- 不是减面 / 并图元弄坏了层级：`Box3` 尺寸与源件 bind pose（2.078 × 1.225 × 1.701 m）同量级，
  说明几何本体没被缩放，被丢掉的只有**根节点 TRS**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | `python tools/model-viewer/serve.py --open-model app/src/main/assets/companion/hummingbird_robot_v1.glb`（three.js r160，本机浏览器） |
| 前置 | 用旧版 `normalize_placement`（把 TRS 写在场景根 `HummingbirdRig` 上）构建出的 GLB |
| 步骤 | 1. 打开查看器加载该 GLB。2. 状态栏读数 13.2 cm。3. 画面被模型内壁填满。4. 控制台 `__modelViewer.state.root` 查 `HummingbirdRig.scale` = 1 |
| 触发概率 | 必现（只要任意片段播放一帧） |

## 3. 根因

**一句话**：`normalize_placement` 把「归位 TRS」写在了场景根 `HummingbirdRig` 上，而 V4 的
**6 段片段每段都带该节点的 translation / rotation / scale 通道**（3 条 × 6 段 = 18 条），
播放器第一帧 `mixer` 就用关键帧值把归位 TRS 覆盖回源件值（单位缩放的 `[1,1,1]`）。

- 根因 A（`tools/asset/build_hummingbird_robot.py:normalize_placement`）：
  `document["nodes"][root_index]["scale"] = [scale]*3` 等三处赋值落在 **node 80 `HummingbirdRig`** 上。
- 根因 B（源件结构）：`--report` 显示 6 段片段共 1 464 条通道、点出 82 个节点，
  其中包含 `HummingbirdRig`（node 80）与骨骼 `root`（node 76）的 TRS。
  也就是说「根节点是纯静态容器」这个前提在本件上**不成立**。
- 两条必须同时成立：A 提供了被覆盖的值，B 提供了覆盖它的通道。

**为什么以前没发现**：

1. 上一件 `hummingbird_aa_v3.glb` 走的是同一段代码却没出问题 —— 它的片段
   **不点任何场景根节点**（实测：`被动画点到 = []`），归位 TRS 一直有效。
   于是「写根节点」被当成既有做法沿用下来了。
2. 构建期自检 `verify_final` 是从 **accessor 的 min/max × 根节点 scale** 算尺寸的，
   它只验证「我写进去的值对不对」，不验证「这个值会不会被覆盖」⇒ 自检全绿。
3. 查看器状态栏的尺寸同样来自文件头读数，不来自渲染结果 ⇒ 界面上唯一的数字也是骗人的。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 归位 TRS 改写到**新增的不被动画驱动的包裹节点** `CompanionRoot`，原 `HummingbirdRig` 不动；`scenes[0].nodes = [CompanionRoot]` | `build_hummingbird_robot.py:normalize_placement` |
| 2 | `verify_final` 增加构建期守卫：场景根节点出现在 `animation.channels[].target.node` 里直接抛 `ValueError` | `build_hummingbird_robot.py:verify_final` |

为什么是包裹节点而不是「改关键帧」：6 段片段里 18 条 TRS 通道都要按新变换重算
（四元数要左乘归位旋转、位移要先缩放再旋转），改错一处就是姿态漂移；包裹节点在父链上，
按 glTF 蒙皮语义关节的世界变换天然继承它，一行都不用碰关键帧。

**不变式**（修复后必须一直成立）：

> 任何交付件的**场景根节点都不得出现在 `animation.channels[].target.node` 里**；
> 归位 TRS 只允许写在静止节点上。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 重建后 three.js 读数 | `CompanionRoot.scale = 0.0635`、根骨骼 `getWorldScale = 0.0635`、`Box3` = **0.082 × 0.0707 × 0.1274 m**（姿态帧，非 bind pose，故略小于 0.132） | `未验证`（引擎内）；离线查看器已复测 |
| 纯红材质渲染的像素占比 | 修复前 **100.0%**（整屏）→ 修复后 **4.7%**（主体回到正常画幅占比） | 同上 |
| 同机位「模型帧 − 背景帧」差分 | 主体包围盒 436×161 px（占画面高 25%），裁剪后三视图能读出机体轮廓 | 同上 |
| 构建期守卫 | `verify_final` 的「场景根被动画驱动」断言在旧结构上会抛；新结构通过 | 构建期 |
| PICO 引擎内出画 | **没做**：伴飞体未接线（`ASSET_PATH` 仍指生物蜂鸟），模拟器/真机都召唤不出来 | `未验证` |

**未验证的部分**：

- 引擎端是否同样按 glTF 语义继承包裹节点变换（本机只有 three.js 证据）。接线后第一次
  `playAnimation` 时用 `BIRD:` 日志 + 舷窗截图核对体量。

## 6. 复测清单（每次构建该资产后）

```powershell
python tools\asset\build_hummingbird_robot.py     # 自检含「场景根不得被动画驱动」
python tools\model-viewer\serve.py --open-model app/src/main/assets/companion/hummingbird_robot_v1.glb
```

查看器控制台判据：

```js
__modelViewer.state.root.getObjectByName('CompanionRoot').scale.x   // 应 ≈ 0.0635，不得为 1
```

- 画面判据：模型长轴应占画幅高度约 1/4～1/2（相机自动取景），**不得**铺满整屏。

## 7. 踩坑教训

1. **「文件里写对了」不等于「加载后是对的」**：蒙皮资产的 TRS 有三个来源
   （节点静态 TRS、`inverseBindMatrices`、动画通道），只查前两个会漏掉第三个。
2. **既有做法能成立是有前提的**：上一件不点根节点，不代表下一件也不点。
   同一条流水线复用前，先 `rg` 一遍新件的 `animation.channels[].target.node`。
3. **自检要验「结果」而不是「我刚才写了什么」**：只对文件头读数的断言，挡不住"运行时被覆写"。

**如果只能留一句**：归位 TRS 永远写在**不被动画驱动的节点**上，并且用一条断言把这条规矩钉住。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 | 本机 three.js 查看器（离线） | 打开刚构建的 `hummingbird_robot_v1.glb` | —（首次） | — |

## 9. 未决 / 边界

- 同类风险面：`tools/asset/build_*.py` 里凡是"把 TRS 写到场景根"的脚本都可能踩同一坑
  （望远镜 / 乐器 / 角色）。已在本次修的是蜂鸟机械件；其它脚本**未逐个核**，
  下次动它们时按 §4 的不变式加同样断言。
- 包裹节点名 `CompanionRoot` 与运行时 `CompanionSpec` 无耦合，改名不影响代码。
