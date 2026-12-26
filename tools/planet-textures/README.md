# 4K 天体色彩贴图

独立离线生成工具。v1 保持旧档配方。v2 复用项目编译后的 Kotlin 取色器和星表规则。

## 按天体路径生成 v2 高清包

在项目根目录运行。JDK 21 和项目已有 Gradle 包即可，示例取 `chart:group/100169/g0/s0` 的第 0 个轨道槽位。第三个参数为本地输出根目录。

```powershell
.\gradlew.bat :app:compileDebugKotlin
$homeDir = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $HOME '.gradle' }
$lib = Get-Item "$homeDir/wrapper/dists/gradle-8.13-bin/*/*/lib/kotlin-stdlib-2.0.21.jar" | Select-Object -First 1
java "-Dfile.encoding=UTF-8" -Xmx1024m -cp "app/build/tmp/kotlin-classes/debug;$($lib.FullName)" tools/planet-textures/BuildSurfacePack.java chart:group/100169/g0/s0 0 artifacts/surface-v2
```

该路径固定输出 L2，种子 `-7416724046547406636`。工具只接受系统 ID、零基轨道槽和输出根目录，拒绝覆盖现有目录，也不会给太阳系重画。使用体固坐标直接计算 4096×2048 全球图和 4096×4096 球冠，JPEG 质量 96。球冠中心为 0° 经度、0° 纬度，半宽 52°。高清包最后写入 `manifest.json`，其中记录版本、完整路径、分型、十进制种子与体积。重烘时选新的输出根目录。

