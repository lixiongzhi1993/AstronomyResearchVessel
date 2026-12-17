# BUG-0409 · 行星保持居中时，翻滚后亮面仍停在原来一侧

| 项 | 记录 |
| --- | --- |
| 首次记录与更新 | 2026-12-18 |
| 状态 | 已修复，模拟器已验证，真机待验 |
| 复现 | 1 组火星侧光对照，贴图就绪后重复操作仍可复现 |
| 影响模块 | `surface`、`porthole` |
| 设计与取舍 | [向阳面判据](../design/universe-visuals.md#行星与卫星的向阳面)、[圆面更新条件](../architecture/ADR-0026-external-planet-disc-via-surface-shader.md#圆面随天体姿态刷新) |

## 现象和复现历史

开发人员反馈「我处在行星与恒星之间，看到的行星表面却是暗的」。直接从两侧摆位时，旧版仍能区分日面和夜面。复现的是观察姿态改变后沿用旧的明暗分布。

12 月 18 日，PICO 模拟器 Debug 版，火星离地 10,900 km。等全球图加载完成，保持球心居中并翻滚 180°。太阳方位从右 90° 变为左 90°，亮面仍在右边，额外偏航 0.5° 后才移到左边。见[操作步骤和画面对照](../testing/lighting-1218/README.md#行星居中时亮面停在原处)。

## 根因与修复

[updateDisc](../../app/src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt) 判断能否跳过材质写入时漏掉了从场景坐标换到天体坐标的三轴。单独检查主星方向或直接跳转到另一侧，都会遗漏球心和距离不变的情形。

[PlanetSurfaceRecipe](../../app/src/main/java/com/spacetraveler/surface/gpu/PlanetSurfaceRecipe.kt) 现在比较三轴和上次成功写入的姿态。[PortholeSpace](../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt) 同时统一球面和星环首次摆位所用的旋转。侧光下翻滚半圈后，亮面必须跟随主星换边，受光比例保持不变。

## 验证与复测

- [PlanetSurfaceRecipeTest](../../app/src/test/java/com/spacetraveler/surface/gpu/PlanetSurfaceRecipeTest.kt) 检查等距绕行、滚转和微小抖动。[SystemSkyFromCruiseTest](../../app/src/test/java/com/spacetraveler/navigation/SystemSkyFromCruiseTest.kt) 检查行星与卫星的正反相位。两组测试均通过。
- 按上述步骤复测，翻滚后左、右灰度均值由旧版的 28.0、79.1 变为 77.9、27.7。再按[两侧摆位步骤](../testing/lighting-1218/README.md#从太阳和火星之间看向火星)验证圆面和球面网格。真机与贴地时星环首帧仍待观察。

**教训**。验证光照缓存时，至少保留一个只改变观察姿态、球心始终居中的场景。
