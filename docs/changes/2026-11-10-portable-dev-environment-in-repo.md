# 修改报告：把模拟器 / 知识库 / 官方语料随仓库携带（为搬机准备）

- 日期：**2026-11-10**
- 触发：负责人反馈当前开发机内存不足（16 GB 物理，模拟器 + IDE + 浏览器时提交内存顶到 35 GB，
  `com.pico.spatial.runtime` 反复 `Kill self because of LowMemory.`，见 BUG-0005 复现 #4），
  要求把项目连同模拟器与官方 CLI 知识库做成一份可整体复制到高配机器的副本
- 影响面：需求（搬机流程）· 环境架构（工具链落地位置）· 代码（`tools/emulator`、`tools/debug` 的路径解析）
  · 文档（规则 2 份、交接 3 份、索引 2 份）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 环境布局 | 模拟器 `E:\AndroidDev\pico-sdk`、AVD `E:\AndroidDev\avd` 在本机固定盘位 | 复制到仓库内 `docs/emulator/pico-sdk`、`docs/emulator/avd`（19.9 GB，gitignore） | 负责人 2026-11-10 要求"打包一份副本到本项目 docs 下" |
| 2 | 知识库位置 | 跨项目共用 `E:\KnowledgeBase`，项目里只留指针（`shared-knowledge-base.mdc` 原口径） | 仓库内 `docs/knowledge-base/`（0.21 MB，**入库**）；外部那份降级为"来源"，本项目读写仓库内这份 | 同上；新机器上不存在 `E:\KnowledgeBase`，只留指针会全成死链 |
| 3 | 官方 CLI 语料 | `E:\PicoKnowledge\pico-sdk` + Junction `%LOCALAPPDATA%\PICO\sdk` | 仓库内 `docs/pico-cli-corpus/pico-sdk`（187 MB，gitignore）+ Junction 重指向仓库内 | 同上 |
| 4 | 脚本路径 | `restart-clean.ps1` / `capture-burst.ps1` / `run-nav-test.ps1` / `shot.py` / `send-command.ps1` 里写死 `E:\AndroidDev\...` 或裸调 `adb` | 一律按 `$PSScriptRoot` / `__file__` 解析到 `<repo>/docs/emulator/...`，adb 优先用仓库内 `platform-tools` | 换机器后 PATH 上没有 adb、盘符也可能变 |
| 5 | AVD 可移植性 | `Pico.ini` 的 `path=`、`hardware-qemu.ini` 的 `kernel.path` 等是绝对路径，换机必炸 | 新增 `tools/emulator/relocate-avd-paths.ps1`，幂等重写为当前位置并清锁 | 实测：不重写会 `Unknown AVD name [Pico]` / 找不到 kernel |
| 6 | 启动脚本健壮性 | `restart-clean.ps1` 用 `Start-Process` 起模拟器，qemu 继承控制台句柄 ⇒ 脚本输出管道永远等不到 EOF（表现为"跑完不退出"） | 加 `-RedirectStandardOutput/-ErrorRedirect`，并显式设三个环境变量、自动选仓库内 adb | 2026-11-10 实测：模拟器已起，但脚本挂了 260 s 不返回 |
| 7 | 入库边界 | 无相关规则 | `.gitignore` 拦 `/docs/emulator/{pico-sdk,avd,installers}/` 与 `/docs/pico-cli-corpus/pico-sdk/`；判据 `git check-ignore -v` 必须命中 | 19.9 GB 入 git 会让 push / clone 不可用 |
| 8 | 编码 | `.gitignore` 有一行被 GBK 写入（`0xb9 0xb9...`），编辑器看不出错 | 全文件统一 UTF-8；含中文的 `.ps1` 统一补 **UTF-8 BOM** | PowerShell 5.1 无 BOM 时按 ANSI 读中文 ⇒ `Unexpected token` 解析错误（本轮实测踩到） |

---

## 2. 逐条展开

### 2.1 为什么"复制进仓库"而不是"写文档教人重装"

- 官方安装链要 **3.4 GB 下载**、且在 IDE 的 Device Manager 里点建 AVD；换机器时这些都是摩擦力。
- AVD 的 `userdata` 里**已装好本 app**（`versionName=6.1.9`），复制过去等于"打开就能看效果"。
- 代价必须承认：仓库工作区多 19.9 GB，`git status` 会慢一点；已用 `.gitignore` 隔离，
  不进版本库、不影响推送体积。

