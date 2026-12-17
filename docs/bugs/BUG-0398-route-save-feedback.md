# BUG-0398 · 航线保存或清空失败仍提示成功

| 项 | 值 |
| --- | --- |
| 首次记录、最后更新 | 2026-12-17 |
| 状态 | **已确认，当前版本不处理，下一版修复** |
| 复现次数 | 0 次设备复现。静态代码核实，项目负责人确认 |
| 影响模块 | 平板、沉浸式星图共用的航线草稿与本地存储 |
| 回归锁 | 待补写入、清空失败及重启恢复测试 |
| 相关文档 | [自动驾驶](../design/autopilot.md)、[审查裁定](../review/2026-12-17-design-audit.md) |

## 1. 现象与影响

保存航点后，本局列表和“航点已确认”提示都可能正常，但写入失败时重启可能丢失新航点。清空失败时，旧计划可能在重启后重新出现。按设计跳站和执行结束清空计划均不属于此缺陷。

## 2. 代码依据

- [RouteBook.save 与 appendFromChart](../../app/src/main/java/com/spacetraveler/tablet/RouteBook.kt#L26) 先替换内存草稿，忽略写入结果。星图发布后直接返回确认成功。
- [RoutePlanStore.write 与 clear](../../app/src/main/java/com/spacetraveler/autopilot/RoutePlanStore.kt#L70) 写入失败返回 false。清空没有返回提交结果，提交失败或捕获异常后仍可能打印已清除。
- [clearRouteDraft](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L13111) 发布空草稿后直接提示已清空。

## 3. 下一版验收建议

预存 A，分别对追加 B、清空计划模拟存储不可用、提交返回 false 和抛出异常。检查星图、平板及日志能否区分当局修改与保存成功。重新启动进程核对持久化结果，再恢复存储并重新提交，验证新增和清空均能跨启动生效。另测正常执行结束清空与手动停止保存剩余站，保持现有航线规则。
