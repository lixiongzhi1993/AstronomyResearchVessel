# BUG-0131：`target angle` 换行打成字面 `\n`、本系天体距离读成 `0 ly`、`target lock <星图 id>` 锁不上

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-18 |
| 最后更新 | 2026-11-18 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（本轮实现新指令后的自查） |
| 影响模块 | `debug`（指令解析与回执）、`tablet`（`PortholeEditorHost` 的目标解算）、`navigation`（距离格式化） |
| 回归锁 | 无（`targetAngleLine` / `targetLockLine` 在宿主类里，依赖飞行会话；判据见 §5） |
| 相关文档 | [`changes/2026-11-18-surface-navigation-target-search-and-tier-control.md`](../changes/2026-11-18-surface-navigation-target-search-and-tier-control.md) |

## 1. 现象

| 关键词 | 说明 |
| --- | --- |
| `TARGET：地球（行星，id=地球）\n 夹角=…` | 回执只有一行，中间是**字面反斜杠 n**，不是换行 |
| `距离=0 ly` | 锁的是本系行星（地球 / 火星），距离显示成 0 |
| `失败：未找到匹配「chart:group/5064336/g0/s0」的目标` | 完整星图 id 拿来 `target lock` 直接失败 |

**可观察的行为**：

- `target angle`（不传参数，锁定地球）在模拟器上返回一条**被 `\n` 连起来的单行**文本；
- 同一条回执的 `距离=0 ly`，而当时船位到主星是 98.99 AU、到地球 99.59 AU；
- `target lock chart:group/5064336/g0/s0` 报"未找到匹配"；同一条 id 用 `warp lock` 能锁上。

**不成立的行为**：

- 不是"锁定失败"：`target lock 地球` 一次成功，`导航：已锁定 地球（行星）`；
- 不是"角度算错"：夹角 / 方位 / 俯仰三个数在反复姿态变化下都随姿态正确变化；
- 不是"星表没就绪"：`target find 地球` 同一次调用里能列出本系天体与 8 000 个星图目标。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`，debug 包） |
| 前置 | 进入 UniverseStage；`target lock 地球` 之后再发 `target angle` |
| 步骤 | 1. `target lock 地球` 2. `target angle` 3. `target lock chart:group/5064336/g0/s0` |
| 触发概率 | 必现（三条各自独立必现） |

## 3. 根因

**一句话**：三个各自独立的实现疏忽 —— 字符串转义、判断分支顺序、搜索池只包含"抽样目标表"。

- **根因 A（换行）**：`PortholeEditorHost.targetAngleLine` 的 `String.format` 模板写成
  `"TARGET：…\\n  夹角=…"`（Kotlin 源码里是双反斜杠），输出的是字面 `\n`。
  回执通道按整串返回，前端不会再解释转义，于是看到一行。
- **根因 B（距离）**：`targetDistanceText` 先判 `target.distanceLightYears > 1e-9` 就直接按光年格式化。
  **本系天体的 `distanceLightYears` 不是 0 而是"极小的非零值"**（99 AU ≈ 0.0016 ly），
  `formatTwoSignificantDigits` 只有两位有效数字 ⇒ `0 ly`。
  几何距离分支在它后面，永远走不到。
- **根因 C（按 id 锁定）**：`target lock` 只在 `rankTargetMatches` 的池子里找
  （本系天体 + `warpTargetingOrBuild().targets` 的 8 000 个抽样目标）。
  星图群展开出来的成员（`/g0/s0`）不在抽样表里，池子里自然没有；
  而 `warp lock` 有一步 `chartTargetById` 的星表兜底，`target lock` 没接。

**为什么以前没发现**：三条都是新指令本轮的实现，`surface attitude` 与档位控制的往返有单测，
而回执文本与"池外 id"没有单测入口（`target*Line` 依赖 `flight` 会话），只有真机 / 模拟器上看一眼才会暴露。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 模板里的 `\\n` 改成 `\n` | `tablet/PortholeEditorHost.kt:targetAngleLine` |
| 2 | 拆出 `geometricDistanceText(target)`，**先算几何距离**，拿不到才退回光年；「离地」只在 < 1 000 km 时显示 | `tablet/PortholeEditorHost.kt:targetDistanceText` / `geometricDistanceText` |
| 3 | 新增 `resolveTargetById(id)`（先查目标表，再走 `chartTargetById`）与 `lockResolvedTarget(target)`（补表后走 `lockNavigationTarget`），`target lock` / `target angle` 在池子无命中时用它兜底 | `tablet/PortholeEditorHost.kt:targetLockLine` / `targetAngleLine` / `resolveTargetById` / `lockResolvedTarget` |

**不变式**：

> 锁定一个**可导航目标**（本系天体或任何能在星图上点到的 id）之后，`target angle` 必须给出
> 一个与船位同量级的距离（本系天体为 km/AU，跨系为光年），且回执是**多行**而不是含字面 `\n` 的单行。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 · 换行 | 修复后回执分两行：`TARGET：地球（行星，id=地球）` / `  夹角=0.46° …` | `模拟器已验证` |
| 模拟器 · 距离 | 地球：`距离=14,898,697,843 km（99.591644 AU）`（船位到主星 98.99 AU，同量级） | `模拟器已验证` |
| 模拟器 · 池外 id | `target lock chart:group/5064336/g0/s0` → `导航：已锁定 (虚拟)未知行星系-III-J121433-295106-4RPD3（恒星系）`；`target angle` → `夹角=105.08° 距离=330 千 ly` | `模拟器已验证` |
| JVM | `:app:assembleDebug` 通过；全量单测 2 501 例 0 失败（改动不触达已有断言） | `模拟器已验证`（JVM） |

**复测清单**：

1. `target find 地球` / `target lock 地球` / `target angle`：回执两行、距离是 AU 量级；
2. `target lock chart:group/5064336/g0/s0` + `target angle`：锁定成功、距离是千 ly 量级；
3. 以上两条在 `lever 1` 跃迁过程中不得抛异常（`target angle` 在相位非 IDLE 时仍可解算）。

## 6. 教训

- 调试回执是**给人看的**：字符串模板里的转义、单位、量级都要当作 UI 文案对待，
  写完自己看一眼回执，比任何断言都便宜。
- "0" 不等于"没有值"：`distanceLightYears` 是 Double，本系天体给的是近似 0 而不是哨兵值，
  用 `> 1e-9` 当"有没有"的判据会把"极小"当成"有效"。
- 两条入口（`warp lock` 与 `target lock`）做同一件事时，**兜底路径必须同时接**，
  否则"一个能锁一个锁不上"的差异只会在真实 id 上暴露。

如果只能留一句：**同一能力的第二条入口，要按第一条的完整路径抄，包括兜底。**
