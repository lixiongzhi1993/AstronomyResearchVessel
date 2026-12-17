---
name: vibelab-submission
description: 用户要求提交 Vibe Lab、更新天文科考船参赛材料、回读网页送审稿或查询审核时使用。以 docs/vibelab/SendVibeLab.md 为发布输入，支持已有作品的资料更新和版本更新。
---

# Astronomy Research Vessel-天文科考船 · Vibe Lab

## 先判断用户要做什么

- **提交或修改材料**。先读 [SendVibeLab.md](../../../docs/vibelab/SendVibeLab.md)。唯一 YAML 块是用户维护的提交内容，按其中的文字、分段、字段、图片顺序、视频与封面配对提交。下方说明和历史记录不参与生成。不要再从旧草稿、artifacts 或示例回填，不重写文案，不重复索要文件已有信息。只问缺失、冲突或确实需要本人处理的事项。
- **回读或用户已经网页送审**。只执行下文的只读核对。不得重复 add、commit、push。用户明确要同步回文件才更新 YAML，先检查本地未提交的新编辑，有冲突时保留两份供核对。
- **仅查询状态**。用 state 查看对应 App ID 和版本 ID。无需打包、上传或创建草稿。

先从本机插件目录 %USERPROFILE%/.cursor/plugins/local/pico-general-agentic-tools/skills 读取 release-to-vibelab/SKILL.md、pico-auth-cli/SKILL.md、pico-release-cli/SKILL.md 和对应阶段 references，尤其注意敏感输出、素材和构建要求。备用目录为 %USERPROFILE%/.pico-cli/cache/PICO-Intelligent-Plugins/pico-general-agentic-tools/skills。平台规则和 CLI 版本可能更新。

## 环境与登录

在 PowerShell 进程内将用户目录的 .pico/bin 和 %APPDATA%/npm 加入 PATH，执行 pico-cli tool list --format json，确认 pico-auth 和 pico-release ready。下文的 release 指列表返回的区域命令，本次 CN 为 pico-release-cli-cn.cmd。用 pico-cli auth status --format json 检查授权。未登录且无待授权请求才用 pico-cli auth login --no-wait --format json，把 verification_uri 私下交给用户。网页确认后执行 pico-cli auth login --resume-pending --format json，单查 status 不会完成授权。不要强制重登。

CLI 的 JSON 先在内存解析，只展示必要字段。不要输出登录凭据、完整 Deploy Key、签名素材链接、环境及密钥文件。联系邮箱仅在用户指定的材料和发布配置内使用。发布目录、审核快照和 CLI 状态放在 Git 仓库外，勿把材料或邮箱自动提交到源码库。

## 只读核对与网页回读

1. 从文件取 app.id，执行 release --json state <app_id>。本次作品为 7720199769758384137。对照 data.editing_version.version_id 与 data.versions.versions[] 的 version_id、submitted_at、commit_sha、is_online，检查 data.detail.latest_activity 与 next_action。只按匹配的版本取值。不同对象的 status 数字含义可能不同。已上线资料更新按需查 --pending。
2. 在仓库外全新空目录执行 release --json init --from-app <app_id>。只下载配置，不修改云端。比对导出的 app.id 和 .vibelab/state.json 的版本 ID。若平台已切换编辑版本，不能把当前稿当成历史送审稿。首次网页送审的版本 ID 为 7720199769758400521，后续不要写死此 ID。
3. 文案取对应语言的 assets，结合 features_and_release_config 和导出 YAML 核对。state 的 tech_stack 曾为空，导出为 android_spatial。功能数字 [2,3,6,8] 在本次导出为手势、眼动、混合现实、手柄，按当次导出解析。导出可能缺 commit_sha，取对应版本的完整提交号并核实 GitHub。平台 version_code 不等同 Android versionCode。
4. 用导出素材去除 uri: 前缀后的标识匹配原发布目录 .vibelab/state.json 的 assets，再由原 vibelab.yaml 找实际上传文件。图标、海报、详情图逐项核对；视频 file 对 video_url，cover 对 image_src。依据标识对应关系还原网页顺序，再与 docs/vibelab 下文件比对 SHA-256。不能匹配时明确指出缺哪份材料，保留原文件，不凭文件名猜测。不要把远程临时地址写入文档。首次发布工作区在 E:/pico/SpaceTraveler-Publish-081，其 YAML 早于网页修改，仅供素材溯源。
5. 开发者在网页修改后以最终送审稿为回读依据。保留用户的标点、空行和字段，不把同一版本早期的 CLI 草稿当最终稿。同步后运行下文的离线校验。

## 由 Markdown 准备发布

