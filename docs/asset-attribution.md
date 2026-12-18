# 素材署名与许可清单（唯一汇总表）

> 建立：2026-12-11。覆盖范围：`app/src/main/assets/`、`app/src/main/res/` 里随包发布的素材，
> 以及 `tools/`、`docs/` 下**会随仓库对外分发**但不进 APK 的素材。
> 单件的加工细节、实测读数、踩坑仍在各自目录的 `SOURCE.md`；**本文件只回答两件事：
> 哪些素材必须声明、声明文本逐字是什么。**
>
> 两者冲突时以 `SOURCE.md` 为准，并回头修正本表 —— 不要让它分叉成第二套事实。

---

## 0. 怎么用这份文件

### 0.1 三种声明档位（判据不同，不要混）

| 档 | 含义 | 判定方式 |
| --- | --- | --- |
| **界面署名** | 用户能在应用内看到（关于页 / 制作名单 / 场景内致谢面板） | 发版前必须能在界面里点到 |
| **随包文本** | 只要求署名文本与该素材一起分发（仓库里的 `SOURCE.md` 即满足） | 拷走 `assets/` 目录不能丢 `SOURCE.md` |
| **仓库内分发** | 不随 APK 发布，但仓库对外公开（赛事要求公开 GitHub）即构成再分发 | 仓库里保留署名；删文件才能免除义务 |

> 开场版权面板的「资源引用鸣谢」用内置浏览器打开[随包离线页面](../app/src/main/assets/browser/credits.html)。
> 新增或修改随包素材时同步更新页面、下表及对应的来源台账。

### 0.2 本轮核对方式（可重跑）

```powershell
# ① 找出所有第三方来源声明文件（排除 build/ 中间产物）
Get-ChildItem -Recurse -Filter "SOURCE*.md" app\src\main, docs, tools |
  Where-Object { $_.FullName -notmatch "\\build\\" } | Select-Object -ExpandProperty FullName

# ② 只看"需要署名"的那几份
rg -n "CC BY|CC-BY|CC BY-SA" app/src/main/assets --glob "*SOURCE.md"

# ③ 包内是否真的带着这份素材（示例：振翅声与栖杆）
$adb = "E:\AndroidDev\sdk\platform-tools\adb.exe"
$apk = ((& $adb shell pm path com.spacetraveler) -replace "package:","").Trim()
& $adb pull $apk .tmp-shots\installed.apk
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead("$PWD\.tmp-shots\installed.apk")
$zip.Entries | Where-Object { $_.FullName -match "sfx_bird_wing_hum|props_perch" } |
  ForEach-Object { $_.FullName }
$zip.Dispose()
```

---

## 1. 必须声明的素材（总表）

### 1.1 随包发布（进 APK）

| # | 素材 | 包内路径 | 作者 / 来源 | 许可 | 档位 |
| --- | --- | --- | --- | --- | --- |
| A | 机械蜂鸟「Robotic Hummingbird V4 - Camera Eyes & Turbine」 | `assets/companion/hummingbird_robot_v1.glb` | **robotanimator**（<https://robotanimator.org/>）；骨架 / 动作基础 **Animal Animator** | **CC BY 4.0** | 界面署名 |
| B | 停歇横杆（同一件作品的拆分件） | `assets/companion/props_perch_v1.glb` | 同上（A） | **CC BY 4.0** | 界面署名（可与 A 合并成一条） |
| C | 天星花蜜花盆（同一件作品的拆分件） | `assets/companion/props_flower_v1.glb` | 同上（A） | **CC BY 4.0** | 界面署名（可与 A 合并成一条） |
| D | 生物蜂鸟回退件（v1 / v2 / v3，共 3 个文件仍在包内） | `assets/companion/hummingbird_aa_v{1,2,3}.glb` | **Animal Animator**（Sketchfab） | **CC BY 4.0** | 界面署名 |
| E | 振翅嗡嗡声 | `res/raw/sfx_bird_wing_hum.wav` | **Pooleside**，Freesound #101325 | **CC BY 4.0** | 界面署名 |
| F | 地球表面反照率 | `assets/earth/albedo_4096.png` | **Solar System Scope**（NASA Blue Marble 衍生） | **CC BY 4.0**（底图为 NASA，公有领域） | 界面署名 |
| G | 星系群表 Cosmicflows-4 | `assets/starmap/cosmicflows4-groups.tsv` | **R. B. Tully et al. 2023**，ApJ 944, 94；经 VizieR `J/ApJ/944/94` | **CC BY 4.0** | 界面署名 |
| H | 类星体示踪 Quaia | `assets/starmap/observable-tracers.bin` | **K. Storey-Fisher et al.**，arXiv:2306.17749；Zenodo `10.5281/zenodo.10403370` | **CC BY 4.0** | 界面署名 |
| I | 恒星表 HYG v4.1 | `assets/stars/star_catalog.bin` | **David Nash（astronexus）**；上游 Hipparcos / Yale BSC5 / Gliese | **CC BY-SA 4.0**（派生数据也须同许可） | 界面署名 |
| J | 深空星表 OpenNGC（+ Abell 星系团） | `assets/deepsky/deep_sky_catalog.bin` | **Mattia Verga** / OpenNGC；Abell 部分 **NASA/GSFC HEASARC**（Abell, Corwin & Olowin 1989） | **CC BY-SA 4.0**（OpenNGC 部分）；公有领域（Abell 部分） | 界面署名（SA 部分） |
| P | 地表传送出口台「Sci-Fi Platform / Teleporter Pad」 | `assets/portal/teleport_pad_v1.glb` | **DevPoly3D**（<https://sketchfab.com/DevPoly3D>） | **CC BY 4.0** | 界面署名 |
| Q | 开场音乐 Age of Wonder | `assets/opening/age_of_wonder.mp3` | Scott Buckley | CC BY 4.0 | 界面署名 |
| R | 地球唱片 | `assets/musicbox/` | 逐曲作者及来源见 §2.3 | CC0 / CC BY 4.0 | 界面逐曲署名 |
| S | 启动音乐 Wayfarer、The Miracle of Flight、Arcadia | `assets/opening/launch/` | Scott Buckley、Kevin MacLeod | CC BY 4.0 | 界面逐曲署名 |

