---
name: autonomous-iteration
description: >-
  长时间自主推进会话：按阈值做上下文检查点（总结旧上下文 → 落盘 → 后续只依赖检查点），
  遇到卡点时联网调研专业资料与优质开源实现，以项目需求与架构设计为第一性原理自主定方案，
  更新任务计划后继续；不可抗力卡点记录绕过并转做其他可完成的工作。仅当用户说出触发词
  「自主迭代」时使用。
---

# 自主迭代

触发词：`自主迭代`

本技能接管一件事：**在无人干预下，把会话目标稳定推进到收尾**。
它不改变「做什么」——目标来自用户指令与 `docs/plans/`；它只规定「怎么推进、卡住怎么办、
上下文太长怎么办、最后怎么交代」。

## 0. 边界（先读，违反这条等于技能失败）

| 允许 | 不允许 |
| --- | --- |
| 自主选方案、拆任务、改实现、跑验证、调整计划顺序 | 放宽验收判据、伪造"已验证"、把绕过写成完成 |
| 用第一性原理在候选方案里裁决 | 违反 [`first-principles`](../../rules/first-principles.mdc) 的「不许伪造模拟状态」 |
| 记录"需要人拍板"的卡点并绕过去做别的 | 直接替人拍板不可逆 / 高风险决定 |
| 联网查资料、读优质开源实现 | 反编译商业软件、引入许可不明或 GPL 传染性代码（见 [`algorithm-provenance`](../../rules/algorithm-provenance.mdc)） |

**与既有规则的关系**：

- 所有 always rules 继续生效。自主决策 = **用项目第一性原理和实证依据做选择并留痕**，
  不是跳过实证。
- 用户已在本会话授权"无需人为干预"，所以**不要停下来提问**。但下列事项视为
  「必须人拍板」：平台 / 赛事硬规则变更、许可证不明、删除用户数据或破坏性 git 操作、
  需要凭据 / 付费、需求互相冲突且第一性原理排不出序。
  遇到这些 → 登记为不可抗力卡点 → 绕过 → 继续别的工作。
- 代码改动仍按 [`maintain-index`](../../rules/maintain-index.mdc) 记账，收尾前结账。
- 缺陷与设计变更仍分别走 [`docs/bugs/`](../../../docs/bugs/README.md) 与
  [`docs/changes/`](../../../docs/changes/README.md)，不要只在账本里写一句。

## 1. 开工：建运行账本（Step 0）

```powershell
python tools/iteration/iteration_ledger.py init --goal "<本会话目标>" --task "<任务 1>" --task "<任务 2>"
```

- 账本落在 `docs/handover/iterations/<run-id>/`，`state.json` 是**本会话执行状态的唯一源**；
  **计划本身仍以 `docs/plans/` 为准**——顺序 / 范围 / 验收口径变了，要回写对应计划文件，
  不能只改账本。
- 目标拆成 **3–8 个可完成、可验证**的任务；每条标 `P1` / `P2` / `P3`
  （P1 模拟 > P2 画面 > P3 交互，见 first-principles）。
- 每个任务都要能写出「怎么算做完」。写不出验收判据的任务，先拆小。
- 先把「调研某问题」也当成任务（产出物 = `research-NN-*.md`），不要把它藏进思考里。

```powershell
python tools/iteration/iteration_ledger.py status
```

`status` 给出：当前任务、下一项可做任务、未解决卡点、已有检查点。
**每完成一个工作单元就回到这里**，不要靠回忆维护计划。

## 2. 上下文预算与检查点

### 2.1 什么时候必须做检查点

任一命中就做，不要等到"感觉快满了"：

| 条件 | 判据 |
| --- | --- |
| 工具给出 `MET` | 能定位**当前会话** transcript 时，`context_meter.py` 退出码 10 |
| 未检查点的工具调用超过 40 次 | 自查计数 |
| 已读了 8 个以上大文件，或准备切换大主题 | 自查 |
| 准备进入收尾 | 做一次 `--reason pre-final` |

> **不要拿上一个会话的 transcript 判阈值。** harness 可能尚未把当前会话落盘；
> `context_meter.py` 默认拒绝猜，只有显式 `--latest` 才回退到"最近修改的旧会话"并告警。
> 当前会话不可定位时，以表格里三条自查条件为准。

```powershell
# transcript 可定位时（harness 的当前会话文件 / 显式路径）
python tools/iteration/context_meter.py --transcript <当前会话.jsonl>

# 没有 transcript 时，直接量本轮读进来的文件量
python tools/iteration/context_meter.py --files docs/plans/a.md app/src/main/java/.../X.kt

# 仅当只想要趋势参考时（会明确告警可能不是当前会话）
python tools/iteration/context_meter.py --latest
```

阈值默认 `--window 200000` 的 60%。**这是估算值**，只用于触发检查点，不用于任何性能结论。

