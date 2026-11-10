# BUG-0061：换机后模拟器一闪而过（`Could not open backing file`，qcow2 里写着旧机器的 SDK 路径）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-10 |
| 最后更新 | 2026-11-10 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `tools/emulator`（搬机脚本）、`docs/handover`（搬机手册） |
| 回归锁 | 无 JVM 锁（纯工具链）。判据：① `qemu-img info <*.qcow2>` 的 `backing file` 落在 `<仓库>\docs\emulator\pico-sdk` 下；② `relocate-avd-paths.ps1` 连跑两次，第二次输出 `0 个文件 / 0 行` |
| 相关文档 | [`portable-dev-environment.md`](../handover/portable-dev-environment.md) §4.1 / §8、[`relocate-avd-paths.ps1`](../../tools/emulator/relocate-avd-paths.ps1)、[`docs/emulator/README.md`](../emulator/README.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**（本轮为自查发现，非用户报告）：「模拟器起不来，窗口一闪就没了，日志里说找不到 system.img」。

| 关键词 | 说明 |
| --- | --- |
| `Could not open backing file` | qemu 的原始报错前缀 |
| `系统找不到指定的路径` | 中文 Windows 下的后半句 |
| `qcow2` / `backing file` / `overlay` | 镜像格式与机制名 |
| `system.img` / `vendor.img` | 中招的两个基础镜像 |
| 换机 / 搬机 / 新电脑 / 解压后起不来 | 触发场景 |

**可观察的行为**：

- 新机器上跑 `powershell -File tools/emulator/restart-clean.ps1`，脚本四个阶段都打印，
  但 `adb devices` 始终没有设备；模拟器窗口出现后立刻关闭。
- `%TEMP%\st-emulator-console.log.err` 末行是 qemu 的：
  `Could not open backing file: Could not open 'E:\AndroidDev\pico-sdk\system-images/system-images/\system.img': 系统找不到指定的路径。`

**不成立的行为**（用来排除误解）：

- 不是 `Unknown AVD name [Pico]`（`Pico.ini` 的 `path=` 已经重定位正确）。
- 不是"找不到 kernel"（`hardware-qemu.ini` 的 `kernel.path` 已正确）。
- 不是 AVD 数据坏了：`userdata-qemu.img.qcow2` 完好，app 仍在里面（修好后 `pm path` 立刻有输出）。
- 不是内存/虚拟化问题：日志里 `hasCompatibleHypervisor` / `hasSufficientSystem` 都是 Ok。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器；Windows；仓库在**与源机器不同**的路径上（本例 `E:\pico\SpaceTraveler`） |
| 前置 | AVD 来自另一台机器的拷贝；**旧机器的 `...\pico-sdk` 路径在本机不存在** |
| 步骤 | 1. 解包传输包 → 2. 跑旧版 `relocate-avd-paths.ps1` → 3. `restart-clean.ps1` |
| 触发概率 | 必现（只要旧 SDK 路径不存在） |

## 3. 根因

**一句话**：`system.img.qcow2` / `vendor.img.qcow2` 的 **backing file 绝对路径写在 qcow2 镜像头里**，
它不是文本文件，`relocate-avd-paths.ps1` 的正则替换扫不到，于是 qemu 仍去旧机器路径找基础镜像。

展开：

- 根因 A（`docs/emulator/avd/Pico.avd/system.img.qcow2` 头部）：
  `backing file = E:\AndroidDev\pico-sdk\system-images/system-images/\system.img`。
  这是 **源机器上模拟器还装在 `E:\AndroidDev\pico-sdk` 时**创建覆盖层写下的。
- 根因 B（同目录 `vendor.img.qcow2`）：同上，指向 `...\vendor.img`。
- 其余三个 qcow2（`userdata-qemu.img.qcow2` / `cache.img.qcow2` / `encryptionkey.img.qcow2`）
  的 backing 用的是**同目录相对名**，所以不受影响 —— 这也是为什么只有 system / vendor 两个炸。

**为什么以前没发现**：

1. **源机器上那条旧路径仍然存在**（`E:\AndroidDev\pico-sdk` 还在），qemu 照样能打开，
   所以「从仓库副本冷启动」在源机器上是绿的。
2. **`E:\st-verify` 那次"当新机器跑"也是假绿**：它只是换了仓库路径，旧 SDK 路径仍在本机存在。
   —— 这条最重要：**验收环境里旧路径必须已经不存在**，否则验的是旧机器。
3. 重定位脚本的注释只列了 ini / txt，没有提 qcow2；`grep` 也搜不到（路径是二进制里的字符串）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 用仓库自带 `qemu-img rebase -u -b <新路径> -F raw` 改两个镜像头（只改元数据，不动数据） | `docs/emulator/avd/Pico.avd/{system,vendor}.img.qcow2` |
| 2 | `relocate-avd-paths.ps1` 增加 qcow2 段：`qemu-img info` 读 backing → 若不在本仓库 `pico-sdk` 下则 rebase；模拟器运行中直接跳过并 warning | `tools/emulator/relocate-avd-paths.ps1` |
| 3 | 顺带修幂等：`Pico.ini` 不再走通用替换（它每次会在 `/` 与 `\` 之间翻），qcow2 比较前统一分隔符 | 同上 |

**不变式**（可断言）：

> 在任何机器上连跑两次 `relocate-avd-paths.ps1`，第二次必须输出 `0 个文件 / 0 行`；
> 且所有 `*.qcow2` 的 `backing file` 都位于 `<仓库>\docs\emulator\pico-sdk` 之下。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 修前启动 | `st-emulator-console.log.err` 末行 `Could not open backing file ... 系统找不到指定的路径` | 模拟器已验证 |
| `qemu-img rebase` 后冷启动 | `restart-clean.ps1` 打印完成行；`adb devices` → `emulator-5554 device`；`sys.boot_completed=1` | 模拟器已验证 |
| AVD 内 app | `pm path com.spacetraveler` 有输出；`versionName=6.1.9`；`lastUpdateTime=2026-11-09 10:59:50`；`pidof` 有进程；无 `FATAL EXCEPTION` / `Kill self` | 模拟器已验证 |
| 画面 | `tools/emulator/shot.py` → 2064×2208，`mean=85.0` / `var=7411.9`（非黑非白）；界面文本「驾驶台 / 航行中 / 已抵达：太阳系 · 海王星轨道外侧（日距 99.0 AU）」 | 模拟器已验证 |
| 脚本端到端 | 把两个 qcow2 故意改回旧路径 → 跑脚本输出 `2 个文件 / 2 行` → 再跑输出 `0 个文件 / 0 行` | 模拟器已验证（工具行为） |

**未验证的部分**：

- 真机（与本缺陷无关，缺陷只在模拟器工具链）。
- 传输包里若缺 `emulator\qemu-img.exe` 的版本：脚本会打印 `找不到 qemu-img.exe` 并跳过，
  这条分支没有实测（本包内该文件存在）。

## 6. 复测清单（每次换机器 / 重打传输包后）

```powershell
# 1) 重定位（旧路径不存在时才有效）
powershell -File tools/emulator/relocate-avd-paths.ps1
powershell -File tools/emulator/relocate-avd-paths.ps1     # 第二次必须是 0 个文件 / 0 行

# 2) 直接看镜像头
& docs\emulator\pico-sdk\emulator\qemu-img.exe info docs\emulator\avd\Pico.avd\system.img.qcow2 |
    Select-String "backing file"
& docs\emulator\pico-sdk\emulator\qemu-img.exe info docs\emulator\avd\Pico.avd\vendor.img.qcow2 |
    Select-String "backing file"

# 3) 冷启动 + 就绪
powershell -File tools/emulator/restart-clean.ps1
```

判据（三条全过才算修好）：

1. 两条 `backing file` 都以 `E:\pico\SpaceTraveler\docs\emulator\pico-sdk\` 开头；
2. 重定位第二次输出 `0 个文件 / 0 行`；
3. `adb shell getprop sys.boot_completed` = `1` 且 `pm path com.spacetraveler` 有输出。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"重定位"不等于"改文本文件"**。二进制头（qcow2 / qcow）里的绝对路径要用对应工具改，
   `rg` 是搜不到的（字符串被 NUL 分隔，普通文本搜索容易漏）。
2. **假绿比红更危险**：源机器与 `st-verify` 都能起，是因为**旧路径还在**。
   换机验收必须在"旧路径已不存在"的环境里做，否则你测的是旧机器。
3. **幂等要用"再跑一次输出 0"证明**，不能靠读代码觉得幂等 ——
   本次顺带查出 `Pico.ini` 每次在 `/` 与 `\` 之间来回翻，两次都"有改动"。
4. **模拟器运行中不能 rebase**（qemu 独占打开 qcow2，报"另一个程序正在使用此文件"），
   脚本里必须显式跳过并提示，否则换机会得到一个"改了一半"的脚本报错。

**如果只能留一句**：换机验收要先让旧路径不存在，再谈"能跑"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-10 | 模拟器（Windows 新机器，仓库 `E:\pico\SpaceTraveler`） | 解包后只跑旧版重定位脚本就冷启动 | —（首次） | — |

## 9. 未决 / 边界

- `verify-transfer-zip.py` **不检查** qcow2 头里的 backing 路径：打包时它本来就该指向源机器，
  只有"到了新机器"之后才是错的，所以校验点在**重定位脚本**，不在打包脚本。
- 若日后 AVD 里出现新的"指向 `pico-sdk` 的二进制配置"（例如新版本的 `hardware-qemu.bin`），
  要按同样思路补进 `relocate-avd-paths.ps1`。