### 1.2 只在仓库内分发（不进 APK，公开仓库仍需署名）

| # | 素材 | 仓库路径 | 作者 / 来源 | 许可 | 档位 |
| --- | --- | --- | --- | --- | --- |
| K | 银河全景**朝向参考图**（`bake_home_sky.py --reference` 用） | `tools/sky/reference/milkyway_equirect_2048.jpg` | 摄影 **Serge Brunier** / 发布 **ESO**（`eso0932a`） | **CC BY 4.0** | 仓库内分发 |
| L | 生物蜂鸟候选原件与派生件（`vinish_*`，未采用） | `tools/asset/candidates/vinish_{full,mid,final}.glb` | **vinish.dev** | **CC BY 4.0** | 仓库内分发 |
| M | Animal Animator 原始件（换装基准，供重新加工） | `tools/asset/candidates/aa_hummingbird/**` | **Animal Animator** | **CC BY 4.0** | 仓库内分发 |
| N | 机械蜂鸟原始道具场景（栖杆 + 花的拆分输入） | `tools/asset/candidates/robotic_hummingbird_v4/props_perch_flower_v1.glb` | **robotanimator** | **CC BY 4.0** | 仓库内分发 |
| O | CC BY 4.0 法律文本本地副本 | `tools/asset/candidates/robotic_hummingbird_v4/LICENSE-CC-BY-4.0.txt` | Creative Commons | CC BY 4.0 全文 | 仓库内分发（供离线核对） |

> **原样下载的 zip 不算再分发**：`docs/hummingbird-rigged-6-animations-open-bill.zip` 与
> `docs/robotic-hummingbird-v4-camera-eyes-turbine.zip` 被 `.gitignore` 第 183 行 `/docs/*.zip` 排除，
> 不进仓库。它们是**本地复现输入**，不要手动 `git add -f`。

---

## 2. 声明文本（逐条可复制）

### 2.1 应用内鸣谢正文（A–J、P、Q、S）

保留作者、许可链接和加工说明。地球唱片的逐曲信息另见 §2.3 的 R 项。

