# 修改报告：真实抵达 → 窗口期换天整链验证 · 逼近视界不再用越界档

- 日期：2026-11-15
- 触发：交接文档 §3 第 1 条「真实抵达 → 窗口期换天整链验证」。验证一开跑就撞到一个
  **功能洞**：团外深空 → 330 kly 外的星系，跃迁 200 s 还没到站，`WARP-WAIT-MATCH`
  的剩余时间一直停在 **99.5 s**
- 影响面：代码（`warp/WarpApproachPlanner.kt`、`flight/FlightSession.kt`、
  `tablet/PortholeEditorHost.kt`）
  · 测试（`warp/WarpApproachPlannerTest.kt`）
  · 设计（`approach-pacing-and-sky-follow.md` §4.2）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | **缺陷修复** | 触发视界按"越界档突破上限"算 ⇒ `JUMP_SYSTEM` 的视界放大 **700 倍**（4 ly/s → 2.8 kly/s） | 只看**本档上限**（`shouldBegin` 收掉 `overdrive` 参数） | §2.1 |
| 2 | 日志修正 | `WARP-WINDOW-OPEN` 在"等待匹配"结束的任意原因下都打一行 | 只在 `countdown != null`（真开了窗口）时打 | §2.2 |
| 3 | 测试 | `越界档把视界放大到上一档下限` | 改成 `越界档不放大触发视界`，锁住"放大 700 倍会卡死"这条 | §2.1 |
| 4 | 设计文档 | §4.2 写"越界档时 `v_cap = 上一档下限 × (1−ε)`" | 改成"`v_max` = 本档上限，越界档不参与"，并附实测证据 | §2.1 |

## 2. 每条变更的展开

### 2.1 为什么越界档不能放大触发视界

**现场**（2026-11-15 18:37，模拟器，星系内某行星系 → `chart:group/5064336/g0`，330 kly）：

```
18:37:2x FLIGHT-TIER: SUPERCRUISE → JUMP_SYSTEM
18:37:3x FLIGHT-TIER: JUMP_SYSTEM → ...（没有发生：逼近已接管）
         档位=JUMP_SYSTEM 速度=2.67e13 → 1.0e14 → 1.7e14 → 2.5e14 → 3.2e14 km/s（每 5 s 一档）
         WARP-WAIT-MATCH: 天体已就绪，正在匹配速度与距离 剩余=99.5 s
```

200 s 后仍在 `JUMP_SYSTEM`、速度只爬到 34 ly/s，`galaxyId` 没变。

**根因链**：

1. 星系目标的升档上限是 `JUMP_GALAXY`，但起跳时档位还在 `JUMP_SYSTEM`；
2. `shouldBegin` 用 `speedCapKmPerSecond(tier, overdrive)` 算视界 —— 越界档把它抬到
   **上一档下限** `JUMP_GALAXY.min = 2.8 kly/s`，于是 `330 kly / 2.8 kly/s ≈ 118 s`
   落在预算（加载 10 + 飞行 10–100 + 表演 5–10）里 ⇒ **起跳瞬间就接管**；
3. 接管之后 `FlightSession.advanceTier` 的 `upshiftBlocked` 含
   `approachRun?.isControlling == true` ⇒ **档位再也不会升到 `JUMP_GALAXY`**；
4. 而 `FlightDynamics` 的加速度斜坡以**本档速度量程**（4 ly/s）为参照，
   目标速度 2.8 kly/s 比量程大 700 倍 ⇒ 按对数斜坡要爬几周；
5. `advance` 每帧判 `D/T ≥ v_cap × 0.999`（`v_cap` 又是突破上限 2.8 kly/s），
   `D` 缩得极慢 ⇒ 判成"撞上限" ⇒ **飞行段时钟永不递减**，预算停在 99.5 s。

**修法**（最小、可自愈）：视界只用本档上限。
`JUMP_SYSTEM` 的视界就是 `4 ly/s × 110 s ≈ 440 ly`，330 kly 处不接管 ⇒ 档位正常升到
`JUMP_GALAXY`（`upshiftCeilingFor(GALAXY) = JUMP_GALAXY` 允许）⇒ 在 2.8–20 kly/s 档位上
`shouldBegin` 才接管，`D/T` 落在本档区间里。

> 为什么不是"让逼近强制升档"：升档要充能（`requiresCharge`），在跃迁途中强插一次充能
> 会把时间线与档位机两条状态搅在一起；而"按本档上限判视界"正是档位机本来就该做的决定。

### 2.2 `WARP-WINDOW-OPEN` 只在真开窗时打

旧实现把"等待匹配的结束"当成"窗口刚打开"的边沿。但等待匹配还会因为**抵达航点换目标**
（`handleArrival` 清掉两个门）和取消跃迁而结束 —— 那两种情况下窗口并没有开。
实测：星系航点降档那一帧打出

