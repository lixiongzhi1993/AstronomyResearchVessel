# BUG-0062：`restart-clean.ps1` 被管道捕获时偶发不返回（模拟器已起，调用方等不到 EOF）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-10 |
| 最后更新 | 2026-12-05 |
| 状态 | **已修复（2026-12-05，结构性修复 + 行为锁 + 约定锁）** |
| 复现次数 | 4 |
| 影响模块 | `tools/emulator`（冷启动脚本与独立启动器） |
| 回归锁 | 行为：`tools/emulator/test-detached-launch.ps1`（替身进程 20 s，调用方必须 ≤5 s 返回；坏形态 ≈20 s）<br>约定：`tools/emulator/test-restart-clean-contract.ps1`（长命进程必须经 `Start-DetachedProcess` 起、adb server 必须先于任何客户端调用） |
| 相关文档 | [`portable-dev-environment.md`](../handover/portable-dev-environment.md) §8、[`handoff-2026-11-10.md`](../handover/handoff-2026-11-10.md) §4 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**（本轮为自查发现）：「脚本跑完了，模拟器也起来了，但命令一直不返回」。

| 关键词 | 说明 |
| --- | --- |
| 永不返回 / 卡住 / 脚本不退出 | 用户侧感受 |
| 管道 / `Tee-Object` / `*>` / EOF | 只在**捕获输出**时出现 |
| adb 守护进程 / `fork-server server` | 最终写端持有者（2026-12-05 实测确认） |
| qemu 继承句柄 / `Start-Process` | 早期推断（不完整，见 §3） |
| 260 s / 21.6 h | 历史挂住时长 |

**可观察的行为**：

- `restart-clean.ps1` 的 `[1/4]`～`[4/4]` 与「完成：空间渲染资源池已随冷启动清零。」**都打印了**，
  但调用方的管道/重定向**不结束**；`adb devices` 另开终端看是 `emulator-5554 device`。
- 用 `*> E:\...\log` 之后，该日志文件**被另一个进程独占**
  （`[System.IO.File]::Open($path,'Open','Write','None')` 报「正由另一进程使用」）。
- 把模拟器进程树**整体杀光**（`emulator.exe` / `qemu-system-x86_64` / `crashpad_handler` / `emulator-eventTracker`）后，
  调用方**仍然挂着**（2026-12-05 实测：已挂 280 s 的进程杀树后 5 s 内没有返回）。

**不成立的行为**（用来排除误解）：

- 不是脚本逻辑卡住：日志最后一行是 `提示：装包后仍见 NO_MEMORY…`，说明脚本语句全执行完了。
- 不是模拟器没起来：`sys.boot_completed=1`、`pm path com.spacetraveler` 有输出、`pidof` 有进程。
- 不是"每次都挂"：早期样本 4 次里 2 次正常、2 次 >300 s；修复后 3 次全部 29–35 s 返回。
- **不是**"模拟器在跑所以一定挂"：模拟器关掉后照样能挂，因为持有者不是它（见 §3）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器；Windows；同一个 shell/后台任务会话 |
| 前置 | 任意（脚本会先 `adb emu kill` + `adb kill-server` 再冷启动） |
| 步骤 | `powershell -File tools/emulator/restart-clean.ps1 2>&1 \| Tee-Object <file>` 或 `... *> <file>` |
| 触发概率 | 早期：约一半（4 次中 2 次）。机制是确定的，属"看当前有没有长命 adb 守护进程继承句柄" |

## 3. 根因

**一句话**：调用方捕获输出时，PowerShell 给脚本一个**可继承的写句柄**；脚本里第一次 `adb` 调用在
server 未运行时**顺手拉起 `adb -L tcp:5037 fork-server server` 守护进程**，这个守护进程继承了该写句柄
并**长命不退**，于是调用方的管道/文件**写端永远有活着的持有者**，EOF 不来。

证据链（2026-12-05 逐级排除）：

| # | 实验 | 结果 | 说明了什么 |
| --- | --- | --- | --- |
| 1 | 只把模拟器改成独立启动器（`UseShellExecute=true` 中间启动器）重跑 | 仍会挂 | 模拟器不是唯一持有者 |
| 2 | 把已挂 280 s 的那次调用，杀光**整个模拟器树**，不再动别的 | 调用方**仍挂** | 排除 `emulator.exe` / `qemu` / `crashpad` / `eventTracker` |
| 3 | 列出 `adb.exe`：只剩 `adb -L tcp:5037 fork-server server --reply-fd 604`（PID 27740，`CreationDate` 正是脚本那一轮，父进程已退出） | 命中：脚本自己 `adb devices` 拉起的守护进程 | 长命 + 父进程已退出 ⇒ 只有它能一直握着写端 |
| 4 | `Stop-Process` 杀掉 adb 守护进程 | 卡住的调用方**立刻返回**，终端同步刷出被压着的 adb 输出 | **确证写端持有者 = adb fork-server 守护进程** |

