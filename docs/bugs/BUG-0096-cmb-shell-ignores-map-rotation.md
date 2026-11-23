# BUG-0096：拖动星图时微波背景壳不转

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-15 |
| 最后更新 | 2026-11-15 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1 |
| 影响模块 | `starmap` |
| 回归锁 | 无 JVM 锁（平台实体四元数不在纯函数里）。复测用「同球心、只转姿态」的截图差分，见第 6 节 |
| 相关文档 | [BUG-0082](BUG-0082-starmap-dots-look-like-shells.md)（同一次拖转里光点变扁） · [修改报告](../changes/2026-11-15-starmap-rotation-keeps-facing.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「宇宙微波背景辐射外壳方位应该与内部宇宙星图结构方位绑定，拖动旋转星图模型时外壳应该要对应旋转，当前似乎只有内部星图旋转，外壳不会动」

| 关键词 | 说明 |
| --- | --- |
| 外壳不转 / 微波背景方位 / `applyShellPose` | 用户原话与写入点 |

**可观察的行为**：拖动旋转星图时，内部光点与体积雾跟着偏航、俯仰转，微波背景壳的贴图花纹停在原地。

**不成立的行为**：

- 壳心仍然跟着焦点平移。不动的是贴图方位，不是球心位置。
- 光点变扁是另一件事，见 BUG-0082 第 3 次。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器，星图在桌上，壳贴图已绑上 |
| 前置 | 视半径大到壳还看得见 |
| 步骤 | 拖动旋转星图，看壳上的花纹是否跟着内部结构转 |
| 触发概率 | 必现（修前壳实体没有内容旋转） |

## 3. 根因

`applyShellPose` 把壳心 `localPointM(世界原点)` 用 `pose.rotation` 转到父空间，再写位置和缩放。光点与体积雾另外 `setQuaternion(pose.rotation)`。壳没有这一句，实体四元数停在创建时的单位旋转，贴图轴不跟着内部结构走。

## 4. 修复

壳实体写入与光点、体积雾相同的 `pose.rotation`。球心仍是已经转到父空间的那个点；四元数只转贴图，不会把球心再转一次。

**不变式**：壳、光点、体积雾三个实体的内容四元数都是 `ChartRotation.yawPitch(view.yaw, view.pitch)`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 读 `applyShellPose` | 已 `setQuaternion(pose.rotation.toQuat())` | 静态判据 |
| 开局视半径下 `starmap orbit 40 20` 前后各拍一张（`--burst 4 --hide-panels`） | 两帧差 **805 299 px 变化**、最大差 133、均值差 6.72；而 `starmap status` 两次都读到 `壳=(0.00, 0.00, 0.00)` | 模拟器已验证 |
| 为什么两次读数能证明是姿态而不是位移 | 开局焦点在银河系（`focusMpc = ZERO`），壳心 `localPointM(ZERO)` 旋转后仍是原点；因此像素变化只可能来自实体四元数 | 推理 + 上一条读数 |

**未验证的部分**：真机未测。Planck 贴图的默认极轴和星图直角坐标之间如果还有一个固定偏差，这次没有另加补偿。

## 6. 复测清单（每次编译后）

```powershell
rg "setQuaternion\(pose.rotation" app/src/main/java/com/spacetraveler/starmap/adapter/StarMapRig.kt
```

应在光点、体积雾、微波背景壳三处都命中。自动复测（壳必须可见 = 开局视半径）：

```powershell
.\tools\debug\send-command.ps1 "starmap view 20000"   # 夹回开局 17 370 Mpc，壳不透明
python tools\emulator\shot.py .tmp-shots\shell-a.png --burst 4 --hide-panels
.\tools\debug\send-command.ps1 "starmap orbit 40 20"
python tools\emulator\shot.py .tmp-shots\shell-b.png --burst 4 --hide-panels
```

判据：两张图差异应在十万像素级（本次 805 299 px），且 `starmap status` 的 `壳=` 读数两次相同。
若两张图几乎相同，说明壳的贴图没跟着转。

## 7. 踩坑教训

壳是球，位置转了、贴图不转时，均匀处看不出差别，只有花纹能暴露方位没绑上。

手指拖转在 adb 上无法复现，所以补了 `starmap orbit <偏航°> <俯仰°>` 这条调试入口（走与面板同一个 `StarMapControls.orbit`）。取证时不要为了"转一下"去改常量或重新装包。

**如果只能留一句**：壳的四元数必须和内部星图同一套偏航、俯仰。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-15 | 模拟器 | 拖动旋转星图 | —（首次） | — |

## 9. 未决 / 边界

- 贴图默认极轴与超星系坐标的固定偏差这次不另加。人眼若仍差一个固定角，再补，不要改拖转时的跟随关系。
