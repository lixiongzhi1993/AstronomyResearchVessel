# 设计与需求审查 · 2026-12-17

经项目负责人裁定和工作区源码复核，四项初审发现中仅一项确认为缺陷。初审把保留的地表代码当成可用入口，也把跳站重试和同一天体多落点当成了既定需求。以下结论取代初审。未进行设备复现。

## 已确认的缺陷

**P1 · [BUG-0398 航线保存或清空失败仍提示成功](../bugs/BUG-0398-route-save-feedback.md)**。本局内存更新后，存储结果未传回界面。当前版本不处理，下一版修复。代码依据与验收建议见缺陷记录。

## 三项不成立的缺陷

| 初审疑问 | 设计裁定与实现 |
| --- | --- |
| 跳站后是否应保留重试队列 | 跳过即结束该站。正常执行结束清空整条玩家航线，包括全部跳过的情况。手动停止保留未完成部分。[执行结束分支](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L13211) |
| 同一天体更换落点是否应新增站 | 同一天体只支持一个落点，重新确认更新原落点。[星图确认逻辑](../../app/src/main/java/com/spacetraveler/tablet/RouteBook.kt#L44)比较末站目标 ID 与所属系 ID，不做整条航线去重。 |
| 刚出舱是否需要回舱引导 | 当前版本[关闭地表世界](../../app/src/main/java/com/spacetraveler/surface/SmoothLanding.kt#L5)，[舱内入口](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L4107)直接返回。回舱交互不在本版验收范围内。 |
