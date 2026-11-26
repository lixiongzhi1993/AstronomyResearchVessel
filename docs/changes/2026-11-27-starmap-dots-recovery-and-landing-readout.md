# 修改报告：星图光点层的创建出口与"空云合法"口径 + 起降读数语义

- 日期：2026-11-27
- 触发：本轮全量测试（Loop 1）发现 [BUG-0210](../bugs/BUG-0210-starmap-dots-layer-never-built.md) / [BUG-0211](../bugs/BUG-0211-landing-status-docked-read-as-descending.md)
- 影响面：设计口径（`navigation.md` §2.4 追加一条实现约束）· 代码（`starmap`、`tablet`、`debug`）· 调试工具

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计口径补充 | §2.4 只写"点云用**一个** `MeshModel`"，没有说"算出来是空"是合法结果，也没说空之后必须能补建 | 追加一条：点云层允许为空；"空"不等于"不建"；唯一创建出口 `createDotsLayer(view)`，最迟 2.5 s 补建，同签名不重复生成 | BUG-0210 根因：一次性创建 + 只能替换 ⇒ 永不恢复 |
| 2 | 实现对齐 | 「点云层只有替换出口」 | 创建与替换共用 `StarMapRebuildSignature`（`StarMapRebuildGate.kt`）；空云也写签名 | 同上 |
| 3 | 读数语义 | `landing status` / `landing disk` 用 `isActive`（`phase != IDLE`）当"下降中" | 新增 `landingDescendingNow`（`APPROACH`/`DESCENT`）；内部闸门语义不变 | BUG-0211 |

> 第 1 条不是新行为，而是把已经在代码里实现的**不变式**写进设计文档，避免下一次实现又漏创建出口。
> 第 2/3 条是纯实现修复，行为口径本来就该如此（见 [`docs/design/navigation.md`](../design/navigation.md) §2.4 与 `surface` 相位定义）。

## 2. 展开

### 2.1 点云层"空云合法 + 必须可补建"

- **原来的口径**：§2.4 只约束"一个 `MeshModel`、不允许一星一实体"。实现据此把创建做成 `buildAll()` 里的一次性 `enqueueDots()`，
  替换路径 `replaceWithMeshModel` 是唯一常态入口。
- **新的口径**：取景算出来一个点都没有（像素下限筛掉 / 抽样全落空）是**合法结果**，必须建出"空层"并记账；
  取景一变化到能画出点，必须在 2.5 s（建件闸门同一档）内补建。判据与创建/替换必须共用同一个签名。
- **为什么改**：实测 `17 370 Mpc / zoom=1.0` 下 `StarMapDotSize.pixels` 只在最高档 ≥ 1 px，
  抽中的 800 个群可能全部被筛掉 ⇒ 空云 ⇒ `dotsMesh == null` ⇒ `maybeRebuild` 早退 ⇒ **永久无光点**。
  这是原则 2（画面）与原则 1（状态自洽）同时命中的缺陷。
- **影响**：`StarMapRig` 的重建判据、`starmap status` 的读数来源、`starmap layer` 的诊断文案。
  既有"开局壳不透明 ⇒ 光点层 `可见=false`"的行为**不变**（那是内部可见性，不是"未建"）。
- **没覆盖的**：点数 LOD、开局首建搬后台（属 BUG-0049 的既有欠账，本轮不动）。

### 2.2 起降读数语义

- **原来的口径（实现层）**：`SurfaceApproach.isActive` 回答的是"这一趟进近是否还活着"，供闸门使用。
- **新的口径**：文字读数必须回答"此刻是否在下降"，因此拆出 `landingDescendingNow`；`isActive` 保持原语义。
- **为什么改**：`DOCKED` / `TAKEOFF` 下读数报 `下降中=true` 会让人误判"降落没结束"。
- **影响**：仅两行调试读数；不改变任何判定。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/navigation.md`](../design/navigation.md) §2.4 | 追加"点云层允许空 + 唯一创建出口 + 2.5 s 补建 + 同签名不重复生成" |
| [`docs/bugs/BUG-0210`](../bugs/BUG-0210-starmap-dots-layer-never-built.md) / [`BUG-0211`](../bugs/BUG-0211-landing-status-docked-read-as-descending.md) / [`BUG-0212`](../bugs/BUG-0212-debug-script-swallows-http-400-body.md) | 新建缺陷记录 + `docs/bugs/README.md` 症状表 / 索引表各一行 |
| 本文件 | 新增 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | `:app:testDebugUnitTest` 432 类 / 4 152 例 / 0 失败 / 1 skipped；新增 `StarMapRebuildGateTest` 8 例 + `StarMapPointCloudTest` 空云补建 1 例 | JVM 已验证 |
| 模拟器 | 强制开局光点层落空 → `starmap view 0.02` 2.6 s 后补建 `245 点 / 980 顶点`；正常冷启 `2746 点 / 10984 顶点`；`landing status` 三相位读数正确 | 模拟器已验证 |
| 真机 | 未做 | 未验证 |

## 5. 未决问题

- 真机补建耗时与是否与建件队列抢帧（未测）。
- 星表整体不可用时补建会"按取景变化"反复尝试，当前无失败上限；真出现再定退避策略。
