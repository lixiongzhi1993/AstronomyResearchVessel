# BUG-0266：中间屏「隐藏」半秒内自己回来（调试显隐被遮挡判定抹掉）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-04 |
| 最后更新 | 2026-12-04 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（本轮自查发现） |
| 影响模块 | `cockpit`（`CockpitConsoleScreenRig` / `CockpitOcclusionRig` / `CockpitAssemblyRig`） |
| 回归锁 | 无 JVM 锁（要 ECS `ModelComponent.isVisible`）；判据见 §6 |
| 相关文档 | `docs/changes/2026-12-04-cockpit-console-screen.md` · 设计 `docs/design/cockpit-console-screen.md` |

## 1. 现象（关键词优先，写用户原话）

> **本轮自查**：做「中间屏贴面位置」的 A/B 取证时，`cockpit screen visible off` 之后截图里那块屏**还在画**。

| 关键词 | 说明 |
| --- | --- |
| `cockpit screen visible off` | 调试指令本身 |
| `中间屏=隐藏 ... vis=false` 但画面仍有内容 | 读数与画面不一致的形态 |
| `applyVisibility` / `COCKPIT-OCC` | 遮挡判定的整棵子树写显隐 |
| `isVisible` 被写回 `true` | 4 Hz 复写 |

**可观察的行为**：

- 发 `cockpit screen visible off`，回执立刻是 `中间屏=隐藏 … vis=false`；
- 等 0.5 s 再截图，屏幕内容（标签栏 / 文字 / 品红调试外框）**仍然在**；
- 再发 `cockpit screen hide`（同一个开关）不会让它消失，因为本类记的 `visible` 已经是 `false`，
  幂等判断直接 `return`，连写都没写。

**不成立的行为**：

- 不是贴图没刷新：内容页变了照样能换（`cockpit screen tap` 切页可见）；
- 不是遮挡判定把它"藏了"：指示灯是"它被**显示**了"，方向相反。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`installDebug`，舱内 Stage，仪表台在三件套放出状态） |
| 前置 | `hud item cockpit_gear` = 放出；玩家在舱内、仪表台未被墙挡住 |
| 步骤 | 1. `cockpit screen frame on`（便于在画面里定位这块屏）<br>2. `cockpit screen visible off`<br>3. 等 ≥ 0.5 s 截图 |
| 触发概率 | 必现（遮挡判定每 0.25 s 跑一次，只要它在跑就会被抹掉） |

## 3. 根因

**一句话**：同一份状态（中间屏实体的 `ModelComponent.isVisible`）有**两个写者** ——
本类的调试开关与仪表台遮挡判定，后写的那条静默覆盖前一条。

- 根因 A（路径：`cockpit/adapter/CockpitOcclusionRig.applyVisibility`）：
  它每 `SAMPLE_INTERVAL_SECONDS = 0.25 s` 对每件登记物**整棵子树**写 `isVisible = visible`。
  中间屏是 `consoleRoot` 的子实体，于是被无条件写成 `true`。
- 根因 B（路径：`cockpit/adapter/CockpitConsoleScreenRig.setVisible`）：
  它记了自己的 `visible` 并在同值时 `return`，所以"被覆盖之后想再关一次"也关不掉 ——
  症状从"关不掉"升级成"看起来指令没生效"。
- 两者**必须同时成立**才会变成这个形态：只有 A 则指令至少能撑 0.25 s，只有 B 则不会丢状态。

**为什么以前没发现**：这条屏从来没有需要单独显隐的场景（产品路径它永远跟着仪表台画），
`visible` 这个开关是本轮为了 A/B 取证才加的；没有"读数 vs 画面"的交叉判据就看不见它。

## 4. 修复

