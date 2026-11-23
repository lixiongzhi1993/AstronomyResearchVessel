# BUG-0104：逼近光斑段每秒重建约 9.6 次星系贴片

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-15 |
| 最后更新 | 2026-11-15 |
| 状态 | 已修复（模拟器已验证：装 1 次 / 10 s 窗口；观感待人眼确认） |
| 复现次数 | 1 |
| 影响模块 | `tablet`（发送侧）/ `universe`（占位实体与缩放） |
| 回归锁 | `VoidGalaxyImpostorScaleTest`（5 条：tan 公式 / 反算角径 / 单调 / 退化 / 上限） |
| 相关文档 | [BUG-0103](BUG-0103-galaxy-impostor-lingering-after-arrival.md)（同一段日志里发现） |

## 1. 现象

逼近窗口的**光斑段**，每秒约 9.6 次把同一颗星系的贴片整块重建：

```
11-15 21:58:42.385 I/SpaceTraveler: PORTHOLE-SPACE: 虚空星系层已切换 星系=1 顶点=4 共用世界=1
11-15 21:58:42.430 I/SpaceTraveler: PORTHOLE-SPACE: 虚空星系层已切换 星系=1 顶点=4 共用世界=1
…（7.6 s 内 73 行）
```

| 关键词 | 说明 |
| --- | --- |
| `虚空星系层已切换` 连刷 | 日志形态（修好后这条在逼近段彻底不再出现） |
| `VOID-SKY: 星系网格 1 个` 连刷 | 同一件事的另一条日志（`VoidGalaxyMesh` 打的） |
| 光斑段 / 光点涨成光斑 | 发生在哪一段 |
| 帧间隔 50–67 ms | 同期 `FRAME:` 行的读数（B 档 40 Hz 附近还在掉） |

**不成立的行为**：

- 不是"贴片内容在换"：`星系=1 顶点=4` 全程不变，换的只是角径 / 亮度这两个连续量。
- **不是**"星系越近、贴图越精细、光点变多"：占位用的是深空/虚空共用的一张形态图集，
  格号由星系形态决定（本例格 12），**任何角径下都是同一格同一张图**。
  本项目没有"逼近时逐级细化星系贴图"的链路 —— 这条要写清，否则很容易被误当成 LOD 问题。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机均可（纯 Kotlin 路径） |
| 前置 | 进 Stage，任意剖面 |
| 步骤 | `tools\debug\send-command.ps1 "galaxy approach"` |
| 触发概率 | 必现 |

## 3. 根因

`advanceWarpSkyHandoff` 用"值没变就不重发"去重，但指纹里含**逐帧连续变化**的两个量：

```kotlin
val impostorKey = impostor?.let { "${it.galaxyId}|${it.halfAngleDegrees}|${it.brightness}" }
```

角径由 `WarpApproachTimeline` 每帧连续给出（光斑段 6° → 20.8°，一秒涨 14.8°，约 0.25°/帧），
于是每帧指纹都不同 ⇒ 每帧 `showVoidGalaxies(listOf(...))` ⇒ 每帧 `replaceWithMeshModel`。

真正的结构性根因在更下一层：**角径与亮度被烘进了几何**。

| 量 | 烘在哪 | 后果 |
| --- | --- | --- |
| 角径 | 顶点位置（`tan(半角) × 半径`） | 要改就得重算 4 个顶点并重新上传 |
| 亮度 | 顶点色（`tint × brightness`） | 同上 |

## 4. 修复

把两个连续量**搬出几何**，逼近段一次网格都不重建。

### 4.1 现在怎么画

| 量 | 现在 | 代价 |
| --- | --- | --- |
| 角径 | 实体缩放 = `tan(半角) × 天球半径`（单位四边形半边烘成 1） | 一次 `setScaleVector`，相对变化 < 0.5% 跳过 |
| 亮度 | 材质基色（与星尘同一套做法） | 一次 `setBaseColor`，变化 < 0.01 跳过 |

新增/改动的入口：

- `universe/VoidGalaxyImpostor`：单位四边形模型 + 网格（朝向按该星系的切向基**烘进顶点**，
  因为实体四元数被"随天球旋转"链路独占，塞进去下一帧就被覆盖）；
- `universe/VoidGalaxyImpostorScale`：`halfSizeM(半径, 半角)` 纯函数（`tan` 不是线性近似）；
- `PortholeSpace.showVoidGalaxyImpostor` / `setVoidGalaxyImpostorLook` / `clearVoidGalaxyImpostor`：
  "装一次"与"每帧调"两个入口；
- 组合根 `PortholeEditorHost.advanceWarpSkyHandoff`：删掉含连续量的指纹（`warpApproachImpostorKey`），
  每帧直接调 `setVoidGalaxyImpostorLook`。

