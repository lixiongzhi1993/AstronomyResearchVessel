# BUG-0025：`hud hide` 把锚点模型一起藏掉，"拍干净场景"拍不成

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-04 |
| 最后更新 | 2026-11-04 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1 |
| 影响模块 | `navsphere`（`NavSphereRenderState` / `NavSphereRig` / `NavSpherePortalLayer`） |
| 回归锁 | `NavSphereLayerVisibilityTest`（4 例） |
| 相关文档 | [nav-sphere.md](../design/nav-sphere.md) §6 / §10；[code-review-2026-11-04b.md](../review/code-review-2026-11-04b.md) §1.2 |

## 1. 现象

> **审查发现**（用户未报，2026-11-04 自查）：`hud hide` 之后锚点模型从画面里消失。

| 关键词 | 说明 |
| --- | --- |
| `hud hide` | 调试指令，用途是"隐藏 HUD 叠加层拍一张干净的场景图" |
| 锚点模型不见 / 飞船模型没了 / 标定物消失 | 用户会说"飞船不见了" |
| `anchorVisible` / `linesVisible` / `NavSphereLayerVisibility` | 代码路径 |

**可观察的行为**：

- 执行 `hud hide` ⇒ 准星、逃逸圈消失（正确）**且**锚点模型消失（错误）。
- 执行 `hud show` 恢复。
- 平板设置里单独关锚点模型时它也能单独消失 —— 说明两套开关都在，只是被 `&&` 串成了一条。

**不成立的行为**：

- 不是"设置项被改掉了"：`navsphere.anchor_visible` 持久化值始终为 `true`。
- 不是"实体被删除"：`NavSphereRig` 只调 `visible`，没有 `removeEntity`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机（本缺陷与 SDK 无关，JVM 也能判定） |
| 前置 | 导航球已建立、平板设置里标定物显示 = 显示 |
| 步骤 | 1. 进入 Stage，能看到锚点模型 2. 执行 `hud hide` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：锚点模型的门控被写成了 `state.linesVisible && state.anchorVisible`，把它归到了 HUD 叠加层里；
而它与 `design/nav-sphere.md` §10 以及两处代码注释（都写着"`hud hide` 不隐藏标定物"）冲突。

- 根因 A（路径：`navsphere/adapter/NavSphereRig.kt:render`）：
  `anchorGate.apply(anchor, state.linesVisible && state.anchorVisible)` —— 一次布尔与，把"物理实体"与"叠加层"混成一个开关。
- 根因 B（路径：`navsphere/adapter/NavSpherePortalLayer.kt:render`）：窗外侧镜像有同一行。
- 两条都独立成立：只修房间侧，窗外侧仍然会被藏掉。

**为什么以前没发现**：没有测试覆盖"三层可见性"这件事；靠人眼看时，`hud hide` 本来就是
"少东西"，少哪一样不一定会被注意到，而它恰好是截图取证最常用的手段。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 把门控抽成纯函数 `navSphereLayerVisibility(state)`，返回 `NavSphereLayerVisibility(reticle, anchorModel, escapeRing)`；`anchorModel` 只读 `anchorVisible` | `navsphere/NavSphereRenderState.kt` |
| 2 | 房间侧改成走这个函数 | `navsphere/adapter/NavSphereRig.kt` |
| 3 | 窗外侧改成走这个函数 | `navsphere/adapter/NavSpherePortalLayer.kt` |
| 4 | 新增 4 例单测，覆盖 `hud hide` / 设置关 / 无圈轴 / 整层不画 | `test/.../NavSphereLayerVisibilityTest.kt` |

**不变式**：

> `anchorModel` 的可见性只由 `anchorVisible` 决定，与 `linesVisible` 无关：
> `navSphereLayerVisibility(state).anchorModel == state.anchorVisible`（`state != null` 时）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `NavSphereLayerVisibilityTest` 4 例 | 全绿；`hud hide` 场景下 `anchorModel == true` | `未验证`（纯逻辑，非设备） |
| 全量单测 | 124 套件 0 失败 | `未验证` |

**未验证的部分**：

- 模拟器上人眼确认"`hud hide` 后飞船模型仍在、线条消失" —— 需要下次起模拟器时补。
- 真机 `hud hide`（`DebugCommand` 在真机可用，但未实测）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navsphere.NavSphereLayerVisibilityTest"
```

模拟器人眼判据：

- `hud hide` ⇒ 准星 / 逃逸圈消失，锚点模型**仍在**；`nav status` 里 `锚点=显示`。
- 平板设置关标定物 ⇒ 锚点模型消失，准星**仍在**。

## 7. 踩坑教训

1. **一个开关管两件事，迟早会有一件事做错**。`linesVisible` 的语义是"叠加层"，锚点模型是房间里的实体，
   两者不该用 `&&` 合成一个门控。
2. **注释写对了、代码写错了**是这类 bug 的典型形态：两处注释都写着"不受 `hud hide` 影响"，
   说明写代码时心里是对的，落地时省了一步。
3. 门控埋在 SDK 调用里就没法断言。抽成纯函数之后，这条区别才成为可测事实。

**如果只能留一句**：把"可见性"从渲染调用里拎出来做成纯函数，一行 `&&` 的错误就能被单测当场抓住。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-04 | 代码审查（JVM） | `hud hide` | —（首次） | — |

## 9. 未决 / 边界

- `hud hide` 是否也应该隐藏"窗外侧的球面线条"？现在是隐藏（两者同属 `linesVisible`）。
  与"拍干净场景"的意图一致，保持不变。
- 锚点模型在 `hud hide` 时是否该保留其**受光**？当前不改变材质，只是不改可见性。