### 2.2 检查点怎么写

```powershell
python tools/iteration/iteration_ledger.py checkpoint --title "<阶段名>" --reason threshold
# 会生成 ctx-NN.md（模板）；用 Write 工具把模板填满

# 或者先写到临时文件，再登记并复制进账本
python tools/iteration/iteration_ledger.py checkpoint --title "<阶段名>" --reason threshold --from .tmp-shots/ctx.md
```

必须包含的六节（`verify` 会检查，缺一节即失败）：

1. **当前计划与状态**：任务 ID、状态、优先级，一眼能看出下一步。
2. **已完成的工作（含证据）**：命令、日志判据、文件路径、档位（模拟器 / 真机 / 未验证）。
3. **关键决策与依据**：选了什么、否决了什么、依据哪条需求 / 架构 / 实测。
4. **不可丢的事实**：路径、常量、坐标系、hash、端口、命令。**写指针，不抄正文。**
5. **卡点与绕过**：卡在哪、为什么绕、恢复到哪一步。
6. **下一步**：最多 3 条，按优先级排序。

写检查点的三条纪律：

- **只写会被下一次决策用到的内容**，不写叙事过程、不复制大段代码 / 文档正文。
- 同一事实只留一处权威指针（路径 + 章节），检查点里不要出现第二份正文。
- 新检查点可以合并旧检查点的**未完成项与决策**，但不要把所有历史层层堆叠。

### 2.3 "丢弃旧上下文"怎么执行

模型上下文无法被本技能物理删除，所以执行口径是**行为上的丢弃**：

1. 检查点落盘后，后续只读 `ctx-NN.md` + 当前任务需要的最小文件集；
2. **不再回读旧对话、不再重读已总结过的大文件**；
3. 需要旧事实时先查检查点里的指针；指针缺失才回读那一处，读完立刻补进检查点；
4. 后续回复与方案不得引用"我在上面看到过"这种未落盘的记忆。

违反这条，检查点就退化成了"多写一份文档"，上下文仍会继续膨胀。

## 3. 卡点处理协议（本技能的核心）

### 3.1 什么算卡点

同一问题**连续 2 次尝试没有新证据 / 没有进展**；或缺关键资源：环境、数据、设备、许可、
凭据、外部服务。**不要用"再试一次同样的命令"凑次数。**

### 3.2 处理顺序（不许跳步）

1. **先查项目内**：`docs/bugs/README.md`（按关键词 / 模块 / 症状形态）、
   `docs/knowledge-base/`、`docs/plans/`、现有代码。旧 bug 复现按 bug 规则记账，不新开。
2. **联网调研**：至少覆盖三类来源 —— 官方文档 / 规格、领域论文或权威教程、
   **可运行的开源实现**。
3. **落调研记录**：

   ```powershell
   python tools/iteration/iteration_ledger.py research --topic "<卡点主题>" --task T2
   ```

   必填：问题定义、检索词、来源（URL + 版本 / 日期）、**许可证**、可借鉴的具体机制、
   不采纳理由、结论、验证方式。开源项目质量门：

   | 硬门 | 说明 |
   | --- | --- |
   | 许可证 | MIT / Apache-2.0 / BSD / CC0 / OFL 可直接借鉴；GPL 先评估传染性；NC / 无许可不用 |
   | 可读实现 | 能指到具体文件 / 函数，不是只有博客转述 |
   | 可追溯 | 版本 / commit / 日期可记录 |
   | 有测试或可复现示例 | 否则只能当思路，不能当依据 |

   stars 数、演示视频、营销文案**不是**依据。

4. **第一性原理裁决**（顺序固定）：
   1. 需求是否要求它？（`docs/requirements/`、用户原话）
   2. 架构是否允许它？（`docs/architecture/`、[`modular-decoupling`](../../rules/modular-decoupling.mdc)：
      新增文件 + 组合根一行，删掉模块能否独立编译）
   3. 原则排序：P1 模拟 > P2 画面 > P3 交互；不许为了画面伪造模拟状态。
   4. 最小改动 + 可验证：能否用纯函数 / 单测 / 调试口令 / 截图判据证明。
5. **产出方案**：至少 2 个候选，每个写代价、风险、验收判据，明确推荐 1 个。
   方案写进 `research-NN-*.md` 的「候选方案」与「结论」两节。
6. **更新计划再动手**：

   ```powershell
   python tools/iteration/iteration_ledger.py task add --title "<实施方案>" --priority P1
   python tools/iteration/iteration_ledger.py task set --id T2 --status doing
   ```

### 3.3 尝试预算与"不可抗力"