```text
—— 3D 素材 ——

Companion bird & props: "Robotic Hummingbird V4 - Camera Eyes & Turbine"
by robotanimator — https://robotanimator.org/
Licensed under CC BY 4.0 — https://creativecommons.org/licenses/by/4.0/
Modified: decimated, materials consolidated, retextured, rescaled;
perch and nectar flower split out as separate props.
Rig & animation base: Animal Animator — https://animalanimator.com/

Companion bird (fallback): "Hummingbird – Rigged, 6 Animations (Open Bill)"
by Animal Animator (Sketchfab), CC BY 4.0, decimated & repacked.

Teleport pad: "Sci-Fi Platform / Teleporter Pad–Unity & Unreal"
by DevPoly3D — https://sketchfab.com/DevPoly3D
https://sketchfab.com/3d-models/sci-fi-platform-teleporter-padunity-unreal-ec178b39b6da429ea8d5a26f0981be77
Licensed under CC BY 4.0 — https://creativecommons.org/licenses/by/4.0/
Modified: decimated (5,948 → 2,801 tris), normal map downsampled 2048² → 1024²,
rescaled to 1.0 m widest horizontal edge, base re-centred at y = 0.

—— 声音 ——

Wing hum sound: "hummer02b.wav" by Pooleside (Freesound #101325),
https://freesound.org/people/Pooleside/sounds/101325/
CC BY 4.0 — trimmed, pitch-shifted & looped.

—— 天文数据 ——

地球表面影像：Solar System Scope (solarsystemscope.com), CC BY 4.0
基于 NASA Visible Earth / Blue Marble（公有领域）

Cosmicflows-4: R. B. Tully et al. 2023, ApJ 944, 94 (DOI 10.3847/1538-4357/ac94d8),
via VizieR J/ApJ/944/94 (DOI 10.26093/cds/vizier.19440094), CC BY 4.0.
本仓库只保留 1PGC / Ngal / SGL / SGB / Dist / DMav / Vcmb 七列，未改动数值。

Quaia — the Gaia-unWISE Quasar Catalog (G < 20.0):
K. Storey-Fisher, D. W. Hogg, H.-W. Rix, A.-C. Eilers, G. Fabbian, M. Blanton, D. Alonso,
arXiv:2306.17749, DOI 10.5281/zenodo.10403370, CC BY 4.0.
本仓库只取 redshift_quaia / l / b 三列，另加一层明确标注的统计延续（非实测天体）。

Stellar catalog: HYG Database v4.1 (David Nash / astronexus,
https://github.com/astronexus/HYG-Database), CC BY-SA 4.0;
derived from Hipparcos (ESA), Yale Bright Star Catalogue (5th rev.) and Gliese catalogs.
Cropped to V ≤ 6.5 and re-encoded to a binary catalog;
the derived catalog data is released under CC BY-SA 4.0.

Deep-sky catalog: OpenNGC (Mattia Verga, https://github.com/mattiaverga/OpenNGC),
CC BY-SA 4.0 — filtered by type / magnitude / size and re-encoded to a binary catalog;
the derived catalog data is released under CC BY-SA 4.0.
Abell galaxy clusters: NASA/GSFC HEASARC — Abell, Corwin & Olowin 1989 (public domain).

'Age of Wonder' by Scott Buckley - released under CC-BY 4.0. www.scottbuckley.com.au
https://creativecommons.org/licenses/by/4.0/
https://www.scottbuckley.com.au/library/age-of-wonder/

'Wayfarer' by Scott Buckley - released under CC-BY 4.0. www.scottbuckley.com.au
https://www.scottbuckley.com.au/library/wayfarer/
'The Miracle of Flight' by Scott Buckley - released under CC-BY 4.0. www.scottbuckley.com.au
https://www.scottbuckley.com.au/library/the-miracle-of-flight/
"Arcadia" Kevin MacLeod (incompetech.com)
Licensed under Creative Commons: By Attribution 4.0 License https://creativecommons.org/licenses/by/4.0/
https://incompetech.com/music/royalty-free/index.html?isrc=USUAN1100326
```

### 2.2 只在仓库内分发时用的两条（K / L）

```text
Milky Way panorama (alignment reference only, not shipped):
ESO/S. Brunier — https://www.eso.org/public/images/eso0932a/ — CC BY 4.0

"Ruby Throated Hummingbird" by vinish.dev (https://vinish.dev/free-3d-models/),
CC BY 4.0, decimated (repository-only candidate, not shipped).
```

### 2.3 逐条出处（要查证时点这里）