在仓库根运行 [prepare.py](../../../tools/vibelab/prepare.py)，使用 Python 3.10+、PyYAML 和 Pillow。先验证，再为本次提交指定仓库外全新目录。无 --output 只检查本地文件。

```powershell
python -X utf8 tools/vibelab/prepare.py
$publish = Join-Path (Split-Path -Parent $PWD.Path) ("SpaceTraveler-Publish-" + (Get-Date -Format yyyyMMdd-HHmmss))
python -X utf8 tools/vibelab/prepare.py --output $publish
```

- 脚本将相对路径解析为 docs/vibelab 下的文件，复制到新目录 assets 并写 vibelab.yaml。拒绝覆盖已有目录。失败时先修输入，不要用旧配置继续。预检版本号、仓库、提交号、用户编辑过的字段和素材，输出简短差异。检查与云端已有草稿的冲突，避免抹掉网页改动。仅改资料时沿用已上线代码和版本，按平台决定 info_update 或 version_update，勿擅自更新 SHA。
- 教育版使用 arv-icon.jpg、arv-poster.png 和一段 30 秒宣传片及其封面。以 SendVibeLab.md 的实际列表为准。旧版素材与首次送审稿已归档到 artifacts/VibeLab/archive-before-arv，仅供回查。保留宣传片说明，不读取或抽帧分析视频内容。不要上传字幕、音轨、ZIP、总览或原始工程。新增素材按官方格式检查。
- 若源代码有更新，核对版本号与 APK、私有仓库及完整远端 SHA。本地分支跟踪 save，GitHub 为 origin/main。只有用户授权提交源码时执行 github-submission。Vibe Lab 用 GitHub 源码云构建，GitHub Release 附件不是云端输入。

## 构建和发布经验

- 0.8.1 已迁移 Gradle 8.13、AGP 8.13.2，默认仅 :app 参与构建。先检查当前提交，无须重复迁移。发布源码必须含可执行 gradlew、wrapper、开场音乐、天文资料与署名、app/src/main/assets/editor-asset.bundle 及同名 .scenes.json。ladder-asset.bundle 仅供 debug。检查完整资料库摘要与 sha256.txt 一致。
- 只有空间资源改变或产物缺失才需重打包。本机 CLI 找不到已安装的 Editor 时，先在当前进程设置 $env:PICO_HOME="$HOME/.pico" 并运行 pico-cli editor doctor --format json。已验证 6.2.7，避免反复下载。仓库根执行 pico-cli editor pack --editor-version 6.2.7 --project editor-asset/src/main/res3d/probe/probe.spatialproject --target-app-root . --bundle-name editor-asset，再运行 python -X utf8 tools/asset/verify_bundle.py。provenance 保留在 assets 外，编辑器自动改动的视口、缓存等不随发布提交。
- 新代码发布从选定 Git 树干净副本验证，使用 ANDROID_HOME，不依赖 local.properties、私钥、Editor 或 Python 构建任务。运行 gradlew.bat assembleRelease :app:testDebugUnitTest，检查唯一 release APK、包名、ABI、版本及官方 Check-VibeLabSubmission.py、Check-VibeLabSourcePaths.py。用 pico-cli app bundle verify <apk> --expected-bundle assets/editor-asset.bundle 确认未压缩。离线缓存成功不能证明云端依赖可用。
- 先执行 release --json state <app_id>。若提交中、审核中或锁定，停止写操作并报告状态。继续既有版本时核实版本 ID 和草稿归属。按官方流程在发布目录执行 release --json add 做校验，保留文件中已有 App ID，禁止重复创建作品。仅在更正输入、需要重新验证或恢复只读密钥时用同一 ID 复验。首次创建才要求 created_draft=true。状态不明先对账。
- 私有仓库用 gh api --paginate --slurp 读取所有 Deploy Key，在内存比较 SSH 公钥 SHA-256 指纹。匹配时复用，只有确认缺失才按官方流程新增只读密钥并复核。列表失败不能视为无密钥。只报告指纹与 read_only 状态，绝不授写权限。提交前核对本地配置、CLI 状态和云端 ID 一致。
- release --json commit 仅保存云草稿。不要自动 commit --yes。回读文案、素材数量和配对、功能、版本、SHA。把平台返回的 preview_url 原样交给用户，网页协议由本人完成。用户只需草稿时到此为止。
- 若用户已从网页送审，转只读核对。否则仅在用户确认协议并明确送审后，再查 state 核对同一可编辑版本未锁定，才执行 release --json push。超时或结果不明先查 state，勿重复推送。用户要求等待才用 --watch。分别报告草稿、已送审、构建结果、审核结果。只有平台明确证实 checkout 或构建成功才报告云端已拉取。
