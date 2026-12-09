# 自主迭代报告：2026-12-08-1000-cockpit-grab-shell

- 目标：模拟器开发班次：把座舱三件套的可抓握区域从『一个球』改成『模型外扩 1 cm 近似壳』（杆=胶囊、底座/仪表台=长方体），与 R6 口径对齐，并在模拟器上取证『旧球判据失效的地方现在能抓』
- 生成时间：2026-12-08 11:44:05

## 1. 本轮自主迭代完成的工作

- **T1（P3）GrabShell 扩展：新增 Capsule（线段+半径）与 Compound（多壳取最近）+ boundingRadiusM；纯函数测试覆盖球/盒/胶囊/复合/退化**：证据 interaction/GrabShell.kt 新增 Capsule（点到线段距离-半径，退化按球）与 Compound（子壳取最近，空表=判不进）+ boundingRadiusM（球/盒/胶囊/复合）；GrabShellTest 新增 4 例（胶囊端封口、杆周围空气不抓而旧球会抓、复合取最近、外接半径）
- **T2（P3）座舱抓握包络表 cockpit/CockpitGrabEnvelope：三件套 5 个部位按资产实测登记局部壳（杆=胶囊、底座与仪表台=长方体），并让 CockpitOcclusionRig 的遮挡包络与它同源**：证据 新增 cockpit/CockpitGrabEnvelope.kt：5 个部位逐件登记（摇杆/推杆杆身=胶囊、摇杆/推杆底座与仪表台=长方体），尺寸来源写进注释，仪表台由 CockpitLayout.CONSOLE_SCALE 现算（1.094×0.350×0.604 m）；未改 CockpitOcclusionRig —— 遮挡包络只影响藏早藏晚，与抓握判据是两件事，避免在 P3 任务里动 P2 行为（已写进变更报告）
- **T3（P3）适配层接线：GrabFixture 由 radiusM 改为壳列表，CockpitFixtureGrab 手重叠判据换壳、调试射线用外接半径**：证据 GrabFixture 去掉 radiusM（改为 shellsM()/gapToHandM()/aimRadiusM()）；CockpitFixtureGrab.hitFixture 手重叠改读壳（gap <= 手半径+1cm，取最近），调试射线用外接半径（仪表台 0.26→0.65）
- **T4（P3）JVM 锁：仪表台端点（距中心 0.50 m）可抓而旧球判据抓不到 / 杆沿全长可抓 / 壳外 2 cm 不抓 / 表值对 cockpit-SOURCE 实测**：证据 CockpitGrabEnvelopeTest 7 例（形状分工/仪表台端点 0.50 m 可抓而旧球抓不到/推杆前角 0.21 m/杆身 10 cm 空气不抓/壳高度=资产 0.290 与 0.200 m/搬走后壳随根平移/外接半径盖住半宽）；全量 6154 例 0 失败 / 1 跳过（原 6143 + 新增 11）
- **T5（P3）模拟器取证：cabin hand 在旧球判据失效点（仪表台端部、杆身偏上）起抓成功，日志与遮挡读数不变**：证据 2026-12-08 模拟器探针（清场复位法：手回 (0,1.20,0.80) open → 目标点拳 0.8 s → 回位）：仪表台外端 (0.50,0.70,-0.98) HIT console（旧球 0.315 m 够不到）；台外 20 cm (-0.75,0.70,-0.98) MISS；推杆底座前角 (0.76,0.46,-0.71) HIT throttle；杆身中心 (-0.60,0.60,-0.84) GRABBED joystick.lever、距轴 6 cm (-0.66,…) 也 GRABBED、距轴 12 cm (-0.72,…) IDLE；转 +90° 后命中方向由世界 X+ 切到 Z+，转回 -90° 又切回（壳随根姿态）。同轮发现并修 BUG-0316（抓持中 cockpit turn 被 moveWhole 算回原样）
- **T6（P3）收尾：设计文档 §2.1 状态、变更报告、BUG 索引、索引 --check、账本 report/verify**：证据 grab-interaction.md §2.1 实施进度表标记座舱已实施 + §5.3 补『绝对写入要重设起点姿态』；changes/2026-12-08-grab-rotation-follow.md 验证表补座舱绝对旋转与壳随转、未决问题 4 改写；BUG-0316 建档并登记 docs/bugs/README.md 症状表与索引表；changes/README.md 两行补 BUG-0316 交叉引用

## 2. 不可抗力卡点与绕过

- 无

## 3. 已解决卡点

- 无

## 4. 未完成与仍阻塞

- 无

## 5. 上下文检查点

- 无

## 6. 验证与证据缺口

- 所有已完成任务均登记了证据。

## 7. 调研与产物

- 无调研记录
- 账本：`E:\pico\SpaceTraveler\docs\handover\iterations\2026-12-08-1000-cockpit-grab-shell\state.json`
