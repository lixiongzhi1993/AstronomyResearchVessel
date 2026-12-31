# Windows 应用实验资源

本目录随 v1.0.4（16）诊断构建分发。下载与离线安装共用 [WindowsPrograms.kt](../../java/com/spacetraveler/windows/WindowsPrograms.kt) 的整包和程序双重校验。程序的原始 ZIP 及其文字说明完整保留。解释器的完整许可在 [NOTICE.txt](NOTICE.txt)。

| 资源 | 来源和许可 | 内容 |
| --- | --- | --- |
| `runner.js` | [RetroTick](https://github.com/lqs/retrotick/tree/41d35ce0a30252c7608f996358b6c81e513c9349)，CC0 1.0 | 从源码选取 x86 解释器、Win32、GDI 和窗口视图，加入生命周期、输入、尺寸与本地文件适配。未打入上游示例程序。 |
| 运行时依赖 | [Preact](https://github.com/preactjs/preact) 10.29.1、[clsx](https://github.com/lukeed/clsx) 2.1.1、[fflate](https://github.com/101arrowz/fflate) 0.8.2，均为 MIT | 各自的版权及许可全文与解释器一起保留。 |
| `Excalibur-3-XX-10.zip` | [Dave Bernazzani 发布的 Excalibur 3.XX-10](https://github.com/wavemotion-dave/Excalibur/releases/tag/3.XX-10)，MIT | 整包包含原版 LICENSE。商城仅将 `Excalibur-3-XX-10/Excal32.exe` 安装为程序。 |
| `mpad30LE.zip` | [Alexander Davidson 发布的 Metapad 3.0 LE](https://liquidninja.com/metapad/download.html)，freeware | 原版 `metapad.txt` 允许再分发未修改的 ZIP。保留 `filters.zip`、说明和原程序，商城从原包安装 `metapad.exe`。 |

[复建方式和交互测试](../../../../../tools/windows-runtime/README.md) · [依赖锁定](../../../../../tools/windows-runtime/package-lock.json) · [资源署名总表](../../../../../docs/asset-attribution.md)

| 文件 | SHA-256 |
| --- | --- |
| RetroTick 源码 ZIP | `699c09b09c487d49ae92005e01e102031f776fbf088146a719807b9d1b37782a` |
| Excalibur 原包 | `101ed3d944d57059797088366d9e8bdda4b85e95e0cdab71955efa68c67d7f90` |
| Excal32.exe | `df24750d7dd5d591652781fe00240eadf6afd17cb8ca8f12bda6efa5d76d527b` |
| Metapad 原包 | `9eb97d495ffd017472b1d640fb7f1b79625ac10c7b89a90f5c4778908a013683` |
| metapad.exe | `79c9102c4bb1e082fc1e8572454950bac6b60d90244aefdd967e1eeb09225490` |
