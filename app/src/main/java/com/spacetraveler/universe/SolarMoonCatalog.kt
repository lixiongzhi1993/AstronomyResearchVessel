package com.spacetraveler.universe

import com.spacetraveler.planet.SurfaceStyle

/**
 * 太阳系主要卫星。轨道半长轴与平均半径用 km，周期用日，GM 用 km³/s²。
 * JPL 的平均根数与物理表见 docs/handover/iterations/2026-12-27-0008-iteration/research-1-topic.md。
 * 按母行星分组，显式空表代表无卫星。未测质量或只有上限时留空，由模型估算。
 * 保持地球和月球的首位及历史资源键。表面类型是视觉诠释。
 */
internal object SolarMoonCatalog {
    /** 目录只在构造 Sol 时读取。 */
    val byParent = mapOf(
        "水星" to emptyList(),
        "金星" to emptyList(),
        "地球" to listOf(
            MoonData("earth/luna", "月球", 384400.0, 1737.4, 4902.800, 27.322, SurfaceStyle.R2, 0.136),
        ),
        "火星" to listOf(
            MoonData("mars/phobos", "火卫一", 9375.0, 11.08, 0.0007087, 0.3187, SurfaceStyle.R2),
            MoonData("mars/deimos", "火卫二", 23457.0, 6.2, 0.0000962, 1.2625, SurfaceStyle.R1),
        ),
        "谷神星" to emptyList(),
        "木星" to listOf(
            MoonData("jupiter/io", "木卫一", 421800.0, 1821.49, 5959.91547, 1.762732, SurfaceStyle.V1),
            MoonData("jupiter/europa", "木卫二", 671100.0, 1560.8, 3202.71210, 3.525463, SurfaceStyle.I1),
            MoonData("jupiter/ganymede", "木卫三", 1070400.0, 2631.2, 9887.83275, 7.155588, SurfaceStyle.I3),
            MoonData("jupiter/callisto", "木卫四", 1882700.0, 2410.3, 7179.2834, 16.69044, SurfaceStyle.I2),
        ),
        "土星" to listOf(
            MoonData("saturn/mimas", "土卫一", 186000.0, 198.2, 2.50349, 0.942422, SurfaceStyle.I2),
            MoonData("saturn/enceladus", "土卫二", 238400.0, 252.1, 7.21037, 1.370218, SurfaceStyle.I1),
            MoonData("saturn/tethys", "土卫三", 295000.0, 531.1, 41.21353, 1.887802, SurfaceStyle.I3),
            MoonData("saturn/dione", "土卫四", 377700.0, 561.4, 73.11607, 2.736916, SurfaceStyle.I2),
            MoonData("saturn/rhea", "土卫五", 527200.0, 763.5, 153.94175, 4.517503, SurfaceStyle.I3),
            MoonData("saturn/titan", "土卫六", 1221900.0, 2574.76, 8978.1371, 15.945448, SurfaceStyle.O3),
            MoonData("saturn/hyperion", "土卫七", 1481500.0, 135.0, 0.37049, 21.276658, SurfaceStyle.R1),
            MoonData("saturn/iapetus", "土卫八", 3561700.0, 734.3, 120.51511, 79.331002, SurfaceStyle.I4),
            MoonData("saturn/phoebe", "土卫九", 12929400.0, 106.5, 0.55479, 550.30391, SurfaceStyle.R2),
        ),
        "天王星" to listOf(
            MoonData("uranus/miranda", "天卫五", 129846.0, 235.8, 4.3, 1.413479, SurfaceStyle.I1),
            MoonData("uranus/ariel", "天卫一", 190929.0, 578.9, 83.5, 2.520379, SurfaceStyle.I3),
            MoonData("uranus/umbriel", "天卫二", 265986.0, 584.7, 85.1, 4.144177, SurfaceStyle.I4),
            MoonData("uranus/titania", "天卫三", 436298.0, 788.9, 226.9, 8.705869, SurfaceStyle.I1),
            MoonData("uranus/oberon", "天卫四", 583511.0, 761.4, 205.3, 13.463237, SurfaceStyle.I2),
        ),
        "海王星" to listOf(
            MoonData("neptune/proteus", "海卫八", 117700.0, 208.0, 2.58342, 1.1229, SurfaceStyle.R2),
            MoonData("neptune/triton", "海卫一", 354800.0, 1352.6, 1428.49546, 5.8792, SurfaceStyle.I6),
            MoonData("neptune/nereid", "海卫二", 5513900.0, 170.0, null, 360.133039),
        ),
        "冥王星" to listOf(
            MoonData("pluto/charon", "冥卫一", 19600.0, 606.0, 106.1, 6.387222, SurfaceStyle.I2),
            MoonData("pluto/styx", "冥卫五", 43200.0, 5.2, null, 20.16),
            MoonData("pluto/nix", "冥卫二", 49300.0, 18.0, 0.0015, 24.85),
            MoonData("pluto/kerberos", "冥卫四", 58300.0, 6.0, null, 32.17),
            MoonData("pluto/hydra", "冥卫三", 65200.0, 18.5, 0.0020, 38.2),
        ),
        // 矮行星的尺度为近似估计。MK 2 取 2025 年初步圆轨道解。
        "妊神星" to listOf(
            MoonData("haumea/namaka", "妊卫二", 25657.0, 85.0, null, 18.2783),
            MoonData("haumea/hiiaka", "妊卫一", 49880.0, 160.0, null, 49.462),
        ),
        "鸟神星" to listOf(MoonData("makemake/mk2", "MK 2", 22250.0, 80.0, null, 18.023)),
        "阋神星" to listOf(MoonData("eris/dysnomia", "阋卫一", 37273.0, 350.0, null, 15.785899)),
    )
}
