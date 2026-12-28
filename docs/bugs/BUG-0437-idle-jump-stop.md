# BUG-0437 航段已清空，全停后还在跃迁档，越界后搜索不到银河系

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-28 |
| 最后更新 | 2026-12-28 |
| 状态 | 1.0.4 诊断模拟器通过，真机未测 |
| 复现次数 | 3 |
| 影响模块 | 飞行会话、全停、离开星系后的返航检索 |
| 回归锁 | FlightSessionTierTest、FlightSessionIntergalacticVoidTest、FlightSessionWarpTest |
| 相关文档 | [飞行控制](../design/flight-controls.md)、[原始 H4](../testing/release-103-rc4/findings.md)、[导航修正](../changes/2026-12-28-navigation-104.md) |

## 1. 现象

强制进入恒星际跃迁档，再释放控制并操作全停和越界。飞船最后静止，档位保持 JUMP_STELLAR，杆位为 0.03，检索不到银河系。按普通航线起飞进入实际跃迁后全停，旧版对照未复现。

## 2. 复现条件

[旧版逐次回读](../../artifacts/release-103-rc4/perf/bTier-points.jsonl)中，约 84.5 秒内查询 45 次都找不到银河系。手动降档后恢复。另两次分别保留[拉杆](../../artifacts/release-103-rc4/perf/bPull-points.jsonl)及[重复越界](../../artifacts/release-103-rc4/perf/bVisPull-points.jsonl)记录。

## 3. 根因

档位与航段状态有各自的生命周期。清空航段使取消跃迁返回 false，原有全停判断只处理成功取消的航段和普通超巡。此时残余跃迁档仍然使用 0.03 作为零点，存档会跳过更新，返航目标也未注册。[BUG-0198](BUG-0198-out-of-galaxy-deep-space-no-chart-coordinate.md)处理的是缺少盘外坐标，本次有锚点，缺的是全停降档。

## 4. 修复

[FlightSession](../../app/src/main/java/com/spacetraveler/flight/FlightSession.kt)在下一有效帧同时检查原档位和退出结果。空闲跃迁档显式全停退至亚光速，旧零点同步回中。保留零时长帧不消费请求、油门倍率和后续新杆位。未改变普通航段退出、捕获、保存条件与目标注册规则。

## 5. 验证

新增三项回归测试在[修复前](../../artifacts/iteration-104-navigation/h4-before.log)都因仍在跃迁档而失败。修复后连同伴星、坐标和结构约束共 118 项定向测试通过，无失败、跳过或错误。[构建记录](../../artifacts/iteration-104-navigation/h4-green.log)

在独立 PICO 模拟器上执行[两种操作顺序](../../artifacts/iteration-104-navigation/suite/h4.txt)。两次全停均从 JUMP_STELLAR 退出，实测杆位 0.50、速度 0、档位 SUBLIGHT，检索并锁定银河系成功。随后从盘外实际启航至 JUMP_STELLAR，全停后[四次回读](../../artifacts/iteration-104-navigation/perf/control-points.jsonl)均无活动航线，亚光速、零速，返航目标可用。[完整核对](../../artifacts/iteration-104-navigation/perf/h4/checks.json)

## 6. 复测清单

- 先全停后越界，以及先越界后全停，两次均应降至亚光速、杆位 0.50、速度 0，能检索并锁定银河系。
- 普通返航通过航线真正启航，再全停，确认保留可用返航目标。
- 全停后立即重新推杆，确认新输入仍有效。

## 7. 经验

检查全停需要同时核对输入、速度、档位、航段和后续导航能力。速度读数为零时仍有可能停留在不能正常保存的档位。

## 8. 复现历史

2026-12-28，v1.0.3 辅助包在相同的强制档位组合下取得三次记录。首轮等待后手动降档，两轮用拉杆恢复。

## 9. 边界

强制设置跳档但没有航段是诊断构造的状态。没有据此认定签名包的普通玩法同样失败。
