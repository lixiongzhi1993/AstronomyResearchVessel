# VibeLab 上传方式（参赛提交操作手册）

- 来源：赛事官网 FAQ 原文 + PICO 开发者平台《Android Spatial 与 Unity 应用的提交要求（中国大陆）》原文
  + 本机 2026-12-14 实测
- 配套：工程侧硬要求与体检结果见 [vibelab-submission.md](vibelab-submission.md)
  （**那份说"能不能构建"，这份说"怎么传"**）
- 档位：官方原文段落标 `官方文档`；本机跑过/量过的标 `模拟器已验证` / `真机已验证`

---

## 0. 一句话

**VibeLab 不是"上传 APK 的平台"，是"拉你 GitHub 仓库里某个 commit、在云端重新构建并签名"的平台。**
你交给它的是两样东西：**仓库地址** + **完整 40 位 commit id**。APK 由平台自己出。

> 官方原文：「不接受直接上传 APK」「APK 由 PICO VibeLab 创作者平台统一签名，
> keystore、签名密码不得进入仓库」。
> 所以可以把 APK 放进 GitHub Release 给评审下载体验，但**那不是提交载体**。

---

## 1. 两条上传路径，先确认自己走哪条

| 路径 | 适用 | 本项目能不能用 |
| --- | --- | --- |
| **A. 赛事页面表单** | 中国大陆赛区（PICO Space Program 2026） | ✅ **走这条** |
| **B. `pico-release-cli-us`（Release CLI）** | 官方 CLI 化的发布流程，`vibelab.yaml` + `init/add/commit/push/state` | ⚠️ 该包面向 **US 区域枚举**，且「US 区域只允许 public 仓库」；本项目是私有仓库 ⇒ 与本路线不匹配 |

> **未核实**：中国大陆赛区是否另外提供支持私有仓库的 CLI。
> 已知的只有官方文档记述「ROW 区域的私有仓库走只读 Deploy Key 引导」。
> 在核实之前，**按 A 路径走**，不要为了用 CLI 把仓库改公开。

> **2026-12-17 更新（环境与技能）**：本机已安装 `@picoxr/pico-cli@1.0.0`（`region=cn`），
> 管理下的 `pico-release-cli-cn@0.1.16`、`pico-auth-cli-cn@0.1.26` 与全局插件
> `release-to-vibelab` 已就位；官方 CN 流程已包含「私有仓库 + 只读 Deploy Key」阶段。
> 本项目提交入口统一为技能 [`.cursor/skills/vibelab-submission/SKILL.md`](../../../.cursor/skills/vibelab-submission/SKILL.md)
> （触发词 `提交vibe lab`），技能内已记录 3 个云构建阻断项。上表与 §7 中「未核实」是
> 2026-12-14 的历史记录；**本项目首次 `add` / 云端构建完成前，端到端仍记为未验证**。
> 建议仍按技能用 PICO CLI 上传，不要为了兼容旧 US 包把仓库改公开。

---

## 2. 上传前置清单（缺一项就会被云端构建打回）

| # | 前置 | 判据 | 本项目现状 |
| --- | --- | --- | --- |
| 1 | 仓库可被 PICO 读取 | 公开仓库；或私有 + **只读 Deploy Key** | 私有（未配 Key） |
| 2 | 工程根目录 = 仓库根目录 | `./gradlew` 在仓库根 | ✅ |
| 3 | 一个仓库只放一个应用 | 只有一个 application module | ✅ |
| 4 | 云端能构建成功 | `./gradlew assembleRelease` 产唯一 APK | ❌ 3 个阻断项，见 vibelab-submission.md §3 |
| 5 | 无 `local.properties` / 密钥 / token | `git ls-files` 查 | ✅ |
| 6 | 构建脚本不配 release 签名 | 无 `signingConfig` | ✅ |
| 7 | commit id 就是要评审的版本 | `git rev-parse HEAD` | ⚠️ 工作区 431 个未提交改动 |
| 8 | 提交材料备齐 | 见 §5 | ⚠️ 待准备 |

