# BUG-0242：整机 GLB 里的控制屏朝向墙，和拆件路线差 154°

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-02 |
| 最后更新 | 2026-12-02 |
| 状态 | 已修复（离线判据已验证；引擎内观感 `未验证`） |
| 复现次数 | 1（自查发现，未进入引擎、未出现在任何截图里） |
| 影响模块 | 望远镜资产（`app/src/main/assets/telescope/`）、`tools/asset/build_telescope.py` |
| 回归锁 | `tools/asset/verify_telescope_assets.py` 的「屏幕静止法线」一项 |
| 相关文档 | [ASSETS.md](../../app/src/main/assets/ASSETS.md) §天文望远镜、[SOURCE.md](../../app/src/main/assets/telescope/SOURCE.md)、[开发方案](../plans/2026-11-30-telescope-development-plan.md) §2.2 / §2.6 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：无（本轮是文档同步时自查发现，不是用户报告）。

| 关键词 | 说明 |
| --- | --- |
| 屏幕朝墙 / 屏幕反了 / 屏幕看不到正面 | 玩家视角的现象描述 |
| `Screen` 节点 / `screen_orientation` / `rigged_scene` | 代码定位用的名字 |
| 静止姿态 / 168° / 23° / 法线 `(−0.191, 0.391, 0.900)` | 设计值 |

**可观察的行为**：

- 加载 `telescope_rigged_v4.glb`（整机路线），控制屏的显示面朝 **−Z（墙一侧）**，
  从观测站位（+Z）看到的是屏背；拆件路线（`world_parts` 会乘 `screen_orientation()`）则是正面。
- 两条路线的屏幕面法线夹角 **154.2°**（实测：整机 `(0, 0, −1)`，拆件 `(−0.191, +0.391, +0.900)`）。

**不成立的行为**：

- 不是"屏幕网格建反了"：`telescope_screen_v4.glb` 本身是"屏体朝 +Y、面朝本地 −Z"的局部姿态，
  设计上就该由装配层补一个 `R0 = RotY(168°) · RotX(23°)`。
- 不是"关节写错"：`ScreenWristJoint` 的静止旋转确实应为单位阵（运行时写它就是绕腕球心翻）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 离线（trimesh 解析 GLB），不需要模拟器 |
| 前置 | `tools/asset/out/telescope/telescope_rigged_v4.glb`（构建产物）或工程内同名文件 |
| 步骤 | 1. `trimesh.load(...)`；2. 沿 `Screen` 父链累乘局部矩阵；3. 取旋转作用在 `(0,0,−1)` 上；4. 与 `−screen_orientation()[:,2]` 比 |
| 触发概率 | 必现（修复前 100%） |

## 3. 根因

**一句话**：`rigged_scene()` 给 `Screen` 节点只写了平移、没写静止旋转 `R0`。

- 根因 A（`tools/asset/build_telescope.py::rigged_scene`）：
  `scene.add_geometry(screen.copy(), ..., node_name="Screen", parent_node_name="ScreenWristJoint")`
  随后没有再 `graph.update` 该节点的旋转 ⇒ 节点局部矩阵 = 纯平移。
- 而 `build_screen()` 返回的网格是"屏体朝本地 +Y、面朝本地 −Z"的局部姿态；
  拆件路线 `world_parts()` 会用 `rotation=screen_orientation()` 补上，整机路线没有对应代码。
- 因此两条路线不一致，且**只有整机路线错**。

**为什么以前没发现**：`verify_telescope_assets.py` 只核对三角面数与关节名，不核对姿态；
预览图用的是 `world_parts`（正确路线），而模型查看器里的人眼核对没有量法线。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `rigged_scene` 给 `Screen` 节点写 `R0 = screen_orientation()`（只挂在网格节点，两个球关节仍是单位阵） | `tools/asset/build_telescope.py` |
| 2 | 重新导出六份并拷进工程 | `app/src/main/assets/telescope/telescope_*_v4.glb` |
| 3 | 校验脚本加"屏幕静止法线"判据（容差 1e-2） | `tools/asset/verify_telescope_assets.py` |
| 4 | 文档写清"`R0` 在整机里挂 `Screen` 节点，拆件路线要自己乘" | `ASSETS.md` / `SOURCE.md` / 方案 §2.2 / §2.6 |

**不变式**：

> 对 `telescope_rigged_v4.glb`，把 `Screen` 节点本地 `−Z` 变换到世界后必须等于
> `(−0.191, 0.391, 0.900)`（误差 ≤ 1e-2）；且 `ScreenWristJoint` 的静止旋转必须是单位阵。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 离线脚本（父链累乘 + 法线） | 修复前夹角 154.2°，修复后 0.0° | `未验证`（离线几何判据，不是引擎） |
| `python tools/asset/verify_telescope_assets.py` | PASS，法线误差 0.0006 | `未验证`（离线） |
| 面数 / 关节名 | 3,618 面、四个关节齐全 | `未验证`（离线） |

**未验证的部分**：

- 引擎里是否真的显示正面（材质 / 自发光朝向）—— 望远镜尚未接线，`未验证`。
- 拆件路线是否有同样的问题 —— 没有：`world_parts` 一直带 `screen_orientation()`，实测夹角 0.0°。

## 6. 复测清单（每次编译后）

```powershell
python tools/asset/build_telescope.py
Copy-Item tools/asset/out/telescope/telescope_*_v4.glb app/src/main/assets/telescope/ -Force
python tools/asset/verify_telescope_assets.py
```

判据：最后一行 `PASS`，且「屏幕静止法线」一行误差 ≤ 1e-2。

人工 / 日志判据（接线后补）：

- 站在观测站位看控制屏，应看到深蓝底 + 细网格 + 中心十字的**显示面**，不是屏背。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"同一个装配有两套实现"必然漂移**：`rigged_scene` 与 `world_parts` 各写一遍位姿，
   一处补了旋转、一处没补。能共用就共用；不能共用就得有一条**跨路线的等价判据**。
2. **校验脚本只核面数 = 只保证"文件没坏"，不保证"模型对"**。姿态、法线、原点这类语义属性
   必须单独判，最省事的就是"把两个已知点的方向比一下"。
3. **预览图用的是哪条路线要写清**：`--render` 用的是 `world_parts`，所以预览图永远正确，
   整机文件错了也看不出来。

**如果只能留一句**：装好一个装配之后，量一条**方向**（屏面法线 / 镜筒轴线），不要只看面数和截图。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-02 | 离线（trimesh） | 解析 `telescope_rigged_v4.glb`，沿 `Screen` 父链求 −Z 方向 | —（首次） | — |

## 9. 未决 / 边界

- 引擎内观感 `未验证`：接线后要拍一张"站在站位看控制屏"的截图补档（用 `emulator-screenshot` 技能）。
- 若将来把 `ScreenArmJoint` 改成挂 `Base` 的子节点（现在是挂根），本判据不受影响（父链累乘照旧）。
