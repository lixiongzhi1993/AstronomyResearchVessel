# BUG-0100：星系内高速飞行时天球一动不动；一动就每帧排一次烘焙

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-15 |
| 最后更新 | 2026-11-15 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1（一轮内自查发现四条同时成立的根因） |
| 影响模块 | `flight` / `galaxy` / `universe` / `tablet`（天球跟随链路） |
| 回归锁 | `SkyFollowTest`（偏航 / 阈值 / 节流 / 高度夹紧）· `FlightSessionTierTest`（累计里程） |
| 相关文档 | [方案](../design/approach-pacing-and-sky-follow.md) §3 · [修改报告](../changes/2026-11-15-sky-follow-wiring.md) |

## 1. 现象（关键词优先，写用户原话）

> 自查发现（2026-11-15 在模拟器上验天球跟随时），不是玩家报的。

| 关键词 | 说明 |
| --- | --- |
| `SKY-FOLLOW: 开始跟随` 后再也没有第二行 | 只进了星系，never 跟随 |
| `半径=8.150 kpc 高度=0.000 kpc 方位=0.0°` 一直不变 | 位移没进积分器 |
| `SKY-FOLLOW: 越过阈值，排入重烘` 一帧十条 | 烘焙风暴 |
| `高度=-3.8e5 kpc` | 高度读数不收敛 |
| `GALAXY-SKY: 缓存淘汰` 连续刷屏 | 缓存被反复挤掉 |

**可观察的行为**：

- 锁一个星图目标、推到星系档、船头朝下飞 4 s：`status` 里速度
  `1.9×10¹⁷ km/s`、船位已经离开太阳 1.75×10¹⁰ AU，
  但 `sky follow status` 仍是 `半径=8.150 kpc 方位=0.0°`，天球一动不动。
- 把高度读数放开之后（第一次修复）：同一段飞行打出
  `半径=19.186 kpc 高度=-949235.508 kpc`，而 `越过阈值` 每帧一条 ——
  烘焙线程（一张 4.6 s）彻底追不上。

**不成立的行为**：

- 不是"跟随没启动"：`SKY-FOLLOW: 开始跟随 星系=chart:group/5064336/g0` 有，
  `已换上跟随天图` 也有（抵达那张绑上了）。
- 不是"桶号算错"：`bucketKeyOf` 与订单侧同一函数，日志里两边键一致。
- 不是"天图烘不出来"：同一进程 `galaxy sky` 落盘的 1024×512 天图正常（赤道行最亮）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（Pico AVD）；`DEBUG_PROCEDURAL_SKY_DEMO` 关，用 `sky procedural` 指令切档 |
| 前置 | 进 Stage → `sky procedural`（窗外切到 `chart:group/5064336/g0`）→ `tier galaxy` → `lever 1` |
| 步骤 | 1. `sky follow status` 记下半径 / 方位；2. 等 4 s；3. 再查一次 |
| 触发概率 | 必现（星系档 1.9×10¹⁷ km/s 下一帧就是几百 kpc） |

## 3. 根因

**一句话**：跟随层拿到的「走了多远」「朝哪走」两个输入都不是真实位移，
而高度读数又没有上界 —— 前者让它不动，后者让它暴走。

### 3.1 根因 A：里程尺子只量跃迁，不量巡航

`FlightSession.warpTravelledLightYears` 来自 `accumulateTravelledDistance`，
那里第一句就是 `if (!warp.isInTransit && !warp.isChargingUp) return`。
星系档巡航（**没有锁定目标**或还没进入跃迁）时它恒为 0 —— 实测
`里程起点=0.000 ly` 保持到最后。

于是 `SkyFollow.tick` 的 `step = travelled - lastTravelled` 恒为 0，
`GalacticOdometry.advance` 一次也没被调用。

### 3.2 根因 B：位移方向取的是"锁定目标方向"，没锁就是零向量

原来的 `heading` 来自 `session.warpTarget()?.direction`，没有目标时是
`DoubleVec3.ZERO`，而 `advance` 里 `modelDirection.length() < 1e-9` 直接返回。
即使 A 修好，无目标巡航仍然不动。

### 3.3 根因 C：高度读数没有上界

`currentHeightKpc()` 是 `entryHeight + offsetY`，注释写着"盘外仍合法"。
星系档一帧几百 kpc，高度读数到 −3.8×10⁵ kpc，高度桶 `h-949235`
每帧跳几百个 —— 桶号永远在变。

### 3.4 根因 D：排烘焙没有节流

`SkyFollow.tick` 只要 `rebakeDue()` 就建新订单，唯一去重是"与上一张键相同"。
桶号帧帧变 ⇒ 每帧一条 `越过阈值`，而一张图要 4.6 s（模拟器实测
`合计=4644ms`），队列永远清不空、缓存（只留 2 张）反复淘汰。

四条**各自**都能造成可观察的问题：A / B 让天球不动，C / D 让烘焙风暴。
A 与 B 必须都修才会动；C 与 D 必须都修才不风暴（只夹高度时，
径向仍在飞，一帧几百 kpc 仍会换桶；只节流时，高度桶无意义地涨）。

