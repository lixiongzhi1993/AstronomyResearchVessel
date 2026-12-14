# BUG-0384：出舱后地表地形没渲染（CDLOD 地形树未激活上屏权）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-13 |
| 最后更新 | 2026-12-13 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（自查） |
| 影响模块 | `surface`（CDLOD 出舱地表路径）· `content`（`SurfaceWorldRig`） |
    10|| 回归锁 | 无 JVM 锁（判据是 ECS `ModelComponent.isVisible`）；判据见 §6 |
| 相关文档 | [`seamless-landing-v3-continuous-cdlod.md`](../design/seamless-landing-v3-continuous-cdlod.md) §3.7（出舱后继续用 v3 地形）· [BUG-0359](BUG-0359-body-vanishes-at-terrain-handover.md)（V2 出舱 `就绪=true` 的既有判据）· [BUG-0382](BUG-0382-cdlod-morph-dist-includes-terrain-height.md)（CDLOD 同期修复） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：（自查发现，非用户报告）「CDLOD 方案全量实施完成了吗？在模拟器做登陆/起飞测试验证了吗？」

| 关键词 | 说明 |
| --- | --- |
| `出舱后没地形` `地表一片暗灰` `terrainReady=false` `就绪=false` `装配超时 20.0s` `isVisible=false` `ownershipActive` `CDLOD实例=439` | 便于 `rg` 检索的同义词 / 日志串 / 符号 |

**可观察的行为**：

- 出舱到地表 Stage 后，`T3-FRAME` 持续报 `CDLOD实例=439 在画=439/计划=439`，但
  `surface world status` 恒 `就绪=false`；`SURFACE-WORLD: 装配超时 20.0s` 兜底停在当前画面。
- 截图（夜面火星，`surface world ship off` 后）是**均匀暗灰**：均值 41.6、方差 19.7，
  没有任何地形起伏结构，与"只有天穹 / 云 / 环境光、地形没画"一致。

**不成立的行为**（用来排除误解）：

- 不是"CDLOD 没在算"：四叉树每帧选节点、写实例，`instanceCount()=439` 是真实在递增的。
- 不是"夜面太暗看不清"：环境光 `10.00` + 载具灯已挂；修复后同一夜面机位均值涨到 121.5、
  方差 46.5，说明之前是**没画出来**，不是"画了但暗"。