### 2.2 知识库"两份正文"的风险怎么收口

`shared-knowledge-base.mdc` 原来是"项目里只留指针，不要复制正文（复制必然漂移）"。
现在仓库里有一份正文，与外部目录并存 ⇒ 漂移风险真实存在。收口方式写进规则与副本说明：

1. **读写路径唯一**：本项目一律读写 `docs/knowledge-base/`；
2. 外部 `E:\KnowledgeBase` 只在"要给其它项目也拿到"时**单向**同步（仓库 → 外部）；
3. 副本正文保留原样（是快照），其中 `E:\...` 的翻译表放在
   [`docs/knowledge-base/VENDORED.md`](../../docs/knowledge-base/VENDORED.md)；
4. 可执行命令以 [`portable-dev-environment.md`](../../docs/handover/portable-dev-environment.md) 为准，
   不抄副本里的旧绝对路径。

### 2.3 AVD 绝对路径（换机必踩）

`config.ini` 的 `image.sysdir.1=system-images/system-images/` 是**相对** SDK 根的，可以随树搬；
但下面这些是绝对的，必须重写：

| 文件 | 写死的内容 |
| --- | --- |
| `avd/Pico.ini` | `path=<绝对路径>/Pico.avd` |
| `avd/Pico.avd/hardware-qemu.ini` | `kernel.path`、`disk.*Partition.path`、`android.sdk.root`、`android.avd.home` |
| `avd/Pico.avd/hardware.ini` | 同上（模板） |
| `avd/Pico.avd/snapshots/default_boot/hardware.ini` | 同上（快照自带一份） |
| `avd/Pico.avd/emu-launch-params.txt` | 上次启动的 `emulator.exe` 绝对路径 |

`relocate-avd-paths.ps1` 的规则：任何「盘符开头 … `\pico-sdk` / `\avd` 结尾」的片段换成当前
`docs/emulator/` 下的对应目录；惰性匹配取**第一个** `\avd`，因此
`X:\...\avd\..\avd\Pico.avd\...` 这种写法也能正确落成 `<本机>\avd\..\avd\Pico.avd\...`。
幂等：已经指向本机时再跑一次零改动。

### 2.4 `restart-clean.ps1` 为什么"跑完不退出"

`Start-Process` 起的 `emulator.exe` → `qemu-system-x86_64` 继承了父进程的控制台句柄，
脚本自己的 stdout 因此拿不到 EOF（`| Select-Object -Last 15` 这种管道会一直等）。
实测：模拟器 9:11 已起、`boot_completed=1`，而脚本 9:15 仍显示 running。
加 stdout/stderr 重定向后一次通过（`完成：空间渲染资源池已随冷启动清零。`）。

### 2.5 PowerShell 5.1 的中文脚本必须带 BOM

本轮批量改路径时把 `.ps1` 存成了 UTF-8 无 BOM，直接导致：

```
+ throw "鎵句笉鍒?AVD 鐩綍锛?AvdHome锛堢敤 -AvdHome 鎸囧畾锛?
Unexpected token '鎵句笉鍒?AVD'
```

