# 实现及复验说明

## 输入与空间

原包的系统授权、场景输入、游戏状态需要分别确认。前台宿主保留在 LaunchActivity，PermissionQueue 串行响应请求。HandPoseSource 和 EyeTrackingSource 分别提供手帧和眼射线。PortholeEditorHost 在检测 HUD 命中时读取眼射线，手势经分类与去抖后提交。回读要求同一进程内同时出现手源可用、有效眼动及指向眼追。对前后两个进程的记录按 PID 分组，避免旧授权日志造成误判。模拟器没有真实手帧时，服务可用也不能证明抓握命中。

运行时的 WorldAnchor 优先。首次可信房间扫描完成后，RoomMonitor 从同一批不可变 Mesh 快照选取不超过 96 个原始结构参考。RoomReferenceSet 在应用私有数据保存原锚点标识、结构 UUID、语义、包含缩放、索引及局部顶点的几何签名和原房间位姿。坐标校准不重写用户布局。加载校验原锚点归属、条目数量、可用刚体位姿及重复记录。

令 R 表示房间，T 表示追踪空间，C 表示由 SDK 管理的内容空间。对每个匹配分块 i 计算 `T_from_R = T_from_i × inverse(R_from_i)`。RoomCalibrationSession 把它同 `C_from_T` 相乘，得到唯一权威根变换。候选误差不超过 25 mm 和 1°，至少三票且达到候选的三分之二。与原锚点恢复共用连续稳定采样与过期检查。头显仅用于恢复追踪与召回飞控。渲染、手眼交互、碰撞和舷窗使用相同房间映射。

模拟器中如果原标识不足三块，允许用唯一的相同语义及相同几何签名匹配。至少四票且覆盖参考集三分之二。经过整机复测补充了一种情况，当原始和当前结构都恰好三块，必须包含墙和水平结构，要求三块全部唯一、姿态一致。旧测试存档实测两块墙和一块地板，重启后零个标识相同，三个签名全匹配。真机关闭按几何重新识别标识的分支。若原锚点丢失且从未保存可信结构，或房间发生变化而无法匹配，保留原数据并允许在设置页点击“重新校准空间”。

## 重启后复核墙面

冷启动原先还存在第二层问题。原包存档中 1 号窗在平面 15935064，尺寸约 6.53 × 3.40 m。保留数据盘并整机冷启动后，同一墙面的拟合法线和偏移变动，编号变为 15702502，尺寸约 6.55 × 3.21 m。房间校准已成功，但只按旧编号查找的代码把它降级成等待摆放的玻璃。通过未操作时保留原墙的机制，新版可以在原故障存档中恢复。

模拟器保存贴墙窗时额外写入带 wall 标记的原始墙面坐标系，独立于离墙窗的空间位姿。读取兼容旧版三字段墙与十五字段玻璃。只有完成已保存房间的定位后才允许重匹配。先检验原墙的位置、法线、尺寸和窗心范围，复用原坐标系并重投影新网格补丁，防止多次拟合带来累计偏移。旧档缺少原墙坐标系，只能在已确认的模拟房间中使用原编号或唯一的尺寸及轮廓匹配，不能追溯旧墙面的绝对姿态。缺墙或匹配有歧义时仍保留原记录。验收分别判定 1 号贴前墙、3 号仍悬浮及挖孔数量，不再只数窗口。真机未开放模拟器的跨编号识别。

## 启动及舷窗

LaunchRig.create 改为挂起函数。开场网格、房间遮挡和剪孔后的替换网格在后台准备，场景线程挂接实体并提交结果。RoomMeshOccluder 记录最新请求和已应用的有效孔集，跳过重复孔集，几何变更会使旧结果失效。按最新请求检查异步返回和关闭状态。没有关闭空间扫描、透视或房间遮挡。

## 跃迁

FlightSession 的终点段在调度时就预留十秒航程。抵达表演与捕获窗口重合，星系团和星系等中转站保留分段下降逻辑。终点准备完成前不能提前消耗倒计时。预判期持续按剩余距离与剩余秒数给出前向速度。FlightRoute 移除自动提前拉杆，主动退出仍可用。终点到站后清理速度指令。

窗外变形沿飞船航向在天球上的切向流动。WarpScenery 调整背景球和星点四边形，星尾淡出，星晕与深空纹理保持 UV。每次从原始数据计算，强度有限幅。SkyLensRig 复用已有天空快照、单任务队列和异步提交版本，跃迁期间优先后掠，退出后恢复黑洞透镜。红移光幕可以独立淡出，星尘保持高速模式。未对透视、驾驶台或面板施加全屏模糊，也没有给每个近景模型单独生成速度缓冲。

## 主要文件

| 功能 | 相对于 app/src/main/java/com/spacetraveler 的路径 |
| --- | --- |
| 开场 | content/LaunchRig.kt、content/LaunchScene.kt |
| 房间与遮挡 | room/RoomReferenceSet.kt、room/adapter/RoomMonitor.kt、room/adapter/RoomMeshOccluder.kt、tablet/RoomCalibrationSession.kt |
| 贴墙恢复 | window/model/PortholeModel.kt、window/session/PortholeRegistryCodec.kt、window/session/RecoveryWallFrames.kt、window/session/PortholeEditSession.kt |
| 航段 | flight/FlightSession.kt、warp/LegPacing.kt、tablet/FlightRoute.kt |
| 视觉 | warp/WarpScenery.kt、blackhole/LensedStars.kt、porthole/SkyLensRig.kt、porthole/PortholeSpace.kt、tablet/PortholeEditorHost.kt |
| 回归测试 | 测试目录内 flight/FlightSessionWarpTest.kt、room/RoomCalibrationTest.kt、warp/WarpSceneryTest.kt、window/session/PortholePlacementTest.kt |

## 真机待验

用固定墙角和窗框标出实际参照，分别原地摘戴、移动两米转身、连续 Home、休眠唤醒、后台恢复和短时失追。检查舷窗、平板、星图、唱片机和支架都仍在原处，飞控与飞船模型按预期召回。复核贴墙挖孔、玻璃拖动与眼手指向，检查失配时原存档不被覆盖。完整跑到终点，确认最后十秒保持星尘和外景拖影，触觉停船反馈只在实际停船时触发。另测双眼舒适度、原生 ARM 帧耗和热稳定性。
