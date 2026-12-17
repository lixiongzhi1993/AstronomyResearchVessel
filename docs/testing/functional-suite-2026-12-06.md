# 全功能测试用例（2026-12-06）

> 当前测试请使用[12 月 17 日回归套件](emulator-1217/suite.md)。本页保留旧版出舱和存档恢复判据供对照。

- 目的：按**需求与现行设计**逐面验证产品功能，不判观感（观感归专门分支）。
- 依据：`docs/requirements/index.md`、`docs/design/**`、调试指令帮助（`send-command.ps1 help`）。
- 环境：PICO Emulator `emulator-5554`；debug 包；`OPEN_STAGE=true` 冷启。
- 真机跑同一套用例：先读 [`real-device-debugging.md`](real-device-debugging.md)，
  用 `tools/device/test-session.ps1 -Action start|finish` 把日志落到
  `artifacts/device-logs/`，再用 `log-read.ps1` 判读。
- 档位：`模拟器已验证` / `真机已验证` / `未验证`。**只有日志或读数判据成立才算通过**，
  「画面看着对」不作为功能通过依据。
- 结果记录：同目录 `functional-run-2026-12-06.md`，逐条写 证据 / 结论 / 发现的缺陷号。

## 0. 准备与清场

```powershell
$adb = "docs\emulator\pico-sdk\platform-tools\adb.exe"
& $adb install -r app\build\outputs\apk\debug\app-debug.apk
& $adb shell am force-stop com.spacetraveler
& $adb shell am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true
.\tools\debug\send-command.ps1 "status"
```

清场（截图 / 单变量测试前）：`panel hide` / `tablet hide` / `hud hide`。

## 1. 测试组一览

| 组 | 范围 | 条数 | 主要判据 |
| --- | --- | --- | --- |
| A | 启动 / 房间扫描 / 舷窗编辑 / 持久化 | 12 | `room status`、`porthole list`、重启回读 |
| B | 平板 / 本地化 / 设置 | 10 | `tablet status`、`locale`、`textscale`、`preset` |
| C | 座舱 / 档位 / 操作契约 | 12 | `status`、`tier`、`shipops`、`cockpit` |
| D | 跃迁导航 / 目标 / 抵达 / 越界 | 12 | `target find/lock/angle`、`WARP-*` 日志 |
| E | 星图 / 星图搜索 / 航线 | 10 | `starmap status`、`route draft/start` |
| F | HUD / 导航球 / 指向 | 10 | `hud status`、`nav status`、`render gaze` |
| G | 降落 / 起飞 / 地表 | 12 | `landing status`、`surface where`、`DOCK` 日志 |
| H | 出舱 / 回舱 | 6 | `egress` / `board` 日志、Stage 切换 |
| I | 星系 / 天球 / 渲染分级 | 10 | `galaxy *`、`sky follow status`、`render tier` |
| J | 存档 / 冷启动还原 | 6 | `FLIGHT-SAVE` / `SAVE:` 日志 |
| K | 望远镜 | 8 | `telescope status`、`field/zoom` |
| L | 调试通道 / 资源读数 | 5 | `res`、`scene objects`、`log` |

---

## A. 启动 / 房间 / 舷窗

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| A1 | 冷启进 Stage | 带 `OPEN_STAGE=true` 冷启 | 日志出现 `CABIN-LAYOUT: 进入 Stage`，无 `FATAL` |
| A2 | 房间扫描四态 | `room status` | 相位 ∈ {SCANNING, READY, NO_WALL, NO_PERMISSION}，READY 时墙数 > 0 |
| A3 | 重扫幂等 | `room retry` 连续 2 次 | 每次都回到 READY / 原失败态；`porthole list` 的 `监听` 不增长 |
| A4 | 演示房间不写存档 | `room demo` → `porthole save` → `room retry` | 演示房间回执 `跳过`；退出后布置按存档恢复 |
| A5 | 承载面准入 | `room surfaces` | 每面墙给准入/拒绝原因；地板与天花板分别给基准高度 |
| A6 | 舷窗清单 | `porthole list` | 至少 1 扇窗；每扇给 id / 状态 / 所在墙 / 重心 / 监听数 |
| A7 | 真实窗移动 | `porthole move <id> 0.03 0` | 回执重心变化 ≈ 0.03 m；再次 `list` 一致 |
| A8 | 撤销 / 重做 | `porthole undo` / `redo` | undo 回到上一重心，redo 复原；空栈回执「没有可撤销的编辑」 |
| A9 | 叠加上限 | `porthole stack 8` | 图元数停在 6，回执写明上限；被拒不占撤销步 |
| A10 | 删除 + 撤销 | `porthole delete <id>` → `undo` | 删除后窗数 -1；undo 后恢复同一 id |
| A11 | 落盘 + 冷启回读 | `porthole save` → force-stop → 冷启 | `porthole list` 的 id / 轮廓 / 重心 / 平面与重启前逐项一致 |
| A12 | 坏存档整份回默认 | 构造坏 XML 后冷启 | 整份回默认，不崩、不半读（见 `changes/2026-11-23-porthole-persistence-and-editing.md`） |

