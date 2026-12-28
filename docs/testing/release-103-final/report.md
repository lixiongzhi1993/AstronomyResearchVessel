# v1.0.3 第二个签名候选的中止记录

## 手眼交互

独立模拟器完成首次授权、拒绝、进程内恢复和保留授权重启。[采样](../../../artifacts/release-103-final/hand-results.json)与[已判用例](cases.csv)保留。两项真机观察未执行。

## 停止原因

构建 SHA-256 为 `c4886f2ec93d452dfde33d55bec1993df89e080644dda87d6b55e9608cff0629`。单测通过 7,481，跳过 1。已裁定 40 项，其中 38 项通过。另在木卫一至 PGC 1014 完成航行后复查读数，[抵达](../../../artifacts/release-103-final/release/arrivedPgc.out)及[恢复](../../../artifacts/release-103-final/release/resumePgc.out)均暴露[距离与轨道归属缺陷](../../bugs/BUG-0434-distance-labels.md)，这条新增问题未纳入上述通过数。停止该包后续测试，[模拟器磁盘检查](../../../artifacts/release-103-final/release/disk-check.log)已保留。由[新候选](../release-103-rc3/plan.csv)独立重测。
