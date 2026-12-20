---
name: github-submission
description: >-
  把本仓库推送到 GitHub 私有仓库 `lixiongzhi1993/AstronomyResearchVessel`，并把超过仓库单文件限额的
  APK 作为 Release 附件发布：验连接 → 首推用 `--force-with-lease` 钉住远程 sha → 复核远程与本地
  提交一致 → 判定产物走「仓库文件」还是「Release 附件」→ 缺签名时补签 → 建 Release → 传附件
  → 复查 `state=uploaded`。在开发人员说「提交github」时使用。
---

# 提交到 GitHub

**这条流水线只管「代码进 GitHub、产物进 Release」，不等于参赛提交。**
VibeLab 只收「仓库地址 + 40 位 commit id」，不收 APK，见
[`docs/knowledge-base/competition/vibelab-upload-guide.md`](../../../docs/knowledge-base/competition/vibelab-upload-guide.md)。

---

## 零、先读这四条现状（本机事实，2026-12-14 实测）

| 事实 | 值 | 影响 |
| --- | --- | --- |
| GitHub 远程 | `origin` → `git@github.com:lixiongzhi1993/AstronomyResearchVessel.git`（SSH） | 已存在，不要重复 `remote add` |
| 本地备份远程 | `save` → `F:/gitsave/.git_SpaceTraveler` | **分支默认跟踪 `save/*`** |
| 当前分支 | `feature/tiered-rendering` 跟踪 `save/feature/tiered-rendering` | 裸 `git push` 会推**本地备份**，不是 GitHub |
| SSH 走 443 | `~/.ssh/config` 把 `github.com` 映射到 `ssh.github.com:443` | 22 端口被封也能用，不要"修复"这段配置 |

> **最容易犯的错**：以为 `git push` 就是推 GitHub。实际它推的是 `save`。
> 推 GitHub 必须**显式写远程名和 refspec**。

---

## 一、开工前：验连接（三条，缺一条就别往下走）

```powershell
# 1. 远程配置对不对
git remote -v

# 2. 仓库是否存在、默认分支是什么（不需要认证就能读）
git ls-remote --heads https://github.com/lixiongzhi1993/AstronomyResearchVessel

# 3. SSH 身份是否被接受（返回 "Hi <用户名>! You've successfully authenticated" 即通过）
ssh -T git@github.com
```

判据：

| 判据 | 通过形态 | 失败时的处理 |
| --- | --- | --- |
| 远程存在 | `ls-remote` 能列出 ref | 确认仓库名 / 账号拼写；404 在私有仓库上只代表"没认证"，不代表不存在 |
| 写权限 | `git push --dry-run` 报的是 `non-fast-forward` 或 `Everything up-to-date` | 若报 `Permission denied` / `403`，才是真的没权限 |
| 仓库可见性 | 未认证 GitHub API 返回 `Not Found` + `ls-remote` 正常 ⇒ **私有仓库** | 私有仓库参赛要给 Deploy Key |

```powershell
# 判断写权限但不改远程（推荐）
$env:GIT_TERMINAL_PROMPT=0
git push --dry-run origin HEAD:refs/heads/__probe 2>&1
```

---

## 二、首次推送：必须先让开发人员选，不要自己决定

远程**非空**且与本地历史无关时，有三种做法，代价完全不同，**必须问**：

| 方案 | 命令 | 代价 |
| --- | --- | --- |
| A 覆盖（推荐，远程只有自动生成的 `Initial commit` 时） | `--force-with-lease` | 远程那份提交丢失 |
| B 合并 | `git pull --allow-unrelated-histories` 后再推 | 多一个无意义合并提交、要解冲突 |
| C 推成新分支 | 推 `feature/xxx`，远程 `main` 不动 | 主线不在 `main`，参赛填地址时要注意 |

选定 A 之后，**先用 `--force-with-lease` 钉住远程当前 sha**，不要用裸 `--force`：

```powershell
# 1. 记下远程 main 现在的 sha（下面用 <REMOTE_SHA> 占位）
$remoteSha = (git ls-remote origin refs/heads/main) -split "`t" | Select-Object -First 1

