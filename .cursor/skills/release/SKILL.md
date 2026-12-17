---
name: release
description: 为天文科考船或 PICO Unity 打 Release 包、复验正式 APK 并在独立模拟器上执行全功能回归。用户要求打正式包、重新编译 Release、用 Debug 交付或验收发布包时使用。
---

# Release 打包与模拟器全功能回归

读取并执行[仓库共用的 Release 技能](../../../.agents/skills/release/SKILL.md)。引用的 references、scripts 和 $skillDir 均以该共用技能目录为准。特殊情况下可以使用 Debug 包交付。每次生成最终候选包后都要在该包上执行模拟器全功能回归，单列辅助包证据。