已给 `tools/` 下 5 个含中文的 `.ps1` 补回 BOM。这条写进
[`portable-dev-environment.md`](../../docs/handover/portable-dev-environment.md) §8 排查表。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `.cursor/rules/shared-knowledge-base.mdc` | 主路径改为 `docs/knowledge-base/`；加"副本 + 单向同步"口径；加官方语料入口；"不要做"加二进制不入库 |
| `.cursor/rules/bug-knowledge-base.mdc`、`design-change-report.mdc` | 知识库指针路径替换 |
| `.cursor/skills/emulator-screenshot/SKILL.md` | 同上 |
| `docs/handover/environment-setup.md` | §2 路径表改仓库内；新增 §2.1「为什么在仓库里」；§7.0「整包搬」放前面；§7.3/§7.4 命令改成 `$repo` 可执行写法 |
| `docs/handover/portable-dev-environment.md` | **新增**：复制清单、新机器 10 步、模拟器更新三种路径、逐子工程构建、11 条验收、9 条故障排查 |
| `docs/emulator/README.md` | **新增**：副本内容 / 体积 / 来源 / 两条命令 / 更新方法 / 不要做 |
| `docs/knowledge-base/VENDORED.md` | **新增**：快照来源、路径替换表、同步口径 |
| `docs/pico-cli-corpus/README.md` | **新增**：语料结构与检索、Junction 的来龙去脉与重指命令、更新方法 |
| `docs/handover/README.md` | 文档清单加两条（`portable-dev-environment.md`、`handoff-2026-11-10.md`） |
| `docs/changes/README.md`、`docs/requirements/index.md`、`docs/requirements/notes-2026-11-10.md` | 各加一行索引 / 本轮需求原话 |
| `README.md` | §2 核实表与 §6 环境快照里的模拟器 / 知识库路径 |
| 约 30 份历史文档（`docs/changes/**`、`docs/handover/handoff-2026-*`、`docs/review/**`、ADR） | 只把 `E:\KnowledgeBase` / `E:\AndroidDev\pico-sdk` / `E:\AndroidDev\avd` / `E:\PicoKnowledge` 前缀换成仓库内相对路径；**结论与正文未改**（换机器后旧指针会失效，指针必须活） |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 文件级对比（robocopy 后逐文件比对） | `pico-sdk` 274/274、`avd` 35/35 一致；大文件字节数逐一相同（userdata 10,066.1 MB / ram.bin 1,569.9 MB / system.img 926.8 MB …） | 本机已验证 |
| `relocate-avd-paths.ps1` 实跑 | 5 个文件 / 22 行被重写；`Pico.ini path=E:/SpaceTraveler/docs/emulator/avd/Pico.avd` | 本机已验证 |
| 从新路径**冷启动** | `restart-clean.ps1` → `完成：空间渲染资源池已随冷启动清零。`；`adb devices` → `emulator-5554 device`；`sys.boot_completed=1` | 模拟器已验证 |
| 副本 AVD 里的 app | `pm path com.spacetraveler` 有输出；`lastUpdateTime=2026-11-09 10:59:50`；启动后 `OPENING: 太阳系 · 轨道外侧 船位=(0.000000, 70.000000, -70.000000)AU 日距=98.9949AU 天体=9 轨道线=8`，进程存活 | 模拟器已验证 |
| pico-cli Junction 重指 | `mklink /J` 指向 `docs/pico-cli-corpus/pico-sdk`；`Test-Path ...\6.1\agent-vault\spatial\experience\index.md` → `True` | 本机已验证 |
| `.gitignore` 生效 | `git check-ignore -v` 对 4 个路径均命中（见交接文档） | 本机已验证 |
| 新机器上真正跑一遍 | **未验证**：本轮没有第二台机器 | 未验证 |

---

## 5. 没覆盖的

- **没有带 Android Studio / Android SDK / Gradle 依赖缓存**：负责人选了"不搬"，新机器按
  `portable-dev-environment.md` §4 装。如果新机器**不能联网**，首次 Gradle 构建会失败，
  需要额外拷 `E:\AndroidDev\gradle-home`（文档 §8 最后一行写了）。
- **没有带离线安装包** `pico_emulator_6.1.0_win.zip`（3.47 GB）：只在模拟器副本损坏时才有用，
  `docs/emulator/README.md` §4 写了获取方式。
- **没有在真机 / 第二台电脑上验收**：本轮的"可搬"只到"本机换路径能跑"。
- **没有改 CI / 打包脚本**：仓库目前没有 CI 消费这些路径。

## 6. 未决问题

1. **外部 `E:\KnowledgeBase` 要不要继续维护**？如果旧机器不再开发，建议把它冻结成只读来源，
   以后只在仓库里写；否则每次都要人手工单向同步（漏一次就漂移）。
2. **AVD 的 userdata 要不要定期瘦身**？现在 10 GB 里主要是应用与调试残留；
   如果发现"新机器上 app 行为与源码不一致"，第一嫌疑就是这个旧 userdata（应 `installDebug` 覆盖）。
3. **`docs/` 下放 20 GB 是否符合仓库的长期形态**？本轮只做到 gitignore 隔离；
   若以后仓库要通过网络分发，应改成"发布一个环境压缩包 + 校验和"，而不是随目录携带。