按 `modular-decoupling.mdc` 的「单一所有者」改：**中间屏的 `isVisible` 只由它自己写**，
遮挡判定改成把"父级该不该画"回调给所有者，由所有者与自己的开关相乘。

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `parentVisible` + `setParentVisible()` + 私有 `applyVisibility()`；实体 `isVisible = visible && parentVisible` | `cockpit/adapter/CockpitConsoleScreenRig.kt` |
| 2 | 遮挡判定新增 `ownedVisibilityNames` / `onOwnedVisibility`：命中项不写 `isVisible`，只回调一次父级结论 | `cockpit/adapter/CockpitOcclusionRig.kt` |
| 3 | `CockpitOcclusionRig.of()` 把中间屏登记成"显隐归别人管" | `cockpit/adapter/CockpitOcclusionRig.kt` |
| 4 | 新增 `setConsoleScreenParentVisible()`：hud-4 收起 / 放出的那条路径也走"父级显隐"，并且**不再**在整棵子树遍历里写这块屏 | `cockpit/adapter/CockpitAssemblyRig.kt` |
| 5 | `describe()` 在有父级遮挡时标注「（仪表台被遮挡/收起，实际不画）」，避免读数再骗人 | `cockpit/adapter/CockpitConsoleScreenRig.kt` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> 中间屏实体的 `ModelComponent.isVisible` 恒等于 `visible(调试开关) && parentVisible(仪表台)`，
> 且只有 `CockpitConsoleScreenRig` 会写它。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 调试读数 | `cockpit screen visible off` 后等 2 s，`vis=false` 仍成立（改前会被写回 `true`） | `模拟器已验证` |
| 截图（品红外框计数） | `frame on` + `visible off` 的帧里品红像素 = **0**（改前不为 0）；`visible on` 后恢复 | `模拟器已验证` |
| 父级路径 | `hud item cockpit_gear` 收起 → `vis=false` 且读数标注"实际不画"；放出 → `vis=true` | `模拟器已验证` |
| 单测 | `:app:testDebugUnitTest` 全绿（含 `DebugCommandParserTest` 的 `cockpit screen shift` 拒收多余参数一条） | `模拟器已验证` |

**未验证的部分**（不许省略，没有就写"无"）：

- 玩家走到墙后、仪表台被墙壁挡住时中间屏是否跟着不画 —— 模拟器端没有"把眼睛放到墙后"的入口，
  只能靠代码路径（`onOwnedVisibility` → `setParentVisible(false)`）保证，**未验证**。
- 真机同一套路径：**未验证**。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\tools\debug\send-command.ps1 "cockpit screen frame on"
.\tools\debug\send-command.ps1 "cockpit screen visible off"
# 等 1 s 后截图，品红像素必须为 0
python tools/emulator/shot.py .tmp-shots/ab-hidden.png --burst 3 --hide-panels
```

人工 / 日志判据（无法 JVM 化时）：

- `cockpit screen shift 0 0 0` 的读数里 `vis=false` 在 2 s 后仍为 `false`；
- `hud item cockpit_gear` 收起时读数必须带「（仪表台被遮挡/收起，实际不画）」。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **整棵子树写显隐是最容易造出"两个写者"的写法**：它看起来是"把一件东西收起来"，
   实际是把**别人的**状态一起重写了。加子实体之前要先问"这棵子树里有没有别人管显隐的节点"。
2. **幂等判断会把覆盖变成静默失效**：`if (this.visible == visible) return` 加上"外部改实体"，
   就得到"指令回执成功、画面不动、再发一次也无效"。凡是带幂等缓存的显隐，都必须保证没人外部写实体。
3. **读数要写"实际画不画"，不能只写"我想不想画"**：`vis=false` 是实体真值，
   `visible` 是意图，两者在覆盖发生时不一致，读数只报意图就会骗人。

**如果只能留一句**：一个 `isVisible` 只能有一个写者；父级要藏子实体时传"父级结论"，不要替他写。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-04 | 模拟器 | `cockpit screen frame on` → `visible off` → 截图 | —（首次） | — |

## 9. 未决 / 边界

- `docs/bugs/BUG-0265-console-screen-ray-rejects-front-face.md` 被 `ConsoleScreenLayout` 的注释引用，
  但仓库里没有这个文件（前一轮会话遗留的悬空指针）；本记录不复用该编号。