---

## 3. 配 Deploy Key（私有仓库必做）

**只读**权限，一把 Key 只对一个仓库。私钥交 PICO 官方渠道，**绝不入库、不贴进表单**（官方明确禁止）。

```powershell
# 1. 生成专用密钥（不要复用 ~/.ssh/github_ed25519 —— 那是你推送用的）
ssh-keygen -t ed25519 -C "pico-vibelab-spacetraveler" -f "$env:USERPROFILE\.ssh\pico_vibelab" -N ""

# 2. 打印公钥（整行，含末尾注释）
Get-Content "$env:USERPROFILE\.ssh\pico_vibelab.pub"
```

```text
3. GitHub → 仓库 Settings → Deploy keys → Add deploy key
   - Title: pico-vibelab
   - Key:   粘贴上一步的公钥
   - Allow write access: 不勾（只读）
```

| 判据 | 通过形态 |
| --- | --- |
| Key 已生效 | Settings → Deploy keys 列表里出现 `pico-vibelab`，指纹与 `.pub` 末段一致 |
| 权限正确 | `Allow write access` 显示 **未勾选** |
| 私钥没泄漏 | `git ls-files` 里搜不到 `pico_vibelab`；仓库内不存在 `*.pem` / `id_ed25519` |

> 这把 Key 只给 PICO 用。日常推送仍走 `~/.ssh/github_ed25519`（见技能 `提交github`）。

---

## 4. 提交操作（A 路径，赛事页面表单）

### 4.1 先锁定要提交的 commit

```powershell
# 1. 工作区必须干净到"提交内容 = 你要评审的内容"
git status --porcelain            # 有输出就先把该提交的提交掉

# 2. 推 GitHub（显式 refspec，本仓默认跟踪的是本地备份 save/*）
git push origin feature/tiered-rendering:refs/heads/main

# 3. 取完整 40 位 commit id（不是短哈希）
git rev-parse HEAD
```

| 判据 | 通过形态 |
| --- | --- |
| 远程与本地一致 | `git ls-remote origin refs/heads/main` 的 sha == `git rev-parse HEAD` |
| commit id 是 40 位 | 输出长度 **40**，形如 `2b24a38900791a8d60d43d91268ca935f2af150d` |
| 该 commit 含全部改动 | `git status` 无未提交改动；`git log origin/main -1` 与本地 HEAD 同 |

### 4.2 填表单

官方 PDF 的提交材料分类（原文）：

| 材料类别 | 提交内容 | 本项目对应 |
| --- | --- | --- |
| 参赛信息 | 作品名称、团队及联系人、所属赛道、技术栈、内容分类 | 「最佳 PICO Spatial 空间应用」/ Kotlin + PICO Spatial SDK |
| 代码及版本 | GitHub 仓库地址、**Commit ID**、版本名称、版本说明、必要的构建与维护说明 | 仓库 + 40 位 sha + `v6.2.8` |
| 可体验版本 | 可安装可运行的安装包；依赖项 / 所需账号 / 测试条件；操作说明 | Release 里的签名 APK + 操作说明 |
| 作品介绍 | 一句话简介、应用简介、内容标签、特性标签 | 需新写 |
| 平台素材 | 作品图标、宣传海报、**至少一张详情页图片**，按 VibeLab 上传规范 | 需新做 |
| 创作过程 | 若用 AI 工具：IDE、主要模型及相关说明；可补 PICO CLI 使用记录 | 可写本项目 AI 协作过程 |
| 迭代证明 | 已有/曾获奖作品的历史版本、获奖情况、本次更新说明 | 无（全新项目） |

> 「迭代证明」一栏：本项目是赛期内全新开发，按"无历史版本"填，不要留空导致被判材料不全。

### 4.3 提交后的状态