# 2. 钉住 sha 再推
$env:GIT_TERMINAL_PROMPT=0
git push --force-with-lease=refs/heads/main:$remoteSha origin feature/tiered-rendering:refs/heads/main
```

- `--force-with-lease` 的作用：**这期间别人推了新东西，就拒绝**，避免覆盖别人的工作
- 本机实测：`.git` 约 410 MB / 43 提交，一次推完 **118 s**
- 调用工具的 `block_until_ms` 至少给 **300000**，否则会被误判成卡住

### 2.1 分支跟踪不要动

推送后 `git branch -vv` 仍显示跟踪 `save/...`。**这是故意的**，保持原样：

- 好处：日常 `git push` 仍然只推本地备份，不会手滑直推 GitHub
- 推 GitHub 一律显式写：`git push origin feature/tiered-rendering:main`

---

## 三、推完必须复核（不能只看命令退出码）

| 判据 | 命令 | 通过形态 |
| --- | --- | --- |
| 远程 sha = 本地 HEAD | `git ls-remote origin refs/heads/main` 与 `git rev-parse HEAD` | 两个 40 位 sha **完全相同** |
| 内容无差异 | `git diff --stat HEAD <远程ref>` | 输出为空 |
| 清理临时引用 | `git for-each-ref refs/tmp` | 空 |

> 会话里如果临时 `fetch` 过远程（如 `main:refs/tmp/verify`），**用完当场删**：
> `git update-ref -d refs/tmp/verify`。别留在 `.git` 里。

**不要**用 `git rev-parse x^{tree}` 做比对：PowerShell 会把 `^{tree}` 当成本地参数解析，
输出里会混进 `-encodedCommand` 之类的噪声，看起来像 "ambiguous argument" 的假故障。
sha 相同 + `git diff` 为空，已经是更强的证据。

---

## 四、判定：产物走「仓库文件」还是「Release 附件」

GitHub 官方限制（`about-large-files-on-github`）：

| 通道 | 上限 | 依据 |
| --- | --- | --- |
| 仓库文件（`git push`） | **100 MiB 直接拒绝**；50 MiB 告警 | 官方原文 `GitHub blocks files larger than 100 MiB` |
| 浏览器上传单文件 | 25 MiB | 同上 |
| **Release 附件** | 该计划 Git LFS 单文件上限（Free 档 **2 GiB**） | 官方原文：Release 不限制总体积与带宽，单文件受 LFS 上限约束 |

本项目实测产物：

| 产物 | 大小 | 结论 |
| --- | --- | --- |
| `app-release-unsigned.apk` | 254.64 MiB | ❌ 仓库放不下，✅ Release 可以 |
| `app-perf.apk` | 286.43 MiB | 同上 |

```powershell
# 先量体积再决定，不要凭印象
Get-ChildItem -Recurse -Filter *.apk | Sort-Object Length -Descending |
  Select-Object @{n='MiB';e={[math]::Round($_.Length/1MB,2)}}, FullName
```

仓库里已有 `*.apk` 的 `.gitignore` 规则，历史上从未有 APK 入库 —— **不要绕过它**。

---

## 五、签名：上传前先判，别传装不上的包

```powershell
$bt = "C:\Users\$env:USERNAME\AppData\Local\Android\Sdk\build-tools\37.0.0"   # 本机实测版本
& "$bt\apksigner.bat" verify --print-certs <apk>
```

| 结果 | 含义 | 处理 |
| --- | --- | --- |
| `DOES NOT VERIFY` + `Missing META-INF/MANIFEST.MF` | 未签名，`adb install` 必失败 | 补签（见下） |
| `V3.0 Signer: certificate DN: ...` | 已签名 | 可直接上传 |

本机签名身份（**在仓库外，绝不要提交**）：

| 项 | 值 |
| --- | --- |
| keystore | `%USERPROFILE%\.android-keys\spacetraveler-release.jks` |
| 口令与说明 | 同目录 `spacetraveler-release.credentials.txt` |
| 证书 | `CN=SpaceTraveler, O=SpaceTraveler, C=CN` / RSA 4096 / 10000 天 |
| SHA-256 | `fde22218080bdca7bc5b3acb80ea6b8569ed0189c97316f924e1b3969bcaa4c4` |

补签（**先 `zipalign -c 4` 确认已对齐，未对齐要先 `zipalign -p 4`**）：

```powershell
# 1. 对齐检查（未签名的 AGP 产物通常已对齐）
& "$bt\zipalign.exe" -c -v 4 app\build\outputs\apk\release\app-release-unsigned.apk

# 2. 口令只放环境变量，不要回显、不要写进命令历史
$env:SPT_KS_PASS = (读 credentials.txt 里的 storepass)
& "$bt\apksigner.bat" sign `
  --ks "$env:USERPROFILE\.android-keys\spacetraveler-release.jks" `
  --ks-key-alias spacetraveler `
  --ks-pass env:SPT_KS_PASS --key-pass env:SPT_KS_PASS `
  --out artifacts\release\SpaceTraveler-v<版本>-arm64-v8a.apk `
  app\build\outputs\apk\release\app-release-unsigned.apk

# 3. 复核（退出码 0 + 看到 V3.0 Signer）
& "$bt\apksigner.bat" verify -v artifacts\release\SpaceTraveler-v<版本>-arm64-v8a.apk
```

| 坑 | 说明 |
| --- | --- |
| `verify --print-certs` 退出码为 `-1` 但输出正常 | 那是**参数组合**导致的，改用 `verify -v` 判退出码 |
| 加了 `--v2-signing-enabled true` 仍然只有 v3 | **正常**：`minSdk 35` 下 v2 冗余，`apksigner` 只写 v3。不要为此反复重签 |
| `keytool` 报一堆中文乱码并被 PowerShell 当错误 | keytool 把进度写 stderr；用 `$LASTEXITCODE` 判，不要用 `$ErrorActionPreference='Stop'` 包 git/keytool 调用 |
| 口令含 `+ / =` 被 shell 吃掉 | 生成时就用 `[Convert]::ToBase64String(...) -replace '[+/=]',''` 剔掉 |

