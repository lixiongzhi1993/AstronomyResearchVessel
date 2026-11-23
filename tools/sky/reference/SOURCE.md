# `milkyway_equirect_2048.jpg`：只作朝向参考，不随包发布

| 项 | 内容 |
| --- | --- |
| 原始文件 | ESO `eso0932a` *The Milky Way panorama*，<https://www.eso.org/public/images/eso0932a/> |
| 作者 | 摄影 **Serge Brunier**，由 ESO 发布 |
| 许可证 | **CC BY 4.0**（可商用，须署名） |
| 获取日期 | 2026-10-31 |
| 在本仓库的作用 | `tools/sky/bake_home_sky.py --reference` 的**朝向参考**：让换天前后同一个方向看到的仍是同一段银河。它不进入 `app/src/main/assets/`，不随 APK 发布。 |
| 加工 | 无（原样从 ESO 下载，仅按 `tools/eso/build_milkyway_panorama.py` 缩放到 2048×1024） |

## 为什么保留一份副本

对齐是**一次性、可复现**的动作：没有参考图就无法重跑烘焙，也无法回答
"这条银河带为什么在这个角度"。而三张原始资产（2K/4K/8K）已经从 `assets/` 移除
（工程里没有任何加载方，留着白占 14 MB），所以把最小的一张留在 `tools/` 侧。

## 不要做

- ❌ 再把它拷回 `app/src/main/assets/stars/`：那等于把"窗外是照片"的旧结构复活，
  与 ADR-0019 的结论冲突
- ❌ 去掉这条署名：即使不随包发布，仓库里分发它就构成再分发
