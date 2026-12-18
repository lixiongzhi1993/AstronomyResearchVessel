# 修改报告：项目统一更名为 AstronomyResearchVessel

- 日期：2026-12-18
- 触发：用户要求
- 影响面：需求 · 设计（词汇表口径） · 应用名 / 工程名 / 文档 / 发布仓库与 Vibe Lab 资料

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 项目名称 | Astronomy Research Vessel-天文科考船 / 天文科考船 / Astronomy Research Vessel | AstronomyResearchVessel | 用户 2026-12-18 指令：项目名称改为 AstronomyResearchVessel，名称都用 AstronomyResearchVessel |
| 2 | Android 应用名 | values：天文科考船；values-en：Astronomy Research Vessel | 均为 AstronomyResearchVessel | 同上 |
| 3 | Gradle 工程名 | SpaceTraveler | AstronomyResearchVessel | 同上 |
| 4 | GitHub 仓库 | lixiongzhi1993/SpaceTraveler | lixiongzhi1993/AstronomyResearchVessel | 同上 |
| 5 | Vibe Lab 作品名 | 天文科考船 | AstronomyResearchVessel | 同上 |
| 6 | Release 产物名 | SpaceTraveler-v0.8.3-arm64-v8a.apk | AstronomyResearchVessel-v0.8.3-arm64-v8a.apk | 同上 |

## 2. 保持不变

- Android `applicationId` / `namespace` 仍是 `com.spacetraveler`，避免破坏设备授权与 PICO 商店绑定。
- 本地工作目录仍为 `E:\pico\SpaceTraveler`，兼容既有脚本与路径。
- 日志标签与历史记录中的 `SpaceTraveler` 按实际值保留。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/glossary.md` | 项目正式名称统一为 `AstronomyResearchVessel`，旧称移入历史说明 |
| `README.md` | 标题改为 `AstronomyResearchVessel` |
| `app/src/main/assets/help/index.html` | 操作手册标题与品牌改为 `AstronomyResearchVessel` |
| `app/src/main/assets/browser/credits.html` | 鸣谢页标题与名称为 `AstronomyResearchVessel` |
| `.cursor/skills/github-submission/SKILL.md`、`.agents/skills/github-submission/SKILL.md` | 仓库地址改为 `AstronomyResearchVessel` |
| `tools/vibelab/prepare.py` | 仓库 URL 校验改为新地址 |
| `docs/vibelab/**`（本地送审资料，不随源码推送） | 作品名、版本 0.8.3、版本说明、仓库地址同步更新 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:assembleRelease` + `apksigner verify` + `aapt2 dump badging` | 新包 `versionName=0.8.3`、`application-label=AstronomyResearchVessel`、签名与对齐通过 | 未验证（构建期检查，非运行验证） |
| `python -X utf8 tools/index/build_index.py --check` | 通过 | — |
| `python -X utf8 tools/vibelab/prepare.py` | 10 个素材校验通过 | — |

## 5. 未决问题

无。交付前仍需按 Release 流程完成模拟器 / 真机回归与 Vibe Lab 页面复核。