| # | 明细文档 |
| --- | --- |
| A / B / C | [`assets/companion/SOURCE.md`](../app/src/main/assets/companion/SOURCE.md) §8、§9（§8.1 是原始署名文案） |
| D | [`assets/companion/SOURCE.md`](../app/src/main/assets/companion/SOURCE.md) §1 |
| E | [`assets/companion/SOURCE.md`](../app/src/main/assets/companion/SOURCE.md) §10 |
| F | [`assets/earth/SOURCE.md`](../app/src/main/assets/earth/SOURCE.md) |
| G / H | [`assets/starmap/SOURCE.md`](../app/src/main/assets/starmap/SOURCE.md) |
| I | [`docs/astronomy/SOURCE.md`](astronomy/SOURCE.md) |
| J | [`assets/deepsky/SOURCE.md`](../app/src/main/assets/deepsky/SOURCE.md) |
| K | [`tools/sky/reference/SOURCE.md`](../tools/sky/reference/SOURCE.md) |
| L / M / N / O | [`tools/asset/candidates/SOURCE.md`](../tools/asset/candidates/SOURCE.md)、[`robotic_hummingbird_v4/SOURCE.md`](../tools/asset/candidates/robotic_hummingbird_v4/SOURCE.md) |
| P | [`assets/portal/SOURCE.md`](../app/src/main/assets/portal/SOURCE.md)（"地表传送出口台"一节） |
| Q | [开场音乐原始台账](musics/SOURCE.md)，构建时原样随游戏打包 |
| R | [地球唱片逐曲出处](../app/src/main/assets/musicbox/SOURCE.md) |
| S | [启动音乐逐曲出处](musics/SOURCE.md)，原版 MP3，播放器在揭幕后淡出 |

---

## 3. 无需署名，但要记录（CC0 / 公有领域）

**没有署名义务 ≠ 不用记**：发版审计时要能回答"这张贴图哪来的"。
下列素材**不需要出现在界面**，删掉任何一条都不违反许可。

| 素材 | 包内 / 仓库路径 | 来源 | 许可 |
| --- | --- | --- | --- |
| 地表细节贴图（Ground103） | `assets/ground/detail_{albedo,normal}_512.png` | ambientCG，Lennart Demes | **CC0 1.0** |
| 新手教程骨骼右手 | [手模来源及加工](../app/src/main/assets/tutorial/SOURCE.md) · `assets/tutorial/hand.glb` | Godot XR Tools，DigitalN8m4r3（Miodrag Sejic） | **CC0 1.0**，随包 hand-CC0.txt |
| 水晶钢琴 | `assets/props/instruments/piano_crystal_v1.glb` | Grab3D（随包 `LICENSE.txt`） | **CC0 1.0** |
| 水晶琵琶 | `assets/props/instruments/pipa_crystal_v1.glb` | Mint（页面声明） | **CC0 1.0** |
| 水晶校铃 | `assets/props/bell/handbell_crystal_v1.glb` | Mint「Brass School Hand Bell」 | **CC0 1.0** |
| Robot Bird 候选件（未采用） | `tools/asset/candidates/kernelcad_robot_bird/robot-bird.glb` | kernelCAD | **CC0 / Public Domain** |
| 高程瓦片（全球 z ≤ 4 档） | `assets/earth/height_2048.png` 的输入 | AWS Open Data `elevation-tiles-prod`（Mapzen / joerd） | **公有领域**：ETOPO1（NOAA）、SRTM（NASA/NGA）、GMTED2010（USGS） |
| Abell 星系团表 | `assets/deepsky/deep_sky_catalog.bin` 的一部分 | NASA/GSFC HEASARC | **公有领域** |
| Planck 2013 微波背景图 | `assets/starmap/cmb-planck2013.jpg` | ESA / Planck Collaboration，NASA Planck Science Center 策展 | **公有领域** |
| 母星系全景 / 星云层 / 深空图集 / 星系模型 | `assets/stars/home_galaxy_equirect_*.jpg`、`nebula_home_equirect_1024.png`、`assets/deepsky/deep_sky_atlas.bin` | 本项目自研渲染（生成器即源码） | 项目自有 |
| 飞船 / 座舱 / 平板壳体 / 望远镜 / 传送门门框 / 飞行器 / 角色 / 星图桌 | `assets/{starship,cockpit,tablet,telescope,portal,vehicle,character,starmap}/*.glb` | 项目自建或 Tripo3D 生成（付费额度，按 Tripo 服务条款用于本项目） | 项目自有 / Tripo 条款。**例外**：`portal/teleport_pad_v1.glb` 是第三方 CC BY 4.0，见 §1.1 P |
| 鸟鸣五条 / 起飞降落等飞行音效 | `res/raw/sfx_bird_chirp_*.wav`（合成）、`res/raw/sfx_*.ogg`（开发人员提供） | `tools/asset/make_companion_sounds.py` 程序化合成；其余为开发人员提供 | 项目自有 |
| 多媒体测试片源（自建三条） | `assets/media/sample_{2d,tb,360}.mp4` | ffmpeg `testsrc2` / Pillow 逐帧绘制 | 项目自有 |