## B. 平板 / 本地化 / 设置

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| B1 | 平板召唤 / 收起 | `tablet show` → `tablet hide` | `tablet status` 的背板可见性随之翻转 |
| B2 | 页面路由 | `tablet home/flight/porthole/navigation/settings/help` | `tablet status` 的页面逐项对应；`tablet back` 回到上一页 |
| B3 | 语言切换即时生效 | `locale en` → `locale zh` | 只切换一次即生效，无需重启；日志写当前语言 |
| B4 | 语言持久化 | `locale en` → 冷启 | 冷启后仍 English |
| B5 | 字号三档 | `textscale small/standard/large` | 回执与实际档位一致；冷启回读 |
| B6 | 画质预设三档 + 自定义 | `preset flow/standard/fine` | 回执档位正确；手改「注视分区」后 `preset status` 显示「自定义」 |
| B7 | 视界圈开关 | `ring horizon off` → `on` | 只改画线；`status` 的速度/档位不受影响 |
| B8 | 舷窗应用切页 | `tablet porthole` + `tablet page overview/shape/frame/save/list/copy` | `tablet status` 的页面跟随 |
| B9 | 停止按钮 | `tablet stop` | 等同于驾驶台全停：档位回亚光速、速度为 0 |
| B10 | 操作说明页 | `tablet help` → `tablet back` | 进入说明页，返回回设置页 |

## C. 座舱 / 档位 / 操作契约

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| C1 | 状态一行 | `status` | 含档位 / 速度 / 船位 / 干扰 / 锥 / 天体数 |
| C2 | 档位直设 | `tier super` / `tier jump_stellar` | `status` 档位一致；速度在该档区间内 |
| C3 | 档位锁死 | `tier lock jump_stellar` | 只有 `tier auto` 能改；贴地 / 抵达等安全出口仍生效 |
| C4 | 档位保持 | `tier hold jump_stellar` → `tier auto` | hold 允许系统自动降档；auto 回到自动判档 |
| C5 | 推力杆 | `lever 0` / `0.5` / `1.0` | 杆位与回执一致；0.5 = 零速；1.0 触发越界档逻辑 |
| C6 | 轮盘轴 | `tablet axis yaw 0.5` → `0` | 轴值变化且归零后停住 |
| C7 | 座舱读数 | `cockpit status` | 关节 / 杆位 / 滑架 / 摇杆角 / 托盘 / 起落架逐项有值 |
| C8 | 座舱推杆 | `cockpit lever 0.5` | 与 `lever` 同一路径，`status` 速度归零 |
| C9 | 座舱摇杆 | `cockpit stick 10 0` | 姿态按轴变化；`cockpit status` 摇杆角一致 |
| C10 | 抓取 / 释放 | `cockpit grab throttle` → `cockpit move 0.05 0 0` → `release` | 被抓件跟随；松手后留在原地并重新可抓 |
| C11 | 操作契约：停靠拒绝 | 停靠后 `shipops tier jump_stellar` / `shipops abort` | 两者都被拒，回执给原因 |
| C12 | 手动操作退出自动驾驶 | 航线运行中 `cockpit stick 5 0` | 模式切回手动，日志写明退出原因 |

## D. 跃迁导航

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| D1 | 目标查找（本系） | `target find 地球` | 命中行星系内天体，给 id / 角度 / 距离 |
| D2 | 目标查找（星图） | `target find galaxy:Milky Way` | 命中星系目标 |
| D3 | 锁定 | `target lock "galaxy:Milky Way"` | 回执锁定成功；`target angle` 有读数 |
| D4 | 角度解算 | `target angle` | 夹角 / 船体系方位俯仰 / 距离三项齐全 |
| D5 | 无目标禁升跃迁档 | 清锁定后 `lever 1.0` 维持 | 档位停在超巡，不升跃迁 |
| D6 | 跃迁准备自动朝向 | 锁定 + `lever 1.0` | `WARP-*` 日志出现对准/充能三段，船头平滑转向 |
| D7 | 充能 3 s | 锁定后推越界档 | 日志 `CHARGING` 约 3.0 s，不跳帧 |
| D8 | 抵达捕获 | 到站窗口内拉杆 | `ARRIVAL` + `DOCK`，速度 0、船头朝中心天体 |
| D9 | 半路拉杆落虚空 | 跃迁中 `lever 0` 按住 | 逐档降到恒星际后再一拍退出，层级按 `WarpLanding` 截断 |
| D10 | 越界写盘坐标 | `galaxy boundary cross` | `FLIGHT-SAVE` 地址 `- / - / -` + 全局 ly 非零 |
| D11 | 返航目标可锁 | 越界后 `target find/lock galaxy:Milky Way` | 三项全部成功 |
| D12 | 团内虚空不误判 | 构造 `chart:group/xxx / - / -` | 不被还原成空深空（BUG-0198 D1） |