**早期为什么把 qemu 当成持有者**：上一轮只观察到"日志文件被某个后代进程独占"，再从进程列表里
找到"模拟器进程树还活着"，就把两者连了起来——**没有做按句柄反查持有者的实验**
（逐个杀掉候选进程、看调用方是否返回）。实际上独占日志的至少有 adb 守护进程；
模拟器树是否也持有，本轮没有单独判定（两处都已改，见 §4）。

**机制补充（为什么"改了重定向没用"）**：`Start-Process -RedirectStandardOutput` 只改**子进程自己的 stdio**，
不改变父进程传给 `CreateProcess` 的继承位；任何 `bInheritHandles=TRUE` 的派生都会把父进程里
**可继承**的句柄（PowerShell 捕获输出的那个写端）一起带下去。

## 4. 修复（结构性）

修法不是"再换个重定向写法"，而是把规则落成结构：**长命进程一律经独立启动器拉起**，
让它的句柄来自一个"与调用方毫无关系"的进程。

### 4.1 独立启动器（新增）

| 文件 | 作用 |
| --- | --- |
| `tools/emulator/DetachedLaunch.ps1` | 提供 `Start-DetachedProcess`：把 `filePath/arguments/workingDirectory/stdout/stderr` 写成 JSON 规格文件，用 `System.Diagnostics.ProcessStartInfo` 且 **`UseShellExecute = $true`** 起中间启动器。Shell 执行路径不传递调用方的可继承句柄 |
| `tools/emulator/LaunchDetached.ps1` | 中间启动器本体：读规格文件 → `Start-Process -RedirectStandardOutput ...` 起目标 → 立即退出。目标进程只继承**启动器**的句柄（启动器已退出，与调用方管道无关） |

为什么不用 `cmd /c start`：实测在 PowerShell 重定向环境里，内层 `cmd.exe` 仍会等待目标退出并持有调用方的重定向流，
且复杂引号容易出错。`UseShellExecute = $true` 是唯一实测能把继承链干净切断的方式。

### 4.2 `restart-clean.ps1` 的改动

1. **adb server 由独立启动器拉起**，并在拉起后**显式等它就绪**（最多 20 s，查 `CommandLine -like '*fork-server server*'`；
   起不来直接 `throw`，不允许落回"让 `adb devices` 自己起 server"）。
2. 之后脚本里的所有 adb 调用都只是**短命客户端**（退出即释放句柄）。
3. `emulator.exe` 也改为经 `Start-DetachedProcess` 起（它派生 qemu，句柄会被带下去）。

### 4.3 不变式（可断言）

> 脚本被 `*>` / `|` 捕获时，**脚本进程退出即调用方返回**；返回后日志文件可被独占打开；
> 且 `adb fork-server server` 的父进程必须是**已退出**的启动器，而不是调用方或脚本。

规则层面的推广（写进 §7 教训与约定锁）：**凡是会活过脚本生命周期的进程，禁止由脚本内联启动。**

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 行为锁 `test-detached-launch.ps1` | 替身进程 `Start-Sleep 20`，调用方 0.61 s 返回（坏形态 ≈20 s） | 模拟器已验证 |
| 约定锁 `test-restart-clean-contract.ps1` | 1.1 s 通过；对第一版实现（内联 `adb devices` + 顺序错）**如实报错 2 条**，证明能失败 | 模拟器已验证 |
| 冷启动 `*>` 连跑 3 次 | 34.5 s / 29.8 s / 28.5 s，`exit=0`，每次都有完成行，日志**未被独占**，`emulator-5554 device` 在线 | 模拟器已验证 |
| 管道形态 `\| Out-String` | 34.5 s 返回，9 行输出完整，设备在线 | 模拟器已验证 |
| 守护进程归属 | `adb fork-server` 父进程 = 已退出的启动器（本轮 pid 32180 / 父 30652，已退出） | 模拟器已验证 |
| 连跑 10 次压测 | **未做**（每次约 30 s，留待按需执行 §6） | 未验证 |

## 6. 复测清单

