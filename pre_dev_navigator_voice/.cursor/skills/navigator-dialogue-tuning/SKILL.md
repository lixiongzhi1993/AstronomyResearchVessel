---
name: navigator-dialogue-tuning
description: 给导航员新增意图、改台词、补测试时使用
---

# 导航员对话调优

## 什么时候用

- 玩家问的问题命中不了（落到 `Unknown`）
- 回复太啰嗦 / 太生硬 / 语气不对
- 新增一个能被问到的状态（例如"我们的航向"）

## 步骤

### 1. 先确认这是"意图"还是"措辞"

| 现象 | 改哪里 |
| --- | --- |
| 听懂不了（`Unknown`） | `intent/IntentParser.kt` 的关键词表 |
| 听懂了但答非所问 | `intent/NavigatorIntent.kt` 加意图 + `reply/NavigatorResponder.kt` 加分支 |
| 答得对但太长 / 太硬 | 只改 `NavigatorResponder` 的措辞，不动意图 |

### 2. 加意图的四步

1. `NavigatorIntent` 加 `data object`，并在 `tag()` 里给稳定名字（日志 / 测试都用它）。
2. `IntentParser.rules` 里插一行。**位置决定优先级**：越具体、越容易误解的放前面。
   加完必须能回答："它会不会抢掉已有意图的句子？"
3. `NavigatorResponder` 加分支。分支里只允许 `say(...)` 与 `fact(...)`；
   任何数字都通过 `fact(...)` 进来（见 `.cursor/rules/navigator-grounding.mdc`）。
4. `docs/design/navigator-dialogue.md` 补一行该意图的"说法 → 回答要点 → 缺数据时怎么答"。

### 3. 必跑的测试

```powershell
.\gradlew.bat -p pre_dev_navigator_voice test --rerun-tasks
```

- `IntentParserTest`：加正例，同时加一条**不该命中**的反例
- `NavigatorReplyTest`：加"所有意图都通过 `GroundingValidator`"（新意图要加进那个列表）
- `NavigatorSessionTest`：如果新意图有"缺数据"分支，补一条

### 4. 看实际效果

```powershell
.\gradlew.bat -p pre_dev_navigator_voice run --args="ask <新说法>"
.\gradlew.bat -p pre_dev_navigator_voice run --args="demo"
```

回复超过 **70 字** 就要拆：占位语音按 4.5 字/秒算，70 字 ≈ 15 秒，
玩家会开始走神。拆成两句由 `NavigatorSession` 决定先念哪句（当前还没做）。

## 不要做

- ❌ 为了"听得懂"把关键词收得很宽（`"什么"` 会把所有句子都吃掉）
- ❌ 在回复里写死数字或天体名（时间一长就会与快照矛盾）
- ❌ 只加分支不加测试——七类意图变成八类时，`GroundingValidatorTest` 会漏掉新的那类