## E. 星图 / 航线

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| E1 | 沙盘读数 | `starmap status` | 锚点 / 半径 / 壳 / 各构件位置与可见性齐全 |
| E2 | 逐层显隐 | `starmap layer table|ring|tier|dots|shell|ship|waypoints` off/on | 每个开关只影响该层 |
| E3 | 视半径切换 | `starmap view 0.2` | 进入星系层，读数视半径一致 |
| E4 | 旋转 | `starmap orbit 40 20` | 读数方位/俯仰一致 |
| E5 | 星图搜索 | `starmap search 1014` | 命中 ≤10 条，带层级与距离 |
| E6 | 搜索回填标签 | `starmap search "cluster PGC 1014 · planetary system #4"` | 命中 1 条且 id 精确 |
| E7 | 收藏 / 历史持久化 | `starmap bookmark <id>` → 冷启 | 书签 1/32 仍在 |
| E8 | 航线草稿 | `route add 地球` → `route draft` | 航点 1 个；`remove` / `clear` 生效 |
| E9 | 航线执行 | `route start` | `route status` 进入 SEEKING，每段 `NAV-ARRIVE → DOCKED` |
| E10 | 运行中禁改 | 运行中 `route add` / `remove` | 被拒并给原因 |

## F. HUD / 导航球

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| F1 | HUD 读数 | `hud status` | 展开态 / 方位 / 注视命中 / 行星行 / 最近内容齐全 |
| F2 | 显隐三态 | `hud show` / `hide` / `toggle` | 三态轮换，状态与回执一致 |
| F3 | 方位 / 仰角 | `hud azimuth 45` / `hud elevation -20` | 读数一致 |
| F4 | 朝向模式 | `hud orient manual` / `auto` | 模式切换，auto 在视线偏出 1 s 后追随 |
| F5 | 指向来源 | `hud pointer gaze` / `controller` | 切换生效，命中来源对应 |
| F6 | 假射线 | `hud ray 10 0` | 命中落在对应方位；`hud ray off` 复原 |
| F7 | 点击注入 | `hud click` | 触发一次与真实扳机相同的动作 |
| F8 | 物品收放 | `hud item <id>` | 该件在放出 / 收起间切换 |
| F9 | 导航球读数 | `nav status` | 半径 / 窗外侧 / 标定物 / 三轴 / 逃逸圈齐全 |
| F10 | 标定物与准星 | `nav anchor show` → `nav anchor rot 30 10` | 球面准星与星空一起转；`nav aim window` 对准窗心 |

## G. 降落 / 起飞 / 地表

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| G1 | 摆到行星近旁 | `planet 80` | 窗外出现该行星，`status` 角径一致 |
| G2 | 贴地摆位 | `land 1000` | `surface where` 高度 ≈ 1000 m（±容差） |
| G3 | 表面读数 | `surface where` | 纬度 / 经度 / 离地 / 航向 / 俯仰 / 翻滚齐全 |
| G4 | 表面姿态往返 | `surface attitude 30 10 5` | 回读航向/俯仰/翻滚逐位一致 |
| G5 | 自动降落 | `landing start` | `landing status` 进入下降，最终 `DOCKED` 5.000 m |
| G6 | 停靠锁定 | 停靠后 `lever 0.99` | 船位不动，速度 0 |
| G7 | 起飞 | `landing takeoff` | 升到 100 m，状态回飞行 |
| G8 | 降落取消 | 下降中 `landing cancel` | 回到飞行模式，不残留下降状态 |
| G9 | 登陆许可（类地） | 地球 `landing start` | 允许；`DOCKED` |
| G10 | 登陆许可（非类地） | 气巨 `planet 80` → `landing start` | 被拒 `BODY_NOT_PERMITTED`，不接管 T2/T3 |
| G11 | 贴地地板 | 贴地满杆 | 高度不低于地板值（100 m 飞行模式 / 5 m 降落模式） |
| G12 | 地表图层 | `surface world terrain|dome|cloud|ship|indicator|sun` | 每层可单独显隐，不影响其它层 |