- 不是 [BUG-0359] 的"四层全灭"：那条是舱内窗外带交接（V2 63 块），本条是**出舱 Stage**（V3 CDLOD）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`） |
| 前置 | 火星 DOCKED 5 m 停靠；`egress` 出舱 |
| 步骤 | 1. 落到火星 → 2. `egress` → 3. `surface world status` 看 `就绪` 字段 → 4. `ship off` 后截图 |
| 触发概率 | 必现（每次出舱都发生） |

## 3. 根因

**一句话**：出舱路径在 `SurfaceWorldRig.attach` 里新建 `CdlodSurfaceRig` 后**只 `attach`、不激活上屏权**；
`ownershipActive` 初始为 `false`，而 `update()` 每帧把 `ModelComponent.isVisible` 写成 `ownershipActive`，
于是承载 439 个实例的地形实体**从未可见**——实例在算、实体不画。

- 根因 A（路径：`surface/cdlod/adapter/CdlodSurfaceRig.kt:114`）：`ownershipActive` 初始值 `false`，
  只有 `setOwnershipActive(true)` 能改它。
- 根因 B（路径：`surface/cdlod/adapter/CdlodSurfaceRig.kt:237`）：`update()` 末尾
  `entity.components[ModelComponent::class.java]?.isVisible = ownershipActive`，每帧把实体显隐钉在
  `ownershipActive` 上；`ensureEntity()` 建实体时也显式 `isVisible = false`（第 322 行）。
- 根因 C（路径：`content/SurfaceWorldRig.kt` `attach` 第 999–1003 行）：出舱路径创建 rig 后只调
  `rig.attach(body)`，**没有** `setOwnershipActive(true)`。全仓唯一的 `setOwnershipActive(true)` 在
  `tablet/PortholeEditorHost.kt:23099`（舱内窗外那棵树）；出舱用的是**另一棵新树**，没人激活它。
- 后果链：`isVisible()==false` → `terrainReady = shipSettled && isVisible && resident>0 == false`
  → `advanceCurtain` 走超时兜底（20 s 后 `装配超时 … 停在当前画面`）。

**为什么以前没发现**：

- `T3-FRAME` 的 `在画=/CDLOD实例=` 读的是 `instanceCount()`（四叉树选了多少节点），**不是**可见性；
  "实例在递增"被误读成"地形在画"，而实体 `ModelComponent.isVisible` 没有对应读数。
- 出舱链路的画面验收此前沿用 V2（`就绪=true` 曾真机验证，见 BUG-0359），V3 CDLOD 换树后
  没有重跑"出舱 `就绪` 字段"这条判据，`就绪=false` + 超时兜底被当成"加载慢"放过。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `attach` 成功后立即 `setOwnershipActive(true)`：出舱后地表 Stage 是这棵树的唯一所有者（无带内/带外之分），上屏权应恒真 | `content/SurfaceWorldRig.kt` `attach` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> 出舱后地表 Stage 拥有的 `CdlodSurfaceRig` 其 `ownershipActive` 恒为 `true`（与 `dispose` 里的
> `setOwnershipActive(false)` 成对）；`surface world status` 在装配完成后必须报 `就绪=true`，
> 且日志必须出现 `装配就绪（…s），遮罩开始淡出`，而不是 `装配超时 … 停在当前画面`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志（修复后重装 + 重新出舱） | `SURFACE-WORLD: 装配就绪（4.98s），遮罩开始淡出` → `遮罩已收，地表世界完全可见`；`surface world status` 报 `遮罩=HIDDEN 就绪=true` | `模拟器已验证` |
| 截图 A/B（同机位夜面，`ship off`） | 均值 41.6→**121.5**、方差 19.7→**46.5**；逐像素平均差 **79.7**、差异 > 8 像素占 **87.41%**；ASCII 由均匀暗灰变为"深空黑 → 地平线亮带 → 大面积地表 → 下部暗斑块"的清晰结构 | `模拟器已验证`（画面状态，不判帧率） |

**未验证的部分**：

- 真机出舱（同一判据 `就绪=true` + 人眼看到脚下地形）；
- 日面机位的地形起伏观感（夜面已证"画出来了"，观感归专门分支）。

## 6. 复测清单（每次编译后）

```powershell
# 出舱后必跑：就绪字段 + 装配日志
# （无法 JVM 化：判据是 ECS isVisible 与渲染帧）
```

人工 / 日志判据（无法 JVM 化时）：

- 落到火星 → `egress` → `surface world status` 报 `就绪=true`（不是 `就绪=false`）；
- logcat 出现 `SURFACE-WORLD: 装配就绪（…s）` 与 `遮罩已收，地表世界完全可见`，不出现 `装配超时 20.0s`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"实例数在递增"不等于"地形在画"**：`instanceCount()` 只回答"四叉树选了多少节点、写进实例列表"，
   真正决定"画不画"的是承载实例的实体 `ModelComponent.isVisible`。这两个量必须分开读数，别拿前者当后者。
2. **换树要重验所有权的交接**：V3 CDLOD 是"出舱与舱内窗外用两棵不同的树"，舱内那棵有
   `setOwnershipActive(true)`（带内激活 / 带外撤），出舱这棵是新建的、默认 `false`。凡是"同一能力
   分两条路径各自建实例"的地方，所有权 / 显隐 / 生命周期的配对要逐路径核对。
3. **超时兜底会掩盖缺陷**：`装配超时 20 s 停在当前画面` 让画面"看起来能看"（有天穹有环境光），
   却把"地形没画"这个 P2 缺陷静默吞掉。兜底日志里必须带"哪一项没满足"（这里只有 `terrainReady=false`，
   没写清是 `isVisible` 卡住），否则下一次还会被当"加载慢"放过。

**如果只能留一句**：实体画不画看 `ModelComponent.isVisible`，不看 `instanceCount()`；换树必须重验所有权配对。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-13 | 模拟器 `emulator-5554` | 火星 DOCKED 5 m → `egress` | —（首次） | — |

## 9. 未决 / 边界

- `surface world terrain off/on` 的 `debugTerrainVisible` 在 V3 重构后**未被接入**（grep 仅定义处出现一次），
  是 V2 遗留的死字段；与本条是两码事（本条是所有权未激活，那条是调试开关失效），留待单独处理。
- 真机复测（同判据）留待真机授权后做。
