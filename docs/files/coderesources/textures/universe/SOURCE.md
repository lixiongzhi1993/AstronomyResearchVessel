# universe/body_disc_static.bin — 天体圆面图集的静态槽

| 项 | 值 |
| --- | --- |
| 文件 | `body_disc_static.bin`（1 835 018 字节，1792×256，ARGB） |
| 来源 | **本项目自建**。离线运行产品同一份代码 `computeStaticDiscSlotPixels()` 得到，无第三方素材 |
| 许可证 | 不涉及第三方（纯程序化生成，归属本项目） |
| 生成日 | 2026-12-06 |
| 生成者 | `app/src/test/java/com/spacetraveler/universe/BodyDiscStaticBakeTest.kt` |
| 校验者 | `app/src/test/java/com/spacetraveler/universe/BodyDiscStaticAssetTest.kt` |
| 格式 | `BodyDiscAtlasFile`（magic `BDSC`，版本 1，裸 ARGB 小端） |

## 这是什么

实体圆面图集（`BODY_DISC_ATLAS_WIDTH_PX × BODY_DISC_TEXTURE_SIZE_PX` = 1792×256，7 个槽）里
**除地球槽以外**的 6 个槽的像素：通用 / 气巨 / 冰巨 / 荒漠 / 冰质 / 月面。
它们的内容只由预设色板与固定种子决定，与皮肤、观察者、云量都无关。

地球槽在文件里**必须是全 0**：它依赖皮肤与观察者，运行时才由
`fillEarthDiscSlot` 填。资产里带上一份旧半球会让下一次重烘把旧的半球当成静态来源。

## 为什么做成资产

这一段原来是**进程内第一次取用时于主线程逐像素烘**的：

| 环境 | `圆面图集: 建图耗时 静态槽=` |
| --- | --- |
| 模拟器 | **117 ms**（看着没事） |
| **真机（PICO Space Pro / OS 6.3.0，冷进程）** | **6404 ms** |

6.4 s 的主线程阻塞让真机**首次进 Stage 必 ANR**；而真机上应用一旦失焦就变 `adj 149` 后台，
后台 ANR 走 `am_kill … bg anr` **静默杀**，用户连「等待」都点不到。
详见 [BUG-0049](../../../bugs/BUG-0049-anr-startup-porthole-world-creation.md) §4.6（第 21 次复现）。

改成资产后运行时只做一次 `arraycopy`（1.75 MB，毫秒级）。

## 重新生成

**改了圆面配方就必须重烘**：`fillGenericDiscSlot` / `fillPlanetDiscSlot` / 色板 /
`DISC_AA_BAND_SHARE` / 槽数 `BODY_DISC_SLOT_COUNT` 任何一处变了，本文件都要重跑。
忘了重烘不会静默通过 —— `BodyDiscStaticAssetTest` 会逐位比对并报出第一个不同的像素坐标。

```powershell
$env:BODY_DISC_BAKE_DIR="C:/pico/SpaceTraveler/app/src/main/assets/universe"
.\gradlew.bat :app:testDebugUnitTest --tests "*BodyDiscStaticBakeTest*"
Remove-Item Env:\BODY_DISC_BAKE_DIR     # 别留在环境里，否则每次全量单测都会重写资产
```

跑完看两行输出：

- `DISC-ATLAS: 已写出 …（1792×256，1835018 字节，JVM 烘 …ms）`
- `DISC-ATLAS: 槽位摘要 GENERIC=69% EARTH=0% GAS_GIANT=69% …`
  —— **EARTH 必须是 0%**，其余槽应在 65–70% 一带（圆面半径占槽的 38.5%）。

## 体积

裸 ARGB 1.75 MB；`assets/` 参与 APK 的 zip deflate，实际进包约 0.3–0.5 MB。
不用自定义压缩的理由见 `BodyDiscAtlasFile` 的文件头注释。
