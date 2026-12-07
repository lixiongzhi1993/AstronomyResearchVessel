# BUG-0259：展开沉浸星图时进程闪退（`closed TextureResource`）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-03 |
| 最后更新 | 2026-12-03 |
| 状态 | 已修复 · 模拟器已验证（连续 2 轮「收回 → 选中 → 展开」不崩） |
| 复现次数 | 1（2026-12-03 23:50 调试通道 `chart expand` 后进程消失） |
| 影响模块 | `starmap/immersive`（`ImmersiveStarMapRig` / `ImmersiveChartTextures`） |
| 回归锁 | 无 JVM 锁（平台贴图生命周期在系统进程里）；判据 = `chart expand` 后 `chart status` 仍能回执 + `logcat -b crash` 无 `FATAL`；被守卫拦下时日志出现 `TEXTURE-GUARD: 拒绝绑定已关闭的贴图 site=沉浸星图-*` |
| 相关文档 | [BUG-0237](BUG-0237-egress-texture-closed-crash.md)（同一异常族，出舱路径）、`platform/TextureBinding.kt` 文件头 |

## 1. 现象（关键词优先，写用户原话）

> **关键词**：`You can't setBaseColorTexture with a closed TextureResource` / 展开星图闪退 /
> `chart expand` 之后调试通道连不上 / `基础连接已经关闭` / 进程直接退到系统 launcher

| 关键词 | 说明 |
| --- | --- |
| `closed TextureResource` | 平台抛出的原始异常文本 |
| `展开：微波背景 → 内容层 可观测宇宙微波背景辐射` | 闪退前最后一条应用回执 |
| `基础连接已经关闭: 连接被意外关闭` | 闪退后调试通道的症状（不是根因） |
| `chart status` 无响应、`pidof com.spacetraveler` 为空 | 判据：进程真的没了 |

**可观察的行为**：

- 在模拟器里把微波背景壳选中（`chart select id cmb`）后执行 `chart expand`，回执正常打印
  「展开：微波背景 → 内容层 可观测宇宙微波背景辐射」，约 1–2 s 后进程消失，屏幕回到系统
  launcher；`logcat -b crash` 只有 `UnlitMaterial.a → core.thread.b.invokeSuspend` 栈，
  **没有任何应用帧**。

**不成立的行为**（用来排除误解）：

- 不是"展开判定被拒"：回执已经打出来了。
- 不是调试通道自己的问题：同一端口在前一条指令上正常，是进程先没了通道才断。
- 不是内存被打爆：`res` 读数 PSS ≈ 349 MB、帧率 30 fps，没有 OOM 栈。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（`emulator-5554`，debug 包，`DEBUG_IMMERSIVE_STAR_MAP = true`） |
| 前置 | 应用在前台、`chart status` 相位=SHELL；立方体锚点已就位（默认摆位即可） |
| 步骤 | 1. `chart select id cmb` 2. `chart expand` 3. 等 1–2 s 再 `chart status` |
| 触发概率 | 偶发（2026-12-03 首次修前 1/1 命中；修后同一路径 2/2 被守卫拦下且进程存活） |

## 3. 根因

**一句话**：星图的贴图在"交给材质"与"平台真正写入"之间被 `close()`，平台的
`setBaseColorTexture` 协程晚一拍恢复时撞上已关闭的图，异常从平台线程池冒到未捕获处理器 ⇒ 进程被杀。

- 根因 A（`ImmersiveStarMapRig.buildShell / buildSelectionBall / updateMenu / updateHud`）：
  这些站点直接调 `UnlitMaterial.setBaseColorTexture(...)`，**没有 `valid` 守卫**；
  平台把写入排进线程池协程后，本帧继续往下走（重建菜单 / HUD、切层、拆场），
  旧图可能已经被关。
- 根因 B（`ImmersiveChartTextures.dispose` / `ImmersiveStarMapRig.dispose`）：
  收尾一律**同步 `close()`**，没有宽限期；`startCmbLoad` 在协程被取消时也会把刚注册好的
  纹理丢掉或立刻关。
- 根因 C（`ImmersiveStarMapRig.updateMenu / updateHud`）：每次内容变化都
  `TextureResource.create` 一张新图换绑，**旧图从不回收**（显存泄漏，也让"哪张图还活着"
  无法判断）。

三条**各自都能单独造成闪退**：A 是"绑已关闭的图"，B 是"绑完之后图被关"，
C 让同类对象越积越多、命中概率随使用时长上升。本次现场是 A+B 同时成立。