**为什么以前没发现**：`SkyFollow` 的 8 例 JVM 锁全都自己喂里程与方向，
从不经过 `FlightSession`；而模拟器上真实跃迁一次要几十秒，
没人拿"星系档巡航"这一档去验跟随。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增单调累计里程 `odometerLightYears` + `travelledLightYearsTotal`：**不看**有没有锁定目标、不夹到目标距离、不归零 | `flight/FlightSession.kt` |
| 2 | 位移方向改为**船头在天球里的方向**（`FlightState.headingDirection()`），无目标时也有效 | `tablet/PortholeEditorHost.advanceSkyFollow` |
| 3 | 高度读数夹到 `±MAX_READ_HEIGHT_KPC`（4.2 kpc = 步进层半高 4 kpc + 5%） | `galaxy/GalacticOdometry.currentHeightKpc` |
| 4 | 待烘槽占着时不再排新单（`isPendingStale`）：正常节流靠"上一张换上"（`onBound`），兜底超时 900 帧 | `universe/SkyFollow.isPendingStale` |

**不变式**：

> 只要飞船有前进分量，`travelledLightYearsTotal` 每帧严格不减；
> 跟随层的观察者高度读数的绝对值永不超过 `MAX_READ_HEIGHT_KPC`；
> 任一时刻最多只有一张「待烘」订单，且它没换上之前不会再排第二张（超时除外）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | `FlightSessionTierTest`：巡航段累计里程涨、航段里程仍为 0；停船后里程基本不动。`SkyFollowTest`：待烘单没换上时 20 帧内零追加；高度夹到 −4.200 kpc 后桶号不再变 | `模拟器已验证`（纯 JVM 部分） |
| 模拟器日志 | 同一段飞行（星系档 4 s）：`半径 8.150→10.511→19.186 kpc`、`高度 0→−4.200 kpc`、`方位 0→−10.7°→−26.2°`；`越过阈值` 全过程只有 **2** 条，两张都 `已换上跟随天图` | `模拟器已验证` |
| 天图内容 | `galaxy sky` 落盘 1024×512，亮度峰值落在赤道行（255/512），亮化预览可见一条盘带 | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

**未验证的部分**：

- 真机的帧率与速度量级（模拟器 1 fps 下每帧位移远大于设计与真机）；
- 真实跃迁（有锁定目标、走 APPROACH→PERFORMANCE）路径下跟随是否仍连续 ——
  本次只验了"巡航 + 星系档"，没有走真实跃迁全程；
- 离开星系时模型缩小成像素点（需求 1b）仍未实现，见 §9。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.SkyFollowTest" --tests "com.spacetraveler.flight.FlightSessionTierTest"
```

模拟器判据（冷启动 → Stage）：

```powershell
.\tools\debug\send-command.ps1 "sky procedural"
.\tools\debug\send-command.ps1 "tier galaxy"
.\tools\debug\send-command.ps1 "lever 1"
# 等 5 s
.\tools\debug\send-command.ps1 "sky follow status"
```

1. `里程=` 必须明显大于 0；
2. 半径 / 方位相对第一次查询必须已经变化；
3. `adb logcat -d -s SpaceTraveler:* | Select-String "越过阈值"` 的条数应与
   "实际换了几张图"同量级，**不许**出现每帧一条。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"有里程读数"不等于"它是位移"**。名字里带 `travelled`、注释里写了"光年"，
   但它的定义域是"一个航段"，不是"飞船走过的路"。用它当时钟以外的量之前，
   先问"它的零点是哪来的、什么时候不涨"。
2. **纯函数单测能锁规则，锁不住"接错输入"**。8 例 `SkyFollowTest` 全绿，
   接进 `FlightSession` 之后一次都不动 —— 因为测试自己喂里程。
   接线必须有第二条判据（这里是模拟器日志里的 `里程=` 读数）。
3. **无上界的读数 + 按它分桶 = 每帧一次昂贵操作**。任何"按数值量化去做重活"的地方，
   都要同时具备：读数上界 + 请求节流。两者缺一，高速场景下都会退化成风暴。
4. **模拟器的极端速度会放大设计缺陷**。1.89×10¹⁷ km/s 不是真机速度，
   但它把"每帧跨 300 个桶"这类问题一次性暴露出来 —— 修完之后真机上只会更稳。

**如果只能留一句**：位移的尺子和方向，都要从"飞船真的移动了"这件事上取，
不要从"某个业务对象的状态"上取。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-15 | 模拟器 | `sky procedural` + `tier galaxy` + `lever 1`（必现） | —（首次） | — |

## 9. 未决 / 边界

- **需求 1b（离别缩成像素点）** 仍未实现：离开星系时只切到 `VOID` 剖面，
  没有"3D 模型留在天球外继续缩小"的那一段。本 bug 只修了跟随本身的四根因。
- 里程只累加**前进分量**：后退与平移不算位移。当前飞行模型里平移不改变星系内位置
  （设计如此），若以后加入横向推进，这里要重看。
- `MAX_READ_HEIGHT_KPC` 与 `InteriorGalaxySky.SLAB_HALF_HEIGHT_KPC` 是两个常量，
  改一个要同步另一个（注释已互相指向）。