- 每个卡点最多 **3 次**修复 / 验证尝试；每次必须带**新证据**（新日志、新截图、新文档）。
- 第 3 次仍失败，或命中 §0 的「必须人拍板」清单 → 判为不可抗力：

  ```powershell
  python tools/iteration/iteration_ledger.py block add --task T2 --kind external --summary "<卡点>"
  python tools/iteration/iteration_ledger.py block resolve --id B1 --bypass "<绕过后做了什么>；<条件满足后从哪一步恢复>"
  ```

- 绕过 = **换一件能完成的事继续做**，不是"任务完成"。任务状态是 `bypassed`，
  最终报告必须单列，不能混进「已完成」。
- 绕过记录必须写恢复入口：以后环境 / 数据 / 凭据到位时，从哪个文件 / 命令继续。
- 恢复条件满足后，先把任务拉回可执行，再继续：
  `task set --id T2 --status todo`（旧卡点保留在账本里，不要删）。

## 4. 执行循环

```text
while 有可做任务:
    status
    if 上下文命中阈值: 写检查点 -> 只带检查点继续
    next = 第一个 todo/doing 且未阻塞的任务
    做 -> 最小验证 -> task set done --evidence "<命令/日志/路径>"
    if 卡点: 按 §3 调研 -> 方案 -> 更新计划 -> 继续
    if 不可抗力: block -> bypass -> 转下一任务
```

纪律：

- **一个工作单元一验证**。没跑过就不写"已修复"；区分「跑通了」与「应该能跑」。
- 验证优先级：纯函数单测 → `.\gradlew.bat :app:testDebugUnitTest` → 调试命令 / 日志判据
  → 模拟器截图 / 真机。档位只能写 `模拟器已验证` / `真机已验证` / `未验证`。
- 每个任务完成后输出一行进度（任务 ID + 结果 + 证据），不要等用户问。
- 不顺手扩大范围：新发现的问题登记成新任务或 bug，不插队重写计划。
- 不改设计 / 需求来"让验收通过"；设计变了就写 `docs/changes/` 报告。

## 5. 收尾

1. **先结索引**：本轮若有 Kotlin 增删改，按 `维护索引` 技能跑
   `python tools/index/build_index.py --check`，必须退出码 0。
2. **生成最终报告**：

   ```powershell
   python tools/iteration/iteration_ledger.py report --write
   python tools/iteration/iteration_ledger.py verify
   ```

   `verify` 必须退出码 0；`done` 缺证据、`bypassed` 缺绕过说明、检查点缺章节都会失败。
3. **回复用户**，固定六段，缺项写「无」：

   ```markdown
   ## 本轮自主迭代完成
   - T1（P1）… → 证据：<命令 / 日志 / 文件>（模拟器已验证）

   ## 不可抗力卡点与绕过
   - B1 / T2：<卡点> → 已绕过：<做了什么>；恢复条件：<从哪一步继续>

   ## 已解决卡点
   - B2 / T3：<原卡点> → <方案来源（官方文档 / 开源项目 + 许可）> → <验证结果>

   ## 验证状态
   - 已实测：……（模拟器 / 真机分别标）
   - 未实测：……

   ## 遗留与下一步
   - 未完成任务、前置条件、建议顺序

   ## 改动与产物
   - 代码 / 文档 / 账本路径；索引：已通过（YYYY-MM-DD）或本轮无 Kotlin 改动
   ```

4. **不要**在技能收尾后顺手开始下一项开发；也不要替用户触发 `交接会话`。

## 6. 产出物

| 路径 | 内容 |
| --- | --- |
| `docs/handover/iterations/<run-id>/state.json` | 任务 / 卡点 / 调研 / 检查点的唯一状态源 |
| `docs/handover/iterations/<run-id>/ctx-NN.md` | 上下文检查点（旧上下文的落盘摘要） |
| `docs/handover/iterations/<run-id>/research-NN-*.md` | 卡点调研与第一性原理裁决 |
| `docs/handover/iterations/<run-id>/final-report.md` | 收尾报告（完成 / 绕过 / 遗留 / 证据） |
| `tools/iteration/iteration_ledger.py` | 账本 CLI，自带 `selftest` |
| `tools/iteration/context_meter.py` | 上下文预算估算，阈值命中退出码 10 |

## 不要做

- ❌ 把检查点写成又一份大文档（旧上下文没被丢弃，只是复制了一遍）
- ❌ 卡住时连续重跑同一命令凑"尝试次数"
- ❌ 不查项目内旧 bug / 知识库就联网，导致重复调研
- ❌ 把 stars 数、博客转述、演示视频当技术依据
- ❌ 引入许可不明 / GPL 传染性代码，或借鉴商业软件逆向结果
- ❌ 把 `bypassed` 写成完成，或省略恢复条件
- ❌ 为了"推进"放宽验收、写死结果、跳过判定（first-principles §四）
- ❌ 在用户未授权的事项上替人拍板
- ❌ 收尾不跑 `verify` / 不结索引就宣布完成
