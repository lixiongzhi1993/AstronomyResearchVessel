# BUG-0337：望远镜收起后目镜屏与支架屏还浮在墙上

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-09 |
| 最后更新 | 2026-12-09 |
| 状态 | 已修复 · 模拟器已验证（读数） |
| 复现次数 | 1（用户 2026-12-09 模拟器反馈） |
| 影响模块 | `telescope.adapter` / `tablet` |
| 回归锁 | 无 JVM 锁（实体显隐依赖平台组件）；判据 = `telescope status` 的三段读数 |
| 相关文档 | [`design/hand-eye-interaction-lessons.md`](../design/hand-eye-interaction-lessons.md) E11（同族：整机是纯 `Entity()`） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「望远镜隐藏了，但是望远镜的目镜屏幕和支架显示屏有残留」

| 关键词 | 说明 |
| --- | --- |
| `残留` / `目镜屏幕` / `支架显示屏` | 收起后仍可见的两块内容面 |
| `telescope status` | `整机=收起` 但 `像面 整块=开` / `支架屏 整块=开` |
| `像面 整块` / `支架屏 整块` / `层=c1s1m1r1` | 修复后新增的读数 |
| `setImageVisible` / `setTelescopeDeployed` / `hud item telescope` | 产品路径 |

**可观察的行为**：

- hud-4 点「天文望远镜」收起后，镜筒 / 窗框 / 球冠玻璃消失，但目镜处的**像面盘**
  与支架上的**数字屏（底色、星场、指示块、准星、光标、名字条）**仍在原位；
- 调试 `telescope status` 里 `整机=收起`，而 `像面 整块=开`、`支架屏 整块=开`、`层=c1s1m1r1u0`。

**不成立的行为**（用来排除误解）：

- 不是没收起：`整机=收起`、墙面挖孔已回填（`舷窗挖孔=0`）；
- 不是截图冻结：同一时刻实体读数是"开"，不是"画面上像"；
- 不是 portal 未关：窗内 `PortalComponent.enable=false` 已随 `setVisible(false)` 写入（BUG-0258 那条）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`hud item telescope` 走产品同一条 `toggleHudInventoryItem`） |
| 前置 | 望远镜已装上（房间面就绪后自动装），hud-4 里为「放出」 |
| 步骤 | 1. `hud item telescope` 收起 2. `telescope status` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：整机显隐只覆盖"整机网格子树"，而目镜像面与支架屏是**自己的材质 + 自己的显隐**
（`TelescopeImageRig` / `TelescopePanelRig`），各自在上一次可见时把 `isVisible` 写成了 `true`。

- 根因 A（`tablet/PortholeEditorHost.kt:setTelescopeDeployed`）：只调
  `telescopeInstallation?.setVisible(visible)`，没有转发到 `TelescopeAssemblyRig.setImageVisible`。
- 根因 B（`telescope/adapter/TelescopeAssemblyRig.kt:advanceTelescope`）：
  异步安装完成（GLB 晚于收起动作）后没有补一次"当前仍未放出 ⇒ 隐藏"，新装备的像面 / 支架屏
  会以默认可见状态出现。
- 根因 C（`telescope/adapter/TelescopePanelRig.setVisible`）：收起时四个内容层写的是
  `false`，但**记录值被清成 `null`**，`telescope status` 读成"从来没写过"（`?`）——
  "已经关掉"和"没写过"分不出来，排查时看不到真实状态。

B 只在"建件晚于收起"的时序上成立；A 是主因；C 是可观察性缺陷。