运行时仍在应用私有 `files/planet-v1/` 下索引。v2 的目录名为完整外观种子，v1 的目录名仍为原天体键。v1 自定义内容优先。v2 须通过实际分辨率、半径、身份、分型和种子校验，不附带环。烘焙不写入 APK、不自动部署到设备。详见[分配与兼容约定](../../docs/design/smooth-landing-appearance.md#行星外观-v2)。

## 程序天体存档 v1

每颗程序天体只保存两项，例如 `{"seed":"2","volume_m3":1.08e21}`。seed 是有符号 64 位整数，十进制字符串可保留全部位。体积单位为立方米，按球体体积推导半径。相同 seed 始终指向同一个球面颜色函数，尺寸只影响比例。不同物理天体如需独立外观，请分配不同 seed。

在仓库根目录运行以下两条指令，第二条只读取第一条写出的两字段存档。压缩包内运行时可直接使用随包的 tools/planet-textures 目录。

```powershell
python tools/planet-textures/bake.py planet ocean.png --seed 2 --volume-m3 1.08e21
python tools/planet-textures/bake.py ocean.planet.json restored.png
```

只需保存 *.planet.json。普通 *.json 是烘焙信息，*.disc.png 是预览。默认视角为经纬度 0°，默认半宽 52°。切换视角后截取同一星球的另一片区域，若要求像素相同需采用相同视角、分辨率和生成环境。rocky 为旧入口别名，未提供体积时使用 1 m³ 占位，旧示例 721619 保留岩质外观。真实影像模式仍需要原图。

六类样本为冰裂纹 1、海陆 2、岩层 3、风积沙丘 5、气态条带 13、熔岩 19。种子经 64 位混合后选择类型，再生成噪声、纹理与颜色。未使用时间、全局随机序列或分块次序。132 个种子的 32² 抽样未发现重复，不能据此保证所有可能种子在任意局部裁图都不同。

生成规则由整套工具统一管理。保留 v1 的算法、类型顺序、调色板和随机序列以便读取旧档。基准环境为 NumPy 2.5.1、SciPy 1.18.1、OpenCV 5.0.0，跨库版本或硬件的位级一致性需重跑参考测试。test_bake.py 包含六类样本的固定像素摘要，用于发现版本变化。

## 复现

在仓库根目录执行。使用 Python 3、NumPy、OpenCV、SciPy 和 tifffile。只做虚构行星时无需下载任何影像。

```powershell
python -m pip install numpy opencv-python scipy tifffile
python tools/planet-textures/test_bake.py
python tools/planet-textures/bake.py rocky .tmp-planet-4k/rocky.png --lat 23 --lon 10 --seed 721619 --credit "SpaceTraveler procedural rock"
python tools/planet-textures/bake.py .tmp-earth-src/earth.jpg .tmp-planet-4k/earth.png --lat 23 --lon 10 --credit "NASA Earth Observatory, Blue Marble Next Generation, July 2004, Reto Stockli. https://science.nasa.gov/earth/earth-observatory/blue-marble-next-generation/base-map/"
python tools/planet-textures/bake.py .tmp-earth-src/mars.tif .tmp-planet-4k/mars.png --lat -12 --lon -70 --credit "USGS Astrogeology Science Center, Mars Viking Global Color Mosaic 925m, PDS. https://astrogeology.usgs.gov/search/map/mars_viking_global_color_mosaic_925m"
python tools/planet-textures/compare.py .tmp-planet-4k/earth.png .tmp-earth-src/earth.jpg
python tools/planet-textures/compare.py .tmp-planet-4k/mars.png .tmp-earth-src/mars.tif
```

## 数据与署名

将以下两份原图分别保存为仓库下 .tmp-earth-src/earth.jpg 和 .tmp-earth-src/mars.tif。样图包只含投影结果。两份原图均按北向上、东经为正、中央经线 0° 的全球等距圆柱图读取。TIFF 需要支持内存映射的无压缩 RGB8。火星全图解码需预留约 2 GiB 内存。

- 地球来自 [NASA Earth Observatory，Blue Marble Next Generation，Reto Stöckli](https://science.nasa.gov/earth/earth-observatory/blue-marble-next-generation/base-map/)，采用 2004 年 7 月的[无地形阴影版 JPEG](https://assets.science.nasa.gov/content/dam/science/esd/eo/images/bmng/bmng-base/july/world.200407.3x21600x10800.jpg)，21600×10800。SHA256 为 dea8b4dc8a4f93f5f8bce0c8c85a508a178e7901e9ed8e6bf86e6ce7ef6d61e2。
- 火星来自 [USGS Astrogeology Science Center，Mars Viking Global Color Mosaic 925m，PDS](https://astrogeology.usgs.gov/search/map/mars_viking_global_color_mosaic_925m)，[GeoTIFF](https://planetarymaps.usgs.gov/mosaic/Mars_Viking_ClrMosaic_global_925m.tif) 为 23059×11530。SHA256 为 5b3c6bea36cec0ec65b9ce5927db6b1c555c5fae60a227c774f9fcaecdf5bb33。保留原始拼接色彩，可能残留影像亮度差异。
- rocky 为原创种子纹理。以球面单位方向查询三维周期噪声，用坐标扭曲、十层频率、脊线和矿物色带生成颜色。同一颗星的不同落点使用相同 seed，避免按图块重新随机。

## 采样约定

主 PNG 是 4096×4096 RGB8 方位等距投影，中心和半宽见同名 JSON。北在上，东在右。图心到任一边中点为 52°，四角延伸至约 73.54°。用于天体视直径 90° 的居中视角时，实际可见范围由图心延伸 45°。这张图不能平铺，也不能直接当整球经纬图使用。转到另一侧需换中心重烘。disc.png 是 1024² 透视检查图，不含实时光照、大气、云或几何位移。

设 n 为锚点方向，e、t 分别为当地正东与正北，p 为球面方向。用 θ = acos(clamp(dot(n,p),−1,1)) 求角距。贴图坐标为 (0.5,0.5) + normalize((p·e,−p·t)) × θ/(2β)，β 是 52° 转弧度，中心直接取 (0.5,0.5)。程序与项目 BodySkinAtlas 的坐标轴一致。

## 2026-12-14 样图验证

| 贴图 | 纬度、经度 | 生成核心耗时 | 512×256 全球图误差 | 4K 球冠误差 |
| --- | --- | ---: | ---: | ---: |
| 地球 | 23°, 10° | 4.90 s | 6.489 | 0.836 |
| 火星 | −12°, −70° | 4.88 s | 3.123 | 0.293 |
| 岩质星球 | 23°, 10° | 22.35 s | 无参考 | 无参考 |

耗时为开发机单次记录，排除原图读取和输出编码。compare.py 在直径 1776 像素、视角 90° 的圆盘中心半径一半以内，以直接射线采样原图为参考，比较每个 RGB 通道的平均绝对差，范围 0–255。该指标只反映采样保真度，不能说明头显性能、临边抗锯齿或审美质量。13 个单测覆盖坐标轴、两极、换日线、跨中心一致性、种子复现和预览轮廓。
## 星环 v1

独立离线生成。用同一行星 seed 可重建默认星环。是否调用星环生成由调用方决定，未为所有行星自动加环。使用独立星环 seed 时，星环和行星可以自由组合。保留 v1 规则以复现旧档。程序没有改动游戏内的太阳系预设。

```powershell
# 生成行星及其默认星环，行星存档仍只有 seed 与体积
python tools/planet-textures/bake.py planet demo.png --seed 11 --volume-m3 1.08e21 --rings
# 从行星存档单独重建星环，无需行星贴图
python tools/planet-textures/rings.py original --load demo.planet.json
# 保持行星外观，换成穿过东经 45° 的极环，输出新星环种子
python tools/planet-textures/rings.py custom --load demo.planet.json --plane 90 45
# 只读两个存档即可还原该组合
python tools/planet-textures/rings.py restored --load custom.ring.json --planet demo.planet.json
python -m unittest discover -s tools/planet-textures
```

- *.ring.json 只保存有符号 64 位 seed 的十进制字符串。默认星环与行星同种子，无需重复保存。自定义环面时保留这份独立记录和原行星存档。单独加载星环时用同种子行星做展示，使用 --planet 可指定已有行星。
- *.geometry.json 是派生数据，含分带、半径、颜色、透明度、弧中心与角宽、法向量和环面正交基。半径按母星半径 R 表示，实际米数乘以 (3V/4π)^(1/3)。
- *.ring.png 是 4096×512 RGBA8 非预乘透明贴图。横向从最内缘到最外缘，纵向从 u 朝 v 旋转一周。采样时横向钳制，纵向循环。*.preview.png 是带前后遮挡的正交示意图，光照未写入星环贴图。
- 星环 seed 可逆拆分为 42 位主体图案、10 位倾角码、12 位交线方向码。高位用主体图案的派生位异或，避免连续小种子都给出同一朝向。细纹使用完整 seed，调整朝向时保留主环结构，细纹可变。seed 和编码字段一一可逆，不能由截图反推 seed。
- +Y 北极、+X 零经度、+Z 东经 90°。平面过球心，满足 pole·p = 0。u 是赤道上的交点方向，v 是环内朝北方向，pole = v × u。倾角 0° 在赤道面，此时经度决定环弧的参考起点。90° 穿过南北极，经度决定经线面。非零纬度对应的平行切面偏离球心，不用作轨道。方向固定在天体坐标中，是外观模型，不模拟轨道进动。
- --plane 使用角度，先倾角后东经。倾角量化误差不超过 0.2°，经度误差不超过 0.044°。自然分布偏向赤道，斜环和极环是为视觉多样性保留的设计选项。这里的分布比例、颜色和光学参数为美术设定。

### 参考与样例

- [NASA 土星](https://science.nasa.gov/saturn/facts/) 的冰粒环带与卡西尼环缝对应 wide_ice，样例 11。
- [NASA 天王星](https://science.nasa.gov/Uranus/facts/) 的狭窄暗环对应 dark_ribbons，样例 12。天王星自转轴倾斜，样例的极环是虚构设定。
- [NASA 海王星](https://science.nasa.gov/neptune/neptune-facts/) 的外环亮弧对应 bright_arcs，样例 9。dust_veil 样例 4190172842756669443 使用宽而稀薄的尘带。
- [近行星环面与赤道的关系](https://arxiv.org/pdf/1912.00034#page=3) 支持优先选择近赤道面。图片是视觉合成，未进行轨道稳定性计算。
## v1 存档恢复到游戏（2026-12-15）

`python package_save.py demo.planet.json output --ring demo.ring.json --body 35484408`

从已有的 Planet 和可选 Ring 存档重建缓存。输出目录必须是新的，默认目标为行星 Seed。指定 body 时使用游戏已有 BodyScale.seed 作为绑定键。Android 应用私有目录布局为 `files/planet-v1/<body>/manifest.json`，同级放 global.jpg、cap.jpg 和可选 ring.png。把完整目录放好后重新创建世界。程序只在保存体积与场景半径对应（相对误差不超过百万分之一）时采用缓存，不改轨道和碰撞半径。球冠中心固定为 0°、0°，半宽 52°。移出该目录并重建世界即可恢复内置外观。

模拟器样本使用谷神星的半径 6371000 × 0.0738 m、天体 Seed -9223372036854775808、独立环 Seed 9176167803651096587。此样本仅用于测试倾斜环及有符号整数往返。v1 的图像生成仍在 Python 端，游戏端读取缓存。太阳系木星、土星使用 package_sol.sol_giant 的独立美术预设，不改变 planet.sampler 的存档输出。