## H. 出舱 / 回舱

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| H1 | 出舱 | 停靠后 `egress` | Stage 切地表；日志写明交接单；`board` 可回 |
| H2 | 回舱 | `board` | 切回舱内 Mixed；停靠态保留 |
| H3 | 出舱位移 | `avatar travel 20` | 世界累计平移增大，`safeGuardOutOfBoundary` 不触发 |
| H4 | 门配对 | 停靠后入口门与舱外门配对 | 配对距离 / 横向偏移符合 R1（±1.2 / 2.0 m） |
| H5 | 水面拒绝 | 海面停靠后 `door place 3 0` | 拒绝并给「门没有地基」 |
| H6 | 冷启停靠还原 | 停靠 → force-stop → 冷启 | `模式=LANDING 阶段=DOCKED 离地=5.000m` |

## I. 星系 / 天球 / 渲染分级

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| I1 | 星系模型显隐 | `galaxy model on/off` | 只影响探针模型 |
| I2 | 逼近演示 | `galaxy approach` | 光点→光斑→模型→贴脸→拉白，阶段日志齐全 |
| I3 | 离别演示 | `galaxy leave` | 模型退远并缩到 <1 px 后隐藏 |
| I4 | 盘外边界 | `galaxy boundary status` → `cross` | 层级清空，`SKY-PROFILE` 切到虚空 |
| I5 | 天球跟随 | `sky follow status` | 有桶键 / 窗口绑定 / 待换键三项 |
| I6 | 程序化档切换 | `sky procedural` | 当帧切到程序化，不排新烘焙 |
| I7 | 烘焙失败降级 | `sky fail` | 窗外改黑底，不崩 |
| I8 | 渲染分级 | `render tier` / `render tiers` | 每窗档位与夹角读数；强制档生效 |
| I9 | 注视分区 | `render gaze 8` | 半角读数 8°，分区随视线平滑 |
| I10 | 星系天图烘焙 | `galaxy sky` | 出图日志带耗时，不冻结主线程（后台） |

## J. 存档 / 冷启动

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| J1 | 自动写盘 | 层级变化 | `FLIGHT-SAVE: 已写盘` 带地址 + 全局 ly |
| J2 | 冷启还原（行星系） | force-stop → 冷启 | 出现 `SAVE: 找到…` 与还原日志，位置一致 |
| J3 | 冷启还原（团外深空） | 越界写盘 → 冷启 | `已还原团外深空` + `SKY-PROFILE: 已应用虚空档` |
| J4 | 航线落盘 | `route add` → 冷启 | 草稿航点仍在，但不自动起飞 |
| J5 | 舷窗落盘 | `porthole save` → 冷启 | 见 A11 |
| J6 | 坏存档不崩 | 清空 shared_prefs | 走默认开局，不 `FATAL` |

## K. 望远镜

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| K1 | 读数 | `telescope status` | θ/φ/视场/倍率/像面/目镜/支架屏/握筒齐全 |
| K2 | 倍率档 | `telescope field 0` … `6` | 倍率按 √10 等比，视场 30°→0.01° |
| K3 | 缩放 | `telescope zoom in/out` | 档位 ±1，到两端夹住 |
| K4 | 刻度滑动 | `telescope slide yaw 0.5` | θ 按行程变化，不超指向锥 |
| K5 | 握筒 | `telescope tube grab` → `turn 10 0` → `release` | 握筒可转；松开保持 |
| K6 | 目镜接近 | `telescope eye on` → `off` | 像面跟随并触底，不穿模 |
| K7 | 像面 A/B | `telescope image on/off` | 只影响像面显隐 |
| K8 | 锁定 | `telescope lock` | 星体优先 → 上层结构兜底 → 交给驾驶会话 |

## L. 调试通道 / 资源

| ID | 目标 | 操作 | 通过判据 |
| --- | --- | --- | --- |
| L1 | 指令回执 | `help` | 全部指令列出；未知指令回 400 + 原因 |
| L2 | 状态自检 | `status` | 一行可读，字段无 `null` / `NaN` |
| L3 | 资源读数 | `res` | CPU / 内存 / 帧统计 / GPU 四项有值或明确写不可用 |
| L4 | 场景物体探针 | `scene objects` | 各类别数量 / 可见 / 最近距离；各类之和 = 实体总数 |
| L5 | 日志通道 | `log on` → `log only flow,gate` → `log off` | 掩码生效，关闭后不再输出 |

---

## 2. 执行顺序（按风险与依赖）

1. **A → B → C**（启动面，失败会挡住后面所有测试）
2. **F → E → D**（观察面 → 计划面 → 执行面）
3. **G → H**（地表链路，最重）
4. **I → K**（背景渲染与工具）
5. **J**（每完成一大组做一次冷启，顺带验还原）
6. **L**（收尾自检）

## 3. 缺陷记录规则

- 先查 `docs/bugs/README.md`：命中旧记录就追加「复现历史」，不新开；
- 新缺陷按 `docs/bugs/TEMPLATE.md` 建档并在 `docs/bugs/README.md` 两表登记；
- 修复后必须写「复测清单」，并在本轮内复跑该条用例。
