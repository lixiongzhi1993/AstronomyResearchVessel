# BUG-0227：Tripo 生成成功、GLB 已下载，manifest 却写不进去（记录整个丢）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-29 |
| 最后更新 | 2026-11-29 |
| 状态 | 已修复 |
| 复现次数 | 1（同一次会话内连挂两次，属同一现象） |
| 影响模块 | `tools/tripo3d`（资产管线，不在 `app/` 内） |
| 回归锁 | 无 JVM 锁（Python 工具）；判据见 §6 |
| 相关文档 | [`tools/tripo3d/README.md`](../../tools/tripo3d/README.md)、[`docs/knowledge-base/pico-spatial-runtime/05-toolchain.md`](../../docs/knowledge-base/pico-spatial-runtime/05-toolchain.md) |

## 1. 现象（关键词优先）

> **触发命令**：`python tools/tripo3d/tripo.py generate --preset vehicle --item hover_car --image docs/resources/vehicle/refs/hover_top_crop.png --no-texture`

| 关键词 | 说明 |
| --- | --- |
| `OSError: [Errno 22] Invalid argument` | 直接报错串 |
| `save_manifest` / `path.write_text` | 挂在哪一行 |
| `manifest.json` 没多出条目 | 现象形态 |
| 额度已扣、GLB 已在 `out/` | 「产物在、账不在」 |
| `PINNED` / `UNPINNED` 文件属性 | 该文件在 Windows 上的属性位 |

**可观察的行为**：

- 任务 `success 100%`、GLB 与预览图都落到 `tools/tripo3d/out/vehicle/hover_car/`，
  但进程在最后写 `manifest.json` 时抛 `Errno 22`，退出码 1
- `manifest.json` 里没有新资产条目 ⇒ 资产存在但查不到、viewer 打不开
  （`tripo.py view --asset …` 会报"manifest 里没有资产"）

**不成立的行为**：

- 不是额度不足、不是鉴权失败、不是模型校验不过：`task status=success`、`credits=100`、
  `validate_glb.check` 全部通过（`warnings: []`）
- 不是磁盘满：同目录写 `manifest.json.tmp` 与 `os.replace` 都成功

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | Windows 10.0.26200，Python 3.12，仓库在 `E:\` |
| 前置 | `tools/tripo3d/manifest.json`（92 KB）带 `PINNED + UNPINNED` 云同步属性位 |
| 步骤 | 1. 跑任意一条会写 manifest 的命令（`generate` / `reconstruct` / `texture`）<br>2. 等任务成功、GLB 下载完<br>3. 挂在与原实现同一行 |
| 触发概率 | 本次必现（2/2）；随后同一路径上 `open(path,'w')` 手工测试又成功 ⇒ 与文件/过滤器状态相关，不是稳定必现 |

## 3. 根因

**一句话**：`save_manifest` 用「截断写」覆写一个带云同步属性位的文件，Windows 上偶发返回
`EINVAL`；而它位于**付费任务的最末尾**，一旦失败，额度已扣、产物已在、账目全丢。

- 根因 A（路径：`tools/tripo3d/tripo.py:save_manifest`）：直接 `path.write_text(...)`，
  即 `open(path,'w')` 截断写。该文件枚举出 `PINNED`(0x20000) + `UNPINNED`(0x100000) 属性，
  截断写在这次会话里两次返回 `OSError: [Errno 22]`。
- 根因 B（路径：`tripo.py:finalize_output` → `save_manifest`）：写账放在下载与校验**之后**、
  且没有重试与临时文件，失败即丢记录；此时既不能重跑（再扣一次额度），也没有别的入口补登记。

**为什么以前没发现**：历史几次生成都在同一台机器上跑通（属性状态不同），且失败点只在收尾一行，
没有断言「生成结束后 manifest 必含该 id」。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `save_manifest` 改为**原子写**：先写 `manifest.json.tmp`，再 `os.replace` 整体替换；`os.replace` 失败才退回直写 | `tools/tripo3d/tripo.py:save_manifest` |
| 2 | 本次已生成但未登记的 `vehicle/hover_car/v1` 用「复用 `plan_entry` + `finalize_output`、把下载换成核对已在磁盘的文件」补登记，不再重跑任务 | 一次性脚本（已删） |

**不变式**：

> 任何一条生成命令成功返回后，`manifest.json` 必定可被 `json.load` 解析，且其中含本次 asset id；
> 中途失败也不会留下被截断的 manifest。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 本机实跑 | 原写法连挂 2 次；改成 `tmp + os.replace` 后同一条补登记流程一次成功，`vehicle/hover_car/v1` 入账（7420 tris / credits=100 / warnings 空） | 工具已验证（本机） |
| 回归 | `manifest.json` 30 → 31 条目，`json.load` 通过 | 工具已验证（本机） |

**未验证的部分**：

- 「属性位导致 EINVAL」这一因果只在本次机器状态上观测到，没有在干净机器上做对照实验；
  原子写是**绕过**手段，不是对成因的证明。

## 6. 复测清单

```powershell
python -c "import json;d=json.load(open('tools/tripo3d/manifest.json',encoding='utf-8'));print(len(d['assets']))"
```

人工 / 日志判据：

- 任意一次 `generate` 成功后，`[ok  ] <id> -> …` 一定出现，且上面的 `json.load` 能跑通、条目 +1
- 失败时磁盘上不留 `manifest.json.tmp` 之外的部分文件（`os.replace` 前不会动目标）

## 7. 踩坑教训

1. **付费任务的最末尾一步要做成原子的**：写账、写产物清单、写指针，位置越靠后越要防丢。
2. **不要把「删掉/清空这个文件」当作试探手段**：本次排查时我用 `open(path,'w')` 试写可行性，
   那一步直接把 92 KB 的 manifest 截断成 0 字节（靠事前的 `.tmp` 备份才恢复）。
   试写必须写**临时文件**，永远不要用「打开目标文件」验证权限。
3. 云同步属性位（`PINNED` / `UNPINNED`）在 `Get-Item | fl Attributes` 里能直接看到，
   遇到莫名的 `Errno 22` 先看这一列。

**如果只能留一句**：写账用临时文件 + `os.replace`，别截断写目标文件；也绝不用截断写去试探文件权限。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-29 | Windows 本机 | `generate --preset vehicle --item hover_car` 收尾 | —（首次） | — |

## 9. 未决 / 边界

- 是否给 `finalize_output` 增加「任务 id → 补登记」的官方子命令（`tripo.py register --task <id>`），
  避免以后再靠一次性脚本。**未做**：目前只有一次需要，先不抽象。
- 该文件属性位由谁设置（云同步客户端？）未查明，不影响本次绕过。
