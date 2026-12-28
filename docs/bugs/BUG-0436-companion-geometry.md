# BUG-0436 伴星距离查询与主星相同

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-28 |
| 最后更新 | 2026-12-28 |
| 状态 | 已修复，1.0.4 诊断模拟器通过，真机未测 |
| 复现次数 | 2 |
| 影响模块 | 系内天体布局、目标距离、表面几何 |
| 回归锁 | SurfaceBandCenterBodyTest、BodyPositionContractTest |
| 相关文档 | [I6](../testing/release-103-rc4/findings.md)、[导航修正](../changes/2026-12-28-navigation-104.md)、[BUG-0129](BUG-0129-companions-same-bearing.md) |

## 1. 现象

同一船位依次查询黑洞、中子星、白矮星，三个角度不同，距离却一样。玩家锁定时可见的窗面距离正常。旧 BUG-0129 是方位角相同，本次错在取了主星的中心位置。

## 2. 复现条件

在诊断版本执行 [DG4](../testing/release-103-rc4/suite/gravityLock.txt)，让飞船停在黑洞外约六千公里，按名称查三体距离。用 [DG5 与 DG6](../testing/release-103-rc4/suite/companionDistance.txt) 换船位逐个锁定 B、C 再查，并对照窗面。

## 3. 根因

中心天体的类型也包含伴星。表面几何在排除行星和卫星后，直接把所有恒星类天体都当成位于局部原点的主星。玩家窗面过去单独识别了伴星，调试查询和近距几何仍走通用分支。

## 4. 修复

[双精度系内坐标](../../app/src/main/java/com/spacetraveler/navigation/SystemSkyFromCruise.kt)按伴星下标共用。[表面几何](../../app/src/main/java/com/spacetraveler/tablet/surface/SurfaceBandAssembly.kt)先匹配稳定标识，再处理不带标识的旧布局。按目标位置、种类和质量算出距离、外法线、接触半径与视角。窗面与命令查询共用入口。

## 5. 验证

修复前，单测预期 0.50000664 AU，实际 0.00003990 AU。在白矮星光球上方五米，旧逻辑错误选中黑洞。修复后这两项和旧标识兼容用例通过。[单测结果](../../artifacts/iteration-104-navigation/i6-recheck-results/TEST-com.spacetraveler.tablet.surface.SurfaceBandCenterBodyTest.xml)

2026-12-28，独立模拟器同一船位到黑洞 5,983.9 公里。[中子星窗面](../../artifacts/iteration-104-navigation/perf/window/I6B.png)为 0.50001 AU，[白矮星窗面](../../artifacts/iteration-104-navigation/perf/window/I6C.png)为 2.00000 AU。查询分别为 0.500007 和 2.000003 AU。转向前后距心读数不变，两次渲染法线偏差均为 0.00°。[地月回读](../../artifacts/iteration-104-navigation/perf/window/readings.json)分别为 445,000.0 和 61,058.1 公里，月球偏角 6.52°。首轮空间权限未完成，未以该轮判定窗面。

## 6. 复测清单

- 固定飞船，先按名称查三体，再分别面向 B 和 C。两次旋转前后距离应保持，朝向变化与锁定目标一致。
- 检查五米处的外法线、半径和视角，检查地月距与两体身份。
- 旧显示名可兼容，明确冲突的稳定标识不得当作主星。

## 7. 经验

目标身份和物理类型应分别判断。只看船头角度或只看窗面的距离，均不足以验证查询和近域几何。

## 8. 复现历史

2026-12-28，v1.0.3 诊断包。首次三个距离都为 5,963.9 公里，换船位复核时均为 5,968.9 公里。两颗伴星窗面分别为 0.50001 和 2.00000 AU。

## 9. 边界

五米位置使用数值测试，不据此推断玩家能在伴星上着陆。未更改降落许可和星图比例。