```
WARP-WINDOW-OPEN: 进入 10 s 退出窗口 目标=PGC 5064336 星 #2
WARP-WAIT-MATCH: 天体已就绪，正在匹配速度与距离 剩余=27893.7 s
```

两行互相矛盾，验证时极易误判成"24 千 ly 外开了窗口"。现在只在 `countdown != null`
时打这一行。

## 3. 验证（模拟器，`warp lock` → `lever 1`）

**JVM**：全量 **1 927 例 0 失败**（`WarpApproachPlannerTest` 新增/改写 1 条）。

**设备**（2026-11-15 18:38，星系内行星系 → PGC 5064336，330 kly）：

| 时刻 | 日志 |
| --- | --- |
| 18:37:5x | `FLIGHT-TIER: SUPERCRUISE → JUMP_SYSTEM` |
| 18:38:0x | `FLIGHT-TIER: JUMP_SYSTEM → JUMP_GALAXY`（本轮修好后才发生） |
| 18:38:4x | 速度稳定在 **3.3 kly/s**（`3.11e16 km/s`），`WARP-APPROACH: 段=光点` |
| 18:38:48 | `GALAXY-MODEL: 烘焙完成 32²=230 ms / 5574 星`、建件 207 ms |
| 18:38:50–53 | 六段 `光斑遮挡 → 模型显现 → 贴脸 → 拉线闪白 → 换天` |
| 18:38:53.923 | **`WARP-SKY: 窗口期提交程序化天 星系=chart:group/5064336/g0 闪光切换=true`** |
| 18:38:54.595 | `GALAXY-SKY: bind ok`、`SKY-FOLLOW: 开始跟随 … 盘半径=14.76 kpc` |
| 18:38:54.619 | `SKY-PROFILE: 已应用程序化档 … 天图星系=chart:group/5064336/g0` |
| 18:38:54.631 | `WARP-WAYPOINT: 到达 PGC 5064336（GALAXY） → 下一级 … 星 #2（PLANETARY_SYSTEM） · 档位降到 行星系跃迁` |
| 18:38:54.635 | `SHAKE: 触发 档位切换 星系跃迁→行星系跃迁` |
| 18:39:00 | `GALAXY-SKY: 天图已生成 1024x512 … 合计=5651ms`（后台烘，窗口期先出示意图再换真图） |

**结论**：P4 那条「窗口期提交程序化天 + 天球跟随」在**真实抵达**里成立，10 s 预算也够
（换天在 18:38:53.9 提交，真图 6.2 s 后到，期间窗外有已 bind 的占位天图）。

## 4. 遗留（本轮**没有**处理）

**航点之后那一跳的时间尺度仍是坏的**：星系航点降档后锁定的成员行星系在 **24 千 ly** 外，
而档位已经降到 `JUMP_SYSTEM`（上限 4 ly/s）⇒

```
WARP-WAIT-MATCH: 天体已就绪，正在匹配速度与距离 剩余=27893.7 s
```

即 **7.7 小时**。这不是本轮引入的，是"降档到目标结构层级"与"航段行程取真实距离差"
两条决定在这个例子上撞出来的：`WarpDescent.legDistanceLightYears` 只保证下限（1 秒行程），
不保证上限。可选处置（需要负责人拍板，见 §5）。

另外：`WARP-WINDOW-OPEN` 的假日志在本轮已修，但"降档后要不要立刻校验剩余距离能否
在新档里飞到"这件事还没有任何判据 —— 建议与上面一起定。

## 5. 待决

| # | 问题 | 选项 |
| --- | --- | --- |
| Q1 | 航点后航段可能长达几万 ly，新档上限覆盖不了 | A. 航段加**上限**（如"新档上限 × 100 s"），超出就压缩距离（跃迁本就不是匀速物理）<br>B. **距离门控降档**：还没到新档能覆盖的距离时保持原档，到了再降<br>C. 承认长航段，只把 HUD 的"剩余"写成小时/天 |
| Q2 | 成员选择能不能保证航段短 | 现在 `plannedChild`（落点链）优先于"径向差最小"，而落点链可能挑到 24 kly 外的成员 |

## 6. 复测清单（下轮直接用）

1. `warp lock <星系 id>` → `lever 1`：`FLIGHT-TIER` 必须出现 `JUMP_GALAXY`，
   且速度稳定在 kly/s 量级（不是 ly/s 量级缓慢爬升）；
2. 窗口期必须有一行 `WARP-SKY: 窗口期提交程序化天`，紧跟 `GALAXY-SKY: bind ok`；
3. `WARP-WINDOW-OPEN` 只能出现在**真的** 10 s 窗口（后面跟倒计时，不是 `WARP-WAIT-MATCH`）；
4. 行星系终点时要看到 `WARP-APPROACH: 段=…` 六段齐全 + `SKY-PROFILE: 已应用程序化档`
   之后再进窗口。