占位同时改成**独立实体**，不再顶替虚空档的团成员层 —— 顺带把 BUG-0103 的
"清占位 / 恢复团成员"两件事解耦（见该记录 §4）。

### 4.2 死路：量化指纹（已实现并**撤回**）

先把角径量化到 0.05°、亮度到 0.02 再比指纹。实测**无效**：

- 光斑段每帧角径变化约 0.25° = **5 档**，量化后仍然每帧越档；
- 把档提到 0.25° 以上才会真去重，但 20° 贴片上 1.25% 的台阶肉眼可见（光斑会长得一格一格）。

结论：量化只是把"每帧重建"变成"每帧重建"，除非牺牲观感。**不要重走这条路。**

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 修复前：`galaxy approach` + logcat 计数 | 73 行 / 7.6 s ≈ 9.6 次/秒 | `模拟器已验证` |
| 修复前：同段 `FRAME:` 行 | 帧间隔 50–67 ms，`warpSkyHandoff` 有 3–7 ms | `模拟器已验证` |
| 修复后：同一演示 logcat | `WARP-APPROACH: 目的地占位（单位四边形）装好` **1 行**；`虚空星系层已切换` **0 行**；收尾 `已清途中星系占位` 1 行 | `模拟器已验证` |
| 修复后：光斑段整帧截图 | 光斑段确实画出一块大亮斑（角径随段长到 20.8°），光点段（亮度 0）窗外无贴片 | `模拟器已验证`（存在性 / 位置） |
| 修复后：`halfAngleDegrees` 与实体缩放的一致性 | `VoidGalaxyImpostorScaleTest` 5 条绿 | `模拟器已验证`（JVM） |
| 亮度曲线与 tint 的观感 | 亮度走材质基色（与星尘同一套，顶点色 × 基色） | `未验证`（需人眼看） |
| 帧成本变化 | —（本轮没量 `warpSkyHandoff`） | `未验证` |

## 6. 复测清单

```powershell
# 1. 跑一次演示（10 s 窗口），把日志落到文件
$adb = "docs\emulator\pico-sdk\platform-tools\adb.exe"
& $adb logcat -c
powershell -File tools\debug\send-command.ps1 "galaxy approach"
Start-Sleep -Seconds 16
& $adb logcat -d -s SpaceTraveler:I > .\approach.log

# 2. 三条计数
(Select-String -Path .\approach.log -Pattern "虚空星系层已切换").Count          # 期望 0
(Select-String -Path .\approach.log -Pattern "目的地占位（单位四边形）装好").Count # 期望 1
(Select-String -Path .\approach.log -Pattern "已清途中星系占位").Count            # 期望 1
```

判定：三条依次为 `0 / 1 / 1`。若第一条又变成 70+，说明有人把角径 / 亮度写回了顶点。

## 7. 踩坑教训

1. "值变了才发"这种去重只在**离散量**上成立。指纹里混进连续量 = 去重失效，
   而且日志看上去像"正常工作"，只有数行数才看得出来。
2. 量化不是万能的解药：先算一下"每帧变化量 ÷ 档大小"，小于 1 才能省掉重发。
   本轮没算就写了量化，写完才发现每帧跨 5 档。
3. 单次 `replaceWithMeshModel` 只要 1–2 ms，很容易被当成"无所谓"，但频率是 10 Hz。
4. **连续量不要写进几何**。角径 / 亮度 / 透明度这类"每帧都在动"的量属于实体变换或材质参数；
   顶点位置与顶点色只放"这颗星系是谁"这种常量。这条比修一次 bug 更值钱。
5. 用户的直觉（"是不是越靠近越精细导致的"）方向对但对象错：确实有人以为贴片在逐级细化。
   **先回答"贴图换没换"，再回答"什么在变"** —— 本例全程同一张图。

**如果只能留一句**：先去数"每秒重建几次"，再决定是量化还是把连续量搬出几何。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-15 | 模拟器 | `galaxy approach` 演示 | —（首次） | — |

## 9. 未决 / 边界

- 真实跃迁的 10 s 窗口同样走这条链路，本次只在演示路径上验证了计数（两者共用
  `advanceWarpSkyHandoff`，但没逐段比对日志）。
- 与 [BUG-0065](BUG-0065-frame-rate-collapse-every-frame-rebuild.md) 是同一类问题（每帧重建），
  但那一份是环 / 帧材质，不能直接套用结论。
- 材质基色 × 顶点色的实际相乘语义来自星尘层的既有做法，没有单独的 SDK 文档依据；
  若观感偏亮 / 偏白，先怀疑这里。