---

## 六、建 Release + 传附件（本机没有 `gh` CLI，走 REST）

### 6.1 取令牌（复用已存凭据，不要新建、不要打印）

```powershell
$c = "protocol=https`nhost=github.com`n`n" | git credential fill 2>$null
$env:GH_TOKEN = (($c | Select-String -Pattern '^password=').Line -replace '^password=','')
```

凭据来源：Windows 凭据管理器 `LegacyGeneric:target=git:https://github.com`（`credential.helper=manager`），
本机实测权限 `admin: true`。

> **纪律**：任何输出里都不要出现令牌明文。只打印长度或前缀（`gho_...`）。

### 6.2 建 Release

```powershell
$h = @{ Authorization = "Bearer $env:GH_TOKEN"; Accept = "application/vnd.github+json"
        "X-GitHub-Api-Version" = "2022-11-28" }
$body = @{
  tag_name = "v<版本>"
  target_commitish = "<40 位 sha>"
  name = "<标题>"
  draft = $false
  body = "<正文>"
} | ConvertTo-Json -Depth 5

$rel = Invoke-RestMethod -Method Post `
  -Uri "https://api.github.com/repos/lixiongzhi1993/AstronomyResearchVessel/releases" `
  -Headers $h -ContentType "application/json" `
  -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

**Release 正文必须写清的四件事**（否则下载的人会误判）：

1. 二进制产出的**时间**，以及它**是否等于** tag 所指 commit（不等于就写明差几个提交）
2. 包签名身份是不是首次发布就用的那把（换了身份 ⇒ 覆盖安装必失败，需先卸载）
3. `versionCode` 是否随版本增长（不增长就无法覆盖升级）
4. 是否是从 unsigned 产物**补签**来的（字节只多签名块，未重编译）

### 6.3 传附件

```powershell
$uri = "https://uploads.github.com/repos/lixiongzhi1993/AstronomyResearchVessel/releases/$($rel.id)/assets?name=<文件名>"
Invoke-RestMethod -Method Post -Uri $uri -Headers $h `
  -ContentType "application/vnd.android.package-archive" `
  -InFile "<apk 绝对路径>" -TimeoutSec 3600
```

| 实测 | 值 |
| --- | --- |
| 254.65 MiB 上传耗时 | **约 524 s（8.7 分钟）** |
| 超时设置 | `-TimeoutSec 3600`，不要用默认值 |
| 被"后台化"时 | **不要立刻重传**，先用 6.4 查状态 |

### 6.4 复查（唯一可信的完成判据）

```powershell
(Invoke-RestMethod -Uri "https://api.github.com/repos/<owner>/<repo>/releases/<id>/assets" -Headers $h) |
  Select-Object id, name, @{n='MiB';e={[math]::Round($_.size/1MB,2)}}, state
```

| `state` | 含义 | 处理 |
| --- | --- | --- |
| `uploaded` | 完成 | 把下载地址给用户 |
| `starter` | 还在传 | 继续等，**不要重传**（重传会产生重复附件） |

---

## 七、收尾必须交代给用户的三件事

1. 推了哪些提交、远程哪个 ref、sha 是多少；
2. **工作区里那批未提交改动没有上传**（本轮实测 431 个），要上传得先落成提交；
3. 分支跟踪仍指向 `save/*`，所以以后推 GitHub 要显式写 refspec。

---

## 八、不要做

- ❌ 用裸 `git push` 然后声称"已推到 GitHub"（它推的是 `save` 本地备份）
- ❌ 用裸 `git push --force` 覆盖首次历史（必须 `--force-with-lease` 钉 sha）
- ❌ 远程已有真实提交时自己决定"覆盖"（必须问开发人员）
- ❌ 把 APK / AAB 提交进仓库（仓库限 100 MiB 硬拒不谈，`.gitignore` 也已禁止）
- ❌ 把 keystore、口令、令牌写进仓库、命令回显或文档
- ❌ 只凭 `apksigner verify --print-certs` 的 `-1` 退出码判定签名失败
- ❌ 上传 254 MB 附件时用默认超时，或把它被后台化当成失败重传
- ❌ 只看 `Invoke-RestMethod` 没报错就宣布上传完成（必须查 `state=uploaded`）
- ❌ 在 `.git` 里留下 `refs/tmp/*` 之类的临时引用

---

## 九、相关

- 参赛提交（仓库 + commit id，不收 APK）：`docs/knowledge-base/competition/vibelab-upload-guide.md`
- VibeLab 云端打包的工程要求：`docs/knowledge-base/competition/vibelab-submission.md`
- 大文件限制官方原文：<https://docs.github.com/en/repositories/working-with-files/managing-large-files/about-large-files-on-github>
- Deploy Key（私有仓库参赛必配）：<https://docs.github.com/zh/authentication/connecting-to-github-with-ssh/managing-deploy-keys>