```powershell
# 每次编译/改脚本后，先跑两条锁（<5 s）
powershell -NoProfile -File tools/emulator/test-detached-launch.ps1
powershell -NoProfile -File tools/emulator/test-restart-clean-contract.ps1

# 需要动启动方式时，再跑冷启动判据（每次约 30 s）
foreach ($i in 1..3) {
    $sw = [Diagnostics.Stopwatch]::StartNew()
    powershell -NoProfile -File tools/emulator/restart-clean.ps1 *> "$env:TEMP\rc-$i.log"
    $locked = $false; try { $fs=[IO.File]::Open("$env:TEMP\rc-$i.log",'Open','ReadWrite','None'); $fs.Close() } catch { $locked = $true }
    "{0}: {1:N1}s exit={2} 被独占={3}" -f $i, $sw.Elapsed.TotalSeconds, $LASTEXITCODE, $locked
}
& adb devices
```

判据（四条全过）：

1. 每次 ≤60 s 返回，退出码 0（冷启动本身 30 s 上下，判据是"有限"而不是"快"）；
2. 每次都打印「完成：空间渲染资源池已随冷启动清零。」；
3. 返回后 `rc-$i.log` 可被独占打开（无后代握着写端）；
4. `adb devices` 里 `emulator-5554` 是 `device`。

## 7. 踩坑教训

1. **"脚本跑完了"和"命令返回了"是两件事**，验收必须分开写判据。
2. **定位句柄泄漏要按"谁握着"反查，不要按"谁还活着"推断**：正确手法是**逐个杀掉候选进程、看调用方是否返回**。
   本轮就是靠"杀光模拟器树仍挂 → 杀 adb 守护进程立刻返回"一步定案的；上一轮凭进程列表推断，错了半个根因。
3. **长命守护进程比你想象的多**：adb 的 `fork-server` 由**任何一次 adb 客户端调用**顺手拉起，
   父进程退出后它还活着，因此"脚本结束了"完全不代表"句柄放开了"。
4. **重定向子进程 stdio ≠ 断开句柄继承**；要断，必须让创建进程那一步**不传递**可继承句柄
   （`UseShellExecute = $true` 的中间启动器已实测可行；`cmd /c start` 在 PowerShell 重定向下不可靠）。
5. **修完必须补一条"会失败"的锁**：静态约定锁能拦住"改回内联启动"，行为锁能拦住"启动器被改坏"。

**如果只能留一句**：脚本里别内联启动会活过脚本的进程——它会拿走你的输出句柄，让你永远等不到 EOF。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-10 13:29 | 模拟器（`E:\pico\SpaceTraveler`） | 脚本输出接 `Tee-Object \| Select-Object -Last` | 上一轮只验证"终端里能看到完成行" | 管道捕获形态 |
| 2 | 2026-11-10 13:41 | 同上 | 脚本输出 `*>` 重定向到文件 | 同上 | 同一形态第二次，并拿到文件被独占的证据 |
| 3 | 2026-11-21 20:54 → 2026-11-22 18:33（**21.6 h**） | 同上；后台任务管理器执行 | 后台任务命令 `restart-clean.ps1 2>&1 \| Select-Object -Last 25` | **规避只写在文档里**（要求"不要接管道"），脚本本身无拦截；后台任务看不到"终端卡住"，只看到任务一直 running | 时长创纪录。模拟器 20:54:40 就已起，之后被正常使用一整夜；任务直到模拟器退出（18:33:27）才结束 |
| 4 | 2026-12-05 23:00 → 23:44（**≈44 min**） | 同上；agent 后台终端 | `restart-clean.ps1 *> "$env:TEMP\rc-3.log"` | 上一轮只定位到"后代继承句柄"就停手，把**模拟器**改成独立启动器便以为修完；**没做按句柄反查持有者的实验**，因此一直没发现 adb `fork-server` 才是最终写端持有者（杀光模拟器树仍挂，杀它才返回） | 这次拿到决定性证据并做了结构性修复：两个长命进程都经独立启动器拉起，另补 1 条行为锁 + 1 条约定锁 |

## 9. 未决 / 边界

- **10 次连跑压测未做**：单次约 30 s，且每次会杀掉模拟器（会打断共用实例）。当前 3 次 `*>` + 1 次管道形态全过，
  机制层面已封闭（写端持有者不再由脚本派生）。需要时按 §6 执行。
- **共用模拟器时不要跑冷启动**（KB C80）：修复没有改变这一点。
- **同类风险清单**（以后新脚本按此自查）：`adb start-server` / `emulator.exe` / `gradle --daemon` /
  任何 `Start-Process` 起的长驻服务——只要它可能活过脚本，就经 `Start-DetachedProcess` 起。
- 该缺陷只影响**自动化/管道调用**，不影响模拟器本身与 app 行为。