> 高程瓦片的**边界**：`TERRARIUM_ZOOM` 一旦调到 10 以上，会混进 CC BY 与「All rights reserved」
> 的国家级 LiDAR（见 [`assets/earth/SOURCE.md`](../app/src/main/assets/earth/SOURCE.md)）。
> 改这个常量等于改许可结论，不是改画质。

---

## 4. 代码依赖与算法移植

代码类义务**不要求界面署名**，但要求许可文本可查、且不得声称是原创。

| 依赖 / 移植 | 位置 | 许可 | 义务 |
| --- | --- | --- | --- |
| FastNoiseLite（Jordan Peck） | `app/src/main/java/com/spacetraveler/math/vendor/` | **MIT**（`vendor/SOURCE.md` 明写） | 保留版权与许可文本 |
| opengl_sky（Silvio Henrique Ferreira, 2019） | `surface/AtmosphericSky.kt`（公式移植） | **MIT**（`surface/SOURCE-atmospheric-sky.md` 明写） | 保留版权与许可文本 |
| three.js r160 | `tools/model-viewer/vendor/`（开发工具，不进 APK） | **MIT**（`vendor/SOURCE.md` 明写） | 仓库内保留 `LICENSE-three.txt` |
| smbj 0.15.0 | `gradle/libs.versions.toml` | **Apache-2.0**（版本目录注释里写明选它而非 LGPL 的 jcifs-ng 就是这个原因） | 保留 NOTICE / 许可 |
| GeckoView 136 | 同上 | **MPL-2.0**（Mozilla 官方发布口径，**本仓库未存许可原文**） | 保留许可；**未修改其源码**，无公开修改件义务 |
| AndroidX / Jetpack Compose | 同上 | **Apache-2.0**（上游标准口径，**本仓库未逐条核对**） | 保留 NOTICE / 许可 |
| PICO Spatial SDK | `com.pico.spatial:*` | PICO 平台条款 | 仅在 PICO 平台运行的产品内使用 |
| Cinzel / Orbitron 字体 | `tools/tripo3d/fonts/*.ttf`（**只离线烘贴图，不进 APK**） | **SIL OFL 1.1**（`fonts/SOURCE.md` 明写） | 只分发渲染位图、不分发字体文件 ⇒ 不触发字体再分发条款 |

---

## 5. 使用受限（不要求署名，但**不能外提**）

| 素材 | 包内路径 | 限制 |
| --- | --- | --- |
| PICO 官方示例视频截段（VR180 立体 / 单眼 / 平面 3D） | `assets/media/sample_180_sbs.mp4`、`sample_180_mono.mp4`、`sample_flat_sbs.mp4` | **仅限在 PICO 平台运行的产品内使用**；不得拿去其它平台或单独二次分发 |

判据：`.cursor/rules/asset-sourcing.mdc` §2「PICO 官方示例与模板中的素材」。
这三段只用于截图取证与投影判读，不是产品内容；真要发布到别的平台，先换成自建片源。

---

## 6. 核对记录

2026-12-16 已将随包素材署名、Quaia 论文信息、派生星表许可范围及振翅声加工说明放入鸣谢页。
仓库内的 L / M / N 候选件继续保留相应的来源台账。

---

## 7. 维护规则

1. **新增第三方素材 = 同时改三处**：素材目录的 `SOURCE.md`、本文件 §1/§2、界面关于页文案。
   只改 `SOURCE.md` 不算完成（本表会过期，而它是发版审计的入口）。
2. **判据是"删掉这个提示，用户还能不能知道是谁做的"**：CC0 / 公有领域不需要 → 进 §3；
   CC BY / CC BY-SA 需要 → 必须进 §1 与 §2。
3. **不许把"官方文档写了"当成"已经署名"**：必须能在界面里点到，或能在仓库里 `rg` 到。
4. 改了 §1 的任何一行，同步 §2 的文本块与 §2.3 的出处表，别让三处说法不一致。
5. 本文件是**文档**（`.md`），不触发 `docs/index/files.md` 的记账规则（那张表只管 `app/src` 下的 `.kt`）。

---

## 8. 变更记录

| 日期 | 改了什么 |
| --- | --- |
| 2026-12-17 | 补充三首启动音乐的原始发布页与署名。 |
| 2026-12-11 | 建立本表。回填本轮新增：机械蜂鸟改为 `hummingbird_robot_v1.glb`（A）、栖杆与花拆分为独立道具（B / C）、振翅声换成 CC BY 4.0 实测录音加工件（E）；同时把此前散在四处 `SOURCE.md` 的 CC BY / CC BY-SA 义务（D、F、G、H、I、J）与仓库内分发件（K–O）汇总到一张表。 |