**为什么以前没发现**：整机 `setVisible` 走的是"遍历所有带网格子实体"，看上去"整机都藏了"；
而像面 / 支架屏在 `TelescopeAssemblyRig` 里有独立的 `setVisible` 入口，没人检查是否被调用。
2026-12-02 的截图 A/B 求差为 0 被误读成"没有残留"（截图管道冻结，见 KB C93），之后没人用读数复核。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 收起 / 放出时**同时**转发到 `setImageVisible(visible)`（它内部再转 `panel.setVisible`） | `tablet/PortholeEditorHost.kt:setTelescopeDeployed` |
| 2 | 安装回调里补一次：`TELESCOPE !in hudDeployedItems ⇒ setImageVisible(false)` | `tablet/PortholeEditorHost.kt`（`ensureTelescope` 的 attach 之后） |
| 3 | `TelescopePanelRig.setVisible(false)` 逐层写 `false` 并把记录值一并改成 `false`（不再清 `null`） | `telescope/adapter/TelescopePanelRig.kt` |
| 4 | 三段读数：`整机=放出/收起`、`像面 整块=开/关`、`支架屏 整块=开/关` | `TelescopeInstallationRig.summoned`、`TelescopeImageRig.describe`、`TelescopePanelRig.describe`、`TelescopeAssemblyRig.describe` |

**不变式**（修复后必须一直成立）：

> `hud item telescope` 收起后，`telescope status` 必须同时满足
> `整机=收起`、`像面 整块=关`、`支架屏 整块=关`、`层=c0s0m0r0u0`；
> 放出后三者回到 `放出 / 开 / 开` 且 `c1s1m1r1`（光标层按射线有无）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 放出 | `整机=放出`、`像面 整块=开`、`支架屏 整块=开`、`层=c1s1m1r1u0` | `模拟器已验证` |
| 模拟器 收起 | `整机=收起`、`像面 整块=关`（`不透明度=0.00`）、`支架屏 整块=关`、`层=c0s0m0r0u0` | `模拟器已验证` |
| 二次放出 / 再收起 | 两组读数同上，无中间态残留（幂等） | `模拟器已验证` |
| 像素级（截图 A/B） | 未做：本机截图通道存在冻结帧（KB C93），A/B 为 0 不能证明"没画" | `未验证` |

**未验证的部分**：

- 人眼确认（尤其支架屏的名字条贴图在收起后是否还有一帧残留）；
- 真机时序：望远镜装配 GLB 比收起动作晚到时，是否仍会闪一帧。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.telescope.*"
```

人工 / 日志判据（模拟器）：

1. `hud item telescope`（放出）→ `telescope status` 三段全"开"；
2. `hud item telescope`（收起）→ 三段全"关"，且 `层=c0s0m0r0u0`；
3. 再放出 → 三段回到"开"（幂等，不出现只开一半）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"整机隐藏"只在整机网格这一棵树上成立**：凡是独立材质、独立显隐入口的子件
   （像面、支架屏、名字条、Portal），都必须显式转发。
2. 纯 `Entity()` 父节点写 `isVisible` 是空操作（BUG-0245 / 0262 一族），
   所以这些子件的显隐只能逐层写，不能指望父级。
3. 显隐是**静默**的：写失败、没写、写了又被人改回来，屏幕上完全一样。
   必须给读数（本次补了三段 `整块=` 与逐层 `c/s/m/r/u`），否则下一轮还会绕回截图 A/B。
4. 记录值清 `null` 与写 `false` 在读数上必须区分 —— `?` 会让人以为"没动过"。

**如果只能留一句**：望远镜的"整机"是三块东西（机身 / 像面 / 支架屏），收起时必须三块一起关。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-09 | 模拟器 | hud-4 收起望远镜 | —（首次；2026-12-02 的 A/B 求差为 0 是截帧冻结，不是没残留） | — |

## 9. 未决 / 边界

- 拆装走 `dispose()` 的路径与收起不同（会注销 Portal 世界），本轮没有复查拆装后再装回的显隐；
- 望远镜"离开视角淡出"（`setImageVisible` 的另一条调用来源）与 hud-4 收起共用同一开关，
  两者同时发生时以最后一次写入为准，语义可接受但未单测。