```text
提交 → 云端按 commit id 拉取 → 云端构建（JDK 17）→ 平台签名出包 → 审核
```

| 事实 | 说明 |
| --- | --- |
| **每次更新都要新 commit** | 更新提交后**重新审核**，不是增量 |
| 12.19 09:00 前可多次更新 | 提交链接与说明文档都能改；截止后锁定 |
| 锁的是 commit | 之后本地再改代码不影响已提交版本，但也不会被评审看到 |

**策略建议**：截止前**至少提前提交一次**，用云端构建日志定位真实失败点
（本地拿不到云端环境，AGP 版本这类要求只能靠真提交验证）。
不要等到最后一天才第一次提交。

---

## 5. 常见失败与判读

| 现象 | 最可能的原因 | 处理 |
| --- | --- | --- |
| 云端构建失败，日志提到找不到 `spatialbundle` / Spatial Tools | 工程里有依赖 `com.pico.spatial.tools` 插件在构建期打包的 module | 改成**本地预打包**：`pico-cli editor pack` 出 `<名称>.bundle` + `<名称>.scenes.json` → 放进 `app/src/main/assets/` → 删掉该 module 的插件与依赖 → `noCompress` 加 `.bundle` |
| 失败在 `Exec` / 找不到 `python` / `node` | 构建脚本挂了外部工具任务 | 把守卫改成 Gradle 内实现，或移到本地提交前手动跑；**不能挂在 `assembleRelease` 链路上** |
| 版本相关失败（wrapper / AGP） | 要求 wrapper **8.13**、AGP **8.13.x** | 升级；本项目当前 8.10.2 / 8.8.2 |
| 提示产物是 AAB 或多个 APK | `splits` 或 `bundle` 配置 | 去掉，产物必须是**唯一一个** release APK |
| 拉不到依赖 | 用了 `mavenLocal()` / 私有源 / 内网仓库 | 全部换成公开 Maven（google / mavenCentral / Volcengine） |
| 单文件超限 | > 100 MiB 被 GitHub 拒；> 50 MiB 告警 | 该文件必须移出仓库（走 Release 或外部链接）；**不要用 LFS 绕**（官方：超限需联系平台） |
| 无法读取仓库 | 私有仓库没配 Deploy Key，或 Key 权限过大/失效 | 重配只读 Deploy Key |

---

## 6. 与「提交github」的分工

| 事 | 找谁 |
| --- | --- |
| 把代码推到 GitHub、把 APK 传成 Release 附件、补签 APK | 技能 `.cursor/skills/github-submission/SKILL.md`（触发词 `提交github`） |
| 判断工程能不能被云端构建 | [vibelab-submission.md](vibelab-submission.md) |
| 怎么把作品交上去、要填什么 | **本文** |

---

## 7. 档位与未核实

| 结论 | 档位 |
| --- | --- |
| 提交 = 仓库地址 + 40 位 commit id，不收 APK，平台统一签名 | 官方文档 |
| Release CLI 在 US 区域只允许 public 仓库；ROW 区域私有仓库走只读 Deploy Key | 官方文档（npm 包说明） |
| 工程侧 18 条硬要求 | 官方文档 |
| 中国大陆赛区是否提供支持私有仓库的 CLI | **2026-12-17**：官方 CN 托管包已安装、官方技能含私有仓库 Deploy Key 阶段；本项目首次端到端提交前仍为 **未验证**（原 2026-12-14 记录「未核实」） |
| 云端对 AGP 8.8.2 是否一定拒绝 | **未核实**（无云端构建日志） |
| 本项目能否在云端构建成功 | **未验证**（3 个阻断项未修） |

---

## 8. 相关

- 工程侧要求与体检：[vibelab-submission.md](vibelab-submission.md)
- 赛事事实（赛道 / 评分 / 日程）：[pico-space-program-2026.md](pico-space-program-2026.md)
- 评分拆解：[scoring.md](scoring.md)
- 仓库侧清单：[submission.md](submission.md)
