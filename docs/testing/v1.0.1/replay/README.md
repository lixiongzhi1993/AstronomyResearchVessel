# v1.0.1 用例与执行说明

先执行[手眼检查](../hand-eye.md)，再按[验收表](../cases.csv)的前置条件和结果逐项核对。该表包含手动步骤、调试回放和性能窗口。文件内每行依次为编号、目的、命令。纯数字表示等待秒数。使用仓库 tools/perf/qa_replay.py，仅在隔离的 Perf 模拟器运行。不要对主存档或签名包执行调试指令。

## 本轮执行顺序

1. 签名包运行首装、拒绝与恢复、正常入口的编辑、媒体、航行、重启。另用空白实例安装 1.0.0，建两扇窗后以 1.0.1 覆盖，保留数据。
2. 普通 Perf 先验手眼，执行 cases 的 57 组。旧 F1–F3 望远镜不再适用。本轮增加 L3–L5、I2 取证和驾驶组件前置检查。N1 冷启录音弹窗需先作出选择，再查英文和火星航线。等待空间扫描 READY 后判定。旧存档下不可把重复购买拒绝视作首次购买失败。
3. 同源码逐帧 Perf 覆盖普通 Perf，依次执行 profile、retest、control。V14–V16 验证真实返航与连续飞越。恢复普通 Perf 执行 unmodified。关闭逐组件统计仍有逐帧探针，只有恢复原 Perf 后才能作无插桩对照。
4. supplement 中 X20–X22 重建太阳系，先确认火星存在再做接管。X01 等 7 秒复扫。普通 Perf 上完成真实唱片 ID 上轨、拖动和巡游专项。fixed 复查全停和行星。系统设置改为桌面沙盘，冷启后跑 desktop，再恢复沉浸式。旧 G1/X02 在沉浸模式下不满足桌面沙盘前置条件。
5. video 使用本地测试页与自带 12 秒样片。verify 保留了未退出沉浸时的失败现场。recheck 用 Q04 先退出沉浸，再关闭播放页，补验 Q01–Q03。isolate 以纯文字页对照含视频页，后者静置 18 秒再接管。页面仅在本次测试通过本机回环端口 18925 供给，测试结束已关闭。
6. 回放完成后核对运行状态、日志和屏幕。HTTP 成功、已排队或命令完成都不能替代操作结果。平台录音请求、延迟挂载、角色出现、房间扫描、世界切换与星图检索按可用状态确认。设备时间与回调单调时间分开记录。

## 复算

在项目根目录运行以下命令，需保留本机 artifacts/rc101 证据。最后一条遇到 REVIEW 会以非零状态退出。

```powershell
python -X utf8 docs/testing/v1.0.1/release_stats.py
python -X utf8 docs/testing/v1.0.1/probe_stats.py
python -X utf8 docs/testing/v1.0.1/check_latest.py
```

历史断言的输入为 aux/audit/clean、aux/retest、aux/unmodified。aux/audit/clean 用 clean 至 N0、原 N1 冷启与弹窗处理、resumed 中的 N1 读回至 H3、recovered 中的 I3 至 P1 拼接。第一轮失败和重复收据仍保留在各自原目录。指标分母和排除项见[报告](../report.md)。