**为什么以前没发现**：`TextureBinding` 这套守卫早就为出舱路径写好了（BUG-0237），
但沉浸星图是 2026-12-03 新写的模块，直接用了裸 `setBaseColorTexture`；
`runCatching` 也拦不住（异常不在我们的调用栈上）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 所有 `setBaseColorTexture` 改走 `TextureBinding.bindBaseColor(material, texture, site=…)`（内含 `valid` 守卫 + 站点日志） | `starmap/immersive/adapter/ImmersiveStarMapRig.kt` |
| 2 | 所有星图贴图的收尾（壳 / 选中球 / 菜单 / HUD / 光点精灵 / 雾精灵 / CMB）改走 `TextureBinding.retire(...)`（延迟 200 ms 关闭） | `ImmersiveStarMapRig.kt`、`ImmersiveChartTextures.kt` |
| 3 | 菜单 / HUD 每次重建后**退役上一张**（先换绑、再退役），修掉显存泄漏 | `ImmersiveStarMapRig.kt` |
| 4 | `ensureSprites()`：建光点 / 雾材质前检查精灵贴图 `valid`，失效就重建（池紧张时自愈） | `ImmersiveChartTextures.kt` |
| 5 | `startCmbLoad` 在协程取消分支里退役已注册的纹理，不再直接丢弃 | `ImmersiveChartTextures.kt` |

**不变式**（写成可断言的一句话）：

> 任何被星图材质引用过的 `TextureResource`，在"换绑 / 拆场"之后的 200 ms 内不得被 `close()`；
> 任何一次换绑之前必须先确认 `texture.valid`，否则保持原贴图并打一行 `TEXTURE-GUARD` 日志。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 复现路径 | `chart select id cmb` → `chart expand` → 4 s 后 `chart status` **有回执**（EXPANDED，160 光点），`pidof` = 7306/7785 存活 | `模拟器已验证` |
| 压力 | 连续 2 轮 `collapse` → `select` → `expand`，每轮 `chart status` 正常；`logcat -b crash` 空 | `模拟器已验证` |
| 守卫日志 | 命中过一次真实场景：`TEXTURE-GUARD: 拒绝绑定已关闭的贴图 site=沉浸星图-光点精灵 identity=07f340de`，进程存活（修前同形态会崩） | `模拟器已验证` |
| 画面 | `shot.py --burst` 6 帧全可用；展开后紫色体积雾像素占比 28.8%，边界圈选中态出现黄色像素（0.27%，bbox 966–1472 × 470–906） | `模拟器已验证` |

**未验证的部分**：

- 真机（贴图池更大、时序不同）；`TextureBinding.RETIRE_GRACE_MILLIS = 200 ms` 是否对真机足够。
- 光点精灵被守卫拦下时画面上光点是否真的可见（本轮只验证进程不崩，未做人眼判据）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.immersive.*"
```

日志 / 调试通道判据（无法 JVM 化）：

- `chart select id cmb` → `chart expand` → 4 s 后 `chart status` 必须回执 EXPANDED，`pidof com.spacetraveler` 非空。
- `adb logcat -b crash` 不得出现 `FATAL EXCEPTION` / `closed TextureResource`。
- `adb logcat -s SpaceTraveler | rg "TEXTURE-GUARD"` 可以出现（守卫在挡），但进程必须活着。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **平台贴图不是"设了就生效"**：`setBaseColorTexture` 的写入排在线程池协程里，
   `try/catch` / `runCatching` 都拦不住；只有两件事有用 —— 绑前查 `valid`、关前给宽限期。
2. **新模块最容易绕开既有守卫**：`TextureBinding` 早就有，新代码直接调裸 API，
   等于把 BUG-0237 重新踩一遍。写"会拿平台资源"的代码时，先搜一遍有没有统一入口。
3. **调试通道断连要先看进程**：`基础连接已经关闭` 只是表象；`pidof` + `logcat -b crash`
   才是判据，否则会往端口 / forward 上查半天。
4. **逐次光栅化的贴图必须回收**：菜单 / HUD 每次换页都 `create` 一张，
   不 `retire` 旧图就是显存泄漏，且"哪张还活着"完全失控。

**如果只能留一句**：给材质绑贴图前先问一句"这张图还合法的吗"，换图后把旧图**延迟**关。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-03 | 模拟器 | `chart select id cmb` → `chart expand` | —（首次） | — |

## 9. 未决 / 边界

- 沉浸星图的贴图现在全部走 `TextureBinding`；旧沙盘（宏开关关掉时）仍走原路径，未改。
- 200 ms 宽限期是按"平台协程一帧内完成"的估算（与 BUG-0237 同值），真机需复核。
- 外部 HUD 贴片在本次固定机位下没有进入画面（`chart hud settings/route` 前后帧逐字节相同），
  与本 bug 无关，另案观察。
