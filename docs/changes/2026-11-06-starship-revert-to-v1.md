# 修改报告：飞船整机回退到初版 `hull/v1`，重建候选 `hull/v2` 不采用

- 日期：2026-11-06
- 触发：用户判定（「当前模型效果不如初版，找回初版模型数据，交给我手动处理」）
- 影响面：资产（`starship`）· 文档与工具记录；**不涉及 `app` 运行时代码**

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 资产回退 | 整机 = `starship/hull/v2`（四视图重建 + 重贴图，7,531 面） | 整机 = `starship/hull/v1`（初版，7,775 面） | 用户 2026-11-06 判定 v2 观感不如初版 |
| 2 | 资产状态 | `hull/v2`、`anchor/v1` 视为现役 | 标记 `status=rejected`，文件保留在 `tools/tripo3d/out/` 供比对，**不放入 `app/src/main/assets/`** | 避免下游把候选当现役 |
| 3 | 锚点模型 | 计划改用 `anchor/v1`（起落架收起） | 回到 `hull/v1` 一份几何两用（`spatial_variants`: 12 m / 0.19 m） | `anchor/v1` 派生自被否决的 v2 |
| 4 | 面数处理 | 计划走 Tripo `decimate` 把锚点压到 3,000 面 | **暂缓**，等用户手动处理后再定 | 用户要求「交给我手动处理」 |
| 5 | 验收口径 | 以 `view_stats.py` 的数字（亮度 / 金纹占比）作为通过判据 | 数字只作**排查线索**，最终以人眼整体观感为准 | 本次数字全绿但观感被否 |

## 2. 每条变更的展开

### 2.1 回退到 `hull/v1`

- **原来的设计**：见 [`2026-11-05-starship-livery-and-anchor.md`](2026-11-05-starship-livery-and-anchor.md)
  §2.1 —— 用素模四视图重建几何、再单独重贴图，产出 `hull/v2` 替换 `hull/v1`。
- **新的设计**：现役整机回到 `hull/v1`：
  - 文件：`app/src/main/assets/starship/hull_v1.glb`（1.539 MB，7,775 面，1 材质，1 张贴图 2048²）
  - 副本：`tools/tripo3d/out/starship/hull/v1.glb`
  - sha256：`c2d9d0eb36305d266a81de3cd666e74e33b314b5f9f67d4df42d2a60570b1401`（两份副本与 manifest 三者一致）
  - 导入参数（manifest `spatial_variants`）：整机 12 m → `scale 12.006` / `pivot_bottom_offset_m 2.0842`；
    锚点 0.19 m → `scale 0.1901` / `pivot_bottom_offset_m 0.0330`
- **为什么改**：用户对比后判定「当前模型效果不如初版」。这是观感判定，属用户决策，不推翻。
- **影响**：
  - `app/src/main/assets/starship/` 恢复为只有 `hull_v1.glb` + `SOURCE.md`；
  - `manifest.json` 给四份产物加 `status`（`v1=adopted`，`v2` / `v3` / `anchor/v1`=`rejected` + 原因）；
  - `docs/requirements/index.md` 的资产行改回 `hull/v1`；
  - 新增缺陷记录 [BUG-0044](../bugs/BUG-0044-starship-rebuild-worse-than-v1.md)。
- **没覆盖的**：用户手动处理后的最终资产尚未确定；贴图 2048² 仍超 1,024 预算。

### 2.2 为什么「指标全绿」还是被否 —— 口径修正

`hull/v2` 在 2026-11-05 的量化对照里确实更好：

| 指标（同会话同光照） | `hull/v1` | `hull/v2` |
| --- | --- | --- |
| 侧视 `goldRatio` | 0.0020 / 0.0025 | 0.0739 / 0.0752 |
| 仰视 `p05V`（机腹暗部亮度） | 0.149 | 0.208 |
| `meanV` | 0.338–0.451 | 0.466–0.729 |

问题出在**指标覆盖不到的部分**：

- 这 4 个指标只描述「亮度 / 金色面积占比 / 边缘高频能量」，**不含**形体是否还是原来那艘船、
  面板分块与环带的层次、涂装的材质气质。
- `v2` 的几何是**从素模四视图重新推断**出来的：输入只有形状没有颜色，原有的凹槽、环带层次、
  面板分块在重建里被平滑；贴图虽然「金线面积的绝对值达标」，但金线是重新画上去的，
  与原模型的凹槽位置不再对应。
- 结论：**量化指标能证明「变亮了、有金纹了」，不能证明「更精致」**。后者只能人眼判。

因此本报告把验收口径改成：数字用于定位问题（哪一面暗、金纹丢没丢），
「是否比上一版好」由人眼整体判定，且**新旧两版必须并排看同一角度**。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`app/src/main/assets/starship/SOURCE.md`](../../app/src/main/assets/starship/SOURCE.md) | 现役改回 `hull_v1.glb`；v2 / anchor 标为候选不采用；保留三份产物的来源与参数以便比对 |
| [`docs/bugs/BUG-0044-starship-rebuild-worse-than-v1.md`](../bugs/BUG-0044-starship-rebuild-worse-than-v1.md) | 新建：为什么重建反而更差、下次怎么避免白花额度 |
| [`docs/bugs/BUG-0043-starship-smudged-gold-and-dark-belly.md`](../bugs/BUG-0043-starship-smudged-gold-and-dark-belly.md) | 状态退回「观察中」，复现历史追加一行（修复被否决） |
| [`docs/bugs/README.md`](../bugs/README.md) | 两张索引表各加/改一行 |
| [`.cursor/skills/model-generation/SKILL.md`](../../.cursor/skills/model-generation/SKILL.md) | 路径 C 顶部加「2026-11-06 否决」警示与前置人眼确认要求 |
| [`docs/requirements/index.md`](../requirements/index.md) | 资产行改回 `hull/v1`，并写明 v2 不采用 |
| [`tools/tripo3d/manifest.json`](../../tools/tripo3d/manifest.json) | 加 `status` / `rejected_reason`（未改 `params` / `sha256`） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| sha256 三处比对 | `out/`、`app/assets/` 两份副本与 manifest 登记值完全一致（`c2d9d0eb…`） | `模拟器已验证` |
| 查看器加载 `app/src/main/assets/starship/hull_v1.glb` | 正常显示，7,775 面，贴图与光照无异常 | `模拟器已验证`（本机查看器） |
| `app/src/main/assets/starship/` 内容核对 | 只剩 `hull_v1.glb` + `SOURCE.md`，候选文件已撤出 | `模拟器已验证` |

## 5. 未决问题

1. **手动处理的目标形态未定**：是在 `hull_v1` 上只改贴图、改几何，还是重新选型。
2. **`hull/v1` 的三个原始观感问题仍在**（金纹糊 / 机腹暗 / 发动机口像扫描），
   本次只是回退，不是修好。见 BUG-0043。
3. **锚点模型**：`anchor/v1`（起落架收起）已生成但不采用；若手动处理时仍需要「收起构型」，
   工具 `tools/tripo3d/retract_gear.py` 可对任意 GLB 重跑，参数在 manifest 的 `params` 里。
4. **贴图 2048² 超预算**：未压。
