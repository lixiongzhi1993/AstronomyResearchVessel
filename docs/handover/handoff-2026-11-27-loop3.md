# 交接：Loop 3（2026-11-27）—— 定向回归 / 两个旧缺陷收口 / 循环结束

> 本文件是「测试 → 审查 → 修复 → 提交」循环**第 3 轮**的阶段性汇总，也是本轮循环的**收口报告**。
> 修改清单：[`loop3-2026-11-27-modification-list.md`](loop3-2026-11-27-modification-list.md)。
> 前两轮：[`handoff-2026-11-27-loop1.md`](handoff-2026-11-27-loop1.md)、[`handoff-2026-11-27-loop2.md`](handoff-2026-11-27-loop2.md)。

## 1. 本轮定位

Loop 2 找到并修复了 BUG-0214（拆场后读数冻结），因此按循环规则进入 Loop 3 复查。
本轮以**定向回归**为主（12 域里重点抽 4 条链路 + 跨域冒烟），目标是确认：
1. Loop 2 修的东西**真的修完了**；
2. 没有因为修复引入新生缺陷。

结论：**1 个修复不完整（逃逸圈）+ 1 个旧缺陷拿到真根因（4K 贴图注册在主线程）**，
两者都已修复并验证；**新生缺陷 0** ⇒ 循环结束，不再开 Loop 4。

## 2. 阶段 1 · 定向回归得到的两条硬证据

| 现象 | 读数 | 判定 |
| --- | --- | --- |
| 拆场后 session 读数 | `干扰=否` / `NO_TERRAIN` | Loop 2 修复生效 |
| 拆场后逃逸圈 | `nav status 逃逸圈=有（半角 30°）`、`ring status 轴=(-0.125,-0.695,-0.708)` | **Loop 2 修复不完整** |
| 2K→4K 预设切换 | `TextureResource.create` 主线程 **6562 ms**，期间命令排队 | 旧缺陷真根因 |
| 同上修复后 | 注册线程 `DefaultDispatcher-worker-5` 6392 ms；命令 600–700 ms、无排队 | 主线程已解放 |

## 3. 阶段 2 · 审查

权威文本：[`docs/review/loop3-audit-2026-11-27.md`](../review/loop3-audit-2026-11-27.md)。

| 项 | 结论 | 原则 |
| --- | --- | --- |
| A1 | 热切换只搬解码、没搬 `TextureResource.create`；4K 注册 1.2–6.6 s 卡在主线程 | **P3 交互**（卡死）+ P1（设计声明"异步换贴图"未达成） |
| A2 | 逃逸圈是第二份派生状态，拆场早退只清 session | **P2 画面**（画着已销毁天体的圈） |
| A3 | `land` 后杆位非 0，两次读数不同帧 ⇒ 看似"离地负数" | 非缺陷（测量方法） |

## 4. 阶段 3/4 · 修复与验证

| 修复 | 验证 | 档位 |
| --- | --- | --- |
| 拆场分支补 `lastEscapeAxisStageDirection = null` + `clearEscapeRing()` | `nav status 逃逸圈=无`、`ring status 轴=无`，3 s / 7 s 保持 | 模拟器已验证 |
| 热切换的解码 + 注册一起进 `Dispatchers.IO` | 注册线程 `DefaultDispatcher-worker-*`；命令 600–700 ms；连拍非黑、舷窗有星空；0 行 `closed TextureResource` | 模拟器已验证 |
| 慢注册日志（≥500 ms，含线程名） | `SKY-QUALITY: 贴图注册偏慢 … 线程=…` | 模拟器已验证 |
| 跨域冒烟 | 降落 start/cancel、档位、舷窗增删撤销、星图层开关 | 模拟器已验证 |
| 全量单测 | 432 类 / 4152 例 / 0 失败 | JVM 已验证 |

## 5. 循环收口结论

| 轮次 | 新生缺陷 | 处理 |
| --- | --- | --- |
| Loop 1 | BUG-0210 / 0211 / 0212（+0213 观察） | 已修 / 已建档 |
| Loop 2 | BUG-0214 | 已修（但只修了一半） |
| Loop 3 | 0 条新生；0214 补完、0213 真根因并修复 | 已修并验证 |

按用户指令「执行到全量测试无新生 bug 之后结束，最多 5 轮」：Loop 3 无新生缺陷 ⇒ **结束**。

## 6. 提交与快照

- 提交信息：`fix(content,tablet): 贴图注册移出主线程 + 拆场清逃逸圈；Loop 3 收口`
- 快照：`F:\gitsave\SpaceTraveler-snapshots\loop3\`（bundle + tree zip + `SNAPSHOT.md`）
- 索引：`python tools/index/build_index.py --check` 退出码 0

## 7. 留给下一次会话

| # | 内容 | 归属 |
| --- | --- | --- |
| 1 | 4K 后台注册总时长 6.4 s（KB C54：与主线程抢 CPU）；4K 资产是否降尺寸 / 预解码 | 性能轮（ADR-0030） |
| 2 | 真机复测：拆场四项读数、预设注册耗时、舷窗画面 | 真机轮 |
| 3 | 冷启后约 20 s 内 `status` 可能仍是"系统未聚合"的初值（本轮 20 s 读 `离地=无`，再等几秒恢复）；若反复出现另立记录 | 观察 |
| 4 | 调试摆位类判据前必须先把杆位归 0（A3 测量坑） | 测试纪律 |

## 8. 注意事项

- 调试通道：`powershell -ExecutionPolicy Bypass -File tools\debug\send-command.ps1 "<指令>"`。
- 进 Stage：`am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true`。
- 冷启后至少等 25 s 再读 `status`，否则可能拿到"系统未就绪/未聚合"的初始值。
- 判断预设切换是否正常，看 logcat 的 `贴图注册偏慢 … 线程=`，不要只看命令回执（回执只代表"已接受"）。
