package com.spacetraveler.musicbox

/**
 * 天体音乐盒的**宏开关**（整个功能唯一的开关）。
 *
 * ## 为什么是编译期常量，而不是偏好设置
 *
 * 这个功能与项目有八处交叠（外观烘焙、天体几何表、平板、抓握、帧循环、空间音频、
 * MediaStore、调试通道 —— 见 `docs/architecture/ADR-0031-celestial-music-box-module.md` §1）。
 * 负责人的要求是：「实现效果不佳时能整体禁掉，别让它污染整个项目」。
 *
 * 编译期常量能满足这个要求，而运行时开关不能：
 * - `false` 时组合根不建 [com.spacetraveler.musicbox.adapter.MusicBoxSystem]，
 *   于是**没有实体、没有平板 app、没有帧推进、不读偏好、不写文件**；
 * - 运行时开关（偏好项）关掉之后代码仍在帧循环里，成本与耦合都还在。
 *
 * 玩家能改的是 [com.spacetraveler.settings.MusicBoxSettings] 里的乐器选择，
 * 那是**配置**；这里管的是"这个功能存不存在"。
 *
 * ## 关掉之后怎么验
 *
 * 五条判据见 ADR-0031 §4。最强的一条是：临时删掉 `musicbox` 三个包、注释组合根四处接线后
 * `:app:compileDebugKotlin` 仍通过 —— 它同时证明没有反向依赖。
 *
 * ## 不要做
 *
 * - ❌ 在领域层内部散布 `if (MusicBoxFeature.ENABLED)`：领域层只被装配层调用，
 *   它不需要知道自己被开关控制；
 * - ❌ 把它改成 `var` 做热切换：那会让"某台设备开着、某台关着"的行为分叉，验收无法收敛。
 */
object MusicBoxFeature {

    /**
     * 是否装配天体音乐盒。
     *
     * 置 `false` 的效果：平板首页无「音乐盒」图标、无实体被创建、无 `MUSICBOX:` 日志、
     * 调试指令 `music` 一律回「功能已禁用」。
     */
    const val ENABLED: Boolean = true
}
