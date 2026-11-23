---
name: emulator-video
description: >-
  在 PICO Emulator 上录制演示视频：自动收起挡视野的虚拟物件（2D 首页面板、模拟平板、
  HUD、房间沙盘），用 adb screenrecord 录成 mp4 并拉到宿主。录出的视频**只供开发人员观看**；
  没有开发人员明确要求时，AI 不得读取、解码、OCR 或解析视频帧。
  在需要录一段操作演示、给人工复核画面效果、或验证"一整段流程跑通没有"时使用。
---

# 模拟器录像

**唯一入口：`python tools/emulator/record.py`。**

它做三件事：收起挡视野的物件 → 录一段 mp4 → 恢复现场。
**它不读画面**，也不提供任何"分析帧"的开关 —— 原因见第三节。

## 一、标准姿势

```powershell
# 1. 默认：10 s，自动收起面板 / 平板 / HUD / 沙盘，录完恢复
python tools/emulator/record.py

# 2. 指定时长与输出（时长上限 180 s）
python tools/emulator/record.py 45 .tmp-record/surface-flight.mp4

# 3. 直接录含面板的画面（做"面板本身"的对照时才用）
python tools/emulator/record.py 15 --keep-panels

# 4. 要接着拍干净截图，先别恢复
python tools/emulator/record.py 20 --no-restore
```

默认输出 `.tmp-record/record.mp4`。录完会打印体积与"仅供人工观看"的提示。

## 二、实测规格（`模拟器已验证`，2026-11-18）

| 项 | 值 | 说明 |
| --- | --- | --- |
| 分辨率 | 2064×2208 | 与 `screencap` 一致，空间层与 2D 合成层一起进视频 |
| 编码 | AVC / H.264 | `screenrecord` 默认 |
| 帧率 | 约 12 fps | 跟宿主渲染循环走，**不是** 60；快速运动在视频里会显得卡 |
| 码率 | 默认 `--bit-rate 8M`（**上限**） | 静态内容下**实际平均只有 1.6–2.2 Mbps**（三次实测 11.20 MB/55 s、16.66 MB/60 s、40.74 MB/150 s，KB 05 C74）；再低文字糊，再高只给静态画面塞无用字节 —— 但"文件会比 8 Mbps 小"是正常的，不是录制失败 |
| 单帧与 screencap 差 | 平均 3.3/255 | 够看观感，**不够**做像素级回归 |

因此：视频能证明「这一段画面大致是什么样 / 流程有没有走完」，
**不能**证明帧率、清晰度、真机观感，也不能替代 `shot.py` 的像素判据。

## 三、硬纪律：AI 不分析视频帧

> **除非开发人员明确要求，AI 不得读取、解码、OCR、抽帧或"看一眼"视频内容。**

理由：

1. 视频是**给人看的交付物**。AI 从几帧得出的"画出来了 / 没画出来"在本项目反复是误判
   （KB C20 / C21：空间层不必进每一帧，全黑先怀疑通道）；
2. 视频帧率约 12 fps，抽帧得到的时序结论（"卡在某一帧"）不成立；
3. 视频体积大，解码进上下文既浪费又不可复核。

**允许的替代手段**（需要判据时）：

| 想知道 | 用什么 |
| --- | --- |
| 某一刻画面画出来没有 | `python tools/emulator/shot.py --burst 8 --hide-panels`（连拍筛帧） |
| 改参数前后差在哪 | `shot.py --diff a.png b.png` |
| 画面里大致有什么 | `shot.py --ascii 72` |

需要 AI 判断视频内容时，**先向开发人员确认**；确认之后也只按"看完写一段描述"处理，
不把帧塞进代码或文档当作证据。

## 四、常见失败

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| `screenrecord` 返回非 0 | 模拟器不在线 / 设备侧存储满 | `adb devices` 确认；清 `/sdcard/*.mp4` |
| 录出来是 0 字节 | `adb pull` 失败或设备提前结束 | 先看工具打印的 stderr；确认 `adb devices` |
| 视频里没有空间层 | 录到了 2D 合成层而空间层当帧未提交 | 重录一次；要单帧判据改用 `shot.py --burst` |
| 画面被面板挡住 | 用了 `--keep-panels` | 去掉它 |
| 录完 HUD 变成展开态 | 恢复动作是 `hud show`（本工具不记录原状态） | 需要收起就再发 `hud collapse` |

档位纪律：以上都是 `模拟器已验证`；**真机录屏未验证**（`adb screenrecord` 在真机上的
码率与帧率可能不同，第一次上真机要重新量）。

## 五、不要做

- ❌ 在没有开发人员明确要求时读取 / 抽帧 / 分析录好的视频
- ❌ 用视频证明帧率或"不卡"（约 12 fps，且帧率跟宿主）
- ❌ 用视频替代 `shot.py` 的像素级 A/B
- ❌ 录超过 180 s（工具会直接拒；长流程请分段录）
- ❌ 把 mp4 提交进 git（`.tmp-record/` 是临时目录）

## 六、相关

- 截图取证：`.cursor/skills/emulator-screenshot/SKILL.md`
- 调试指令全集：`python tools/debug/send-command.ps1 "help"`
- 模拟器能力与坑：`docs/knowledge-base/pico-emulator/05-observed-limits.md`
