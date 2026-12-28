## 1. 当前计划与状态
前两项完成，T3 的实验闭环已完成，默认版本复测中。T4 文件、模块和 BUG 索引已更新，待生成符号。
## 2. 已完成的工作（含证据）
A、C、D 共九次系统跟踪，G→F 和 P→Q 反向对照。D06 全部命中，单次前台平均 46.491 ms，A06 是 364.124。四线程合计占 93.5%，包含其他 Slow 后为 95.224%。G→F、Q→P 的平均回调率都下降，1% Low 一降一升。W/L 定姿火星、地球表面完全一致，谷神星有差异。docs/testing/frame-flow-1224 中保留 CSV 和 SQL。
## 3. 关键决策与依据
未通过无回退门槛。DEBUG_PREALLOCATE_WINDOW_MESHES、DEBUG_ANTICIPATE_PLANET_PROXY 两个独立开关均关闭，保留正常可见请求的打包和分段计时。旧包 38DF8BE8，双开实验 3F1C67E9，默认版另打包。
## 4. 不可丢的事实
A07、C03 同时有 WaitImage、dequeueBuffer、GPU completion 与 endFrame 长等。D06 的 Thread-5 处在 Runnable 状态 521.947 ms 没有运行，四核占满。两类证据不可混为一谈。真实头显未测。
## 5. 卡点与绕过
接入开关后 HostBudgetTest 报导入 213 超 212，改用完整路径，未更改预算。默认构建完成后继续独立模拟器回归。
## 6. 下一步
R 为同一延长脚本，U 是默认包定姿。完成报告，核对默认版签名与安装哈希，清理 FlowLab0518 自建磁盘，核对索引与账本。
