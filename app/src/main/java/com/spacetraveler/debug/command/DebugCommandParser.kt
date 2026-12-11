package com.spacetraveler.debug.command

import com.spacetraveler.autopilot.RoutePlan
import com.spacetraveler.autopilot.RoutePlanParse
import com.spacetraveler.avatar.AvatarRig
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.hud.HoverRaySource
import com.spacetraveler.math.smoothstep
import com.spacetraveler.settings.AppLanguage
import com.spacetraveler.settings.GAZE_HALF_ANGLE_MAX_DEG
import com.spacetraveler.settings.GAZE_HALF_ANGLE_MIN_DEG
import com.spacetraveler.settings.GraphicsPreset
import com.spacetraveler.settings.TabletTextScale
import com.spacetraveler.surface.ElevationDemTerrainRelief
import com.spacetraveler.surface.ProceduralTerrainRelief
import com.spacetraveler.surface.blendWeightsOf
import com.spacetraveler.sound.SoundCue
import com.spacetraveler.debug.probe.surface.PlanetSurfaceGpuProbe
import com.spacetraveler.surface.adapter.GroundDetailTextures
import com.spacetraveler.surface.ShipLamp
import com.spacetraveler.window.activity.WindowActivityTier
import com.spacetraveler.window.pages.PortholePage
import java.util.Locale

/**
 * 局域网调试指令的**解析结果**。
 *
 * 三态而已：[Accepted] / [Rejected] / [Help]。把"解析失败"做成返回值而不是抛异常，
 * 是因为调用方是网络线程：一次手误不该让服务线程退出，也不该打断正在飞的会话。
 */
sealed interface DebugCommandParseResult {

    /** 解析成功，指令已可入队。 */
    data class Accepted(val command: DebugCommand) : DebugCommandParseResult

    /**
     * 解析失败。
     *
     * @param reason 给人看的原因（中文、带期望取值范围）；会被原样回给请求方
     */
    data class Rejected(val reason: String) : DebugCommandParseResult

    /** 请求的是帮助（空指令也算）。 */
    data object Help : DebugCommandParseResult
}

/**
 * 文本指令 → [DebugCommand] 的唯一解析处。
 *
 * ## 语法
 *
 * 全部是 `动词 + 空格分隔的位置参数`，大小写不敏感。数值一律用小数点（`.`)，
 * 不认千分位与本地化数字 —— 指令是通过 HTTP 手敲/脚本发的，越简单越不容易错。
 *
 * ## 为什么纯函数
 *
 * 网络线程负责"收文本"，本对象负责"懂文本"，组合根负责"改状态"。
 * 拆开之后解析可以逐条单测（不需要模拟器、不需要 SDK），
 * 而排除法调试时最常见的错误恰恰是"指令拼错"而不是"执行失败"。
 */
object DebugCommandParser {

    /**
     * `help` 的回显文本。
     *
     * 同时充当协议文档：`GET /` 返回它，所以不必翻代码就知道能发什么。
     */
    val HELP: String =
        """
        SpaceTraveler 调试指令（仅可调试包；指令下发后在下一帧执行，结果同步回在 HTTP 响应里）
          help                     显示本帮助
          status                   打一行当前状态（档位 / 速度 / 船位 / 干扰 / 锥 / 天体数）
          log [on|off|status|reset|all|only <通道>] 飞行追踪日志开关 / 读数 / 通道掩码（默认关；探针见 docs/design/log-probe-system.md）
          disc [atlas]             打一行 T0 圆面图集的每槽统计（覆盖 / 实体 / 均色 / 条带对比）
          planet <半角°> [行星下标] 摆到某颗行星近旁（半角是行星的物理半角；缺省取最外侧行星）
          land <高度m> [行星下标]   摆到某颗行星表面上方指定高度（贴地；半角按 R/(R+h) 反解）
          sun phase <度|auto>      改贴地落点的当地太阳高度角（+45 = 斜射日面，0 = 晨昏线）
          relief <途径>            换地形生成途径：procedural / earth-dem / blend:<程序化>:<真实>
                                    （只对真实地球生效；切完按同一落点重摆，便于同机位 A/B）
          horizon [0..90|off|bake]  地形自阴影数据源：常量仰角（90=全遮挡 / off=无遮挡）/ 真烘焙 / 读状态
          ring [status]             读两条天空圈（逃逸圈 / 世界视界线）的轴向、半角与天球旋转来源
          ring horizon <on|off>     显示 / 隐藏天体世界视界圈（只关画线：界内限速与强制退巡航不变）
          textscale [small|standard|large]  平板字号三档（与设置页同一条写路径）
          locale [zh|en]            界面语言（平板界面文案；status 打当前语言）
          preset [flow|standard|fine]      画质预设（写星空贴图 + 注视分区两项；status 打当前档或「自定义」）
          moon <半角°> [卫星下标]   摆到某颗卫星近旁（缺省取第一颗；验证卫星可着陆链）
          star <距离AU>            摆到中心天体正前方（只挂天体层，不动系内船位）
          nearstar                 摆到主星表面刷回高度（贴星面）
          arrival [主星半角°]      摆到到站位置并进入超巡（默认 14°）
          bh                        直达黑洞测试行星系（黑洞中心 + 绕转中子星/白矮星，进入超巡）
          tier <sublight|super|jump_stellar|jump_sector|jump_galactic|jump_intergalactic|jump_group|jump_cluster|jump_supercluster|jump_observable>
          tier lock <档位>         锁死档位（1 类：只有指令能改；贴地 / 抵达 / 逃逸锥等安全出口仍生效）
          tier hold <档位>         设定档位但允许系统覆盖（2 类：靠近目标时会自动降速降档）
          tier auto                解除档位覆盖（回到按杆位 / 速度自动判档，不动当前档位）
          target find <名称|id>   在可导航目标里查找（本系天体 + 星图目标；子串匹配，最多 10 条）
          target lock <名称|id>   按名称 / id 锁定目标（多条候选会列出来，要求更精确）
          target angle [名称|id]  解算船头与目标的夹角 / 船体系方位与俯仰 / 距离（缺省 = 当前锁定目标）
          surface where            读天体表面读数（纬度 / 经度 / 离地高度 / 航向 / 俯仰 / 翻滚）
          surface attitude <航向°> <俯仰°> [翻滚°]  解算并执行天体表面姿态（0 = 当地北、+90 = 东）
          lever <0..1>             推力杆位置（本档速度目标）
          warp lock <目标id>       直接锁定星图目标（绕过平板点击；相位不对照样被拒）
          turn <偏航°> <俯仰°> [翻滚°]
          face <star|body [下标]|escape>  船头对准天体；**下标 0 = 中心天体**，1..N = 行星与卫星
          face window <star|body [下标]>  把**面积最大舷窗的窗外法线**对准目标（外部视角取证摆位）
                            ⚠ 这里的下标与 planet / land 的「行星下标」**差 1**：
                            `body 2` = 金星，`body 3` = 地球（回执会打印天体名，看名字不要只看序号）
          panel <hide|show>        收起 / 恢复默认窗口（房间里那张 2D 首页面板，截图取证用）
          spaceframe [status|on|off]  追踪空间 → 内容空间的换算器读数 / 开关（BUG-0328 §11；
                            off = 追踪值原样进判定，等价于修复前行为）
          music [info|summon|dismiss|demo|play <id前缀>|stop|instrument <piano|pipa>|visible <on|off>|rings <0..1|debug|normal>|orbits|sizes]
          music [bodies|build <天体>|addtrack <天体> <路径>|deltrack <天体> <序号>|delrecord <天体>|rename <天体> <新名>]
          music [select <id前缀>|deselect <id前缀>|bell <带0..9> <起点0..1>|grab <id前缀>|release <id前缀>|mode <天体>]
          music [eye <天体|off>|hologram|pose|pick]  eye = 全息预览；pick = 打开系统选文件（「添加音乐」那一下）
                                   天体音乐盒：唱片机 / 唱片打包 / 唱片库 / 铃铛（调试后门）
          sound ship [音效键]      地表 Stage：从**飞船位置**播放起降空间音频（联机兜底通道；舱内走全局音效会被拒）
                                   键：takeoffLoop / takeoffEnd / landing（其余在地表为静音，发出来会说明原因）；裸发读状态
          sound star [系统id]      读中央天体背景音乐状态（渲染中 / 已就绪 / 正在播）；给 id 则补请求该系预生成
          media [status|open|close]  读 / 开 / 关系统多媒体显示屏窗口（窗口里是网页或视频）
          media bar [on|off]       显 / 隐播放控制条（窗口态与 180°/360° 沉浸态同一套状态机）
          media click              注入一次扳机点击（模拟器不派发扳机；验"点击召唤控制条"）
          media pinch              注入一次合成捏合（再发一次 = 松开；验"手势点击召唤控制条"）
          media tap <0..1>         按平台点击同一条路由注入一个表面落点（条内横向位置；验"落点→按钮→动作"）
          media source <url>       调试后门：绕过网页把视频直接交给播放页（180°，模拟器 Gecko 崩时取证用）
          media theater [on|off]   影院模式：收起 / 恢复浏览器导航条（off = 收起，只留网页）
          media probe [z<毫米>]    窗口里 3D 面与窗面共面探针：读层数 / 尺寸 / 偏置，`z0` 复现紫白栅格
          spatial [status]         打一行空间输入读数（登记了哪些可点面 / 路由与认领次数）
          spatial tap <x> <y> <z>  按平台点击同一条路由注入落点（Stage 米；验"落点→面→动作"）
          spatial hover <x> <y> <z>  注入悬停落点（验"指向哪块面就高亮哪块"）
          tablet [status]          打一行平板状态（层级 / 页面 / 背板可见性）
          tablet <show|hide>       召唤平板到眼前 / 收到视野外（截图取证用）
          tablet <home|flight|porthole|navigation|settings|help|store>  模拟点平板上的应用图标 / 打开操作说明页
          tablet page <overview|shape|frame|save|list|copy>  舷窗应用内切页
          tablet back              模拟按平板的「返回」
          tablet stop              模拟按驾驶台的「全停」
          tablet axis <yaw|pitch|roll|strafe_h|strafe_v> <-1..1>  模拟推轮盘 / 翻滚条（保持；发 0 = 让出该轴，不是写 0）
          hud [status]             打一行 HUD 状态（展开态 / 方位 / 注视命中 / 行星行 / 最近内容）
          hud <show|hide>          整块显示 / 隐藏虚拟信息面板（截图取证用）
          hud <expand|collapse>    四屏一起展开 / 全部收起（日常由视线逐屏展开，见 hud orient）
          hud toggle               在四屏展开 / 整组收起 / 整块隐藏三态间轮换
          hud azimuth <-180..180>  直接设面板方位角（度，0 = 正前方、+90 = 右手边）
          hud orient <manual|auto> 切换整组朝向：手动握球 / 视线偏出边界 1 s 后自动追随
          hud elevation <-60..60>  临时改面板仰角（度；产品默认 -8，验证注视链路用）
          hud pointer <auto|gaze|controller>  选"谁在指"（模拟器手柄位姿是死的，验注视用 gaze）
          hud ray <方位°> <仰角°>   注入一条假的手柄射线（调试用；模拟器手柄位姿是静态的）
          hud ray off              关掉注入，回到真实手柄射线
          hud click                注入一次扳机点击（调试用；模拟器不派发扳机）
          hud release              松开正在拖动的中央球（抓球会话的产品出口是扳机 / 松开握持）
          hud item <id>            切换 hud-4 一件物品的放出 / 收起（调试；模拟器不派发扳机）
          hud surface              地表 Stage 专用：打一行"四屏会显示什么"（面板实体还没接）
          walk <米>                舱内观察位沿视线前移（调试；0 = 回到真实头姿，验出舱圆盖弹窗用）
          cabin hand <x> <y> <z> [偏航°] [俯仰°] [滚转°] [fist|open|palmup|point]  舱内调试手（模拟器取证抓握 / 跟手旋转 / 蜂鸟落手与绕指）
          cabin hand off           关闭调试手（回到真实手部数据）
          bird [status]            宠物蜂鸟读数（在场 / 任务 / 饥饿 / 花 / 手势 / 声音）
          bird summon|off          召唤 / 收起蜂鸟（与商城「取出 / 收起」同一条路）
          bird say <一句话>        走语音指令同一个解析器（例：bird say 啾啾，过来）
          bird flower [off]        放一朵天星花蜜到眼前平面 / 销毁当前那朵
          bird perch               读栖杆位
          bird hunger <0..100>     直接设饥饿值（验分档叫声与主动找花）
          bird snd <声音键>        放一条鸟声（birdWingHum / birdChirpGreeting / …）
          bird bloom [on|off]      花的外观读数 / 只切花瓣花蕊显隐（不改花蜜量；截图 A/B 用）
          store [status]           商城读数（每件商品持有 / 在装 + 本系可收藏天体）
          store buy <商品id>       购买（价 0；珍藏品只能 1 件、消耗品到 99 件）
          store take|put <商品id>  取出 / 收起珍藏品（取出同组皮肤 = 替换）
          store use <商品id>       使用消耗品（天体收藏卡走 collect）
          store collect <天体键>   用一张天体收藏卡收一颗天体（planet:<下标> / moon:<名>）
          nav [status]             打一行导航球状态（半径 / 窗外侧 / 标定物 / 船体三轴 / 逃逸圈）
          nav radius <0.5..6>      设导航球半径（米）
          nav lines <on|off|auto>   单独开关导航球球面线条（自动 = 跟随 hud show/hide）
          nav anchor <show|hide>   显示 / 隐藏飞船标定物（隐藏时不可抓）
          nav anchor place [米]    把标定物摆到正前方（默认 0.8 m）
          nav anchor pos <x> <y> <z>  直接设标定物 Stage 坐标（米）
          nav anchor rot <方位°> [俯仰°] [滚转°]  设飞船姿态（标定物 / 准星 / 星空一起转）
          nav anchor <grab|release>   强制抓住 / 松开标定物（模拟器没有握持事件的调试入口）
          nav aim window           把准星对准面积最大舷窗的窗心（透过舷窗取证的摆位步骤）
          nav lock <下标>          按星体表下标锁定本系天体（0 = 中心天体，1..N = 行星，卫星排在行星之后；验证锁定刷新用）
          nav aim <x> <y> <z>      把准星对准 Stage 世界点（从眼睛看，不是从球心看）
          nav face window          锚点机头对齐面积最大舷窗的窗外法线（正对大窗看星尘）
          nav portal <on|off>      开 / 关导航球的窗外侧镜像（截图 A/B 用）
          landing [status]         打一行降落模式读数（模式 / 地板 / 锁存 / 下降中 / 判定 / 离地）
          landing <start|cancel>   进 / 出自动降落（沉到 5 m 悬停；模拟器点不到驾驶台按钮的产品出口）
          landing takeoff          从 5 m 停靠起飞到 100 m
          route [status]           打一行航线执行读数（是否在跑 / 阶段 / 第几航点 / 跳过数）
          route draft              打一行航线草稿读数（草稿里有几个航点 / 各是什么 / 执行读数）
          route add <名称|id>      往草稿里加一个降落航点（与导航页「加入锁定目标」同一条路）
          route remove <序号>      移除草稿里第 N 个航点（序号从 1 开始，与导航页行号一致）
          route clear              清空航线草稿（连同存档一起清）
          route start              启动草稿里的航线（与导航页「开始航线」同一条路）
          route start <航点;航点>  启动一条不落盘的一次性航线（调试用）
                                    例：`route start LAND|谷神星|0|0;LAND|地球|30.5|114.3`
          route stop               停止航线（正在下降则一并取消接近）
          shipops [status]         打一行飞船操作接口读数（阶段 / 停靠 / 契约是否允许改档与中止）
          shipops tier <档位>      经**契约**请求档位（停靠态应被拒；与 `tier` 调试后门不同）
          shipops abort            经**契约**中止地表接近（停靠态应被拒）
          porthole side            打一行"每扇窗从哪一侧看 / 现在显示星空还是玻璃"
          porthole side <back|room> [米]  用沿窗面法线偏移的假设眼位试算（默认 0.5 m）
          porthole side <x> <y> <z>       用绝对假设眼位（Stage 米）试算
          porthole force <auto|room|back>  强制窗面按某一侧渲染（调试用：模拟器走不到墙外）
          porthole list            打一行舷窗清单（id / 状态 / 所在墙 / 重心 / 存档扇数 / 注册表监听数）
          porthole move <id> <dx米> <dy米>  沿墙面平移一扇窗（重心出墙会脱离墙面）
          porthole attach <id> <front|back|left|right|floor|ceiling>  换到另一面承载面
          porthole delete <id>     删除一扇窗（真实窗也可以）
          porthole undo            撤销一步舷窗编辑（融合 / 删除 / 移动 / 加图元都能退）
          porthole redo            重做一步被撤销的编辑
          porthole stack <n>       连续「叠加一块」n 次（走同一套落点夹取与数量上限）
          porthole save            立刻把当前布置落盘（重启回读判据）
          porthole clear           清掉落盘布置（下次启动回默认布置）
          room status              打一行房间扫描四态读数（相位 / 墙数 / 来源 / 理由 / 演示 / 过渡页出口）
          room surfaces            打一行承载面准入读数（门 / 窗 / 坡面 / 桌面床面为什么不算）
          room retry               重扫房间（等同平板失败态点「重新扫描」；扫描中会忽略）
          room demo                进入演示房间（等同平板失败态点「使用演示房间」；不读不写舷窗存档）
          room carve <on|off>      只开 / 关舷窗墙面挖孔（逐像素 A/B 的干净变量；别用 occluder off 代替）
          starmap [status]         打一行沙盘读数（锚点 / 桌子与模型半径 / 壳半径与不透明度 / 各构件位置与可见性）
          starmap layer <table|ring|tier|dots|shell|ship|waypoints> <on|off>  单独显隐一层（截图 A/B 用）
          starmap place <x> <y> <z>  把整个沙盘搬到 Stage 某点（摆位试验用）
          starmap view <Mpc>       直接设定视半径（例：`starmap view 0.2` 进入星系层；不受锁定限制）
          starmap orbit <偏航°> <俯仰°>  转动星图（例：`starmap orbit 40 20`；面板旋转轮的调试入口）
          render tier              打一行活跃度分级读数（阈值 / 强制档 / 每窗档位与夹角）
          render tier force <a|b|c|auto>  强制活跃度档（a=注视区 b=边缘 c=休眠 auto=按头朝向）
          render tiers [on|off|auto|status]  渲染目标分级（七档 POINT…WORLD + 分级装载）的读数与开关
                            多一个 s 的那条管**天体画到哪一档**；`off` 退回按角径单一判定
          render gaze              打一行注视分区读数（开关 / 半角 / 平滑方向 / 每窗档位）
          render gaze <on|off>     打开 / 关闭注视分区（与平板设置同一条写路径）
          render gaze <半角>       改注视区半角（度，5–30，例如 `render gaze 8`）
          virtual [on|off]         拨「开启虚拟天体」（关掉才能停在团 / 星系本身，验 60° 停靠构图）
          light                    打一行舱内平行光读数（方向 / 强度 / 颜色 / 是否跟随恒星）
          light intensity <0..8|auto>  直接设舱内平行光强度（auto = 按光度 / 距离算）
          light dir <方位°> <仰角°|auto>  把光的方向固定（0 = 正前方、+90 = 右手边；auto = 跟随恒星）
          res [status]             打一份本进程资源读数（CPU 单核/整机 + 热线程 / 内存 PSS·RSS / 帧统计 / GPU）
          res reset                清零资源峰值与帧统计
          egress                   出舱：把本帧交接单交给地表 Stage（Mixed，`Full` 会关掉舱外门透传），模拟器可复现的舱门
          board                    回舱（只在出舱后的地表 Stage 里有效；切回舱内 Mixed）
          surface world [terrain|dome|cloud|ship|indicator|sun] [on|off]  地表 Stage 的图层读数 / 逐层显隐（截图 A/B 用）
          cloud gpu <on|off> | cloud debug <0-11> | cloud coverage <0-1|off> | cloud freeze <on|off|秒>  GPU 体积云（SURF-13）：实现 / 调试档 / 云量覆盖（标定用，off 恢复行星云量）/ 冻结演化时间（A/B 取证用）
          galaxy model [on|off]    星系 3D 模型探针的显隐（截图 A/B 用；需 DEBUG_GALAXY_MODEL_PROBE 打开）
          galaxy model shift <dy> [dz]  把探针整体上/下、前/后挪（米；模拟器没有头显位姿，见探针常量）
          galaxy disk [blend add|opaque|alpha] [debug 0-3]  底盘着色器体检（混合方式 / 调试档）
          galaxy chart [on|off]    距离测试图：5m 对照 + 30m 红 + 300m 绿 + 6km 蓝（验天球遮挡与远平面）
          galaxy approach [id] [倍率]  逼近演示：光点→光斑→模型→贴脸→拉线闪白（off 立即收）
          galaxy leave [id] [倍率] [hold <秒>]  离别演示：星系模型退远、缩到 <1 px 后隐藏（hold = 把时钟钉在某一秒，取证用；off 立即收）
          galaxy boundary [status|cross]  盘外边界读数 / 立即按「飞出盘外」清层级（需求 1b 的产品触发条件）
          galaxy sky [星系id]      只烘一次内部天图（验证积分器出图与耗时，不换天）
          sky follow status        打一行天球跟随读数（是否跟踪 / 当前桶键 / 窗外已绑键 / 待换键）
          sky cloud <on|off>       显隐贴地云穹顶（截图 A/B 取证用；off 后天空照常画）
          sky procedural           当场把窗外切到程序化档（不等真实跃迁，验证天球跟随用）
          sky fail [星系id]        把该星系天图判成烘不出来（验"失败即改黑底"；默认当前星系）
          shear curtain <normal|flip>  把红移 / 蓝移水幕相对航向翻 180°（调试用：让舷窗看见船尾那片红幕）
          shear tier <档位名|auto>  只把水幕按某一档画（不改真实档位；验"档越高越破碎 / 波浪越快"用）
          surface gpu [product on|off] [debug 0-32] [preset near|far|gas]  GPU 窗面体检（debug 同时写产品窗面；显隐/预置需 DEBUG_PLANET_SURFACE_PROBE）
          surface depth [on|off] | surface depth <米> [behind]  V3 深度精度图卡（一屏三格：间隔 0.1/1/10 m；behind = 判据反向的对照）
          surface mm [distance <米>] [cos <余弦>] [angle <毫弧度>] [used <毫米>] [gap]  毫米档读数（档半径 / 量子 / 余量 / 薄壳让位；used 审计某个实际数值；gap 只回落位）
          surface pin [run] [alt <米>] [cruise <米>] [frames <n>] [slots <n>]  T3 流式调度探针（合成位姿跑生成/上传/常驻；run 起一次，裸发读回执）
          surface relief <倍率>|on|off   近景视差深度倍率（0=关，同一机位 A/B）
          surface lamp <增益>|on|off   载具照明灯（夜面地形照明；0=关，0.45=产品值，同一机位 A/B）
          scene objects            打一份当前场景物体类别与分布读数（各类数量 / 可见 / 最近距离 / 方位扇 / 仰角 / 名字）
          scene objects log [on|off|<秒>|status]  按类别打印**已实例化**物体的状态日志（默认 2 s，间隔夹取 1–60 s）
          telescope [status]       打一行望远镜读数（θ / φ / 视场 / 倍率 / 像面 / 目镜 / 支架屏 / 握筒）
          telescope zoom <in|out>  放大 / 缩小一档（1× 与 3000× 之间按 √10 等比 7 档：30°→0.01°）
          telescope field <0…6>    直接设档位（0 = 30°/1×，6 = 0.01°/3000×；连续倍率由档位反解）
          telescope slide <pitch|yaw|zoom> <±行程>  模拟在支架屏刻度上滑一次（±1 = 一整条刻度；
                           俯仰 / 方位行程按倍率除、每格角度按屏宽高比缩，倍率刻度走对数比例）
          telescope tube grab|release  调试握筒（模拟器不派发握持事件）；turn <方位°> <俯仰°> 再转一次
          telescope eye <on|off|米>  强制目镜接近距离（模拟器眼位走不到目镜口；on = 0 m；
                           负值 = 头伸进目镜筒，最低 −0.15 m，验"像面跟随 → 触底"）
          telescope gap <毫米|off>  强制"相机—像面"跟随间隙（默认 5mm；量近裁剪面切多近，
                           1…100 毫米）
          telescope image <on|off> 强制像面可见 / 隐藏（截图 A/B 取证：两张求差量出像面位置）
          telescope panel z <毫米> 把支架屏叠层沿屏面法线外移（验"埋在屏体里被挡"还是"根本没画"）
          telescope aim <方位°> <俯仰°>  直接设逻辑视向 θ（装配根坐标；自动夹进指向锥）
          telescope aim body <下标>  把准星对准窗外第 N 个天体（0 = 中心天体）
          telescope snap           把镜筒立刻摆到 θ（跳过缓动，只看"筒子真的转了"）
          telescope grab <x> <y> <z>  调试握屏：手放在装配根坐标的这一点（米）
          telescope move <x> <y> <z>  调试握屏：把手挪到新位置（走真实反解，验"屏幕跟手"）
          telescope release        调试松手（屏幕停在原处，不回位）
          telescope reset          调试复位：两个球关节回静止姿态（产品路径不回位）
          telescope lock           十字准星锁定（星体优先 → 上层结构兜底 → 交给驾驶会话）
          telescope crosshair      点支架屏中央准星（锁定最近光点 / 已锁定时解除锁定）
          cockpit [status]         座舱三件套读数（关节 / 杆位 / 滑架 / 摇杆角 / 托盘 / 起落架）
          cockpit lever <0…1>      推杆杆位（0.5 = 零速；走产品入口 setThrottleLever）
          cockpit stick <俯仰°> <偏航°> [翻滚°]  摇杆两轴（走产品入口 setAxis）
          cockpit gear <on|off|auto>  托盘小飞船起落架强制放下 / 收起 / 自动判
          cockpit mode <turn|roll|strafe>  摇杆操作模式（转向 / 滚转 / 横移；跳过按钮点击）
          cockpit occluder <on|off>   房间网格逐像素遮挡开关（A/B：床挡星图桌）
          cockpit grab <id>        调试抓起一个抓握部位（跳过计时；杆为即时、底座为自锁定）
          cockpit aim <id|off>     调试把抓握瞄准钉在一个部位（模拟器无手位姿），握拳即抓
          cockpit move <dx> <dy> <dz>  把手挪一个增量（米）；即时部位改输入，自锁定部位搬整件
          cockpit turn <度>        把抓住的整件绕竖直轴转一个增量（度）
          cockpit release          调试松手（物体留在原地并重新锁定）
          cockpit screen [status]  中间附着屏读数（当前页 / 临时目标 / 回执 / 三页摘要）
          cockpit screen points    中间屏所有可点区域的 UV（标签 / 星球 / 开始停止按钮）
          cockpit screen ray       本帧射线落在中间屏上的 UV（没打中 / 打中哪一点）
          cockpit screen tap <u> <v>  按屏幕 UV 点一下（0..1；模拟器不派发扳机）
          cockpit screen cursor <u> <v> | cursor off  钉住 / 放开指向点（点击落在同一个 UV）
          cockpit screen visible <on|off>  中间屏显隐（A/B 求差用；不改内容）
          cockpit screen frame <on|off>    贴图最外圈画品红外框（量"屏铺到哪"，与玻璃槽对齐）
          cockpit screen shift <右> <上> <法线> | shift reset  沿屏幕自身三轴微调（米，校准贴面位置）
          cockpit screen scale <倍数>      面板世界尺寸倍数（标定"1 dp 折合多少毫米"）
        """.trimIndent()

    /**
     * 解析一条指令文本。
     *
     * @param text 请求里的原始指令（可带多余空白；空串 = 请求帮助）
     * @return 三种结果之一，**不抛异常**
     */
    fun parse(text: String): DebugCommandParseResult {
        val tokens = tokenize(text.trim())
        if (tokens.isEmpty()) return DebugCommandParseResult.Help
        val verb = tokens[0].lowercase(Locale.US)
        val args = tokens.drop(1)
        return when (verb) {
            "help", "?" -> DebugCommandParseResult.Help
            "status", "st" -> DebugCommandParseResult.Accepted(DebugCommand.Status)
            "log", "trace", "日志" -> parseTraceLog(args)
            "disc" -> parseDiscAtlas(args)
            // ⚠️ `surface` 不能再当 `nearstar` 的别名：`surface gpu ...` 是 GPU 表面探针，
            // 撞名时这里先命中、`rejectExtraArgs` 会把 gpu 拒掉（2026-11-16 实测踩过）。
            "nearstar" -> {
                rejectExtraArgs(verb, args) ?: DebugCommandParseResult.Accepted(
                    DebugCommand.PlaceAtCenterBodySurface(),
                )
            }
            "planet" -> parsePlanet(args)
            "land" -> parseLand(args)
            "sun" -> parseSun(args)
            "relief", "terrainrelief" -> parseRelief(args)
            "terrain" -> parseTerrain(args)
            "cloud", "云" -> parseCloud(args)
            "moon" -> parseMoon(args)
            "star" -> parseStar(args)
            "arrival" -> parseArrival(args)
            "bh", "blackhole" ->
                rejectExtraArgs(verb, args)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ArriveBlackHoleTest)
            "tier" -> parseTier(args)
            "shipops", "契约" -> parseShipOps(args)
            "target", "tgt" -> parseTarget(args)
            "warp" -> parseWarp(args)
            "lever", "throttle" -> parseLever(args)
            "turn" -> parseTurn(args)
            "face" -> parseFace(args)
            "panel", "window" -> parsePanel(args)
            "media", "多媒体" -> parseMedia(args)
            "music", "音乐盒" -> parseMusicBox(args)
            // 宠物蜂鸟（脚本驱动）的调试后门：召唤 / 注入指令 / 放花 / 改饥饿 / 读状态
            "bird", "宠物" -> parseBird(args)
            // 商城：模拟器点不进空间窗口（KB C13），这条调产品方法验购买 / 取出 / 使用
            "store", "shop", "商城" -> parseStore(args)
            // 地表飞船起降声的空间音频（联机兜底，单机阶段只有调试能触发）
            "sound", "音效" -> parseSound(args)
            "spatial", "空间交互" -> parseSpatial(args)
            "tablet", "pad" -> parseTablet(args)
            "hud" -> parseHud(args)
            // 舱内观察位前移（调试）：模拟器头位挪不动，走不到出舱圆盖上
            "walk", "走动" -> parseCabinWalk(args)
            // 舱内调试手：模拟器没有可动的手部关节，抓握旋转取证用它
            "cabin", "舱内手" -> parseCabin(args)
            "nav" -> parseNav(args)
            "landing", "descend" -> parseLandingMode(args)
            "route", "航线" -> parseRoute(args)
            "porthole", "port" -> parsePorthole(args)
            "room" -> parseRoom(args)
            "starmap", "sandbox" -> parseStarMap(args)
            "chart", "沉浸星图" ->
                DebugCommandParseResult.Accepted(DebugCommand.ImmersiveChart(args.joinToString(" ")))
            "render" -> parseRender(args)
            "virtual", "universe", "宇宙" -> parseVirtual(args)
            "light" -> parseLight(args)
            "res", "resource", "resources" -> parseResource(args)
            "perf", "性能" -> parsePerf(args)
            // 追踪空间 → 内容空间的换算开关（BUG-0328 §11 的 A/B 入口）
            "spaceframe", "空间换算" -> parseSpaceFrame(args)
            "egress", "出舱" ->
                rejectExtraArgs(verb, args)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.EgressToSurface)
            "board", "回舱" ->
                rejectExtraArgs(verb, args)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.BoardShip)
            "door", "门" -> parseDoor(args)
            "galaxy" -> parseGalaxyProbe(args)
            "surface", "surf" -> parseSurfaceArgs(args)
            "avatar", "形象" -> parseAvatar(args)
            "telescope", "望远镜" -> parseTelescope(args)
            "cockpit", "座舱操作" -> parseCockpit(args)
            "furniture", "家具" -> parseFurniture(args)
            "grab", "抓握" -> parseGrabArbitration(args)
            "horizon", "hzn" -> parseHorizon(args)
            "ring", "rings" -> parseRing(args)
            "textscale", "字号" -> parseTextScale(args)
            "locale", "language", "语言" -> parseLocale(args)
            "preset", "画质预设" -> parsePreset(args)
            "sky" -> parseSky(args)
            "shear" -> parseShear(args)
            "scene" -> parseScene(args)
            else -> DebugCommandParseResult.Rejected("未知指令「$verb」，发 help 看支持的指令")
        }
    }

    /**
     * `disc` / `disc atlas`：T0 圆面图集的每槽统计（只读）。
     *
     * 输出形如 `GAS_GIANT(45340/7208 174,141,107 c17) ...`：
     * `覆盖/实体` 是像素数，`均色` 是圆面内部平均 sRGB，`c` 是行对比（条带强度）。
     * 判"四类可分"时看四组数字是否两两不同，不要靠截图猜。
     *
     * @param args `disc` 之后的参数
     */
    private fun parseDiscAtlas(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        if (subject == null || subject == "atlas" || subject == "status") {
            if (args.size > 1) {
                return DebugCommandParseResult.Rejected("`disc` 只接受 `atlas` / `status`，不收多余参数")
            }
            return DebugCommandParseResult.Accepted(DebugCommand.DiscAtlasStatus)
        }
        return DebugCommandParseResult.Rejected(
            "不认识的 disc 子指令「$subject」（支持 `disc` / `disc atlas`）",
        )
    }

    /**
     * `log` / `log on|off|status|reset|all|only <通道>`：飞行追踪日志的开关、读数与通道掩码。
     *
     * 无参数等价于 `log status`。中文别名（开 / 关 / 清零）与英文等价 —— 调试时
     * 手敲中文比切输入法更快，但脚本里仍应写英文。
     *
     * 通道掩码让一次取证只留要判的段：`log only flow,gate,render` 之后
     * 导航球 1 Hz 采样与窗口倒计时都不会把流程证据淹掉。`log all` 恢复全通道。
     *
     * @param args `log` 之后的参数
     */
    private fun parseTraceLog(args: List<String>): DebugCommandParseResult {
        val first = args.firstOrNull()?.lowercase(Locale.US)
        // `log only flow,land` / `log only flow land` 两种写法都接受（手敲与脚本各一种）
        if (first == "only" || first == "仅") {
            val tokens =
                args.drop(1)
                    .flatMap { it.split(',', '，') }
                    .map { it.trim().uppercase(Locale.US) }
                    .filter { it.isNotEmpty() }
            if (tokens.isEmpty()) {
                return DebugCommandParseResult.Rejected(
                    "`log only` 需要至少一个通道：${traceChannelTokens().joinToString(separator = ",")}",
                )
            }
            val unknown = tokens.filter { it !in traceChannelTokens() }
            if (unknown.isNotEmpty()) {
                return DebugCommandParseResult.Rejected(
                    "不认识的追踪通道「${unknown.joinToString(separator = ",")}」" +
                        "（支持 ${traceChannelTokens().joinToString(separator = ",")}）",
                )
            }
            return DebugCommandParseResult.Accepted(
                DebugCommand.SetTraceChannels(tokens.toSet()),
            )
        }
        if (first == "all" || first == "全部") {
            if (args.size > 1) return DebugCommandParseResult.Rejected("`log all` 不接受多余参数")
            return DebugCommandParseResult.Accepted(DebugCommand.SetTraceChannels(null))
        }
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected(
                "`log` 最多一个参数：on / off / status / reset / all / only <通道>",
            )
        }
        val action =
            when (first) {
                null, "", "status", "状态" -> TraceLogAction.STATUS
                "on", "开" -> TraceLogAction.ON
                "off", "关" -> TraceLogAction.OFF
                "reset", "清零" -> TraceLogAction.RESET
                else -> return DebugCommandParseResult.Rejected(
                    "不认识的 log 子指令「${args[0]}」（支持 on / off / status / reset / all / only）",
                )
            }
        return DebugCommandParseResult.Accepted(DebugCommand.SetTraceLog(action))
    }

    /** 可用的追踪通道令牌（与 [com.spacetraveler.trace.TraceChannel] 一一对应）。 */
    private fun traceChannelTokens(): List<String> =
        com.spacetraveler.trace.TraceChannel.entries.map { it.label }

    /**
     * `light` / `light status` / `light intensity <0..8|auto>` / `light dir <方位°> <仰角°|auto>`：
     * 舱内那盏"中央恒星"平行光的读数与临时覆盖。
     *
     * 无参数等价于 `light status`（与 `hud` / `tablet` / `nav` 的约定一致）。
     * 强度上限 8 是"明显过曝"以上再没有信息量；超过它多半是把两个单位搞混了，直接拒。
     *
     * @param args `light` 之后的参数
     */
    private fun parseLight(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.LightStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st" -> {
                rejectExtraArgs("light status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.LightStatus)
            }
            "intensity", "brightness", "i" -> {
                val text = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "light intensity 需要强度（0–$MAX_LIGHT_INTENSITY）或 auto，例如 `light intensity 1.2`",
                    )
                if (rest.size > 1) return DebugCommandParseResult.Rejected("light intensity 只接受一个值")
                if (text == "auto" || text == "自动") {
                    return DebugCommandParseResult.Accepted(
                        DebugCommand.SetSystemLightIntensity(intensity = null),
                    )
                }
                val intensity = text.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("light intensity 的值必须是数字或 auto（当前「$text」）")
                if (!intensity.isFinite() || intensity < 0f || intensity > MAX_LIGHT_INTENSITY) {
                    return DebugCommandParseResult.Rejected(
                        "light intensity 必须在 0–$MAX_LIGHT_INTENSITY（当前 $intensity）",
                    )
                }
                DebugCommandParseResult.Accepted(DebugCommand.SetSystemLightIntensity(intensity))
            }
            "dir", "direction", "from" -> {
                val first = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "light dir 需要方位角与仰角（度），例如 `light dir 0 0`；或 `light dir auto`",
                    )
                if (first == "auto" || first == "自动") {
                    if (rest.size > 1) return DebugCommandParseResult.Rejected("light dir auto 不接受参数")
                    return DebugCommandParseResult.Accepted(
                        DebugCommand.SetSystemLightDirection(azimuthDegrees = null, elevationDegrees = null),
                    )
                }
                if (rest.size != 2) {
                    return DebugCommandParseResult.Rejected(
                        "light dir 需要两个角度：方位° 与 仰角°，例如 `light dir 0 0`（光从正前方照来）",
                    )
                }
                val azimuth = first.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("light dir 的方位必须是数字（当前「$first」）")
                val elevation =
                    rest[1].toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("light dir 的仰角必须是数字（当前「${rest[1]}」）")
                DebugCommandParseResult.Accepted(
                    DebugCommand.SetSystemLightDirection(
                        azimuthDegrees = azimuth,
                        elevationDegrees = elevation,
                    ),
                )
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 light 子指令「$action」（支持 status / intensity <0..$MAX_LIGHT_INTENSITY|auto> / " +
                    "dir <方位°> <仰角°|auto>）",
            )
        }
    }

    /**
     * `res` / `res status` / `res reset`：本进程资源读数的查询与清零。
     *
     * 无参数等价于 `res status`（与 `hud` / `tablet` / `nav` / `light` 的约定一致：
     * 敲一条查读数比记一个后缀更常用）。只认 `status` 与 `reset` 两个词，
     * 不猜默认动作 —— 发错一个字应该看到 `error:`，而不是悄悄清掉刚累积的峰值。
     *
     * @param args `res` 之后的参数
     */
    private fun parseResource(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.ResourceStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st", "show" -> {
                rejectExtraArgs("res status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ResourceStatus)
            }
            "reset", "clear" -> {
                rejectExtraArgs("res reset", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ResetResourcePeaks)
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 res 子指令「$action」（支持 status / reset）",
            )
        }
    }

    /**
     * `perf` 指令组：**逐组件**性能分析（开发人员 2026-12-07 要求）。
     *
     * | 指令 | 作用 |
     * | --- | --- |
     * | `perf` / `perf status` | 逐模块汇总（等价于 `perf report`） |
     * | `perf on` / `perf off` | 开关逐组件统计 |
     * | `perf reset` | 清空样本 |
     * | `perf report [raw [条数]]` | 模块汇总 / 逐切片明细 |
     * | `perf modules` | 模块开关状态 |
     * | `perf module <key> <on\|off>` | 开关一个组件（`all on` = 全开） |
     * | `perf order` | 帧内执行顺序 + 顺序依据 + 实测耗时 |
     * | `perf children` | 兄弟进程 CPU（`:gpu` / Gecko 子进程） |
     * | `perf degrade [on\|off\|status\|reset]` | 自适应调度：开关 / 读数 / 清空压力统计 |
     *
     * 为什么无参数等价于 `report`：来查性能的人十个里有九个要的是"谁最贵"，
     * 而不是开关状态；`res` 的"无参数=status"是同一约定。
     *
     * @param args `perf` 之后的参数
     */
    /**
     * `spaceframe [on|off|status]`：追踪空间 → 场景内容空间的换算开关（BUG-0328 §11）。
     *
     * 无参数 = 读状态（与 `res` / `perf` 同一条约定：省略动作时最容易想看的那个）。
     *
     * @param args `spaceframe` 之后的参数
     */
    private fun parseSpaceFrame(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
        return when (action) {
            null, "status", "st", "show" ->
                rejectExtraArgs("spaceframe status", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetSpaceFrame(null))
            "on", "开", "1" ->
                rejectExtraArgs("spaceframe on", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetSpaceFrame(true))
            "off", "关", "0" ->
                rejectExtraArgs("spaceframe off", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetSpaceFrame(false))
            else -> DebugCommandParseResult.Rejected("spaceframe 只接 on|off|status，收到「$action」")
        }
    }

    private fun parsePerf(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US) ?: return reportCommand()
        val rest = args.drop(1)
        return when (action) {
            "status", "st", "report", "show" -> {
                if (action == "report" && rest.firstOrNull()?.equals("raw", ignoreCase = true) == true) {
                    val limit = rest.getOrNull(1)?.toIntOrNull() ?: DEFAULT_PERF_RAW_LIMIT
                    if (limit !in 1..200) {
                        return DebugCommandParseResult.Rejected("perf report raw 的条数要在 1..200")
                    }
                    if (rest.size > 2) return DebugCommandParseResult.Rejected("perf report raw 只接一个条数")
                    DebugCommandParseResult.Accepted(DebugCommand.PerfSectionsReportRaw(limit))
                } else {
                    rejectExtraArgs("perf $action", rest) ?: reportCommand()
                }
            }
            "on", "start" -> {
                rejectExtraArgs("perf on", rest) ?: DebugCommandParseResult.Accepted(DebugCommand.PerfSectionsOn)
            }
            "off", "stop" -> {
                rejectExtraArgs("perf off", rest) ?: DebugCommandParseResult.Accepted(DebugCommand.PerfSectionsOff)
            }
            "reset", "clear" -> {
                rejectExtraArgs("perf reset", rest) ?: DebugCommandParseResult.Accepted(DebugCommand.PerfSectionsReset)
            }
            "modules", "mods" -> {
                rejectExtraArgs("perf modules", rest) ?: DebugCommandParseResult.Accepted(DebugCommand.PerfModulesList)
            }
            "module", "mod" -> parsePerfModule(rest)
            "degrade", "degr", "adaptive", "自适应" -> parsePerfDegrade(rest)
            "order", "seq" -> {
                rejectExtraArgs("perf order", rest) ?: DebugCommandParseResult.Accepted(DebugCommand.PerfStageOrder)
            }
            "children", "procs", "processes" -> {
                rejectExtraArgs("perf children", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.PerfChildren)
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 perf 子指令「$action」" +
                    "（支持 on / off / reset / report [raw n] / modules / module <键> <on|off> / " +
                    "degrade [on|off|status] / order / children）",
            )
        }
    }

    /** `perf` 无参数 / `perf report`：逐模块汇总。 */
    private fun reportCommand(): DebugCommandParseResult =
        DebugCommandParseResult.Accepted(DebugCommand.PerfSectionsReport)

    /**
     * `perf module <key> <on|off>`；`perf module all on` 一次全开。
     *
     * 键不在表里时**在解析层就拒绝**（带可用键列表）：发错一个字母应该立刻看到 `error:`，
     * 而不是"看起来执行成功了但什么也没关"，那样两组测量会拿同一份全开数据互相比较。
     */
    private fun parsePerfModule(args: List<String>): DebugCommandParseResult {
        val key = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("用法：perf module <键> <on|off>（`perf modules` 看键）")
        val state = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("perf module $key 后面要跟 on 或 off")
        if (args.size > 2) return DebugCommandParseResult.Rejected("perf module 只接 <键> <on|off>")
        val enabled =
            when (state) {
                "on", "show", "开" -> true
                "off", "hide", "关" -> false
                else -> return DebugCommandParseResult.Rejected("perf module 的状态只接 on / off")
            }
        if (key == "all") {
            if (!enabled) {
                return DebugCommandParseResult.Rejected("`all` 只能用来全开（一次性关掉全部组件没有测量意义）")
            }
            return DebugCommandParseResult.Accepted(DebugCommand.SetPerfModule("all", true))
        }
        val module = com.spacetraveler.debug.perf.PerfModule.ofKey(key)
            ?: return DebugCommandParseResult.Rejected(
                "没有这个组件模块「$key」；可用：" +
                    com.spacetraveler.debug.perf.PerfModule.toggleable.joinToString("/") { it.key },
            )
        if (!module.switchable) {
            return DebugCommandParseResult.Rejected(
                "「$key」不可关：${module.notSwitchableReason ?: "没有可关的每帧路径"}",
            )
        }
        return DebugCommandParseResult.Accepted(DebugCommand.SetPerfModule(module.key, enabled))
    }

    /** `perf report raw` 的默认条数：够看完全部主阶段，又不至于一次刷几百行。 */
    private val DEFAULT_PERF_RAW_LIMIT = 40

    /**
     * `perf degrade [on|off|status]`：自适应调度的开关与读数。
     *
     * 无参数等价于 `status`（与 `perf` / `log` 的既有习惯一致）。
     * 只认三个词，且**默认动作是"读"不是"改"** —— 这条开关会改变整帧的降级行为，
     * 误敲一个 `perf degrade` 不该悄悄把降级关掉，让后续测量拿到假的"全速"数据。
     *
     * @param args `degrade` 之后的参数
     */
    private fun parsePerfDegrade(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US) ?: return statusCommand()
        if (args.size > 1) return DebugCommandParseResult.Rejected("perf degrade 只接 on / off / status / reset")
        return when (action) {
            "status", "st", "show", "读" -> statusCommand()
            "on", "开", "enable" -> DebugCommandParseResult.Accepted(DebugCommand.SetAdaptiveScheduling(true))
            "off", "关", "disable" -> DebugCommandParseResult.Accepted(DebugCommand.SetAdaptiveScheduling(false))
            "reset", "清零", "清空" -> DebugCommandParseResult.Accepted(DebugCommand.ResetAdaptiveScheduling)
            else -> DebugCommandParseResult.Rejected(
                "perf degrade 只接受 on / off / status / reset（不带参数 = status）",
            )
        }
    }

    /** `perf degrade status`。 */
    private fun statusCommand(): DebugCommandParseResult =
        DebugCommandParseResult.Accepted(DebugCommand.AdaptiveSchedulingStatus)

    /**
     * `virtual` / `virtual on|off`：拨「开启虚拟天体」（调试用），无参数 = 打一行读数。
     *
     * 只认 `on` / `off` / `status` 三个词，不猜默认动作 —— 这条开关决定**停靠层级**，
     * 猜错会把玩家的一整段目标链换掉，误判成本比"多敲一个词"高得多。
     *
     * @param args `virtual` 之后的参数
     */
    private fun parseVirtual(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.SetVirtualBodies(enabled = null))
        return when (action) {
            "status", "st", "?" -> {
                rejectExtraArgs("virtual status", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetVirtualBodies(enabled = null))
            }
            "on", "开", "true" -> {
                rejectExtraArgs("virtual on", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetVirtualBodies(enabled = true))
            }
            "off", "关", "false" -> {
                rejectExtraArgs("virtual off", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetVirtualBodies(enabled = false))
            }
            else ->
                DebugCommandParseResult.Rejected(
                    "virtual 只接受 on / off / status（收到「$action」）",
                )
        }
    }

    /**
     * `render tier` / `render tier force <a|b|c|auto>` / `render gaze ...`：
     * 活跃度分级的读数、强制档，以及注视分区开关与半角。
     *
     * 强制档是**调试手段**：模拟器里窗的位置由房间扫描决定，未必落在 69° 之外，
     * 强制 C 档才能把"关 Portal + 换玻璃 + 停星尘重烘 + 停跟眼"这条路径跑一遍。
     * `render gaze` 同理：模拟器头位挪不动（KB C34），只能靠强制档 / 改半角取证。
     *
     * @param args `render` 之后的参数
     */
    private fun parseRender(args: List<String>): DebugCommandParseResult {
        val first = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "render 需要子指令：`render tier` / `render tier force <a|b|c|auto>` / " +
                    "`render tiers [on|off|auto|status]` / " +
                    "`render gaze` / `render gaze on|off` / `render gaze <半角>`",
            )
        if (first == "gaze") return parseRenderGaze(args)
        if (first == "trust") return parseRenderTrust(args)
        if (first == "tiers") return parseRenderTiers(args)
        if (first != "tier") {
            return DebugCommandParseResult.Rejected(
                "不认识的 render 子指令「$first」（支持 `tier`、`tiers`、`gaze` 与 `trust`）",
            )
        }
        if (args.size == 1) return DebugCommandParseResult.Accepted(DebugCommand.RenderTierStatus)
        val second = args[1].lowercase(Locale.US)
        if (second != "force") {
            return DebugCommandParseResult.Rejected("不认识的 render tier 子指令「$second」（只支持 `force`）")
        }
        if (args.size > 3) return DebugCommandParseResult.Rejected("render tier force 只接受一个档位")
        val name = args.getOrNull(2)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("render tier force 需要 a / b / c / auto")
        val tier =
            when (name) {
                "a", "gaze", "注视" -> WindowActivityTier.GAZE
                "b", "peripheral", "边缘" -> WindowActivityTier.PERIPHERAL
                "c", "dormant", "休眠" -> WindowActivityTier.DORMANT
                "auto", "自动" -> null
                else ->
                    return DebugCommandParseResult.Rejected(
                        "render tier force 只接受 a / b / c / auto（收到「$name」）",
                    )
            }
        return DebugCommandParseResult.Accepted(DebugCommand.ForceWindowActivityTier(tier))
    }

    /**
     * `render tiers` / `render tiers on|off|auto`：**渲染分级**（不是窗口活跃度档）的读数与开关。
     *
     * ## 与 `render tier` 的区别（只差一个 s，别混）
     *
     * | 指令 | 管什么 |
     * | --- | --- |
     * | `render tier force a|b|c|auto` | 舷窗活跃度档（ADR-0017，按注视方向关 Portal） |
     * | `render tiers on|off|auto` | 渲染目标分级（七档 `POINT…WORLD` + 分级装载） |
     *
     * 开关只接受 `on` / `off` / `auto` 三个值，不给"只对某个天体生效"这种粒度：
     * 迁移开关的意义是**整条新判据能一键退回去**（评审 R18），有粒度就退不干净。
     * 裸发 `render tiers` 与 `render tiers status` 等价（都只读）；`status` 也接受，
     * 因为本项目其它读数指令（`tier status` / `log status`）都是这个写法，
     * 少这一个词就会出现"照着别处的习惯敲，结果被拒"的落差（2026-11-26 实测踩到）。
     *
     * @param args `render` 之后的参数（`args[0]` 一定是 `tiers`）
     */
    private fun parseRenderTiers(args: List<String>): DebugCommandParseResult {
        val value = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.RenderTiersStatus)
        if (args.size > 2) {
            return DebugCommandParseResult.Rejected("render tiers 只接受一个参数（on / off / auto / status）")
        }
        return when (value) {
            "on", "auto", "开", "自动" -> DebugCommandParseResult.Accepted(DebugCommand.SetRenderTiers(true))
            "off", "关", "旧" -> DebugCommandParseResult.Accepted(DebugCommand.SetRenderTiers(false))
            "status", "读", "状态" -> DebugCommandParseResult.Accepted(DebugCommand.RenderTiersStatus)
            else ->
                DebugCommandParseResult.Rejected(
                    "render tiers 只接受 on / off / auto / status（收到「$value」）",
                )
        }
    }

    /**
     * `render gaze` / `render gaze on|off` / `render gaze <半角>`：注视分区的读数与设置。
     *
     * 半角接受 `15`（度）这样的裸数字；也接受 `on` / `off` 当开关。
     * 非法值直接拒绝并说明范围，不悄悄钳制 —— 钳制会让人以为"指令生效了但画面没变"。
     *
     * @param args `render` 之后的参数（`args[0]` 一定是 `gaze`）
     */
    private fun parseRenderGaze(args: List<String>): DebugCommandParseResult {
        val value = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.RenderGazeStatus)
        if (value == "on" || value == "开") {
            return DebugCommandParseResult.Accepted(DebugCommand.SetGazePartition(true))
        }
        if (value == "off" || value == "关") {
            return DebugCommandParseResult.Accepted(DebugCommand.SetGazePartition(false))
        }
        val degrees = value.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "render gaze 只接受 on / off / 半角（度），收到「$value」",
            )
        if (!degrees.isFinite() ||
            degrees < GAZE_HALF_ANGLE_MIN_DEG ||
            degrees > GAZE_HALF_ANGLE_MAX_DEG
        ) {
            return DebugCommandParseResult.Rejected(
                "render gaze 半角必须在 ${GAZE_HALF_ANGLE_MIN_DEG}–${GAZE_HALF_ANGLE_MAX_DEG}° 之间" +
                    "（当前 $degrees）",
            )
        }
        return DebugCommandParseResult.Accepted(DebugCommand.SetGazeHalfAngle(degrees))
    }

    /**
     * `render trust drop|ok`：注入一次"眼位不可信"（**调试用**）。
     *
     * 只有 `drop` / `ok` 两个值，不给"持续 N 秒"：单帧注入正好复现真机上最坏的
     * 「偶发单帧丢失」，而长时间不可信属于设备故障，模拟器也造不出现场。
     * 非法值直接拒绝，不猜。
     *
     * @param args `render` 之后的参数（`args[0]` 一定是 `trust`）
     */
    private fun parseRenderTrust(args: List<String>): DebugCommandParseResult {
        val value = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "render trust 需要 drop（下一帧眼位按不可信）/ ok（取消），例如 `render trust drop`",
            )
        if (args.size > 2) return DebugCommandParseResult.Rejected("render trust 只接受一个参数")
        return when (value) {
            "drop", "丢", "不可信" -> DebugCommandParseResult.Accepted(DebugCommand.DropEyeTrustSample)
            "ok", "正常", "可信" -> DebugCommandParseResult.Accepted(DebugCommand.ClearEyeTrustDrop)
            else ->
                DebugCommandParseResult.Rejected(
                    "render trust 只接受 drop / ok（收到「$value」）",
                )
        }
    }

    private fun parsePlanet(args: List<String>): DebugCommandParseResult {
        val halfAngle = args.getOrNull(0)?.toDoubleOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "planet 需要半角（度），例如 `planet 80`；`planet 80 2` 指定第 2 颗行星",
            )
        if (halfAngle <= 0.0 || halfAngle > MAX_HALF_ANGLE_DEG) {
            return DebugCommandParseResult.Rejected(
                "planet 半角必须在 (0, $MAX_HALF_ANGLE_DEG] 度之间（当前 $halfAngle）",
            )
        }
        val indexText = args.getOrNull(1)
        val index =
            if (indexText == null) {
                null
            } else {
                indexText.toIntOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "行星下标必须是整数（当前「$indexText」）",
                    )
            }
        if (index != null && index < 0) {
            return DebugCommandParseResult.Rejected("行星下标不能为负（当前 $index）")
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.PlaceNearPlanet(halfAngleDegrees = halfAngle, planetIndex = index),
        )
    }

    /**
     * 解析 `land <高度m> [行星下标] [纬度] [经度]`（[DebugCommand.PlaceAtSurface]）。
     *
     * 与 [parsePlanet] 同一套"行星下标"尾部，但首参语义不同：这条是**离表面高度（米）**，
     * 不是半角。贴地高度对应的半角会超出 [MAX_HALF_ANGLE_DEG]，所以半角在**执行端**反解，
     * 这里只校验"高度是正的有限米数"，不校验半角上限。
     *
     * 后两个参数是**落点经纬度**（度，向东为正）：不给就用编译期默认值。
     * 有了它才能不改代码验第二个落点 —— 真实反照率途径的判据是"撒哈拉暖、太平洋蓝"，
     * 只验一个点时无法区分"途径生效"与"色板碰巧像"。
     */
    private fun parseLand(args: List<String>): DebugCommandParseResult {
        val altitudeM = args.getOrNull(0)?.toDoubleOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "land 需要离表面高度（米），例如 `land 9`；`land 9 2` 指定第 2 颗行星，" +
                    "`land 150 2 23 10` 再指定落点纬度 / 经度",
            )
        if (!altitudeM.isFinite() || altitudeM <= 0.0) {
            return DebugCommandParseResult.Rejected(
                "land 高度必须是正的有限米数（当前 $altitudeM）",
            )
        }
        val indexText = args.getOrNull(1)
        val index =
            if (indexText == null) {
                null
            } else {
                indexText.toIntOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "行星下标必须是整数（当前「$indexText」）",
                    )
            }
        if (index != null && index < 0) {
            return DebugCommandParseResult.Rejected("行星下标不能为负（当前 $index）")
        }
        // 经纬度必须成对给：只给纬度时经度取默认值会让落点跑到另一个半球，
        // 那不是"少写一个参数"，而是"验的完全是另一个点"。
        val latitudeText = args.getOrNull(2)
        val longitudeText = args.getOrNull(3)
        if (args.size > 4) {
            return DebugCommandParseResult.Rejected(
                "land 最多 4 个参数：`land <高度m> [行星下标] [纬度] [经度]`（当前「${args.joinToString(" ")}」）",
            )
        }
        if ((latitudeText == null) != (longitudeText == null)) {
            return DebugCommandParseResult.Rejected(
                "落点经纬度必须成对给：`land <高度m> [行星下标] <纬度> <经度>`",
            )
        }
        val latitudeDeg =
            latitudeText?.let { text ->
                val value = text.toDoubleOrNull()
                    ?: return DebugCommandParseResult.Rejected("纬度必须是数字（当前「$text」）")
                if (!value.isFinite() || value < -90.0 || value > 90.0) {
                    return DebugCommandParseResult.Rejected("纬度必须在 −90…90 度之间（当前 $value）")
                }
                value
            }
        val longitudeDeg =
            longitudeText?.let { text ->
                val value = text.toDoubleOrNull()
                    ?: return DebugCommandParseResult.Rejected("经度必须是数字（当前「$text」）")
                // 两种写法都收：−180…180（地理常识）与 0…360（读数口径 [SurfaceGeo.longitudeDegrees]）。
                // 不统一就会"写成 −140 落在一个点、写成 220 落在另一个点"，
                // 而读数永远只报 0–360 —— 现场会以为落点漂了（缺口 #33）。
                if (!value.isFinite() || value < -180.0 || value > 360.0) {
                    return DebugCommandParseResult.Rejected(
                        "经度必须在 −180…360 度之间（当前 $value）",
                    )
                }
                // 归一化到 [0,360)：`land … -140` 与 `land … 220` 必须落同一点
                ((value % 360.0) + 360.0) % 360.0
            }
        return DebugCommandParseResult.Accepted(
            DebugCommand.PlaceAtSurface(
                altitudeM = altitudeM,
                planetIndex = index,
                latitudeDeg = latitudeDeg,
                longitudeDeg = longitudeDeg,
            ),
        )
    }

    /**
     * 解析 `sun phase <度>|auto`（[DebugCommand.SetSunPhase]）。
     *
     * 相位是**当地太阳高度角**，不是方位角：地平线下为负、正午可到 +90。
     * 上限取 ±90 而不是 ±180：高度角超过 ±90 没有物理含义（那已经是另一侧的子夜点了）。
     */
    private fun parseSun(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "sun 需要子命令，例如 `sun phase 30`（当地太阳高度角，auto = 真实几何）",
            )
        if (action != "phase" || args.size > 2) {
            return DebugCommandParseResult.Rejected(
                "sun 只支持 `sun phase <度|auto>`（当前「${args.joinToString(" ")}」）",
            )
        }
        val text = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "sun phase 需要太阳高度角（度，−90…90）或 auto，例如 `sun phase 30`",
            )
        if (text == "auto" || text == "自动") {
            return DebugCommandParseResult.Accepted(DebugCommand.SetSunPhase(phaseDegrees = null))
        }
        val phase = text.toDoubleOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "sun phase 的值必须是数字或 auto（当前「$text」）",
            )
        if (!phase.isFinite() || phase < -90.0 || phase > 90.0) {
            return DebugCommandParseResult.Rejected("sun phase 必须在 −90…90 度之间（当前 $phase）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.SetSunPhase(phaseDegrees = phase))
    }

    /**
     * 解析 `terrain path ring|tiled` / `terrain status`（`SURF-12` 瓦片流切换）。
     *
     * 只接受这两个词，拼错直接拒（与 `relief` 同一口径：静默退回会让 A/B 取证变成
     * "改了没效果"的假象）。
     *
     * @param args `terrain` 之后的参数
     */
    private fun parseTerrain(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        return when (subject) {
            null, "status", "状态" -> {
                if (args.size > 1) {
                    return DebugCommandParseResult.Rejected("`terrain status` 不收多余参数")
                }
                DebugCommandParseResult.Accepted(DebugCommand.TerrainStatus)
            }
            "path", "路径" -> {
                val value = args.getOrNull(1)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected("terrain path 需要 ring 或 tiled")
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("terrain path 只接受一个取值")
                }
                when (value) {
                    "ring", "ringband", "band" -> DebugCommandParseResult.Accepted(DebugCommand.SetTerrainPath(tiled = false))
                    "tiled", "tile", "quadtree" -> DebugCommandParseResult.Accepted(DebugCommand.SetTerrainPath(tiled = true))
                    else -> DebugCommandParseResult.Rejected("未知的地形路径「$value」：只支持 ring / tiled")
                }
            }
            "edges", "edge", "线框", "边" -> {
                val value = args.getOrNull(1)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected("terrain edges 需要 on 或 off")
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("terrain edges 只接受一个取值")
                }
                when (value) {
                    "on", "true", "1" -> DebugCommandParseResult.Accepted(DebugCommand.SetTerrainEdgeBand(enabled = true))
                    "off", "false", "0" -> DebugCommandParseResult.Accepted(DebugCommand.SetTerrainEdgeBand(enabled = false))
                    else -> DebugCommandParseResult.Rejected("terrain edges 只支持 on / off（收到「$value」）")
                }
            }
            "seam", "stitch", "接缝", "缝合" -> {
                val value = args.getOrNull(1)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected("terrain seam 需要 on 或 off")
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("terrain seam 只接受一个取值")
                }
                when (value) {
                    "on", "true", "1" -> DebugCommandParseResult.Accepted(DebugCommand.SetTerrainSeamStitch(enabled = true))
                    "off", "false", "0" -> DebugCommandParseResult.Accepted(DebugCommand.SetTerrainSeamStitch(enabled = false))
                    else -> DebugCommandParseResult.Rejected("terrain seam 只支持 on / off（收到「$value」）")
                }
            }
            else -> DebugCommandParseResult.Rejected("不认识的 terrain 子指令「$subject」：支持 path / edges / seam / status")
        }
    }

    /**
     * 解析 `cloud gpu on|off` / `cloud debug <n>` / `cloud status`（`SURF-13`）。
     *
     * 只接受这三个子指令，拼错直接拒（与 `terrain path` 同一口径：静默退回会让 A/B 取证
     * 变成"改了没效果"的假象）。
     *
     * @param args `cloud` 之后的参数
     */
    private fun parseCloud(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        return when (subject) {
            null, "status", "状态" ->
                if (args.size > 1) {
                    DebugCommandParseResult.Rejected("`cloud status` 不收多余参数")
                } else {
                    DebugCommandParseResult.Accepted(DebugCommand.CloudStatus)
                }
            "gpu", "着色器" -> {
                val value = args.getOrNull(1)?.lowercase(Locale.US)
                if (value == null) {
                    return DebugCommandParseResult.Rejected("cloud gpu 需要 on 或 off")
                }
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("cloud gpu 只接受一个取值")
                }
                when (value) {
                    "on", "true", "1" -> DebugCommandParseResult.Accepted(DebugCommand.SetCloudGpu(enabled = true))
                    "off", "false", "0" -> DebugCommandParseResult.Accepted(DebugCommand.SetCloudGpu(enabled = false))
                    else -> DebugCommandParseResult.Rejected("cloud gpu 只支持 on / off（收到「$value」）")
                }
            }
            "debug", "mode" -> {
                val raw = args.getOrNull(1)
                val value = raw?.toFloatOrNull()
                if (value == null || value < 0f || value > CLOUD_DEBUG_MODE_MAX) {
                    return DebugCommandParseResult.Rejected(
                        "cloud debug 需要 0–${CLOUD_DEBUG_MODE_MAX.toInt()} 的数（收到「$raw」）" +
                            "：0 正常 / 1 纯品红 / 2 密度灰度 / 3 透射率灰度 / 4 相函数灰度" +
                            " / 5 区间有无 / 6 进入距离 / 7 离开距离 / 8 区间中点密度；" +
                            "地表天空（surfaceSky）里 5 = 方向图 / 6 = 纯天空渐变 / 7 = 天气值 / 8 = 覆盖度密度" +
                            " / 9 = 低云不透明度 / 10 = 中云单独 / 11 = 高云单独",
                    )
                }
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("cloud debug 只接受一个取值")
                }
                DebugCommandParseResult.Accepted(DebugCommand.SetCloudGpuDebug(mode = value))
            }
            "coverage", "云量" -> {
                // 云量标定入口：`cloud coverage 0.52` / `cloud coverage off`
                val raw = args.getOrNull(1)
                if (raw == null) {
                    return DebugCommandParseResult.Rejected("cloud coverage 需要 0–1 的数，或 off 恢复行星云量")
                }
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("cloud coverage 只接受一个取值")
                }
                if (raw.equals("off", ignoreCase = true)) {
                    return DebugCommandParseResult.Accepted(DebugCommand.SetCloudCoverage(coverage = null))
                }
                val value = raw.toFloatOrNull()
                if (value == null || !value.isFinite() || value < 0f || value > 1f) {
                    return DebugCommandParseResult.Rejected(
                        "cloud coverage 需要 0–1 的数（收到「$raw」）；off = 恢复行星云量",
                    )
                }
                DebugCommandParseResult.Accepted(DebugCommand.SetCloudCoverage(coverage = value))
            }
            "freeze", "冻结", "演化" -> {
                // 云演化时间冻结：`cloud freeze on`（锁存当前）/ `cloud freeze 120`（指定秒）/ `off`
                val raw = args.getOrNull(1)
                if (raw == null) {
                    return DebugCommandParseResult.Rejected(
                        "cloud freeze 需要 on|off 或一个秒数（例：`cloud freeze on` / `cloud freeze 120`）",
                    )
                }
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("cloud freeze 只接受一个取值")
                }
                if (raw.equals("off", ignoreCase = true)) {
                    return DebugCommandParseResult.Accepted(
                        DebugCommand.SetCloudEvolutionFreeze(frozen = false, seconds = null),
                    )
                }
                if (raw.equals("on", ignoreCase = true)) {
                    return DebugCommandParseResult.Accepted(
                        DebugCommand.SetCloudEvolutionFreeze(frozen = true, seconds = null),
                    )
                }
                val seconds = raw.toFloatOrNull()
                if (seconds == null || !seconds.isFinite() || seconds < 0f) {
                    return DebugCommandParseResult.Rejected(
                        "cloud freeze 需要 on|off 或 ≥ 0 的秒数（收到「$raw」）",
                    )
                }
                DebugCommandParseResult.Accepted(
                    DebugCommand.SetCloudEvolutionFreeze(frozen = true, seconds = seconds),
                )
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 cloud 子指令「$subject」：支持 gpu / debug / coverage / status",
            )
        }
    }

    /**
     * 解析 `relief <标识>`（[DebugCommand.SetTerrainRelief]）。
     *
     * ## 为什么校验放在这里而不是运行时兜底
     *
     * `terrainReliefOf` 对写错的标识是**静默退回程序化**（调试开关写错不该让游戏起不来）。
     * 但对 A/B 取证来说那是"改了没效果"的经典假象：发 `relief earth_dem`（下划线打错）
     * 之后画面完全不变，读数也没有任何提示。所以这条指令在**入口**就把格式错拒掉，
     * 与 `surface attitude` / `sun phase` 同一口径。
     *
     * 合法取值：`procedural`、`earth-dem`、`blend:<程序化权重>:<真实权重>`（权重见 [blendWeightsOf]）。
     *
     * @param args `relief` 之后的参数
     */
    private fun parseRelief(args: List<String>): DebugCommandParseResult {
        if (args.isEmpty()) {
            return DebugCommandParseResult.Rejected(
                "relief 需要途径标识：procedural / earth-dem / blend:60:40" +
                    "（例如 `relief blend:60:40` 把程序化与真实高程按 6:4 混合）",
            )
        }
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected(
                "relief 只接受一个标识（当前「${args.joinToString(" ")}」）",
            )
        }
        val text = args[0].lowercase(Locale.US)
        val accepted = when {
            text == ProceduralTerrainRelief.ID -> true
            text == ElevationDemTerrainRelief.ID -> true
            else -> blendWeightsOf(text) != null
        }
        if (!accepted) {
            return DebugCommandParseResult.Rejected(
                "未知的地形途径「${args[0]}」：只支持 procedural / earth-dem / blend:<程序化>:<真实>",
            )
        }
        return DebugCommandParseResult.Accepted(DebugCommand.SetTerrainRelief(text))
    }

    /**
     * 解析 `furniture ...`（整件搬动的家具：三维星图白桌 / 传送门门框，用户 2026-12-07 R5.6）。
     *
     * ## 为什么需要这条通道
     *
     * 3 s 自锁定要的是"手贴在家具上握拳不动 3 s"，而模拟器不派发握拳、手位姿是静态占位
     * （KB C37），产品路径在模拟器上永远走不完计时。后门**只跳过计时与手位移**：
     * 拖动预览走 `FurnitureGrabPort.previewOffset`、落位走 `commit`、写盘走组合根回调 ——
     * 与真机同一条路径，所以模拟器验到的落位语义可以直接沿用。
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `furniture` / `furniture status` | 读数：阶段 / 部位 / 进度 / 位移 / 现在哪几件可抓 |
     * | `furniture grab <starmap|portal>` | 调试抓起（跳过 3 s 计时） |
     * | `furniture grab off` | 松手落位（提交预览并写盘） |
     * | `furniture move <dx> <dy> <dz>` | 把抓着的家具挪一个增量（米，Stage） |
     * | `furniture turn <度>` | 把抓着的家具绕竖轴转一个增量（正 = 俯视逆时针） |
     *
     * @param args `furniture` 之后的参数
     */
    private fun parseFurniture(args: List<String>): DebugCommandParseResult {
        val head = args.firstOrNull()?.lowercase(Locale.US)
        val rest = args.drop(1)
        return when (head) {
            null, "status", "st", "read" ->
                rejectExtraArgs("furniture status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.FurnitureStatus)
            "grab", "grip", "抓" -> {
                val raw = rest.firstOrNull()?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "furniture grab 需要部位名或 off：starmap / portal / off",
                    )
                rejectExtraArgs("furniture grab <id|off>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(
                        DebugCommand.FurnitureGrab(if (raw == "off" || raw == "关") null else raw),
                    )
            }
            "move", "m", "挪" -> {
                val dx = rest.getOrNull(0)?.toFloatOrNull()
                val dy = rest.getOrNull(1)?.toFloatOrNull()
                val dz = rest.getOrNull(2)?.toFloatOrNull()
                if (dx == null || dy == null || dz == null || !dx.isFinite() || !dy.isFinite() || !dz.isFinite()) {
                    return DebugCommandParseResult.Rejected("furniture move 需要 <dx> <dy> <dz>（米）")
                }
                rejectExtraArgs("furniture move <dx> <dy> <dz>", rest.drop(3))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.FurnitureMove(dx, dy, dz))
            }
            "turn", "rot", "转" -> {
                val degrees = rest.firstOrNull()?.toFloatOrNull()
                if (degrees == null || !degrees.isFinite()) {
                    return DebugCommandParseResult.Rejected("furniture turn 需要 <度>（例如 furniture turn 30）")
                }
                rejectExtraArgs("furniture turn <度>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.FurnitureTurn(degrees))
            }
            else -> DebugCommandParseResult.Rejected(
                "未知的 furniture 子命令「$head」：status / grab <id|off> / move <dx> <dy> <dz> / turn <度>",
            )
        }
    }

    /**
     * `grab status|reset`：抓握仲裁的影子读数（P0，只测量不改变行为）。
     *
     * 只读"按距离该抓谁 vs 按帧序会抓谁"的偏离统计；改归属必须走 P1 的显式开关，
     * 不给一条"顺手把仲裁打开"的调试指令 —— 那样真机手感回归时无法归因。
     *
     * @param args `grab` 之后的参数
     */
    private fun parseGrabArbitration(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        if (subject == null || subject == "status" || subject == "状态" || subject == "读数") {
            return rejectExtraArgs("grab status", args.drop(if (subject == null) 0 else 1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.GrabArbitrationStatus)
        }
        if (subject == "reset" || subject == "清零" || subject == "重置") {
            return rejectExtraArgs("grab reset", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.ResetGrabArbitration)
        }
        if (subject == "volume" || subject == "体积" || subject == "区域") {
            val action = args.getOrNull(1)?.lowercase(Locale.US)
            return when (action) {
                null, "status", "状态", "读数" ->
                    rejectExtraArgs("grab volume status", args.drop(2))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.GrabVolumeStatus)

                "on", "开", "开启", "显示" ->
                    rejectExtraArgs("grab volume on", args.drop(2))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.SetGrabVolumeOverlay(true))

                "off", "关", "关闭", "隐藏" ->
                    rejectExtraArgs("grab volume off", args.drop(2))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.SetGrabVolumeOverlay(false))

                else ->
                    DebugCommandParseResult.Rejected(
                        "不认识的 grab volume 子指令「$action」（支持 `on` / `off` / `status`）",
                    )
            }
        }
        return DebugCommandParseResult.Rejected(
            "不认识的 grab 子指令「$subject」（支持 `grab status` / `grab reset` / `grab volume on|off|status`）",
        )
    }

    /**
     * 解析 `cockpit ...`（座舱操作三件套的调试通道）。
     *
     * ## 为什么需要这条通道
     *
     * 实体推杆 / 摇杆要验的是"写进 `TransformComponent` 之后画不画得出来"，而模拟器**没有**
     * 拖动实体推杆的手（握持事件不派发、手位姿是静态占位，KB C37）。没有后门就只能靠平板
     * 输入间接触发，无法在同一机位做分段 A/B。
     *
     * 后门**只改输入**：`lever` 走 `setThrottleLever`、`stick` 走 `setAxis`，与平板 / 手柄
     * 同一条产品路径；关节下一帧从 `flight.throttleLever()` / `flight.axis(...)` 读回来。
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `cockpit` / `cockpit status` | 读数：关节 / 杆位 / 滑架 z / 摇杆角 / 托盘 / 起落架 |
     * | `cockpit lever <0…1>` | 推杆杆位（0.5 = 零速 ⇒ 滑架 z = 0） |
     * | `cockpit stick <俯仰°> <偏航°> [翻滚°]` | 摇杆两轴（正俯仰 = 抬头，正偏航 = 右转） |
     * | `cockpit gear <on|off|auto>` | 托盘小飞船起落架强制放下 / 收起 / 回到自动判 |
     * | `cockpit mode <turn|roll|strafe>` | 摇杆操作模式（跳过实体按钮，只写模式状态） |
     * | `cockpit occluder <on|off>` | 房间网格逐像素深度遮挡的 A/B 开关（关掉退回件级判定） |
     *
     * @param args `cockpit` 之后的参数
     */
    private fun parseCockpit(args: List<String>): DebugCommandParseResult {
        val head = args.firstOrNull()?.lowercase(Locale.US)
        val rest = args.drop(1)
        return when (head) {
            null, "status", "st", "read" ->
                rejectExtraArgs("cockpit status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitStatus)
            "lever", "l", "throttle" -> {
                val value =
                    rest.firstOrNull()?.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("cockpit lever 需要 0–1 的杆位")
                if (!value.isFinite() || value < 0f || value > 1f) {
                    return DebugCommandParseResult.Rejected("cockpit lever 的杆位必须在 0–1（当前 $value）")
                }
                rejectExtraArgs("cockpit lever <0…1>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitLever(value))
            }
            "stick", "s" -> {
                val pitch =
                    rest.getOrNull(0)?.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("cockpit stick 需要 <俯仰°> <偏航°> [翻滚°]")
                val yaw =
                    rest.getOrNull(1)?.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("cockpit stick 需要 <俯仰°> <偏航°> [翻滚°]")
                val roll = rest.getOrNull(2)?.toFloatOrNull() ?: 0f
                if (!pitch.isFinite() || !yaw.isFinite() || !roll.isFinite()) {
                    return DebugCommandParseResult.Rejected("cockpit stick 的角度必须是有限数")
                }
                rejectExtraArgs("cockpit stick <俯仰°> <偏航°> [翻滚°]", rest.drop(3))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitStick(pitch, yaw, roll))
            }
            "gear", "g" -> {
                val deployed =
                    when (rest.firstOrNull()?.lowercase(Locale.US)) {
                        "on", "down", "1", "true", "放下" -> true
                        "off", "up", "0", "false", "收起" -> false
                        "auto", "自动", null -> null
                        else ->
                            return DebugCommandParseResult.Rejected(
                                "cockpit gear 只接受 on / off / auto（当前「${rest.joinToString(" ")}」）",
                            )
                    }
                rejectExtraArgs("cockpit gear <on|off|auto>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitGear(deployed))
            }
            "mode", "模式" -> {
                val mode =
                    when (rest.firstOrNull()?.lowercase(Locale.US)) {
                        "turn", "转", "转向" -> com.spacetraveler.cockpit.CockpitStickMode.TURN
                        "roll", "滚", "滚转" -> com.spacetraveler.cockpit.CockpitStickMode.ROLL
                        "strafe", "移", "横移" -> com.spacetraveler.cockpit.CockpitStickMode.STRAFE
                        else ->
                            return DebugCommandParseResult.Rejected(
                                "cockpit mode 只接受 turn / roll / strafe（当前「${rest.joinToString(" ")}」）",
                            )
                    }
                rejectExtraArgs("cockpit mode <turn|roll|strafe>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitMode(mode))
            }
            "aim", "指" -> {
                val id = rest.firstOrNull()?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "cockpit aim 需要部位名或 off：throttle.lever / joystick.lever / throttle / joystick / console / off",
                    )
                rejectExtraArgs("cockpit aim <id|off>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(
                        DebugCommand.CockpitAim(if (id == "off" || id == "关") null else id),
                    )
            }
            "grab", "grip" -> {
                val id =
                    rest.firstOrNull()?.lowercase(Locale.US)
                        ?: return DebugCommandParseResult.Rejected(
                            "cockpit grab 需要部位名：throttle.lever / joystick.lever / throttle / joystick / console",
                        )
                rejectExtraArgs("cockpit grab <id>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitGrab(id))
            }
            "turn", "rot", "转" -> {
                val degrees = rest.firstOrNull()?.toFloatOrNull()
                if (degrees == null || !degrees.isFinite()) {
                    return DebugCommandParseResult.Rejected("cockpit turn 需要 <度>（例如 cockpit turn 30）")
                }
                rejectExtraArgs("cockpit turn <度>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitTurn(degrees))
            }
            "move", "m" -> {
                val dx = rest.getOrNull(0)?.toFloatOrNull()
                val dy = rest.getOrNull(1)?.toFloatOrNull()
                val dz = rest.getOrNull(2)?.toFloatOrNull()
                if (dx == null || dy == null || dz == null || !dx.isFinite() || !dy.isFinite() || !dz.isFinite()) {
                    return DebugCommandParseResult.Rejected("cockpit move 需要 <dx> <dy> <dz>（米）")
                }
                rejectExtraArgs("cockpit move <dx> <dy> <dz>", rest.drop(3))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitMove(dx, dy, dz))
            }
            "release", "drop" ->
                rejectExtraArgs("cockpit release", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitRelease)
            "occluder", "occ", "遮挡" -> {
                val enabled =
                    when (rest.firstOrNull()?.lowercase(Locale.US)) {
                        "on", "1", "true", "开", "开遮挡" -> true
                        "off", "0", "false", "关", "关遮挡" -> false
                        else ->
                            return DebugCommandParseResult.Rejected(
                                "cockpit occluder 只接受 on / off（当前「${rest.joinToString(" ")}」）",
                            )
                    }
                rejectExtraArgs("cockpit occluder <on|off>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitOccluder(enabled))
            }
            "screen", "屏" -> parseCockpitScreen(rest)
            else ->
                DebugCommandParseResult.Rejected(
                    "cockpit 只支持 status / lever / stick / gear / mode / grab / aim / move / release / occluder" +
                        " / screen（当前「${args.joinToString(" ")}」）",
                )
        }
    }

    /**
     * 解析 `cockpit screen ...`（中间附着屏的调试通道）。
     *
     * 模拟器不派发扳机，屏上的标签 / 星球 / 按钮没有端到端点击入口；
     * 这里只补"从 UV 到产品命中处理"的那一段，命中判定本身仍是产品代码。
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `cockpit screen` / `cockpit screen status` | 读数：当前页 / 临时目标 / 回执 / 三页摘要 |
     * | `cockpit screen points` | 所有可点区域的 UV（标签 / 星球 / 开始停止按钮） |
     * | `cockpit screen ray` | 本帧射线落在屏上的 UV（没打中时说明原因） |
     * | `cockpit screen tap <u> <v>` | 按屏幕 UV 点一下（0..1） |
     * | `cockpit screen cursor <u> <v>` / `off` | **调试**：把指向点钉在某个 UV / 撤回钉住 |
     *
     * @param args `screen` 之后的参数
     */
    private fun parseCockpitScreen(args: List<String>): DebugCommandParseResult {
        val head = args.firstOrNull()?.lowercase(Locale.US)
        val rest = args.drop(1)
        return when (head) {
            null, "status", "st", "read" ->
                rejectExtraArgs("cockpit screen status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenStatus)
            "points", "point", "点位" ->
                rejectExtraArgs("cockpit screen points", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenPoints)
            "ray", "射线" ->
                rejectExtraArgs("cockpit screen ray", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenRay)
            "visible", "show", "hide", "显隐" -> {
                val flag = rest.firstOrNull()?.lowercase(Locale.US)
                val visible =
                    when (flag) {
                        "on", "show", "true", "开", "显示" -> true
                        "off", "hide", "false", "关", "隐藏" -> false
                        else ->
                            return DebugCommandParseResult.Rejected(
                                "cockpit screen visible 只接受 on / off（收到「${flag ?: "无"}」）",
                            )
                    }
                rejectExtraArgs("cockpit screen visible <on|off>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenVisible(visible))
            }
            "shift", "偏移" -> parseCockpitScreenShift(rest)
            "scale", "尺寸", "缩放" -> parseCockpitScreenScale(rest)
            "frame", "框", "外框" -> {
                val flag = rest.firstOrNull()?.lowercase(Locale.US)
                val on =
                    when (flag) {
                        "on", "show", "true", "开" -> true
                        "off", "hide", "false", "关" -> false
                        else ->
                            return DebugCommandParseResult.Rejected(
                                "cockpit screen frame 只接受 on / off（收到「${flag ?: "无"}」）",
                            )
                    }
                rejectExtraArgs("cockpit screen frame <on|off>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenFrame(on))
            }
            "tap", "click", "点" -> {
                val u = rest.getOrNull(0)?.toFloatOrNull()
                val v = rest.getOrNull(1)?.toFloatOrNull()
                if (u == null || v == null || !u.isFinite() || !v.isFinite()) {
                    return DebugCommandParseResult.Rejected("cockpit screen tap 需要 <u> <v>（屏幕 UV，0..1）")
                }
                if (u < 0f || u > 1f || v < 0f || v > 1f) {
                    return DebugCommandParseResult.Rejected(
                        "cockpit screen tap 的 UV 必须在 0..1（当前 $u, $v）",
                    )
                }
                rejectExtraArgs("cockpit screen tap <u> <v>", rest.drop(2))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenTap(u, v))
            }
            "cursor", "指针", "指向" -> {
                val flag = rest.firstOrNull()?.lowercase(Locale.US)
                if (flag in setOf("off", "none", "clear", "关", "清")) {
                    return rejectExtraArgs("cockpit screen cursor off", rest.drop(1))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenCursorOff)
                }
                val u = rest.getOrNull(0)?.toFloatOrNull()
                val v = rest.getOrNull(1)?.toFloatOrNull()
                if (u == null || v == null || !u.isFinite() || !v.isFinite()) {
                    return DebugCommandParseResult.Rejected(
                        "cockpit screen cursor 需要 <u> <v>（屏幕 UV，0..1）或 off",
                    )
                }
                if (u < 0f || u > 1f || v < 0f || v > 1f) {
                    return DebugCommandParseResult.Rejected(
                        "cockpit screen cursor 的 UV 必须在 0..1（当前 $u, $v）",
                    )
                }
                rejectExtraArgs("cockpit screen cursor <u> <v>", rest.drop(2))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenCursor(u, v))
            }
            else ->
                DebugCommandParseResult.Rejected(
                    "cockpit screen 只支持 status / points / tap <u> <v> / cursor <u> <v>|off / " +
                        "visible <on|off> / shift <右> <上> <法线> / scale <倍数>" +
                        "（当前「${args.joinToString(" ")}」）",
                )
        }
    }

    /**
     * `cockpit screen scale <倍数>`（世界尺寸倍数，0.25..4）。
     *
     * 平台面板"声明的 dp 折合多少毫米"没有官方口径，只能实测标定：
     * 2026-12-04 标定出本机是 0.4 mm/dp（见 [ConsolePanelSpec.PANEL_MM_PER_DP]），
     * 因此 [ConsolePanelSpec.CARRIER_SCALE] 定为 1.0。这个倍数留给换设备后重新标定。
     *
     * @param args `scale` 之后的参数
     */
    private fun parseCockpitScreenScale(args: List<String>): DebugCommandParseResult {
        val factor = args.firstOrNull()?.toFloatOrNull()
        if (factor == null || !factor.isFinite()) {
            return DebugCommandParseResult.Rejected("cockpit screen scale 需要一个倍数（如 1.0）")
        }
        if (factor < SCALE_MIN || factor > SCALE_MAX) {
            return DebugCommandParseResult.Rejected(
                String.format(Locale.US, "cockpit screen scale 限 %.2f..%.2f 倍（收到 %.3f）", SCALE_MIN, SCALE_MAX, factor),
            )
        }
        return rejectExtraArgs("cockpit screen scale <倍数>", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenScale(factor))
    }

    /**
     * 中间屏世界尺寸倍数的扫描范围：0.25..4。
     *
     * 下限 0.25 覆盖"平台按 density 折算、实际只有设计值四分之一"这类情形；
     * 上限 4 覆盖"实体缩放被应用了两次、要 sqrt 补偿"的情形（0.5 → 需 1.41，余量到 4 足够）。
     */
    private const val SCALE_MIN: Float = 0.25f

    /** 中间屏世界尺寸倍数的上限（见 [SCALE_MIN]）。 */
    private const val SCALE_MAX: Float = 4f

    /**
     * `cockpit screen shift <右> <上> <法线>` / `cockpit screen shift reset`（米）。
     *
     * 三个数都是**沿屏幕自身方向**的分量，不是世界坐标：屏幕是斜的，
     * 用世界 XYZ 校准时改一个轴会同时把屏挪到旁边去，扫不出"只往玻璃里压一点"。
     *
     * @param args `shift` 之后的参数
     */
    private fun parseCockpitScreenShift(args: List<String>): DebugCommandParseResult {
        if (args.firstOrNull()?.lowercase(Locale.US) in setOf("reset", "zero", "归零", "清")) {
            rejectExtraArgs("cockpit screen shift reset", args.drop(1))
                ?: return DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenShift(0f, 0f, 0f))
        }
        val right = args.getOrNull(0)?.toFloatOrNull()
        val up = args.getOrNull(1)?.toFloatOrNull()
        val normal = args.getOrNull(2)?.toFloatOrNull()
        if (right == null || up == null || normal == null) {
            return DebugCommandParseResult.Rejected(
                "cockpit screen shift 需要三个数（米）：<右> <上> <法线>，或 `shift reset`",
            )
        }
        if (!right.isFinite() || !up.isFinite() || !normal.isFinite()) {
            return DebugCommandParseResult.Rejected("cockpit screen shift 的三个数必须是有限值")
        }
        // ±0.5 m 已经比整个仪表台都大：再远就不是"校准贴面"而是把屏扔掉了
        val limit = 0.5f
        if (kotlin.math.abs(right) > limit || kotlin.math.abs(up) > limit || kotlin.math.abs(normal) > limit) {
            return DebugCommandParseResult.Rejected(
                String.format(Locale.US, "cockpit screen shift 每轴限 ±%.2f m（收到 %.3f / %.3f / %.3f）", limit, right, up, normal),
            )
        }
        val extra = rejectExtraArgs("cockpit screen shift <右> <上> <法线>", args.drop(3))
        if (extra != null) return extra
        return DebugCommandParseResult.Accepted(DebugCommand.CockpitScreenShift(right, up, normal))
    }

    /**
     * 解析 `horizon [0..90|off|bake|status]`（[DebugCommand.SetTerrainHorizon] / [DebugCommand.ShowTerrainHorizon]）。
     *
     * 无参数等价于 `horizon status`（与 `hud` / `light` / `nav` 的约定一致）。
     *
     * | 入参 | 效果 |
     * | --- | --- |
     * | `90` | 全遮挡（只剩环境光），B1 的"暗帧" |
     * | `0` / `off` | 无遮挡（阴影项恒 1），B1 / B7 的"基准帧" |
     * | `bake` / `auto` | 回到真烘焙（产品行为） |
     *
     * 为什么 `off` 映射到 **0°** 而不是"解绑贴图"：[com.spacetraveler.surface.HorizonMap.encodeElevationDeg]
     * 把 0 定义成"没有遮挡"，而 `smoothstep(-1°, +1°, 太阳仰角 − 0°)` 在太阳高于地平线时
     * 恒为 1.0 —— 与"没绑图"逐像素一致，但不用多一条解绑路径（少一条就少一个只在一侧出现的缺陷）。
     */
    private fun parseHorizon(args: List<String>): DebugCommandParseResult {
        val head = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.ShowTerrainHorizon)
        val rest = args.drop(1)
        if (head == "status" || head == "st" || head == "read") {
            return rejectExtraArgs("horizon status", rest)
                ?: DebugCommandParseResult.Accepted(DebugCommand.ShowTerrainHorizon)
        }
        if (head == "bake" || head == "auto" || head == "product" || head == "rebake") {
            return rejectExtraArgs("horizon $head", rest)
                ?: DebugCommandParseResult.Accepted(DebugCommand.SetTerrainHorizon(elevationDeg = null))
        }
        if (head == "off" || head == "none" || head == "disable") {
            return rejectExtraArgs("horizon $head", rest)
                ?: DebugCommandParseResult.Accepted(DebugCommand.SetTerrainHorizon(elevationDeg = 0f))
        }
        val degrees = head.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "horizon 需要 0–90 的仰角 / off / bake（当前「${args.joinToString(" ")}」）",
            )
        if (!(degrees >= 0f && degrees <= 90f)) {
            return DebugCommandParseResult.Rejected("horizon 的仰角必须在 0–90 度之间（当前 $degrees）")
        }
        return rejectExtraArgs("horizon", rest)
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetTerrainHorizon(elevationDeg = degrees))
    }

    /**
     * 解析 `telescope ...`（天文望远镜的调试通道）。
     *
     * ## 为什么需要这条通道
     *
     * 望远镜有两条链路在模拟器上**没有真实输入**：
     *
     * | 链路 | 模拟器现状 | 后门 |
     * | --- | --- | --- |
     * | 瞄准（手柄射线 → θ） | 眼位固定、射线是静态占位（KB C37） ⇒ 玩家凑不到目镜前 | `telescope aim <方位°> <俯仰°>` |
     * | 握屏（手位姿 → qA/qW） | 同上，手不会动 | `telescope grab <x> <y> <z>` / `telescope release` |
     *
     * 后门**只改输入**：θ 改完仍走 `TelescopePointing` → 采样 → 上屏的同一条产品代码；
     * 抓取走 `TelescopeScreenGrab` 的真实反解。所以模拟器验的是产品逻辑，不是另一条分支。
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `telescope` / `telescope status` | 读数：视场 / 倍率 / θ / φ / 像面 / 目镜 / 支架屏 / 握筒 |
     * | `telescope zoom in|out` | 换一档（1× 与 3000× 之间按 √10 等比 7 档） |
     * | `telescope field <0…6>` | 直接设档位（0 = 30°/1×，6 = 0.01°/3000×） |
     * | `telescope slide <pitch|yaw|zoom> <±行程>` | 模拟滑一次支架屏刻度（倍率参与行程换算） |
     * | `telescope tube grab|turn|release` | 调试握筒（模拟器不派发握持事件） |
     * | `telescope eye <on|off|米>` | 强制目镜接近距离（回显目镜画面显隐） |
     * | `telescope gap <毫米|off>` | 强制"相机—像面"跟随间隙（量近裁剪面） |
     * | `telescope aim <方位°> <俯仰°>` | 直接设逻辑视向 θ（装配根坐标；自动夹进指向锥） |
     * | `telescope aim body <下标>` | 把准星对准窗外第 N 个天体（0 = 中心天体；走天球→Stage 换算） |
     * | `telescope snap` | 把镜筒立刻摆到 θ（跳过缓动，只看"筒子真的转了"） |
     * | `telescope grab <x> <y> <z>` | 调试握屏：手放在装配根坐标的这一点（米） |
     * | `telescope move <x> <y> <z>` | 调试握屏：把手挪到新位置（走真实反解，验"屏幕跟手") |
     * | `telescope release` | 调试松手（姿态停在原处，不回位） |
     * | `telescope reset` | 调试复位：两个球关节回静止姿态 |
     * | `telescope lock` | 十字准星锁定（星体优先 → 上层结构兜底 → 交给驾驶会话） |
     * | `telescope crosshair` | 点支架屏中央准星（自动对准最近可锁定光点 / 已锁定时解除） |
     *
     * @param args `telescope` 之后的参数
     */
    private fun parseTelescope(args: List<String>): DebugCommandParseResult {
        val head = args.firstOrNull()?.lowercase(Locale.US)
        val rest = args.drop(1)
        return when (head) {
            null, "status", "st", "read" ->
                rejectExtraArgs("telescope status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeStatus)
            "zoom", "z" -> {
                val direction =
                    when (rest.firstOrNull()?.lowercase(Locale.US)) {
                        "in", "+", "放大", "big" -> 1
                        "out", "-", "缩小", "small" -> -1
                        else ->
                            return DebugCommandParseResult.Rejected(
                                "telescope zoom 只接受 in / out（当前「${rest.joinToString(" ")}」）",
                            )
                    }
                rejectExtraArgs("telescope zoom in|out", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeZoom(direction))
            }
            "field", "f" -> {
                val step =
                    rest.firstOrNull()?.toIntOrNull()
                        ?: return DebugCommandParseResult.Rejected("telescope field 需要 0–6 的档位下标")
                if (step !in 0..6) {
                    return DebugCommandParseResult.Rejected("telescope field 的档位下标必须在 0–6（当前 $step）")
                }
                rejectExtraArgs("telescope field <0…6>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeField(step))
            }
            "aim", "a" -> {
                // `telescope aim body <下标>`：把准星对准窗外第 N 个天体（0 = 中心天体）。
                // 与 `telescope aim <方位°> <俯仰°>` 分开解析：后者是**装配根角度**，
                // 前者是**天球方向**，由组合根换算 —— 两条都在产品代码的同一条链上。
                if (rest.firstOrNull()?.lowercase(Locale.US) == "body") {
                    val index =
                        rest.getOrNull(1)?.toIntOrNull()
                            ?: return DebugCommandParseResult.Rejected("telescope aim body 需要一个天体下标（0 = 中心天体）")
                    if (index < 0) {
                        return DebugCommandParseResult.Rejected("telescope aim body 的下标不能为负（当前 $index）")
                    }
                    return rejectExtraArgs("telescope aim body <下标>", rest.drop(2))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeAimBody(index))
                }
                val yaw = rest.getOrNull(0)?.toDoubleOrNull()
                val pitch = rest.getOrNull(1)?.toDoubleOrNull()
                if (yaw == null || pitch == null) {
                    return DebugCommandParseResult.Rejected(
                        "telescope aim 需要两个角度：方位° 俯仰°（当前「${rest.joinToString(" ")}」）",
                    )
                }
                if (!yaw.isFinite() || !pitch.isFinite()) {
                    return DebugCommandParseResult.Rejected("telescope aim 的角度必须是有限数")
                }
                rejectExtraArgs("telescope aim <方位°> <俯仰°>", rest.drop(2))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeAim(yaw, pitch))
            }
            "snap", "snapmount" ->
                rejectExtraArgs("telescope snap", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeSnapMount)
            "grab", "g" -> {
                val x = rest.getOrNull(0)?.toDoubleOrNull()
                val y = rest.getOrNull(1)?.toDoubleOrNull()
                val z = rest.getOrNull(2)?.toDoubleOrNull()
                if (x == null || y == null || z == null) {
                    return DebugCommandParseResult.Rejected(
                        "telescope grab 需要三个坐标（米，装配根坐标）：x y z（当前「${rest.joinToString(" ")}」）",
                    )
                }
                if (!x.isFinite() || !y.isFinite() || !z.isFinite()) {
                    return DebugCommandParseResult.Rejected("telescope grab 的坐标必须是有限数")
                }
                rejectExtraArgs("telescope grab <x> <y> <z>", rest.drop(3))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeGrabScreen(x, y, z))
            }
            "tube", "t" -> {
                val action = rest.firstOrNull()?.lowercase(Locale.US)
                when (action) {
                    "grab", "g" ->
                        rejectExtraArgs("telescope tube grab", rest.drop(1))
                            ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeTubeGrab)
                    "release", "r" ->
                        rejectExtraArgs("telescope tube release", rest.drop(1))
                            ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeTubeRelease)
                    "turn", "t" -> {
                        val yaw = rest.getOrNull(1)?.toDoubleOrNull()
                        val pitch = rest.getOrNull(2)?.toDoubleOrNull()
                        if (yaw == null || pitch == null) {
                            return DebugCommandParseResult.Rejected(
                                "telescope tube turn 需要两个角度：方位增量° 俯仰增量°（当前「${rest.joinToString(" ")}」）",
                            )
                        }
                        if (!yaw.isFinite() || !pitch.isFinite()) {
                            return DebugCommandParseResult.Rejected("telescope tube turn 的角度必须是有限数")
                        }
                        rejectExtraArgs("telescope tube turn <方位°> <俯仰°>", rest.drop(3))
                            ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeTubeTurn(yaw, pitch))
                    }
                    else ->
                        DebugCommandParseResult.Rejected(
                            "telescope tube 支持 grab / turn <方位°> <俯仰°> / release（当前「${args.joinToString(" ")}」）",
                        )
                }
            }
            "slide", "s" -> {
                val axis = rest.firstOrNull()?.lowercase(Locale.US)
                val delta = rest.getOrNull(1)?.toDoubleOrNull()
                if (delta == null || !delta.isFinite()) {
                    return DebugCommandParseResult.Rejected(
                        "telescope slide 需要一个有限增量：pitch|yaw|zoom <Δ>（当前「${args.joinToString(" ")}」）",
                    )
                }
                val command =
                    when (axis) {
                        "pitch", "p", "updown", "俯仰" -> DebugCommand.TelescopeSlidePitch(delta)
                        "yaw", "y", "leftright", "方位" -> DebugCommand.TelescopeSlideYaw(delta)
                        "zoom", "z", "倍率" -> DebugCommand.TelescopeSlideZoom(delta)
                        else ->
                            return DebugCommandParseResult.Rejected(
                                "telescope slide 的轴只接受 pitch / yaw / zoom（当前「${axis ?: ""}」）",
                            )
                    }
                rejectExtraArgs("telescope slide pitch|yaw|zoom <Δ>", rest.drop(2))
                    ?: DebugCommandParseResult.Accepted(command)
            }
            "eye", "e" -> {
                val value = rest.firstOrNull()?.lowercase(Locale.US)
                val distance =
                    when (value) {
                        null, "on", "near", "close" -> 0.0
                        "off", "auto", "real" -> null
                        else -> {
                            // 负值 = 头已经伸进目镜筒（到筒底约 −0.107 m）：验"像面跟随 → 触底"要用它
                            val parsed = value.toDoubleOrNull()
                            if (parsed == null || !parsed.isFinite() || parsed < MIN_FORCED_EYE_M) {
                                return DebugCommandParseResult.Rejected(
                                    "telescope eye 只接受 on / off / ${MIN_FORCED_EYE_M}…+∞ 米（当前「${value}」）",
                                )
                            }
                            parsed
                        }
                    }
                rejectExtraArgs("telescope eye on|off|<米>", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeEyeForce(distance))
            }
            "gap", "eyegap" -> {
                // `telescope gap <毫米>`：量近裁剪面 —— 5 mm 若被整块裁掉，真机上就是空筒。
                val value = rest.firstOrNull()?.lowercase(Locale.US)
                val gapMm =
                    when (value) {
                        null -> null
                        "off", "auto", "product", "产品" -> null
                        else -> {
                            val parsed = value.toDoubleOrNull()
                            if (parsed == null || !parsed.isFinite() || parsed < 1.0 || parsed > 100.0) {
                                return DebugCommandParseResult.Rejected(
                                    "telescope gap 只接受 off / 1…100 毫米（当前「${value}」）",
                                )
                            }
                            parsed
                        }
                    }
                rejectExtraArgs("telescope gap <毫米>|off", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeEyeGap(gapMm))
            }
            "image", "img", "paint" -> {
                val value = rest.firstOrNull()?.lowercase(Locale.US)
                val visible =
                    when (value) {
                        null, "on", "show" -> true
                        "off", "hide" -> false
                        else ->
                            return DebugCommandParseResult.Rejected(
                                "telescope image 只接受 on / off（当前「${value}」）",
                            )
                    }
                rejectExtraArgs("telescope image on|off", rest.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeImageVisible(visible))
            }
            "release", "r" ->
                rejectExtraArgs("telescope release", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeReleaseScreen)
            "panel", "screenlayer" -> {
                // `telescope panel z <毫米>`：把支架屏叠层沿屏面法线外移，验"被挡"还是"没画"。
                val axis = rest.firstOrNull()?.lowercase(Locale.US)
                if (axis != "z" && axis != "lift" && axis != "法线") {
                    return DebugCommandParseResult.Rejected(
                        "telescope panel 只接受 z <毫米>（沿屏面法线外移，正 = 更靠近观测者）",
                    )
                }
                val offsetMm = rest.getOrNull(1)?.toDoubleOrNull()
                if (offsetMm == null || !offsetMm.isFinite()) {
                    return DebugCommandParseResult.Rejected(
                        "telescope panel z 需要一个有限毫米数（当前「${rest.joinToString(" ")}」）",
                    )
                }
                rejectExtraArgs("telescope panel z <毫米>", rest.drop(2))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopePanelLift(offsetMm))
            }
            "move", "m" -> {
                val x = rest.getOrNull(0)?.toDoubleOrNull()
                val y = rest.getOrNull(1)?.toDoubleOrNull()
                val z = rest.getOrNull(2)?.toDoubleOrNull()
                if (x == null || y == null || z == null) {
                    return DebugCommandParseResult.Rejected(
                        "telescope move 需要三个坐标（米，装配根坐标）：x y z（当前「${rest.joinToString(" ")}」）",
                    )
                }
                if (!x.isFinite() || !y.isFinite() || !z.isFinite()) {
                    return DebugCommandParseResult.Rejected("telescope move 的坐标必须是有限数")
                }
                rejectExtraArgs("telescope move <x> <y> <z>", rest.drop(3))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeMoveScreen(x, y, z))
            }
            "reset", "rest" ->
                rejectExtraArgs("telescope reset", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeResetScreen)
            "ray" -> {
                val numbers = (0 until 6).map { rest.getOrNull(it)?.toDoubleOrNull() }
                if (numbers.any { it == null }) {
                    return DebugCommandParseResult.Rejected(
                        "telescope ray 需要六个坐标（米，Stage 坐标）：ox oy oz dx dy dz（当前「${rest.joinToString(" ")}」）",
                    )
                }
                if (numbers.any { !it!!.isFinite() }) {
                    return DebugCommandParseResult.Rejected("telescope ray 的坐标必须是有限数")
                }
                rejectExtraArgs("telescope ray <ox> <oy> <oz> <dx> <dy> <dz>", rest.drop(6))
                    ?: DebugCommandParseResult.Accepted(
                        DebugCommand.TelescopeAimRay(
                            originX = numbers[0]!!,
                            originY = numbers[1]!!,
                            originZ = numbers[2]!!,
                            directionX = numbers[3]!!,
                            directionY = numbers[4]!!,
                            directionZ = numbers[5]!!,
                        ),
                    )
            }
            "lock", "l" ->
                rejectExtraArgs("telescope lock", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeLockCrosshair)
            "crosshair", "reticle", "click" ->
                rejectExtraArgs("telescope crosshair", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TelescopeCrosshairClick)
            else ->
                DebugCommandParseResult.Rejected(
                    "telescope 支持 status / zoom in|out / field <0…6> / aim <方位°> <俯仰°> / " +
                        "snap / grab <x> <y> <z> / move <x> <y> <z> / release / reset / lock / " +
                        "crosshair / ray <ox> <oy> <oz> <dx> <dy> <dz> / " +
                        "tube grab|turn <方位°> <俯仰°>|release / slide pitch|yaw|zoom <Δ> / " +
                        "eye on|off|<米> / image on|off（当前「${args.joinToString(" ")}」）",
                )
        }
    }

    /**
     * 解析 `ring [status]` 与 `ring horizon <on|off>`。
     *
     * `ring` / `ring status` 是**只读**的取证读数（读两条圈画在哪里）。
     * `ring horizon on|off` 是唯一写入口：它改的是玩家的显示设置
     * （`WorldHorizonRingSettings`，与平板设置页同一条写路径），**只关画线**，
     * 不影响界内限速与强制退跃迁 / 超巡航 —— 所以读数的其余部分仍描述产品路径。
     */
    private fun parseRing(args: List<String>): DebugCommandParseResult {
        val head = args.firstOrNull()?.lowercase(Locale.US)
        if (head == "horizon") {
            val action = args.getOrNull(1)?.lowercase(Locale.US)
            if (action == null) {
                return rejectExtraArgs("ring horizon", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.RingStatus)
            }
            if (action == "on" || action == "off") {
                return rejectExtraArgs("ring horizon $action", args.drop(2))
                    ?: DebugCommandParseResult.Accepted(
                        DebugCommand.SetHorizonRingVisible(visible = action == "on"),
                    )
            }
            return DebugCommandParseResult.Rejected(
                "ring horizon 只接受 on / off（当前「$action」）",
            )
        }
        if (head == null || head == "status" || head == "st" || head == "read") {
            return rejectExtraArgs("ring status", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.RingStatus)
        }
        return DebugCommandParseResult.Rejected(
            "ring 只支持 `ring` / `ring status` / `ring horizon on|off`（当前「${args.joinToString(" ")}」）",
        )
    }

    /**
     * 解析 `textscale [small|standard|large|status]`（平板字号）。
     *
     * 无参数等价于 `textscale status`（与 `virtual` / `ring` 的约定一致）。
     * 中文档别名（`小` / `标准` / `大`）也认：调试时手输中文比记英文省事。
     *
     * @param args `textscale` 之后的参数
     */
    private fun parseTextScale(args: List<String>): DebugCommandParseResult {
        val head = args.firstOrNull()?.lowercase(Locale.US)
        val scale =
            when (head) {
                null, "status", "st" -> {
                    return rejectExtraArgs("textscale status", args.drop(1))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.ShowTabletTextScale)
                }
                "small", "s", "小" -> TabletTextScale.SMALL
                "standard", "normal", "std", "标准" -> TabletTextScale.STANDARD
                "large", "big", "l", "大" -> TabletTextScale.LARGE
                else ->
                    return DebugCommandParseResult.Rejected(
                        "textscale 只接受 small / standard / large / status（当前「$head」）",
                    )
            }
        return rejectExtraArgs("textscale $head", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetTabletTextScale(scale = scale))
    }

    /**
     * 解析 `locale [zh|en|status]`（界面语言）。
     *
     * 无参数等价于 `locale status`（与 `virtual` / `ring` / `textscale` 的约定一致）。
     * 中文别名（`中文` / `英文`）也认：调试时手输中文比记英文省事。
     *
     * @param args `locale` 之后的参数
     */
    private fun parseLocale(args: List<String>): DebugCommandParseResult {
        val head = args.firstOrNull()?.lowercase(Locale.US)
        val language =
            when (head) {
                null, "status", "st" -> {
                    return rejectExtraArgs("locale status", args.drop(1))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.ShowAppLanguage)
                }
                "zh", "cn", "chinese", "中文" -> AppLanguage.ZH
                "en", "english", "英文" -> AppLanguage.EN
                else ->
                    return DebugCommandParseResult.Rejected(
                        "locale 只接受 zh / en / status（当前「$head」）",
                    )
            }
        return rejectExtraArgs("locale $head", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetAppLanguage(language = language))
    }

    /**
     * 解析 `preset [flow|standard|fine|status]`（画质预设）。
     *
     * 无参数等价于 `preset status`。预设是**推导**出来的（不存自己的状态），
     * 所以这里的 status 打出来的是"当前两个设置命中的档"，可能是「自定义」。
     *
     * @param args `preset` 之后的参数
     */
    private fun parsePreset(args: List<String>): DebugCommandParseResult {
        val head = args.firstOrNull()?.lowercase(Locale.US)
        val preset =
            when (head) {
                null, "status", "st" -> {
                    return rejectExtraArgs("preset status", args.drop(1))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.ShowGraphicsPreset)
                }
                "flow", "low", "流畅" -> GraphicsPreset.FLOW
                "standard", "std", "标准" -> GraphicsPreset.STANDARD
                "fine", "high", "精细" -> GraphicsPreset.FINE
                else ->
                    return DebugCommandParseResult.Rejected(
                        "preset 只接受 flow / standard / fine / status（当前「$head」）",
                    )
            }
        return rejectExtraArgs("preset $head", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.ApplyGraphicsPreset(preset = preset))
    }

    /**
     * 解析 `moon <半角°> [卫星下标]`（[DebugCommand.PlaceNearMoon]）。
     *
     * 与 [parsePlanet] 同一套校验，只是下标指卫星表（`PlanetarySystem.moons`）。
     * 单独一条指令而不是 `planet … moon:` 前缀：协议越短越不容易拼错，
     * 而且两条指令的帮助文本能各自写清"摆到哪一颗"。
     */
    private fun parseMoon(args: List<String>): DebugCommandParseResult {
        val halfAngle = args.getOrNull(0)?.toDoubleOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "moon 需要半角（度），例如 `moon 80`；`moon 80 0` 指定第 0 颗卫星",
            )
        if (halfAngle <= 0.0 || halfAngle > MAX_HALF_ANGLE_DEG) {
            return DebugCommandParseResult.Rejected(
                "moon 半角必须在 (0, $MAX_HALF_ANGLE_DEG] 度之间（当前 $halfAngle）",
            )
        }
        val indexText = args.getOrNull(1)
        val index =
            if (indexText == null) {
                null
            } else {
                indexText.toIntOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "卫星下标必须是整数（当前「$indexText」）",
                    )
            }
        if (index != null && index < 0) {
            return DebugCommandParseResult.Rejected("卫星下标不能为负（当前 $index）")
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.PlaceNearMoon(halfAngleDegrees = halfAngle, moonIndex = index),
        )
    }

    private fun parseStar(args: List<String>): DebugCommandParseResult {
        // `star seam`：接缝读数探针（只读）。放在距离解析之前，否则 "seam" 会被当成非法距离。
        if (args.firstOrNull()?.equals("seam", ignoreCase = true) == true) {
            return rejectExtraArgs("star seam", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.StarSeam)
        }
        val distance = args.getOrNull(0)?.toDoubleOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "star 需要距离（AU），例如 `star 0.0103`",
            )
        if (!distance.isFinite() || distance <= 0.0) {
            return DebugCommandParseResult.Rejected("star 距离必须为正数（当前 $distance）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.PlaceNearCenterBody(distance))
    }

    private fun parseArrival(args: List<String>): DebugCommandParseResult {
        val halfAngle =
            if (args.isEmpty()) {
                DEFAULT_ARRIVAL_HALF_ANGLE_DEG
            } else {
                args[0].toDoubleOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "arrival 的半角必须是数字（当前「${args[0]}」）",
                    )
            }
        if (halfAngle <= 0.0 || halfAngle > MAX_HALF_ANGLE_DEG) {
            return DebugCommandParseResult.Rejected(
                "arrival 半角必须在 (0, $MAX_HALF_ANGLE_DEG] 度之间（当前 $halfAngle）",
            )
        }
        return DebugCommandParseResult.Accepted(DebugCommand.PlaceAtArrival(halfAngle))
    }

    private fun parseTier(args: List<String>): DebugCommandParseResult {
        val head = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "tier 需要档位名：sublight / super / jump_stellar / jump_sector / jump_galactic / " +
                    "jump_intergalactic / jump_group / jump_cluster / jump_supercluster / jump_observable；" +
                    "或用 `tier lock <档位>` / `tier hold <档位>` / `tier auto`",
            )
        // 三个控制词都不是档位名，先分流，避免"锁档指令被当成不认识档位"这类难查的误拒
        when (head) {
            "lock", "locked", "锁死", "锁定" -> {
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("tier lock 只接受一个档位名")
                }
                val name = args.getOrNull(1)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "tier lock 需要档位名，例如 `tier lock super`",
                    )
                val tier = resolveTierName(name)
                    ?: return DebugCommandParseResult.Rejected("不认识的档位「$name」")
                return DebugCommandParseResult.Accepted(DebugCommand.LockTier(tier))
            }
            "hold", "held", "保持" -> {
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("tier hold 只接受一个档位名")
                }
                val name = args.getOrNull(1)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "tier hold 需要档位名，例如 `tier hold super`",
                    )
                val tier = resolveTierName(name)
                    ?: return DebugCommandParseResult.Rejected("不认识的档位「$name」")
                return DebugCommandParseResult.Accepted(DebugCommand.HoldTier(tier))
            }
            "auto", "unlock", "free", "自动" -> {
                if (args.size > 1) {
                    return DebugCommandParseResult.Rejected("tier auto 不接受参数")
                }
                return DebugCommandParseResult.Accepted(DebugCommand.ClearTierOverride)
            }
        }
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected(
                "tier 只接受一个档位名（锁死 / 保持用 `tier lock <档位>` / `tier hold <档位>`）",
            )
        }
        val tier =
            resolveTierName(head)
                ?: return DebugCommandParseResult.Rejected("不认识的档位「$head」")
        return DebugCommandParseResult.Accepted(DebugCommand.SetTier(tier))
    }

    /**
     * `shipops [status]` / `shipops tier <档位>` / `shipops abort`：**经飞船操作接口**请求一次。
     *
     * 存在的唯一理由是**验闸**：`tier` / `landing cancel` 是调试后门，直接写实现，
     * 用它们验停靠闸等于拿后门验前门。这里走 [com.spacetraveler.autopilot.ShipOperations]
     * （组合根里套了 `DockedShipOperations` 的那一份），停靠态应当被拒。
     *
     * 它**不是产品入口**，产品路径不得复用（见 `first-principles.mdc` §四）。
     *
     * @param args `shipops` 之后的参数
     */
    private fun parseShipOps(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
        val rest = args.drop(1)
        return when (action) {
            null, "status", "st" -> {
                rejectExtraArgs("shipops status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ShipOpsStatus)
            }
            "tier" -> {
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("shipops tier 只接受一个档位名")
                }
                val name = rest.firstOrNull()?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "shipops tier 需要档位名，例如 `shipops tier super`",
                    )
                val tier = resolveTierName(name)
                    ?: return DebugCommandParseResult.Rejected("不认识的档位「$name」")
                DebugCommandParseResult.Accepted(DebugCommand.ShipOpsTier(tier))
            }
            "abort", "cancel", "中止", "取消" -> {
                rejectExtraArgs("shipops abort", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ShipOpsAbort)
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 shipops 子指令「$action」（支持 status / tier <档位> / abort）",
            )
        }
    }

    /**
     * `target find|lock|angle <名称|id>`：按名字找目标 / 锁定 / 解算夹角。
     *
     * ## 为什么查询允许带空格
     *
     * 目标名是自然语言（`Kepler 22`、`Milky Way`），指令又按空格切词。
     * 所以 `find` / `lock` 把后面的词**全部拼回一个查询**；只有 `angle` 是可选查询
     * （不给 = 用当前锁定目标），给了也同样整段拼接。
     *
     * ## 为什么不在这里决定"找到几个"
     *
     * 匹配与排序需要目标表（系内天体 + 星图目标），那是组合根才知道的东西；
     * 解析层只保证"查询不是空的"。多条候选时**不猜**，由执行端列出来。
     *
     * @param args `target` 之后的参数
     */
    private fun parseTarget(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "target 需要子指令：`target find <名称|id>` / `target lock <名称|id>` / " +
                    "`target angle [名称|id]`",
            )
        val query = args.drop(1).joinToString(" ").trim()
        return when (action) {
            "find", "search", "list" -> {
                if (query.isEmpty()) {
                    return DebugCommandParseResult.Rejected("target find 需要名称或 id，例如 `target find kepler`")
                }
                DebugCommandParseResult.Accepted(DebugCommand.TargetFind(query))
            }
            "lock", "select" -> {
                if (query.isEmpty()) {
                    return DebugCommandParseResult.Rejected("target lock 需要名称或 id，例如 `target lock kepler 22`")
                }
                DebugCommandParseResult.Accepted(DebugCommand.TargetLock(query))
            }
            "angle", "bearing" ->
                DebugCommandParseResult.Accepted(
                    DebugCommand.TargetAngle(query.ifEmpty { null }),
                )
            else -> DebugCommandParseResult.Rejected(
                "不认识的 target 子指令「$action」（支持 find / lock / angle）",
            )
        }
    }

    /**
     * 把档位名解析成枚举：先查"玩家会打错的那几个"别名，再查枚举英文名。
     *
     * 2026-11-15 跃迁档从 4 个扩到 8 个，再逐档手写一串 `when` 分支必然漏一个（漏了就是
     * "调试指令不认自己刚加的那档"）。所以改成"先查别名表，再查 `titleEn` 精确匹配"。
     *
     * 抽成独立函数是因为 `tier` 与 `shear tier` 两条指令认同一套名字 ——
     * 两处各抄一份，下次加档必然只改一处。
     *
     * @param name 已小写化的档位名（例：`sector` / `jump_observable`）
     * @return 对应档位；不认识时为 `null`（由调用方决定怎么拒）
     */
    private fun resolveTierName(name: String): ThrottleTier? {
        val alias =
            when (name) {
                "sub", "sublight" -> ThrottleTier.SUBLIGHT
                "sc", "super", "supercruise" -> ThrottleTier.SUPERCRUISE
                "stellar", "star", "jump_star" -> ThrottleTier.JUMP_STELLAR
                "sector" -> ThrottleTier.JUMP_SECTOR
                "galactic", "galaxy_inner" -> ThrottleTier.JUMP_GALACTIC
                "intergalactic" -> ThrottleTier.JUMP_INTERGALACTIC
                "group" -> ThrottleTier.JUMP_GROUP
                "cluster" -> ThrottleTier.JUMP_CLUSTER
                "supercluster" -> ThrottleTier.JUMP_SUPERCLUSTER
                "observable", "universe", "cosmic" -> ThrottleTier.JUMP_OBSERVABLE
                else -> null
            }
        return alias
            ?: ThrottleTier.entries.firstOrNull {
                it.titleEn.lowercase(Locale.US) == name ||
                    it.titleEn.lowercase(Locale.US).removePrefix("jump_") == name
            }
    }

    /**
     * `warp lock <目标id>`：绕过平板点击，直接锁定星图目标。
     *
     * 只认 `lock` 一个子动作：`warp` 是将来放其它跃迁调试入口的动词，现在多认一个词
     * 就等于多一条没验证过的路径。目标 id 保留原样（大小写敏感，`galaxy:home` 与
     * `Galaxy:Home` 是两个键），不做 lowercase —— 解析器猜错了只会报"目标不存在"。
     *
     * @param args `warp` 之后的参数，形如 `lock galaxy:home`
     */
    private fun parseWarp(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("warp 需要子指令：`warp lock <目标id>`")
        if (action != "lock") {
            return DebugCommandParseResult.Rejected("warp 只认 lock，例如 `warp lock galaxy:home`")
        }
        val targetId = args.getOrNull(1)
            ?: return DebugCommandParseResult.Rejected("warp lock 需要目标 id，例如 `warp lock galaxy:home`")
        if (args.size > 2) {
            return DebugCommandParseResult.Rejected("warp lock 只接受一个目标 id（多了 ${args.size - 2} 个）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.WarpLock(targetId))
    }

    private fun parseLever(args: List<String>): DebugCommandParseResult {
        val position = args.getOrNull(0)?.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("lever 需要 0..1 的杆位，例如 `lever 0.5`")
        if (position < 0f || position > 1f) {
            return DebugCommandParseResult.Rejected("lever 杆位必须在 0..1（当前 $position）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.SetThrottleLever(position))
    }

    private fun parseTurn(args: List<String>): DebugCommandParseResult {
        val yaw = args.getOrNull(0)?.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "turn 需要偏航与俯仰（度），例如 `turn 30 0`",
            )
        val pitch = args.getOrNull(1)?.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("turn 缺少俯仰（度），例如 `turn 30 0`")
        val roll = args.getOrNull(2)?.toFloatOrNull() ?: 0f
        if (Math.abs(yaw) > MAX_TURN_DEGREES || Math.abs(pitch) > MAX_TURN_DEGREES ||
            Math.abs(roll) > MAX_TURN_DEGREES
        ) {
            return DebugCommandParseResult.Rejected("turn 单轴不能超过 ±$MAX_TURN_DEGREES°")
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.Turn(yawDegrees = yaw, pitchDegrees = pitch, rollDegrees = roll),
        )
    }

    private fun parseFace(args: List<String>): DebugCommandParseResult {
        val name = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("face 需要目标：star / body [下标] / escape")
        return when (name) {
            "star", "center", "sun" -> DebugCommandParseResult.Accepted(
                DebugCommand.Face(FaceTarget.CENTER_BODY),
            )
            "escape", "outward", "away" -> DebugCommandParseResult.Accepted(
                DebugCommand.Face(FaceTarget.ESCAPE_AXIS),
            )
            "window", "porthole", "窗" -> parseFaceViaWindow(args.drop(1))
            "body", "planet" -> {
                val indexText = args.getOrNull(1)
                val index =
                    if (indexText == null) {
                        null
                    } else {
                        indexText.toIntOrNull()
                            ?: return DebugCommandParseResult.Rejected(
                                "face body 的下标必须是整数（当前「$indexText」）",
                            )
                    }
                if (index != null && index < 0) {
                    return DebugCommandParseResult.Rejected("face body 下标不能为负（当前 $index）")
                }
                DebugCommandParseResult.Accepted(DebugCommand.Face(FaceTarget.BODY, index))
            }
            else -> DebugCommandParseResult.Rejected("不认识的对准目标「$name」")
        }
    }

    /**
     * `face window body [下标]` / `face window star`：把**面积最大舷窗的窗外法线**对准目标。
     *
     * 为什么需要它：外部视角要看行星时，"船头对着它"与"窗里能看到它"是两件事 ——
     * 舷窗法线与船头差几十度，`face body` 之后窗里可能只有星空（实测：地球半角 13.98°、
     * 最近窗法线夹角 > 命中范围 ⇒ 圆面一次都没接管）。这条指令解出"目标中心正好落在
     * 窗中线"的姿态，把取证摆位变成一次注入。
     *
     * @param rest `window` 之后的参数（`body [下标]` / `star`）
     */
    private fun parseFaceViaWindow(rest: List<String>): DebugCommandParseResult {
        val target = rest.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("face window 需要目标：body [下标] / star")
        return when (target) {
            "star", "center", "sun" ->
                DebugCommandParseResult.Accepted(
                    DebugCommand.Face(FaceTarget.CENTER_BODY, viaWindow = true),
                )
            "body", "planet" -> {
                val indexText = rest.getOrNull(1)
                val index =
                    if (indexText == null) {
                        null
                    } else {
                        indexText.toIntOrNull()
                            ?: return DebugCommandParseResult.Rejected(
                                "face window body 的下标必须是整数（当前「$indexText」）",
                            )
                    }
                if (index != null && index < 0) {
                    return DebugCommandParseResult.Rejected("face window body 下标不能为负（当前 $index）")
                }
                DebugCommandParseResult.Accepted(
                    DebugCommand.Face(FaceTarget.BODY, index, viaWindow = true),
                )
            }
            else -> DebugCommandParseResult.Rejected("face window 只接受 body [下标] / star")
        }
    }

    /**
     * `panel hide|show`：默认窗口（2D 首页）的收起 / 恢复。
     *
     * 只认这两个值：没有"半开"这种状态，猜一个默认动作（例如把 `panel` 当成 hide）
     * 会让脚本一失手就把面板收走，却看不出是自己发错了。
     */
    /**
     * `spatial ...`：空间交互探针（后门，见 [DebugCommand.SpatialProbe]）。
     *
     * 语法：
     * ```
     * spatial status
     * spatial tap <x> <y> <z>
     * spatial hover <x> <y> <z>
     * ```
     */
    private fun parseSpatial(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US) ?: "status"
        if (action == "status" || action == "读数") {
            if (args.size > 1) {
                return DebugCommandParseResult.Rejected("spatial status 不接受参数")
            }
            return DebugCommandParseResult.Accepted(DebugCommand.SpatialProbe("status"))
        }
        if (action != "tap" && action != "hover") {
            return DebugCommandParseResult.Rejected(
                "spatial 只接受 status / tap / hover（收到「$action」）",
            )
        }
        // 三个分量必须齐全：缺一个就成了默认 0，会把落点悄悄挪到原点，
        // 探针会一直"打在真空里"而看不出是参数没给对。
        val coordinates = args.drop(1).map { it.toFloatOrNull() }
        if (coordinates.size != 3 || coordinates.any { it == null || !it.isFinite() }) {
            return DebugCommandParseResult.Rejected(
                "spatial $action 需要 <x> <y> <z>（Stage 坐标，米，例如 spatial tap 0 1.2 -1.5）",
            )
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.SpatialProbe(
                action = action,
                xM = coordinates[0]!!,
                yM = coordinates[1]!!,
                zM = coordinates[2]!!,
            ),
        )
    }

    /**
     * `media ...`：多媒体显示屏的开关与播放控制（后门，见 [DebugCommand.MediaControl]）。
     *
     * 语法：
     * ```
     * media                  → status
     * media status
     * media open | close | hide | show
     * media play | pause | toggle
     * media seek <0..1>
     * media volume <0..100>
     * media projection <平面|左右|上下|180|360|0..4>
     * media probe [z<毫米>]    窗口 3D 面与窗面共面探针（z0 = 复现栅格）
     * ```
     */
    private fun parseMedia(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US) ?: return DebugCommandParseResult.Accepted(
            DebugCommand.MediaControl("status"),
        )
        val argument = args.getOrNull(1)
        if (args.size > 2) {
            return DebugCommandParseResult.Rejected(
                "media 最多两个词（动作 + 一个参数），当前多了「${args.drop(2).joinToString(" ")}」",
            )
        }
        val needsArgument =
            action == "seek" ||
                action == "volume" ||
                action == "projection" ||
                action == "immersive" ||
                // `tap` 没有横向位置就没法换算落点：缺了直接拒，别让它变成空操作
                action == "tap" ||
                // 浏览器动作：没有地址 / 投影就没法执行，缺了直接拒，别让它变成空操作。
                action == "nav" ||
                action == "webplay" ||
                action == "source"
        if (needsArgument && argument == null) {
            return DebugCommandParseResult.Rejected("media $action 需要一个参数（见 help）")
        }
        val known =
            action in setOf(
                "status", "open", "close", "hide", "show",
                "play", "pause", "toggle", "seek", "volume", "projection", "immersive",
                // `bar`：控制条显隐。窗口态与沉浸态共用同一套状态机；
                // 不带参数 = 显示（`off` 才收起），便于脚本快速取证"条到底画出来没有"。
                "bar",
                // `click`：注入一次扳机点击（模拟器不派发扳机，KB C37）。
                // 走的是与真实扳机回调**同一对字段**，所以验的是"点击 → 召唤 / 命中"这条产品链路。
                "click",
                // `pinch`：注入一次合成捏合（模拟器没有真手，KB C15）。走**产品同一条**链路
                // （采样 → 分类 → 去抖 → 上升沿），验的是"手势点击 → 召唤 / 收起"，
                // 而不是绕过判定直接调 `barRig`。再发一次 = 松开。
                "pinch",
                // `tap`：按平台点击的同一条路由注入一次**表面落点**（参数是条内横向 0..1）。
                // 用来在模拟器里验"落点 → 面 → 按钮 → 动作"，补上平台手势派发不出来的那段。
                "tap",
                // `source`：调试后门，绕过网页直接把 URL 交给播放页（模拟器 Gecko
                // 加载带 <video> 的页面会崩，见 BUG-0294）。走产品同一条 `requestPlayback`。
                "source",
                // `theater`：影院模式（收起 / 恢复浏览器导航条）。2D 层截图抓不到（KB C20），
                // 只能靠 `media browser` 的「导航=」读数判。
                "theater",
                // 浏览器：开窗后无法用 adb 点 3D 面，这几条是模拟器里唯一能验的入口。
                // `pixels` 额外把引擎合成结果读成一组读数 —— 截图抓不到空间层（KB C20），
                // "页面到底画出来没有"只能靠它。
                "browser", "nav", "webplay", "pixels", "back", "hub", "home",
                // `probe`：窗口 3D 面与窗面共面（z-fighting）探针，见 `WindowLayerDepthProbe`。
                // `media probe` 读层数/尺寸/偏置，`media probe z0` 复现栅格做 A/B。
                "probe",
            )
        if (!known) {
            return DebugCommandParseResult.Rejected("不认识的 media 动作「$action」（见 help）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.MediaControl(action, argument))
    }

    /**
     * `sound ship [cue]` —— 地表 Stage 的飞船起降**空间音效**（联机兜底通道）。
     *
     * 只暴露一个动作 `ship`：舱内的全局音效不需要调试入口（它由 `SoundDirector` 在产品路径上触发，
     * 且 `flightSound` 自己会打日志）。这里的目的是让"地表那条通道"能被听见、能被取证。
     *
     * @param args 动作词与可选音效键；省略音效键 = 只读状态行
     */
    private fun parseSound(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("sound 需要动作：ship [音效键] / star [系统id]")
        if (action == "star" || action == "星" || action == "恒星") {
            // `sound star` = 只读当前系；`sound star <id>` = 请求该系的中央天体音乐并回报状态
            if (args.size > 2) {
                return DebugCommandParseResult.Rejected("sound star 最多 1 个参数（行星系 id）")
            }
            return DebugCommandParseResult.Accepted(DebugCommand.SoundStar(args.getOrNull(1)))
        }
        if (action != "ship" && action != "飞船") {
            return DebugCommandParseResult.Rejected("不认识的 sound 动作「$action」（只支持 ship / star）")
        }
        val cueKey = args.getOrNull(1)
        if (args.size > 2) {
            return DebugCommandParseResult.Rejected(
                "sound ship 最多 2 个词，当前多了「${args.drop(2).joinToString(" ")}」",
            )
        }
        // 键是 camelCase，不强制小写；但允许 `takeoffloop` 这种全小写输入
        val cue =
            cueKey?.let { raw ->
                SoundCue.byKey(raw) ?: SoundCue.entries.firstOrNull { it.key.equals(raw, ignoreCase = true) }
            }
        if (cueKey != null && cue == null) {
            val available = SoundCue.entries.joinToString(" / ") { it.key }
            return DebugCommandParseResult.Rejected("不认识的音效「$cueKey」（支持 $available）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.SoundShip(cue?.key))
    }

    /**
     * `music <动作> [参数]` —— 天体音乐盒的调试入口。
     *
     * @param args 动作词与可选参数（最多两个词，与 `media` 同一约定）
     */
    private fun parseMusicBox(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("music 需要动作：summon / demo / build / select / bell / info")
        val known = setOf(
            "summon", "dismiss", "demo", "play", "stop", "info",
            "instrument", "visible", "rings", "orbits", "sizes",
            "bodies", "build", "addtrack", "deltrack", "delrecord", "rename",
            "select", "deselect", "bell", "grab", "release", "mode",
            "eye", "hologram", "pose", "pick", "pickadd",
            // O1 收藏入口：`nearby` 读「附近天体」，`collect` 走产品同一个收藏方法
            "nearby", "collect",
        )
        if (action !in known) {
            return DebugCommandParseResult.Rejected(
                "不认识的 music 动作「$action」（支持 ${known.joinToString(" / ")}）",
            )
        }
        // 需要两个参数的动作（天体名 + 值）；其余最多一个参数
        val twoArgument = setOf("addtrack", "rename", "bell")
        val maxWords = if (action in twoArgument) 3 else 2
        if (args.size > maxWords) {
            return DebugCommandParseResult.Rejected(
                "music $action 最多 $maxWords 个词，当前多了「${args.drop(maxWords).joinToString(" ")}」",
            )
        }
        val argument = args.getOrNull(1)
        val argument2 = args.getOrNull(2)
        if ((action == "instrument" || action == "play" || action == "visible" || action == "rings" ||
                action == "build" || action == "select" || action == "deselect" || action == "mode" ||
                action == "grab" || action == "release" || action == "eye" || action == "pickadd") &&
            argument == null
        ) {
            return DebugCommandParseResult.Rejected(
                when (action) {
                    "instrument" -> "music instrument 需要 piano / pipa"
                    "visible" -> "music visible 需要 on / off"
                    "rings" -> "music rings 需要 0..1 的不透明度（调试加亮用）"
                    "build" -> "music build 需要天体名"
                    "eye" -> "music eye 需要天体名（或 off 收起全息）"
                    "pickadd" -> "music pickadd 需要天体名（把本机音乐第一首加进它的草稿）"
                    "select", "deselect" -> "music $action 需要唱片 id 前缀"
                    "mode" -> "music mode 需要天体名"
                    "grab", "release" -> "music $action 需要唱片 id 前缀"
                    else -> "music play 需要唱片 id 前缀"
                },
            )
        }
        if (action in twoArgument && argument2 == null) {
            return DebugCommandParseResult.Rejected(
                when (action) {
                    "addtrack" -> "music addtrack 需要「天体名 路径」"
                    "rename" -> "music rename 需要「天体名 新名字」"
                    else -> "music bell 需要「纬度带序号 起点比例」"
                },
            )
        }
        // 无参动作若带了参数，报出来而不是悄悄忽略（"发了指令什么都没变"最难查）
        val noArgument = setOf(
            "summon", "dismiss", "demo", "stop", "info", "orbits", "sizes", "bodies", "hologram", "pose",
            "pick",
            // O1 收藏入口：两条都不带参数（「附近天体」由宿主按飞行状态喂）
            "nearby", "collect",
        )
        if (action in noArgument && argument != null) {
            return DebugCommandParseResult.Rejected("music $action 不接受参数（当前「$argument」）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.MusicBox(action, argument, argument2))
    }

    /**
     * `bird <动作> [参数]` —— 宠物蜂鸟啾啾的调试入口。
     *
     * `say` 取剩余全部词当一句话（与其它指令"最多两个词"不同：它要能承载
     * 「啾啾，吃饭啦」这种带标点的原文）。
     *
     * @param args 动作词与可选参数
     */
    private fun parseBird(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "bird 需要动作：summon / off / status / say / flower / perch / hunger / snd",
            )
        val known = setOf("summon", "off", "dismiss", "status", "say", "flower", "perch", "hunger", "snd", "bloom")
        if (action !in known) {
            return DebugCommandParseResult.Rejected(
                "不认识的 bird 动作「$action」（支持 ${known.joinToString(" / ")}）",
            )
        }
        val normalized = if (action == "dismiss") "off" else action
        val rest = args.drop(1).joinToString(" ").trim().ifEmpty { null }
        if (normalized == "say" && rest == null) {
            return DebugCommandParseResult.Rejected("bird say 需要一句话（例：bird say 啾啾，过来）")
        }
        if (normalized == "snd" && rest == null) {
            return DebugCommandParseResult.Rejected(
                "bird snd 需要声音键（birdWingHum / birdChirpGreeting / birdChirpHappy / " +
                    "birdChirpBored / birdChirpHungry / birdChirpAnxious）",
            )
        }
        // `flower` 带参数是合法用法（`bird flower off` 销毁当前那朵），所以它**不**在这个集合里。
        // `off` 的 `dismiss` 别名已经归一成 `off`，两类写法都不带参数。
        val noArgument = setOf("summon", "off", "status", "perch")
        if (normalized in noArgument && rest != null) {
            return DebugCommandParseResult.Rejected("bird $normalized 不接受参数（当前「$rest」）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.Bird(normalized, rest))
    }

    /**
     * `store <动作> [参数]` —— 商城的调试入口（与 `tablet store` 不冲突：
     * 那条是"打开商城 app"，这条是"代替玩家点卡片"）。
     *
     * 动作与 `help` 那张表一一对应；`status` 不需要参数，其余都必须给 id / 天体键
     * （不猜"默认买哪件"—— 猜错会把状态写脏，而这种脏状态会落盘）。
     *
     * @param args 动作词与可选参数
     */
    private fun parseStore(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.Store("status"))
        val known = setOf("status", "buy", "take", "put", "use", "collect")
        if (action !in known) {
            return DebugCommandParseResult.Rejected(
                "不认识的 store 动作「$action」（支持 ${known.joinToString(" / ")}）",
            )
        }
        val rest = args.drop(1).joinToString(" ").trim().ifEmpty { null }
        if (action == "status") {
            return if (rest == null) {
                DebugCommandParseResult.Accepted(DebugCommand.Store("status"))
            } else {
                DebugCommandParseResult.Rejected("store status 不接受参数（当前「$rest」）")
            }
        }
        if (rest == null) {
            val hint =
                if (action == "collect") {
                    "天体键（planet:<下标> / moon:<名>）"
                } else {
                    "商品 id（turntable_piano / turntable_pipa / pet_hummingbird / " +
                        "celestial_card / star_nectar）"
                }
            return DebugCommandParseResult.Rejected("store $action 需要$hint")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.Store(action, rest))
    }

    private fun parsePanel(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("panel 需要动作：hide / show")
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected("panel 只接受一个动作（当前多了「${args.drop(1).joinToString(" ")}」）")
        }
        return when (action) {
            "hide", "close", "off" -> DebugCommandParseResult.Accepted(
                DebugCommand.SetHomePanelVisible(visible = false),
            )
            "show", "open", "on" -> DebugCommandParseResult.Accepted(
                DebugCommand.SetHomePanelVisible(visible = true),
            )
            else -> DebugCommandParseResult.Rejected("不认识的 panel 动作「$action」（只支持 hide / show）")
        }
    }

    /**
     * `tablet ...`：平板（Stage 里那块面板）的可见性与控制模拟。
     *
     * 语法与 `help` 里那张表一一对应。无参数等价于 `tablet status` ——
     * 敲一条指令查状态比记一个 `status` 后缀更常用。
     */
    private fun parseTablet(args: List<String>): DebugCommandParseResult {
        val sub = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.TabletStatus)
        val rest = args.drop(1)
        return when (sub) {
            "status", "st" -> {
                rejectExtraArgs("tablet status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TabletStatus)
            }
            "show", "on", "summon" -> {
                rejectExtraArgs("tablet show", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetTabletVisible(visible = true))
            }
            "hide", "off" -> {
                rejectExtraArgs("tablet hide", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetTabletVisible(visible = false))
            }
            "back" -> {
                rejectExtraArgs("tablet back", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TabletBack)
            }
            "stop", "halt" -> {
                rejectExtraArgs("tablet stop", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TabletStop)
            }
            "home", "flight", "porthole", "navigation", "nav", "settings", "help", "music", "musicbox",
            "store", "shop" -> {
                rejectExtraArgs("tablet $sub", rest)
                    ?: DebugCommandParseResult.Accepted(
                        DebugCommand.OpenTabletApp(
                            when (sub) {
                                "home" -> TabletAppTarget.HOME
                                "flight" -> TabletAppTarget.FLIGHT
                                "porthole" -> TabletAppTarget.PORTHOLE
                                "navigation", "nav" -> TabletAppTarget.NAVIGATION
                                "help" -> TabletAppTarget.HELP
                                "music", "musicbox" -> TabletAppTarget.MUSICBOX
                                "store", "shop" -> TabletAppTarget.STORE
                                else -> TabletAppTarget.SETTINGS
                            },
                        ),
                    )
            }
            "page" -> parseTabletPage(rest)
            "axis" -> parseTabletAxis(rest)
            else -> DebugCommandParseResult.Rejected(
                "不认识的 tablet 子指令「$sub」（支持 status / show / hide / home / flight / " +
                    "porthole / navigation / settings / help / store / page / back / stop / axis）",
            )
        }
    }

    /**
     * `hud [show|hide|expand|collapse|toggle|azimuth|status]`：虚拟信息面板。
     *
     * 无参数等价于 `hud status`，与 `tablet` 的约定一致：敲一条查状态
     * 比记一个后缀更常用，而"发了没生效"是调试里最常见的一类误判。
     *
     * 只认列出来的词：不猜默认动作（例如把 `hud` 当成 hide），
     * 免得脚本一失手就把面板收走，却看不出是自己发错了。
     */
    private fun parseHud(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.HudStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st" -> {
                rejectExtraArgs("hud status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.HudStatus)
            }
            // 地表 Stage 专用：只打"四屏会显示什么"，不碰面板实体
            "surface", "surf" -> {
                rejectExtraArgs("hud surface", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.HudSurfacePreview)
            }
            "show", "on", "open" -> {
                rejectExtraArgs("hud show", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetHudVisible(visible = true))
            }
            "hide", "off", "close" -> {
                rejectExtraArgs("hud hide", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetHudVisible(visible = false))
            }
            "toggle", "flip" -> {
                rejectExtraArgs("hud toggle", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.HudToggle)
            }
            "expand", "pin" -> {
                rejectExtraArgs("hud expand", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetHudExpanded(expanded = true))
            }
            "collapse", "fold" -> {
                rejectExtraArgs("hud collapse", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetHudExpanded(expanded = false))
            }
            "azimuth", "az" -> parseHudAngle(rest, "azimuth", "0 = 正前方，+90 = 右手边") {
                DebugCommand.SetHudAzimuth(degrees = it)
            }
            "orient", "orientation", "facing" -> {
                val name = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "hud orient 需要模式：manual / auto",
                    )
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("hud orient 只接受一个模式名")
                }
                when (name) {
                    "manual", "hand", "off" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetHudOrientationAuto(auto = false))
                    "auto", "follow", "on" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetHudOrientationAuto(auto = true))
                    else -> return DebugCommandParseResult.Rejected(
                        "不认识的朝向模式「$name」（支持 manual / auto）",
                    )
                }
            }
            "elevation", "el" -> parseHudAngle(rest, "elevation", "正 = 抬高面板，产品默认 −8") {
                DebugCommand.SetHudElevation(degrees = it)
            }
            "pointer", "src", "input" -> {
                val name = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "hud pointer 需要来源：auto / gaze / controller",
                    )
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("hud pointer 只接受一个来源名")
                }
                val source =
                    when (name) {
                        "auto" -> HoverRaySource.PLATFORM_DEFAULT
                        "gaze", "head", "eye" -> HoverRaySource.GAZE
                        "controller", "ctrl", "hand" -> HoverRaySource.CONTROLLER
                        else -> return DebugCommandParseResult.Rejected(
                            "不认识的指向来源「$name」（支持 auto / gaze / controller）",
                        )
                    }
                DebugCommandParseResult.Accepted(DebugCommand.SetHoverRaySource(source))
            }
            "ray", "inject" -> parseHudRay(rest)
            "click", "trigger", "扳机" -> {
                rejectExtraArgs("hud click", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.HudClick)
            }
            "item", "items", "inventory", "物品" -> {
                val id = rest.getOrNull(0)
                    ?: return DebugCommandParseResult.Rejected(
                        "hud item 需要物品 id（tablet / star_map / cockpit_gear / portal / telescope / hover_vehicle）",
                    )
                if (rest.size > 1) return DebugCommandParseResult.Rejected("hud item 只接受一个物品 id")
                DebugCommandParseResult.Accepted(DebugCommand.ToggleHudInventoryItem(itemId = id))
            }
            "place", "placement", "布置", "放置" -> parseHudPlacement(rest)
            "release", "letgo", "ungrab" -> {
                rejectExtraArgs("hud release", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ReleaseHudGrab)
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 hud 子指令「$action」" +
                    "（支持 show / hide / expand / collapse / toggle / item <id> / place <id|confirm|cancel|ray> / " +
                    "azimuth <度> / elevation <度> / " +
                    "pointer <auto|gaze|controller> / ray <方位°> <仰角°> / ray off / release / status）",
            )
        }
    }

    /**
     * `hud place [<id>|confirm|cancel|ray <方位°> <仰角°>|ray off|probe <id> <方位°> <仰角°>|status]`：
     * hud-4 布置模式（[DebugCommand.BeginHudPlacement] 一族）。`probe` 只解算、不进模式
     * （[DebugCommand.ProbeHudPlacement]），用来验"这件物品在这个方向放不放得下"。
     *
     * 裸发 = 读状态；第一项既不是 confirm / cancel / ray / status 时按物品 id 解释 ——
     * 与 `hud item <id>` 的键集合同一份，不另立一套名字。
     *
     * @param rest `place` 之后的参数
     */
    private fun parseHudPlacement(rest: List<String>): DebugCommandParseResult {        val action = rest.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.HudPlacementStatus)
        val tail = rest.drop(1)
        return when (action) {
            "status", "st" ->
                rejectExtraArgs("hud place status", tail)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.HudPlacementStatus)
            "confirm", "ok", "apply", "放置" ->
                rejectExtraArgs("hud place confirm", tail)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ConfirmHudPlacement)
            "cancel", "off", "abort", "取消" ->
                rejectExtraArgs("hud place cancel", tail)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CancelHudPlacement)
            "probe", "check", "体检" -> {
                val itemId = tail.getOrNull(0)
                    ?: return DebugCommandParseResult.Rejected(
                        "hud place probe 需要物品 id 与两个角度，例如 `hud place probe telescope 0 30`",
                    )
                val azimuth = tail.getOrNull(1)?.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "hud place probe 需要方位角（度，0 = 正前方），例如 `hud place probe telescope 0 30`",
                    )
                val elevation = tail.getOrNull(2)?.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "hud place probe 需要仰角（度，正 = 上），例如 `hud place probe telescope 0 30`",
                    )
                if (!azimuth.isFinite() || !elevation.isFinite()) {
                    return DebugCommandParseResult.Rejected("hud place probe 的角度必须是有限数")
                }
                if (tail.size > 3) {
                    return DebugCommandParseResult.Rejected("hud place probe 只接受物品 id 与两个角度")
                }
                DebugCommandParseResult.Accepted(
                    DebugCommand.ProbeHudPlacement(
                        itemId = itemId.lowercase(Locale.US),
                        azimuthDegrees = azimuth,
                        elevationDegrees = elevation,
                    ),
                )
            }
            "ray", "inject", "指向" -> {
                if (tail.size == 1 && tail[0].equals("off", ignoreCase = true)) {
                    DebugCommandParseResult.Accepted(DebugCommand.ClearHudPlacementRay)
                } else {
                    val azimuth = tail.getOrNull(0)?.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected(
                            "hud place ray 需要方位角（度，0 = 正前方），例如 `hud place ray -20 -8`",
                        )
                    val elevation = tail.getOrNull(1)?.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected(
                            "hud place ray 需要仰角（度，正 = 上），例如 `hud place ray -20 -8`",
                        )
                    if (!azimuth.isFinite() || !elevation.isFinite()) {
                        return DebugCommandParseResult.Rejected("hud place ray 的角度必须是有限数")
                    }
                    if (tail.size > 2) {
                        return DebugCommandParseResult.Rejected("hud place ray 只接受方位角与仰角两个数")
                    }
                    DebugCommandParseResult.Accepted(
                        DebugCommand.SetHudPlacementRay(azimuthDegrees = azimuth, elevationDegrees = elevation),
                    )
                }
            }
            else -> {
                if (tail.isNotEmpty()) {
                    return DebugCommandParseResult.Rejected(
                        "hud place <id> 只接受一个物品 id（或 confirm / cancel / ray <方位°> <仰角°> / probe <id> <方位°> <仰角°> / status）",
                    )
                }
                DebugCommandParseResult.Accepted(DebugCommand.BeginHudPlacement(itemId = action))
            }
        }
    }

    /**
     * `nav [status|radius|anchor ...]`：导航球（第三层虚拟数据）。
     *
     * 无参数等价于 `nav status`（与 `hud` / `tablet` 一致：敲一条查状态比记后缀常用）。
     *
     * ## 为什么标定物的移动 / 旋转必须走指令
     *
     * 无真机期间玩家不会去抓那个模型，而"球心是否真的跟着模型 / 球面朝向是否真的跟着
     * 船头"是本层唯一要验的两件事。指令把这两件事拆成可复现的单步：
     * `nav anchor pos` 只挪球心，`nav anchor rot` 只改姿态。
     *
     * @param args 子指令之后的参数
     */
    private fun parseNav(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.NavStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st" -> {
                rejectExtraArgs("nav status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.NavStatus)
            }
            "radius", "r" -> {
                val radius = rest.getOrNull(0)?.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        // 范围与 `NavSphereSpec.MIN_RADIUS_M..MAX_RADIUS_M` 一致；钳位由设置对象做，
                        // 所以这里只要求"是个数"（不在这里拒，避免出现两套说法）
                        "nav radius 需要半径（米），例如 `nav radius 2.5`（有效范围 0.5–6.0）",
                    )
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav radius 只接受一个数值（米）")
                }
                DebugCommandParseResult.Accepted(DebugCommand.SetNavSphereRadius(radius))
            }
            "anchor", "ship" -> parseNavAnchor(rest)
            "aim" -> parseNavAim(rest)
            "face" -> parseNavFace(rest)
            "lock" -> {
                val index = rest.getOrNull(0)?.toIntOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "nav lock 需要星体下标（0 = 中心天体，1..N = 行星 / 卫星），例如 `nav lock 7`",
                    )
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav lock 只接受一个下标")
                }
                DebugCommandParseResult.Accepted(DebugCommand.LockSystemBody(bodyIndex = index))
            }
            "orbit", "probe" -> {
                rejectExtraArgs("nav orbit", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ProbeLockedBodyOrbit)
            }
            "target", "goal" -> parseNavTarget(rest)
            "lines", "line" -> {
                val flag = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected("nav lines 需要 on / off / auto")
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav lines 只接受一个参数（on / off / auto）")
                }
                when (flag) {
                    "on", "show", "true" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavLinesVisible(visible = true))
                    "off", "hide", "false" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavLinesVisible(visible = false))
                    "auto", "follow", "hud" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavLinesVisible(visible = null))
                    else -> DebugCommandParseResult.Rejected(
                        "nav lines 只接受 on / off / auto（收到「$flag」）",
                    )
                }
            }
            "portal", "window" -> {
                val flag = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected("nav portal 需要 on / off")
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav portal 只接受一个参数（on / off）")
                }
                when (flag) {
                    "on", "show", "true" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavPortalMirror(enabled = true))
                    "off", "hide", "false" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavPortalMirror(enabled = false))
                    else -> DebugCommandParseResult.Rejected("nav portal 只接受 on / off（收到「$flag」）")
                }
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 nav 子指令「$action」（支持 status / radius <米> / " +
                    "orbit / " +
                    "lines on|off|auto / " +
                    "anchor show|hide|place [米]|pos <x> <y> <z>|rot <方位°> <俯仰°> <滚转°>|grab|release / " +
                    "target visible <度>|preview on|off / " +
                    "aim window|<x> <y> <z> / face window / portal on|off）",
            )
        }
    }

    /**
     * `nav target ...`：目标标记（指向箭头 / 光点 / 可见范围预览圆）的调试入口。
     *
     * ## 为什么可见范围需要一条指令
     *
     * 它本来是平板设置里的滑块。但模拟器上"按住滑块"与"截图"是两条通道：
     * 拖拽时的手势状态在手指抬起的那一刻就没了，截到的永远是松手之后（预览圆已隐藏）。
     * 所以把"设半角"与"开预览"拆成两条指令，各自可单独取证。
     *
     * @param args `target` 之后的参数
     */
    private fun parseNavTarget(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "nav target 需要子指令：`nav target visible <度>` / `nav target preview on|off`",
            )
        val rest = args.drop(1)
        return when (action) {
            "visible", "range", "b" -> {
                val degrees = rest.getOrNull(0)?.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected(
                        "nav target visible 需要半角（度），例如 `nav target visible 30`" +
                            "（有效范围 5.2–60，自动吸附到 0.5° 的整数倍）",
                    )
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav target visible 只接受一个数值（度）")
                }
                DebugCommandParseResult.Accepted(DebugCommand.SetNavTargetVisibleRange(degrees))
            }
            "preview" -> {
                val flag = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected("nav target preview 需要 on / off")
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav target preview 只接受一个参数（on / off）")
                }
                when (flag) {
                    "on", "show", "true" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavTargetPreview(active = true))
                    "off", "hide", "false" ->
                        DebugCommandParseResult.Accepted(DebugCommand.SetNavTargetPreview(active = false))
                    else -> DebugCommandParseResult.Rejected("nav target preview 只接受 on / off（收到「$flag」）")
                }
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 nav target 子指令「$action」（支持 visible <度> / preview on|off）",
            )
        }
    }

    /**
     * `nav face window`：锚点机头对齐面积最大舷窗的窗外法线。
     *
     * @param args `face` 之后的参数
     */
    private fun parseNavFace(args: List<String>): DebugCommandParseResult {
        if (args.isEmpty()) {
            return DebugCommandParseResult.Rejected("nav face 需要目标：`nav face window`")
        }
        val first = args[0].lowercase(Locale.US)
        if (first != "window" && first != "porthole" && first != "窗") {
            return DebugCommandParseResult.Rejected("nav face 目前只支持 `nav face window`")
        }
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected("nav face window 不接受额外参数")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.FaceNavAnchorAtLargestWindow)
    }

    /**
     * `door <status|walk [米]|move start|end>`：舱内矩形门的读数与调试动作（P4-5 / R9）。
     *
     * 三条子指令的存在理由都是同一条平台事实：**模拟器里走不到那扇 3D 门**
     * （头位挪不动，KB C34）。所以"判定 + 接线"用假设眼位验，像素只作观感参考。
     *
     * @param args `door` 之后的参数
     */
    private fun parseDoor(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US) ?: "status"
        return when (action) {
            "status", "st", "读数" -> {
                if (args.size > 1) {
                    return DebugCommandParseResult.Rejected("door status 不接受参数")
                }
                DebugCommandParseResult.Accepted(DebugCommand.DoorStatus)
            }
            "walk", "走", "穿行" -> {
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("door walk 只接受一个可选距离（米）")
                }
                val raw = args.getOrNull(1)
                val distanceM =
                    if (raw == null) {
                        DOOR_WALK_DEFAULT_DISTANCE_M
                    } else {
                        raw.toFloatOrNull()
                            ?: return DebugCommandParseResult.Rejected("距离必须是数字（当前「$raw」）")
                    }
                DebugCommandParseResult.Accepted(DebugCommand.DoorWalk(distanceM))
            }
            "move", "移动", "mv" -> {
                val mode = args.getOrNull(1)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected("door move 需要 start / end")
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("door move 只接受 start / end")
                }
                val moving =
                    when (mode) {
                        "start", "on", "开始", "锁" -> true
                        "end", "off", "stop", "结束", "解锁" -> false
                        else -> {
                            return DebugCommandParseResult.Rejected(
                                "door move 只接受 start / end（收到「$mode」）",
                            )
                        }
                    }
                DebugCommandParseResult.Accepted(DebugCommand.DoorMove(moving))
            }
            "place", "放", "摆放" -> {
                if (args.size != 3) {
                    return DebugCommandParseResult.Rejected("door place 需要两个数：`door place <距离米> <朝向度>`")
                }
                val distance = args[1].toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("距离必须是数字（当前「${args[1]}」）")
                val heading = args[2].toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("朝向必须是数字（当前「${args[2]}」）")
                DebugCommandParseResult.Accepted(DebugCommand.DoorPlace(distance, heading))
            }
            "face", "朝向", "翻面" -> {
                if (args.size != 2) {
                    return DebugCommandParseResult.Rejected("door face 需要 front / away")
                }
                val away =
                    when (args[1].lowercase(Locale.US)) {
                        "front", "正常", "正面" -> false
                        "away", "back", "背面", "反" -> true
                        else -> {
                            return DebugCommandParseResult.Rejected("door face 只接受 front / away（收到「${args[1]}」）")
                        }
                    }
                DebugCommandParseResult.Accepted(DebugCommand.DoorFaceAway(away))
            }
            "edit", "编辑" -> {
                if (args.size != 2) {
                    return DebugCommandParseResult.Rejected("door edit 需要 cabin / 舱内")
                }
                when (args[1].lowercase(Locale.US)) {
                    "cabin", "舱内", "内" -> DebugCommandParseResult.Accepted(DebugCommand.DoorEditCabin)
                    else -> {
                        DebugCommandParseResult.Rejected("door edit 只接受 cabin（舱内门）；舱外门用 `door place`")
                    }
                }
            }
            else -> {
                DebugCommandParseResult.Rejected(
                    "不认识的 door 子指令「$action」（支持 `door status` / `door walk [米]` / " +
                        "`door move start|end` / `door place <米> <度>` / `door face front|away` / " +
                        "`door edit cabin`）",
                )
            }
        }
    }

    /**
     * `porthole side`：打一行"每扇窗从哪一侧看、当前显示窗面还是背面玻璃"。
     * 为什么需要这条：从背面看舷窗应该是透明玻璃（不是黑片），而"站在房间外"这件事
     * 只能人走过去验；走过去之后用这条指令确认**判定与切换真的发生了**，
     * 不用猜"看到的黑是不是玻璃"。
     *
     * @param args `porthole` 之后的参数
     */
    private fun parsePorthole(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US) ?: "side"
        return when (action) {
            "side", "st", "status" -> parsePortholeSide(args.drop(1))
            "force" -> parsePortholeForce(args.drop(1))
            "list", "ls", "清单" -> parsePortholeList(args.drop(1))
            "move", "mv", "移动" -> parsePortholeMove(args.drop(1))
            "attach", "ad", "换墙" -> parsePortholeAttach(args.drop(1))
            "delete", "del", "rm", "删除" -> parsePortholeDelete(args.drop(1))
            "save", "落盘" -> parsePortholeSave(args.drop(1))
            "clear", "reset", "清空" -> parsePortholeClearSave(args.drop(1))
            "undo", "撤销" -> parsePortholeUndo(args.drop(1))
            "redo", "重做" -> parsePortholeRedo(args.drop(1))
            "stack", "叠", "叠加" -> parsePortholeStack(args.drop(1))
            else -> DebugCommandParseResult.Rejected(
                "不认识的 porthole 子指令「$action」（支持 `porthole side …` / `force …` / " +
                    "`list` / `move` / `attach` / `delete` / `save` / `clear` / `undo` / `redo` / " +
                    "`stack`）",
            )
        }
    }

    /** `porthole list`：只读清单，不接受任何参数。 */
    private fun parsePortholeList(rest: List<String>): DebugCommandParseResult {
        if (rest.isNotEmpty()) return DebugCommandParseResult.Rejected("porthole list 不接受参数")
        return DebugCommandParseResult.Accepted(DebugCommand.PortholeListStatus)
    }

    /** `porthole save`：立刻落盘，不接受任何参数。 */
    private fun parsePortholeSave(rest: List<String>): DebugCommandParseResult {
        if (rest.isNotEmpty()) return DebugCommandParseResult.Rejected("porthole save 不接受参数")
        return DebugCommandParseResult.Accepted(DebugCommand.PortholeSaveNow)
    }

    /** `porthole undo`：撤销一步编辑，不接受任何参数。 */
    private fun parsePortholeUndo(rest: List<String>): DebugCommandParseResult {
        if (rest.isNotEmpty()) return DebugCommandParseResult.Rejected("porthole undo 不接受参数")
        return DebugCommandParseResult.Accepted(DebugCommand.PortholeUndo)
    }

    /** `porthole redo`：重做一步被撤销的编辑，不接受任何参数。 */
    private fun parsePortholeRedo(rest: List<String>): DebugCommandParseResult {
        if (rest.isNotEmpty()) return DebugCommandParseResult.Rejected("porthole redo 不接受参数")
        return DebugCommandParseResult.Accepted(DebugCommand.PortholeRedo)
    }

    /**
     * `porthole stack <n>`：连续"叠加一块" n 次（n = 1..[MAX_PORTHOLE_STACK]）。
     *
     * 为什么要这条：缺口 #31 的两个判据（叠到上限不越界、不无限叠加）只能在平板上点按钮验，
     * 而模拟器的指针事件进不了空间窗口（KB C13）。这条指令走同一个
     * `PortholeEditorState.addShapeToCurrent`，把判据变成可重复的回执。
     */
    private fun parsePortholeStack(rest: List<String>): DebugCommandParseResult {
        if (rest.size != 1) {
            return DebugCommandParseResult.Rejected("porthole stack 需要 <n>（1..$MAX_PORTHOLE_STACK）")
        }
        val count = rest[0].toIntOrNull()
            ?: return DebugCommandParseResult.Rejected("n 必须是整数（当前「${rest[0]}」）")
        if (count !in 1..MAX_PORTHOLE_STACK) {
            return DebugCommandParseResult.Rejected("n 必须在 1..$MAX_PORTHOLE_STACK（收到 $count）")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.PortholeStack(count))
    }

    /** `porthole clear`：清掉落盘布置，不接受任何参数。 */
    private fun parsePortholeClearSave(rest: List<String>): DebugCommandParseResult {
        if (rest.isNotEmpty()) return DebugCommandParseResult.Rejected("porthole clear 不接受参数")
        return DebugCommandParseResult.Accepted(DebugCommand.PortholeClearSave)
    }

    /**
     * `porthole move <id> <dx米> <dy米>`：沿墙面平移一扇窗。
     *
     * 单次上限 [MAX_PORTHOLE_MOVE_M]：再大就不是"挪一步"，而是一次输入错误
     * （手滑把 0.05 写成 5 会让窗飞出房间、立刻脱离墙面）。
     */
    private fun parsePortholeMove(rest: List<String>): DebugCommandParseResult {
        if (rest.size != 3) {
            return DebugCommandParseResult.Rejected("porthole move 需要 <id> <dx米> <dy米>")
        }
        val id = parsePortholeId(rest[0]) ?: return DebugCommandParseResult.Rejected(
            "舷窗 id 必须是正整数（当前「${rest[0]}」）",
        )
        val deltaX = rest[1].toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("dx 必须是数字（当前「${rest[1]}」）")
        val deltaY = rest[2].toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("dy 必须是数字（当前「${rest[2]}」）")
        if (!deltaX.isFinite() || !deltaY.isFinite()) {
            return DebugCommandParseResult.Rejected("dx / dy 不能是 NaN 或无穷")
        }
        if (kotlin.math.abs(deltaX) > MAX_PORTHOLE_MOVE_M || kotlin.math.abs(deltaY) > MAX_PORTHOLE_MOVE_M) {
            return DebugCommandParseResult.Rejected("单次移动不超过 ${MAX_PORTHOLE_MOVE_M.toInt()} m")
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.PortholeMove(id = id, deltaXM = deltaX, deltaYM = deltaY),
        )
    }

    /**
     * `porthole attach <id> <front|back|left|right|floor|ceiling>`：换墙。
     *
     * 方位名与 `SurfaceKind` 同名（大写），另收中文别名，方便现场手敲。
     */
    private fun parsePortholeAttach(rest: List<String>): DebugCommandParseResult {
        if (rest.size != 2) {
            return DebugCommandParseResult.Rejected(
                "porthole attach 需要 <id> <front|back|left|right|floor|ceiling>",
            )
        }
        val id = parsePortholeId(rest[0]) ?: return DebugCommandParseResult.Rejected(
            "舷窗 id 必须是正整数（当前「${rest[0]}」）",
        )
        val kind =
            PORTHOLE_WALL_ALIASES[rest[1].lowercase(Locale.US)]
                ?: return DebugCommandParseResult.Rejected(
                    "承载面方位只接受 front / back / left / right / floor / ceiling（收到「${rest[1]}」）",
                )
        return DebugCommandParseResult.Accepted(DebugCommand.PortholeAttach(id = id, wallKind = kind))
    }

    /** `porthole delete <id>`：删除一扇窗（真实窗也可以）。 */
    private fun parsePortholeDelete(rest: List<String>): DebugCommandParseResult {
        if (rest.size != 1) {
            return DebugCommandParseResult.Rejected("porthole delete 需要 <id>")
        }
        val id = parsePortholeId(rest[0]) ?: return DebugCommandParseResult.Rejected(
            "舷窗 id 必须是正整数（当前「${rest[0]}」）",
        )
        return DebugCommandParseResult.Accepted(DebugCommand.PortholeDelete(id))
    }

    /** 舷窗 id 解析：必须是正整数（0 / 负数只可能是输错）。 */
    private fun parsePortholeId(text: String): Long? =
        text.toLongOrNull()?.takeIf { it > 0L }

    /**
     * `room [status|surfaces|retry|demo]`：房间扫描的读数与两条恢复动作（缺口 #3），
     * 外加承载面准入读数（缺口 #32）。
     *
     * 无参数等价于 `room status`，与 `hud` / `tablet` 的约定一致：敲一条查状态
     * 比记一个后缀更常用。三个动作都对应平板上真实存在的入口，
     * 调试指令不是另一条产品路径（见 `first-principles.mdc` §四）。
     *
     * @param args `room` 之后的参数
     */
    private fun parseRoom(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.RoomScanStatusLine)
        val rest = args.drop(1)
        return when (action) {
            "status", "st", "状态" -> {
                rejectExtraArgs("room status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.RoomScanStatusLine)
            }
            "surfaces", "surface", "承载面", "准入" -> {
                rejectExtraArgs("room surfaces", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.RoomSurfacesLine)
            }
            "retry", "rescan", "重试", "重扫" -> {
                rejectExtraArgs("room retry", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.RoomScanRetry)
            }
            "demo", "演示" -> {
                rejectExtraArgs("room demo", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.RoomScanUseDemo)
            }
            "carve", "挖孔" -> parseRoomCarve(rest)
            else ->
                DebugCommandParseResult.Rejected(
                    "不认识的 room 子指令「$action」（支持 status / surfaces / retry / demo / carve）",
                )
        }
    }

    /**
     * `room carve <on|off>`：只开 / 关舷窗墙面挖孔（逐像素 A/B 的唯一干净变量）。
     *
     * 不带参数报错而不是默认开：这条只在取证时敲，猜一个默认值会让人以为
     * "敲错了也生效"。
     *
     * @param rest `carve` 之后的参数
     */
    private fun parseRoomCarve(rest: List<String>): DebugCommandParseResult {
        val name = rest.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("room carve 需要 on / off")
        if (rest.size > 1) return DebugCommandParseResult.Rejected("room carve 只接受一个值")
        val enabled =
            when (name) {
                "on", "开", "true" -> true
                "off", "关", "false" -> false
                else -> return DebugCommandParseResult.Rejected("room carve 只接受 on / off（收到「$name」）")
            }
        return DebugCommandParseResult.Accepted(DebugCommand.RoomCarvingSwitch(enabled))
    }

    /**
     * `porthole force <auto|room|back>`：强制窗面按某一侧渲染（调试用）。
     *
     * @param rest `force` 之后的参数
     */
    private fun parsePortholeForce(rest: List<String>): DebugCommandParseResult {
        val name = rest.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("porthole force 需要 auto / room / back")
        if (rest.size > 1) return DebugCommandParseResult.Rejected("porthole force 只接受一个值")
        val fromRoom =
            when (name) {
                "auto", "on" -> null
                "room", "front", "portal" -> true
                "back", "glass", "outside" -> false
                else -> return DebugCommandParseResult.Rejected("porthole force 只接受 auto / room / back（收到「$name」）")
            }
        return DebugCommandParseResult.Accepted(DebugCommand.ForcePortholeSide(fromRoom))
    }

    /**
     * `porthole side` / `porthole side <back|room> [米]` / `porthole side <x> <y> <z>`。
     *
     * 前两种是"沿窗面法线偏移"的假设眼位（不改任何状态、只回答"若眼睛在那里会看到哪一侧"），
     * 第三种是绝对坐标。用途见 [DebugCommand.PortholeSideProbe]：模拟器头位不可移动（KB C34）。
     *
     * @param rest `side` 之后的参数
     */
    private fun parsePortholeSide(rest: List<String>): DebugCommandParseResult {
        if (rest.isEmpty()) {
            return DebugCommandParseResult.Accepted(DebugCommand.PortholeSideStatus)
        }
        val first = rest[0].lowercase(Locale.US)
        if (first == "back" || first == "outside" || first == "room" || first == "inside") {
            if (rest.size > 2) {
                return DebugCommandParseResult.Rejected("porthole side $first 只接受一个可选距离（米）")
            }
            val standoffM =
                rest.getOrNull(1)?.toFloatOrNull()
                    ?: if (rest.size == 2) {
                        return DebugCommandParseResult.Rejected("距离必须是数字（当前「${rest[1]}」）")
                    } else {
                        PORTHOLE_PROBE_STANDOFF_M
                    }
            // 法线正方向 = 房间内侧；"从背面看"就是负偏移
            val offsetM = if (first == "back" || first == "outside") -standoffM else standoffM
            return DebugCommandParseResult.Accepted(DebugCommand.PortholeSideProbe(offsetM))
        }
        if (rest.size != 3) {
            return DebugCommandParseResult.Rejected(
                "porthole side 不带参数=读当前视线侧；" +
                    "`porthole side back [米]` / `room [米]` = 沿法线试算；或给三个坐标（Stage 米）",
            )
        }
        val xyz =
            rest.map { text ->
                text.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("坐标必须是数字（当前「$text」）")
            }
        return DebugCommandParseResult.Accepted(
            DebugCommand.PortholeSideProbeAt(xM = xyz[0], yM = xyz[1], zM = xyz[2]),
        )
    }

    /**
     * `nav aim window` / `nav aim <x> <y> <z>`：把准星对准世界点或窗心。
     *
     * 为什么要有这条：验证"球面线条透过舷窗可见"必须让准星**真的落在窗口里**，
     * 而准星在球面上、眼睛不在球心 —— 手算姿态角差几度就够把它推出窗框。
     * 指令直接解出"眼睛看到准星落在目标方向上"的姿态，把摆位这一步变成一次注入。
     *
     * @param args `aim` 之后的参数
     */
    /**
     * `starmap ...`：舱内那张全息沙盘的读数与调试操作。
     *
     * 为什么需要这三条指令：沙盘的问题（模型不在桌上、壳把点云挡住、直径不对）
     * 在**截图上看不出是哪一条** —— 几何是纯数值的，读数与单层显隐才是判据。
     * 摆位尤其需要 `place`：改常量要重新装包，一轮三分钟，而摆位要试十几次。
     *
     * @param args `starmap` 之后的参数（空 = status）
     */
    private fun parseStarMap(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.StarMapStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st" -> {
                rejectExtraArgs("starmap status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.StarMapStatus)
            }
            "layer", "show", "hide" -> {
                val name = rest.getOrNull(0)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "starmap layer 需要层名：table / ring / tier / dots / shell / ship / waypoints",
                    )
                val flag = rest.getOrNull(1)?.lowercase(Locale.US)
                val visible =
                    when (flag) {
                        "on", "show", "true", null -> true
                        "off", "hide", "false" -> false
                        else -> return DebugCommandParseResult.Rejected(
                            "starmap layer 只接受 on / off（收到「$flag」）",
                        )
                    }
                if (rest.size > 2) {
                    return DebugCommandParseResult.Rejected("starmap layer 只接受「层名 on|off」两个参数")
                }
                DebugCommandParseResult.Accepted(
                    DebugCommand.SetStarMapLayerVisible(layer = name, visible = visible),
                )
            }
            "place", "move", "pos" -> {
                if (rest.size != 3) {
                    return DebugCommandParseResult.Rejected(
                        "starmap place 需要三个坐标（Stage 米）：`starmap place 0.5 0.94 -0.8`",
                    )
                }
                val xyz =
                    rest.map { text ->
                        text.toFloatOrNull()
                            ?: return DebugCommandParseResult.Rejected("坐标必须是数字（当前「$text」）")
                    }
                DebugCommandParseResult.Accepted(
                    DebugCommand.PlaceStarMap(xM = xyz[0], yM = xyz[1], zM = xyz[2]),
                )
            }
            "view", "radius" -> {
                if (rest.size != 1) {
                    return DebugCommandParseResult.Rejected(
                        "starmap view 需要一个视半径（Mpc）：`starmap view 0.2`",
                    )
                }
                val radius = rest[0].toDoubleOrNull()
                if (radius == null || radius <= 0.0 || radius.isNaN() || radius.isInfinite()) {
                    return DebugCommandParseResult.Rejected(
                        "视半径必须是正数（Mpc），收到「${rest[0]}」",
                    )
                }
                DebugCommandParseResult.Accepted(DebugCommand.SetStarMapViewRadius(radius))
            }
            "orbit", "turn", "rotate" -> {
                if (rest.size != 2) {
                    return DebugCommandParseResult.Rejected(
                        "starmap orbit 需要两个角度（度）：`starmap orbit 40 20`",
                    )
                }
                val angles =
                    rest.map { text ->
                        text.toDoubleOrNull()?.takeIf { it.isFinite() }
                            ?: return DebugCommandParseResult.Rejected("角度必须是数字（当前「$text」）")
                    }
                DebugCommandParseResult.Accepted(
                    DebugCommand.OrbitStarMap(deltaYawDegrees = angles[0], deltaPitchDegrees = angles[1]),
                )
            }
            "search", "find", "搜" -> {
                if (rest.isEmpty()) {
                    return DebugCommandParseResult.Rejected(
                        "starmap search 需要一个查询串：`starmap search 1014`",
                    )
                }
                DebugCommandParseResult.Accepted(
                    DebugCommand.StarMapSearchQuery(rest.joinToString(" ")),
                )
            }
            "lock", "锁" -> {
                if (rest.isEmpty()) {
                    return DebugCommandParseResult.Rejected(
                        "starmap lock 需要一个 id 或 PGC：`starmap lock chart:group/1014`",
                    )
                }
                DebugCommandParseResult.Accepted(
                    DebugCommand.LockStarMapTarget(rest.joinToString(" ")),
                )
            }
            "bookmark", "fav", "收藏" -> {
                if (rest.isEmpty()) {
                    return DebugCommandParseResult.Rejected(
                        "starmap bookmark 需要一个 id 或 PGC：`starmap bookmark 1014`",
                    )
                }
                DebugCommandParseResult.Accepted(
                    DebugCommand.ToggleStarMapBookmark(rest.joinToString(" ")),
                )
            }
            "nav", "bookmarks", "history", "历史" -> {
                val clearHistory =
                    action == "history" &&
                        rest.size == 1 &&
                        rest[0].lowercase(Locale.US) in setOf("clear", "清空")
                if (clearHistory) {
                    DebugCommandParseResult.Accepted(DebugCommand.StarMapNavStatus(clearHistory = true))
                } else {
                    rejectExtraArgs("starmap $action", rest)
                        ?: DebugCommandParseResult.Accepted(DebugCommand.StarMapNavStatus())
                }
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 starmap 子指令「$action」（支持 status / layer <层名> on|off / " +
                    "place <x> <y> <z> / view <Mpc> / orbit <偏航°> <俯仰°> / " +
                    "search <查询> / lock <id|PGC> / bookmark <id|PGC> / nav / history clear）",
            )
        }
    }

    /**
     * 解析 `landing [status|start|cancel]`（[DebugCommand.StartLanding] / [DebugCommand.CancelLanding]）。
     *
     * 无参数等价于 `landing status`（与 `hud` / `light` / `nav` 的约定一致）。
     *
     * ## 为什么这条指令不是"第二套降落"
     *
     * `start` 只调组合根已有的 `requestLanding()`（驾驶台按钮也调它），前置条件
     * （判定 READY、下降目标已记下）由产品代码自己判，解析层不复制任何判据 ——
     * 否则"指令能落、按钮不能落"会变成一条永远查不出来的分叉。
     *
     * @param args `landing` 之后的参数
     */
    private fun parseLandingMode(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.LandingModeStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st" -> {
                rejectExtraArgs("landing status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.LandingModeStatus)
            }
            "start", "down", "go", "begin", "降落" -> {
                rejectExtraArgs("landing start", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.StartLanding)
            }
            "cancel", "abort", "stop", "up", "取消" -> {
                rejectExtraArgs("landing cancel", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.CancelLanding)
            }
            "takeoff", "ascend", "起飞" -> {
                rejectExtraArgs("landing takeoff", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.TakeoffLanding)
            }
            "hover", "悬停" -> parseLandingHover(rest)
            else -> DebugCommandParseResult.Rejected(
                "不认识的 landing 子指令「$action」（支持 status / start / cancel / takeoff / hover <米>）",
            )
        }
    }

    /**
     * `landing hover <米>`：取证悬停（`P2-B4` 的 A/B 入口）。
     *
     * 校验口径与 `land` 一致：**正的有限米数**。不做悄悄钳制 —— 越界（< 5 m 或 > 200 m）
     * 由 [com.spacetraveler.autopilot.SurfaceApproach.hoverAt] 钳住并在回执里给出实际值，
     * 而"不是数"必须当场拒，否则"取证摆位"会变成"摆到了不知道哪个高度"。
     *
     * @param args `hover` 之后的参数
     */
    private fun parseLandingHover(args: List<String>): DebugCommandParseResult {
        if (args.size != 1) {
            return DebugCommandParseResult.Rejected(
                "landing hover 只接受一个高度：`landing hover <米>`" +
                    "（当前「${args.joinToString(" ")}」）",
            )
        }
        val altitudeM = args[0].toDoubleOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "landing hover 需要正的有限米数（收到「${args[0]}」）",
            )
        if (!altitudeM.isFinite() || altitudeM <= 0.0) {
            return DebugCommandParseResult.Rejected(
                "landing hover 高度必须是正的有限米数（当前 $altitudeM）",
            )
        }
        return DebugCommandParseResult.Accepted(DebugCommand.HoverSurface(altitudeM = altitudeM))
    }

    /**
     * `route [status]` / `route draft` / `route add|remove|clear` / `route start [航点;航点]`
     * / `route stop`：航线入口。
     *
     * 不带参数 `route start` 启动导航页里编好的草稿；带 `;` 连成的航点则是
     * **不落盘的一次性**调试航线。两者最终进同一套校验与执行器。
     *
     * ## 为什么航点用 `;` 连成一行
     *
     * 调试通道是**按行**分隔指令的（`DebugCommandServer`），不能把 [RoutePlan.encode]
     * 的多行文本原样塞进来。于是这里只把 `;` 还原成换行，再交给产品解析器
     * [RoutePlan.decode] —— 校验、行号、经度归一全部复用同一份实现，不在这里复制。
     *
     * ## 为什么 start 不校验天体名
     *
     * 天体名要拿到"当前行星系的行星表"才能判（组合根才知道），解析层判不了。
     * 名字写错时由执行端记 `NOT_LANDABLE` 并跳过，`route status` 能看到跳过记录。
     *
     * @param args `route` 之后的参数
     */
    private fun parseRoute(args: List<String>): DebugCommandParseResult {
        val action = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.RouteStatus)
        val rest = args.drop(1)
        return when (action) {
            "status", "st" -> {
                rejectExtraArgs("route status", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.RouteStatus)
            }
            "stop", "cancel", "abort", "停止" -> {
                rejectExtraArgs("route stop", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.StopRoute)
            }
            "start", "go", "begin", "开始" -> {
                if (rest.isEmpty()) {
                    // 不带参数 = 启动导航页里编好的草稿（与「开始航线」同一条路径）
                    return DebugCommandParseResult.Accepted(DebugCommand.StartDraftRoute)
                }
                // 空格只是排版（允许 `... ; LAND|...`），`;` 才是航点分隔。
                val planText = rest.joinToString(separator = " ").replace(';', '\n')
                when (val parsed = RoutePlan.decode(planText)) {
                    is RoutePlanParse.Success -> {
                        if (parsed.plan.isEmpty) {
                            DebugCommandParseResult.Rejected("route start 需要至少一个航点")
                        } else {
                            DebugCommandParseResult.Accepted(DebugCommand.StartRoute(parsed.plan))
                        }
                    }
                    is RoutePlanParse.Failure -> DebugCommandParseResult.Rejected(
                        "航线第 ${parsed.lineNumber} 段不合法：${parsed.message}",
                    )
                }
            }
            "draft", "list", "草稿" -> {
                rejectExtraArgs("route draft", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.RouteDraftStatus)
            }
            "add", "加入" -> {
                if (rest.isEmpty()) {
                    DebugCommandParseResult.Rejected(
                        "route add 需要天体名或 id，例如 `route add 地球` 或 `route add 谷神星`",
                    )
                } else {
                    // 名字里可能带空格（`G 型黄星`）：整段当一个查询，不按空格切开
                    DebugCommandParseResult.Accepted(
                        DebugCommand.AddRouteWaypoint(rest.joinToString(separator = " ")),
                    )
                }
            }
            "remove", "rm", "移除" -> {
                val text = rest.singleOrNull()
                if (text == null) {
                    DebugCommandParseResult.Rejected("route remove 需要一个序号，例如 `route remove 2`")
                } else {
                    val number = text.toIntOrNull()
                    if (number == null || number < 1) {
                        DebugCommandParseResult.Rejected("删除序号必须是从 1 开始的整数（当前「$text」）")
                    } else {
                        DebugCommandParseResult.Accepted(DebugCommand.RemoveRouteWaypoint(number))
                    }
                }
            }
            "clear", "清空" -> {
                rejectExtraArgs("route clear", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ClearRouteDraft)
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 route 子指令「$action」（支持 status / draft / start / stop / add / remove / clear）",
            )
        }
    }

    private fun parseNavAim(args: List<String>): DebugCommandParseResult {
        if (args.isEmpty()) {
            return DebugCommandParseResult.Rejected(
                "nav aim 需要目标：`nav aim window` 或 `nav aim <x> <y> <z>`（Stage 米）",
            )
        }
        val first = args[0].lowercase(Locale.US)
        if (first == "window" || first == "porthole" || first == "窗") {
            if (args.size > 1) {
                return DebugCommandParseResult.Rejected("nav aim window 不接受额外参数")
            }
            return DebugCommandParseResult.Accepted(DebugCommand.AimNavReticleAtWindow)
        }
        if (args.size != 3) {
            return DebugCommandParseResult.Rejected(
                "nav aim 需要三个坐标（米）：`nav aim 0 1.4 -3.5`，或 `nav aim window`",
            )
        }
        val xyz =
            args.map { text ->
                text.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("坐标必须是数字（当前「$text」）")
            }
        return DebugCommandParseResult.Accepted(
            DebugCommand.AimNavReticleAtPoint(xM = xyz[0], yM = xyz[1], zM = xyz[2]),
        )
    }

    /**
     * `nav anchor ...`：飞船标定物（球心）的调试操作。
     *
     * `grab` / `release` 是调试专用的抓握入口：模拟器不派发握持事件（KB C37），
     * 没有它就无法验证 6DoF 拖动链路。
     *
     * @param args `anchor` 之后的参数
     */
    private fun parseNavAnchor(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "nav anchor 需要子指令：show / hide / place / pos / rot / grab / release",
            )
        val rest = args.drop(1)
        return when (action) {
            "show", "on" -> {
                rejectExtraArgs("nav anchor show", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetNavAnchorVisible(visible = true))
            }
            "hide", "off" -> {
                rejectExtraArgs("nav anchor hide", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetNavAnchorVisible(visible = false))
            }
            "place", "front" -> {
                if (rest.size > 1) {
                    return DebugCommandParseResult.Rejected("nav anchor place 只接受一个前向距离（米）")
                }
                val forward = rest.getOrNull(0)?.let { text ->
                    text.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("前向距离必须是数字（米，当前「$text」）")
                }
                DebugCommandParseResult.Accepted(DebugCommand.PlaceNavAnchor(forwardM = forward))
            }
            "pos", "position" -> {
                if (rest.size != 3) {
                    return DebugCommandParseResult.Rejected(
                        "nav anchor pos 需要三个坐标（米），例如 `nav anchor pos 0 1.3 -1.2`",
                    )
                }
                val xyz =
                    rest.map { text ->
                        text.toFloatOrNull()
                            ?: return DebugCommandParseResult.Rejected("坐标必须是数字（当前「$text」）")
                    }
                DebugCommandParseResult.Accepted(
                    DebugCommand.SetNavAnchorPosition(xM = xyz[0], yM = xyz[1], zM = xyz[2]),
                )
            }
            "rot", "rotate", "attitude" -> {
                if (rest.isEmpty() || rest.size > 3) {
                    return DebugCommandParseResult.Rejected(
                        "nav anchor rot 需要 1–3 个角度（度）：方位 [俯仰] [滚转]，" +
                            "例如 `nav anchor rot 30 0 0`",
                    )
                }
                val angles =
                    rest.map { text ->
                        text.toFloatOrNull()
                            ?: return DebugCommandParseResult.Rejected("角度必须是数字（当前「$text」）")
                    }
                DebugCommandParseResult.Accepted(
                    DebugCommand.SetNavAnchorRotation(
                        azimuthDegrees = angles[0],
                        pitchDegrees = angles.getOrElse(1) { 0f },
                        rollDegrees = angles.getOrElse(2) { 0f },
                    ),
                )
            }
            "grab" -> {
                rejectExtraArgs("nav anchor grab", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.GrabNavAnchor)
            }
            "release", "letgo", "ungrab" -> {
                rejectExtraArgs("nav anchor release", rest)
                    ?: DebugCommandParseResult.Accepted(DebugCommand.ReleaseNavAnchor)
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 nav anchor 子指令「$action」" +
                    "（支持 show / hide / place [米] / pos <x> <y> <z> / rot <方位°> [俯仰°] [滚转°] / " +
                    "grab / release）",
            )
        }
    }

    /**
     * `galaxy model [on|off]`：星系 3D 模型探针的显隐（截图 A/B 用）。
     *
     * 无参数 = 打一行状态。为什么需要它：探针是**一次性建件**（`createWithMeshModel` 0.5–1.0 s），
     * 而"画出来了没有 / 盘和星点对不对齐"只有在同一进程、同一曝光下前后各拍一张才判得准
     * （两次启动之间房间亮度会变，见 `emulator-screenshot` 技能的 A/B 纪律）。
     *
     * @param args `galaxy` 之后的参数，形如 `model on`
     */
    private fun parseGalaxyProbe(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.SetGalaxyModelProbeVisible(null))
        if (subject == "approach") return parseGalaxyApproach(args.drop(1))
        if (subject == "leave" || subject == "depart") return parseGalaxyDeparture(args.drop(1))
        if (subject == "boundary") return parseGalaxyBoundary(args.drop(1))
        if (subject == "sky") return parseGalaxySky(args.drop(1))
        if (subject == "chart") return parseGalaxyDistanceChart(args.drop(1))
        if (subject == "disk") return parseGalaxyDiskShader(args.drop(1))
        if (subject != "model" && subject != "probe") {
            return DebugCommandParseResult.Rejected(
                "不认识的 galaxy 子指令「$subject」（支持 `galaxy model [on|off|shift <dy> [dz]]` / " +
                    "`galaxy disk [blend add|opaque|alpha] [debug 0-3]` / " +
                    "`galaxy chart [on|off]` / `galaxy approach [星系id] [倍率]` / " +
                    "`galaxy leave [星系id] [倍率]` / `galaxy boundary [status|cross]` / " +
                    "`galaxy sky [星系id]`）",
            )
        }
        val flag = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.SetGalaxyModelProbeVisible(null))
        if (flag == "shift") {
            val dy = args.getOrNull(2)?.toFloatOrNull()
                ?: return DebugCommandParseResult.Rejected("galaxy model shift 需要 dy（米），如 `shift 0.4`")
            val dz = args.getOrNull(3)?.toFloatOrNull()
            if (args.size > 4) {
                return DebugCommandParseResult.Rejected("galaxy model shift 最多两个数：`shift <dy> [dz]`")
            }
            return DebugCommandParseResult.Accepted(DebugCommand.ShiftGalaxyModelProbe(dy, dz))
        }
        if (args.size > 2) {
            return DebugCommandParseResult.Rejected("galaxy model 只接受一个 on / off")
        }
        return when (flag) {
            "on", "show", "true", "1" ->
                DebugCommandParseResult.Accepted(DebugCommand.SetGalaxyModelProbeVisible(true))
            "off", "hide", "false", "0" ->
                DebugCommandParseResult.Accepted(DebugCommand.SetGalaxyModelProbeVisible(false))
            else -> DebugCommandParseResult.Rejected("galaxy model 只接受 on / off（收到「$flag」）")
        }
    }

    /**
     * `surface gpu [on|off] [debug <0-9>] [preset <near|far|gas>]`：GPU 行星表面探针。
     *
     * ## 为什么需要它
     *
     * 31 个端口 / 3 组足迹与视距 / 9 个调试档必须在**同一进程**里逐个对拍：
     * 两次启动之间房间亮度与曝光都会变，跨启动比色不成立（`emulator-screenshot` 的 A/B 纪律）。
     *
     * ## 子指令
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `surface gpu` | 只回一行状态 |
     * | `surface gpu on` / `off` | 显示 / 隐藏（隐藏是挪位置，不释放资源） |
     * | `surface gpu debug 0-32` | 0 正常 / 1 高度灰度 / 2 法线色 / 3 天空 / 4 纯品红 / 5 参数体检 / 6 太阳方向 / 7 云量 / 8 命中距离 / 9 陆地细节 / 10 上云前底色 / 11 四层云不透明度 / 12 六公里壳密度分解 / 13 云细节链三权重 / 14 常量色管线校验 / 15 每像素视线方向 / 16 眼→球心方向 / 17 窗心方向与是否命中 / 18 贴图通道直读（P0 片元求值判据） / 19 节点图 uv 与 GLSL 逐像素对拍（绿=一致、红=不一致、深蓝=未命中、洋红=非有限值） / 20 DEM 高程灰度（P2：能认出海陆；8 条灰带 = 运行时贴图没换上） / 21 DEM 灰度 ×0.5（P2：整幅比 20 暗一半 = 采样值已是线性） / 22 整幅 DEM 预览（P2：uv 铺满整张等距柱状图，海陆与南北一眼可判） / 23 邻域采样对拍（P3·N1：0.5±40·(北−中心)，恒灰 = 四向采样落回同一纹素） / 24 真实高程开关（纯白 = DEM 档） / 25 中心/北/东三路采样（R/G/B，核对邻域落在相邻纹素） / 26 逐片元 `fragPos` 本身（BUG-0154 取证：应满窗斜坡） / 27 `gl_FragCoord` 通道体检（BUG-0154 取证：与 26 互证） / 28 真实反照率采样原样输出（P2-B4 标定：整窗是地球陆色；8 条灰带 = 贴图没换上） / 29 程序化地貌单元可视化（P2-B5b：0.5=平地、亮=坑缘/锥/丘、暗=盆/谷） / 30 云带端口（R=下沿/20 km、G=上沿/40 km、B=带边/4 km；地球应读线性 0.10/0.325/0.15） / 31 视线在云带里的区间（R=进入/60 km、G=长度/120 km、B=1 表示区间无效） / 32 天空射线 8 步密度（R=平均、G=最大、B=昼夜因子） |
     * | `surface gpu preset near` | 近地曲壳带（200 km 高度、96 m 足迹） |
     * | `surface gpu preset far` | 整颗行星（3R 视距、9 km 足迹） |
     * | `surface gpu preset gas` | 气巨（几何同 far） |
     * | `surface <米>` | 摆到中心天体表面**指定离地高度**（P2-B7：恒星 5 m 停靠验收） |
     *
     * 三个动作可以一起给，按书写顺序生效。
     *
     * @param args `surface` 之后的参数
     */
    /**
     * `surface world [terrain|dome|cloud|ship|indicator|sun|env] [on|off]`：地表 Stage 的图层读数 / 显隐。
     *
     * 环境光另有两条标定口子：`surface world env exponent <0…8>`（引擎强度指数）与
     * `surface world env bounce <0…1>`（下半球地面反弹份额，用于分离"朝下的面吃哪半个半球"）。
     *
     * 为什么单开一个子组而不是复用 `surface gpu`：那个是**舱内窗面**的着色体检，
     * 与"出舱后这六层谁盖了谁"是两件事，混在一起会让 `surface <名字>` 的主语变模糊。
     *
     * @param args `world` 之后的参数（空 = 读状态）
     */
    private fun parseSurfaceWorld(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.SurfaceWorldStatus)
        if (subject == "status" || subject == "state") {
            return rejectExtraArgs("surface world", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.SurfaceWorldStatus)
        }
        if (subject == "shadow" || subject == "影子" || subject == "影") {
            return parseSurfaceShadow(args)
        }
        val layer =
            when (subject) {
                "terrain", "地形", "land" -> DebugCommand.SurfaceWorldLayer.TERRAIN
                "dome", "sky", "天空", "穹顶" -> DebugCommand.SurfaceWorldLayer.SKY_DOME
                "cloud", "clouds", "云" -> DebugCommand.SurfaceWorldLayer.CLOUD
                "ship", "飞船", "hull" -> DebugCommand.SurfaceWorldLayer.SHIP
                "indicator", "aim", "指示器", "弧" -> DebugCommand.SurfaceWorldLayer.INDICATOR
                "sun", "sunlight", "light", "太阳", "阳光", "平行光" -> DebugCommand.SurfaceWorldLayer.SUNLIGHT
                "env", "ambient", "ibl", "环境光", "天空光", "间接光" -> DebugCommand.SurfaceWorldLayer.AMBIENT
                "air", "haze", "aerial", "空气", "空气透视", "雾" -> DebugCommand.SurfaceWorldLayer.AIR
                else ->
                    return DebugCommandParseResult.Rejected(
                        "不认识的 surface world 层「$subject」（支持 terrain / dome / cloud / air / ship / " +
                            "indicator / sun / env，或裸发 `surface world` 读状态）",
                    )
            }
        val visible =
            when (args.getOrNull(1)?.lowercase(Locale.US)) {
                "on", "show", "true", "1" -> true
                "off", "hide", "false", "0" -> false
                "exponent" -> {
                    // `surface world env exponent <f>`：只给环境光用（标定 intensityExponent）
                    if (layer != DebugCommand.SurfaceWorldLayer.AMBIENT) {
                        return DebugCommandParseResult.Rejected(
                            "exponent 只对环境光有效（例：`surface world env exponent 1`）",
                        )
                    }
                    val text = args.getOrNull(2)
                        ?: return DebugCommandParseResult.Rejected(
                            "surface world env exponent 需要一个数（例：`surface world env exponent 1.5`）",
                        )
                    val exponent = text.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("环境光指数必须是数字，收到「$text」")
                    if (exponent < 0f || exponent > AMBIENT_EXPONENT_MAX) {
                        return DebugCommandParseResult.Rejected(
                            "环境光指数必须在 0…$AMBIENT_EXPONENT_MAX 之间，收到「$text」",
                        )
                    }
                    return rejectExtraArgs("surface world", args.drop(3))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.SetSurfaceAmbientExponent(exponent))
                }
                "bounce" -> {
                    // `surface world env bounce <f>`：只给环境光用（分离"朝下的面吃哪半个半球"）
                    if (layer != DebugCommand.SurfaceWorldLayer.AMBIENT) {
                        return DebugCommandParseResult.Rejected(
                            "bounce 只对环境光有效（例：`surface world env bounce 0`）",
                        )
                    }
                    val text = args.getOrNull(2)
                        ?: return DebugCommandParseResult.Rejected(
                            "surface world env bounce 需要一个数（例：`surface world env bounce 0.22`）",
                        )
                    val share = text.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("环境光地面反弹份额必须是数字，收到「$text」")
                    if (share < 0f || share > AMBIENT_BOUNCE_MAX) {
                        return DebugCommandParseResult.Rejected(
                            "环境光地面反弹份额必须在 0…$AMBIENT_BOUNCE_MAX 之间，收到「$text」",
                        )
                    }
                    return rejectExtraArgs("surface world", args.drop(3))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.SetSurfaceAmbientGroundBounce(share))
                }
                null ->
                    return DebugCommandParseResult.Rejected(
                        "surface world $subject 需要 on|off（例：`surface world terrain off`）",
                    )
                else ->
                    return DebugCommandParseResult.Rejected(
                        "surface world $subject 的开关只接受 on|off，收到「${args[1]}」",
                    )
            }
        return rejectExtraArgs("surface world", args.drop(2))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetSurfaceWorldLayer(layer, visible))
    }

    /**
     * `surface vehicle [on|off|status]`：行星飞行器的召唤 / 收起 / 读数。
     *
     * ## 为什么单开一条而不是塞进 `surface world` 图层表
     *
     * 飞行器不是"渲染图层"（地形 / 穹顶 / 云那种常驻层），它是一件**召唤物**：
     * 默认不存在、点击才加载。塞进图层表会让 `surface world vehicle off` 看起来像
     * "隐藏一层"，而实际语义是"收起这件东西"（还可能触发一次 1 s 的加载）。
     *
     * @param args `vehicle` 之后的参数（空 / `status` = 读状态）
     */
    private fun parseSurfaceVehicle(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        if (subject == null || subject == "status" || subject == "state") {
            return rejectExtraArgs("surface vehicle", args.drop(if (subject == null) 0 else 1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.SurfaceVehicleStatus)
        }
        val visible =
            when (subject) {
                "on", "show", "summon", "召唤", "放出" -> true
                "off", "hide", "dismiss", "收起" -> false
                else ->
                    return DebugCommandParseResult.Rejected(
                        "surface vehicle 只接受 on / off / status，收到「$subject」",
                    )
            }
        return rejectExtraArgs("surface vehicle", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetSurfaceVehicle(visible))
    }

    /**
     * `surface world shadow [on|off|strength <f>|status]`：贴地影子的开关 / 浓度 / 读数。
     *
     * ## 为什么需要它
     *
     * 影子是自绘的贴地面片（地形不接收平台阴影，见 [com.spacetraveler.surface.GroundShadow]）。
     * "画出来没有"只能靠同一机位 A/B：`on` / `off` 两张图逐像素求差，
     * 差值区必须集中在船底与脚下（`emulator-screenshot` §3 的 A/B 纪律）。
     *
     * ## 语法
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `surface world shadow` | 只读（与 `surface world` 同一行读数） |
     * | `surface world shadow on` / `off` | 两块一起显示 / 隐藏 |
     * | `surface world shadow strength 1.5` | 浓度系数（0–2，产品值 1） |
     *
     * @param args `shadow` 之后的参数
     */
    private fun parseSurfaceShadow(args: List<String>): DebugCommandParseResult {
        val action = args.getOrNull(1)?.lowercase(Locale.US)
        if (action == null || action == "status" || action == "st" || action == "read") {
            return rejectExtraArgs("surface world shadow", args.drop(if (action == null) 1 else 2))
                ?: DebugCommandParseResult.Accepted(DebugCommand.SurfaceWorldStatus)
        }
        when (action) {
            "on", "show", "true", "1" ->
                return rejectExtraArgs("surface world shadow", args.drop(2))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetGroundShadow(visible = true))
            "off", "hide", "false", "0" ->
                return rejectExtraArgs("surface world shadow", args.drop(2))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetGroundShadow(visible = false))
            "strength", "gain" -> {
                val text = args.getOrNull(2)
                    ?: return DebugCommandParseResult.Rejected(
                        "surface world shadow strength 需要一个数（例：`surface world shadow strength 1.5`）",
                    )
                val value = text.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("影子浓度必须是数字，收到「$text」")
                if (value < 0f || value > SHADOW_STRENGTH_MAX) {
                    return DebugCommandParseResult.Rejected(
                        "影子浓度必须在 0…$SHADOW_STRENGTH_MAX 之间，收到「$text」",
                    )
                }
                return rejectExtraArgs("surface world shadow", args.drop(3))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetGroundShadow(strength = value))
            }
            "tint", "probe" -> {
                val text = args.getOrNull(2)?.lowercase(Locale.US)
                    ?: return DebugCommandParseResult.Rejected(
                        "surface world shadow tint 需要 probe|normal（例：`surface world shadow tint probe`）",
                    )
                val probe =
                    when (text) {
                        "probe", "magenta", "on" -> true
                        "normal", "off" -> false
                        else ->
                            return DebugCommandParseResult.Rejected(
                                "影子探针色只接受 probe|normal，收到「$text」",
                            )
                    }
                return rejectExtraArgs("surface world shadow", args.drop(3))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetGroundShadow(probeTint = probe))
            }
        }
        return DebugCommandParseResult.Rejected(
            "surface world shadow 只接受 on / off / strength <0…$SHADOW_STRENGTH_MAX> / tint probe|normal" +
                "（收到「$action」）",
        )
    }

    /**
     * 环境光强度指数的调试上限（`surface world env exponent`）。见 [DebugCommand.SetSurfaceAmbientExponent]。     *
     * **2026-11-29 从 `8` 放到 `12`**：8 是 2026-11-24 按"和平台默认环境光持平"标定时定的上限，
     * 那个目标本身偏暗（船体非受光面线性比只有地形的 `0.30` 约一半）。要按"阴影面 = 受光面
     * 30%"这条地形着色器口径重标，指数要过 9，8 这段量程根本扫不到目标值。
     * 上限留 12 是为了能扫过头看饱和，不是产品取值。
     */
    private const val AMBIENT_EXPONENT_MAX = 12f

    /**
     * 影子浓度系数的调试上限（`surface world shadow strength`）。
     *
     * 2.0 已经能把影子压到地形环境光以下（看得影子"压在哪"），再高就分辨不出轮廓；
     * 产品值恒 1，见 [com.spacetraveler.surface.GroundShadow.MAX_OPACITY]。
     */
    private const val SHADOW_STRENGTH_MAX = 2f

    /**
     * 环境光**地面反弹份额**的调试上限（`surface world env bounce`）。
     *
     * 1.0 = 下半球与地平线同亮（比任何真实地表都亮，雪地也只有 0.8）。上限留到 1.0 是为了
     * 做"下半球到底有没有贡献"的极端对照，不是产品取值区间
     * （产品值 0.22，见 `SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE`）。
     */
    private const val AMBIENT_BOUNCE_MAX = 1f

    /**
     * `avatar aim <米>` / `avatar aim clear` / `avatar status`：地表移动的调试入口。
     *
     * ## 为什么需要它
     *
     * 模拟器没有可用的手柄摇杆轴（KB C15：`left`/`right` 恒为 null），而落点解算、
     * 地形采样、指示弧的画法都必须在模拟器上可验（`design/avatar-and-locomotion.md` §6）。
     * 所以这里按**距离**给固定输入，走产品路径同一个 `Holoport.resolveAim`。
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `avatar aim <米>` | 在头部正前方画一次落点指示器（0…8 m，超出夹取） |
     * | `avatar aim clear` | 收起指示器（相当于松杆） |
     * | `avatar stick <0…1> [yaw°]` | 设一个**持续**推杆：形象朝落点走；`stick 0` 触发对齐 |
     * | `avatar stick live` | 把推杆来源交回右手柄摇杆（产品口径） |
     * | `avatar travel <米> [yaw°]` | **调试平移**：世界反向挪，玩家虚拟前进（取证走出飞船用） |
     * | `avatar lamp on|off` | 形象随身隐形光源开关 |
     * | `avatar lamp intensity <f>` | 随身光源强度（原生量纲，现场扫值用） |
     * | `avatar jump` | 请求一次跳跃（上升沿触发，站住时生效） |
     * | `avatar body on|off` | 形象本体显隐（图层归因取证） |
     * | `avatar hand` / `avatar hand status` | 手部链路读数（数据源 / 本帧手 / 挂件写入 / 部件显隐） |
     * | `avatar hand inject on|off` | 假手位姿注入（模拟器没有可动的手部输入时取证用） |
     * | `avatar gesture [status]` | 手势链路读数（稳定手势 / 几何证据 / 手枪阶段 / 锁存落点） |
     * | `avatar gesture <name>\|off` | 合成手势注入（fist / gun / confirm / pinch / palm） |
     * | `avatar probe` | 骨架关节可写性探针（V1：写一根骨 → 读回 → 还原）+ 布下跨帧保持探针 |
     * | `avatar probe report` | 读跨帧保持探针的结论（写入会不会被动画系统下一帧盖掉） |
     * | `avatar probe hold <骨> [度]` | 换骨 / 换角度布下跨帧保持探针（视觉取证用头 / 脊椎 60–90°） |
     * | `avatar status` | 读一行地表移动读数 |
     *
     * @param args `avatar` 之后的参数
     */
    private fun parseAvatar(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.AvatarStatus)
        return when (subject) {
            "status", "state", "状态" ->
                rejectExtraArgs("avatar status", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarStatus)
            "stick", "杆", "推杆" -> parseAvatarStick(args.drop(1))
            "travel", "位移", "前进", "虚拟移动" -> parseAvatarTravel(args.drop(1))
            "lamp", "灯", "光源" -> parseAvatarLamp(args.drop(1))
            "jump", "跳", "跳跃" ->
                rejectExtraArgs("avatar jump", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarJump)
            "body", "本体", "形象" ->
                parseAvatarBody(args.drop(1))
            "hand", "hands", "手", "双手" -> parseAvatarHand(args.drop(1))
            "gesture", "手势" -> parseAvatarGesture(args.drop(1))
            "probe", "探针", "关节" -> {
                val mode = args.getOrNull(1)?.lowercase(Locale.US)
                when {
                    mode == "report" || mode == "报告" || mode == "结果" -> {
                        rejectExtraArgs("avatar probe report", args.drop(2))
                            ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarJointProbeReport)
                    }
                    mode == "hold" || mode == "保持" -> parseAvatarProbeHold(args.drop(2))
                    else -> {
                        rejectExtraArgs("avatar probe", args.drop(1))
                            ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarJointProbe)
                    }
                }
            }
            "aim", "瞄准", "落点" -> {
                val argument = args.getOrNull(1)?.lowercase(Locale.US)
                if (argument == "clear" || argument == "off" || argument == "hide") {
                    rejectExtraArgs("avatar aim clear", args.drop(2))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.ClearAvatarAim)
                } else {
                    val distanceM = argument?.toDoubleOrNull()
                        ?: return DebugCommandParseResult.Rejected(
                            "avatar aim 需要一个距离（米，0…8）或 clear，收到「${args.getOrNull(1) ?: "空"}」",
                        )
                    if (!distanceM.isFinite() || distanceM <= 0.0) {
                        return DebugCommandParseResult.Rejected("avatar aim 的距离必须是正数（米）：$distanceM")
                    }
                    rejectExtraArgs("avatar aim", args.drop(2))
                        ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarAim(distanceM))
                }
            }
            else ->
                DebugCommandParseResult.Rejected(
                    "不认识的 avatar 子指令「$subject」（支持 aim <米> / aim clear / stick <0…1> [yaw°] / " +
                        "stick live / travel <米> [yaw°] / lamp on|off / lamp intensity <f> / jump / " +
                        "body on|off / hand [status|inject on|off] / probe [hold <骨> [度]] / probe report / status）",
                )
        }
    }

    /**
     * `avatar body <on|off>`：形象本体显隐（图层归因取证）。
     *
     * 只接受 on / off（不像图层开关那样接受 true/false 别名）：
     * 这条指令的用途是截图对比，写错一次就白拍一轮，宁可拒得死一点。
     *
     * @param args `body` 之后的参数（只允许一个开关）
     */
    private fun parseAvatarBody(args: List<String>): DebugCommandParseResult {
        val switch = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("avatar body 需要 on 或 off")
        val visible =
            when (switch) {
                "on", "show", "true", "1", "开" -> true
                "off", "hide", "false", "0", "关" -> false
                else -> return DebugCommandParseResult.Rejected("avatar body 只接受 on / off，收到「$switch」")
            }
        return rejectExtraArgs("avatar body", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetAvatarBodyVisible(visible))
    }

    /**
     * `avatar hand [status]` / `avatar hand inject on|off`：手部链路。
     *
     * 与 `avatar body` 同一套开关写法（只接受 on / off）：注入是用来截图取证的，
     * 写错一次就白拍一轮，宁可拒得死一点。缺省（不带参数）= 读状态。
     *
     * @param args `hand` 之后的参数
     */
    private fun parseAvatarHand(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        if (subject == null || subject == "status" || subject == "状态" || subject == "读数") {
            return rejectExtraArgs("avatar hand status", args.drop(if (subject == null) 0 else 1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarHandStatus)
        }
        if (subject != "inject" && subject != "注入") {
            return DebugCommandParseResult.Rejected(
                "不认识的 avatar hand 子指令「$subject」（支持 status / inject on|off）",
            )
        }
        val switch = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("avatar hand inject 需要 on 或 off")
        val enabled =
            when (switch) {
                "on", "true", "1", "开" -> true
                "off", "false", "0", "关" -> false
                else -> return DebugCommandParseResult.Rejected("avatar hand inject 只接受 on / off，收到「$switch」")
            }
        return rejectExtraArgs("avatar hand inject", args.drop(2))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetAvatarHandInject(enabled))
    }

    /**
     * `avatar gesture [status]` / `avatar gesture <name>|off`：手势链路读数与合成手势注入。
     *
     * 名字同时收英文与中文，因为取证时两种都会顺手打；`off` 与 `none` 等价（关闭注入）。
     *
     * @param args `gesture` 之后的参数
     */
    private fun parseAvatarGesture(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        if (subject == null || subject == "status" || subject == "状态" || subject == "读数") {
            return rejectExtraArgs("avatar gesture status", args.drop(if (subject == null) 0 else 1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarGestureStatus)
        }
        // 计数表是累计值；做"这一轮做了 N 次手势、成功几次"的实测前要能清零。
        if (subject == "reset" || subject == "清零" || subject == "重置") {
            return rejectExtraArgs("avatar gesture reset", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.ResetAvatarGestureStats)
        }
        val gesture =
            when (subject) {
                "fist", "clench", "握拳" -> HandGesture.FIST
                "gun", "aim", "手枪", "指向" -> HandGesture.GUN_AIM
                "confirm", "确认" -> HandGesture.GUN_CONFIRM
                "pinch", "捏合", "捏" -> HandGesture.PINCH
                "palm", "open", "张掌", "手掌" -> HandGesture.OPEN_PALM
                "off", "none", "关", "关闭" -> null
                else -> return DebugCommandParseResult.Rejected(
                    "不认识的 avatar gesture「$subject」（支持 status / reset / fist / gun / confirm / pinch / palm / off）",
                )
            }
        return rejectExtraArgs("avatar gesture", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetAvatarGestureInject(gesture))
    }

    /**
     * `avatar stick <0…1> [yaw°]`：伪造**摇杆读数**（不是摆位）。
     *
     * 推杆量是产品路径的输入，所以允许 0（= 松杆，触发世界平移）与 1；
     * 超出范围直接拒绝而不是夹取 —— 夹取会让"脚本写错了"表现为"在动但幅度不对"。
     *
     * @param args `stick` 之后的参数（第一项推杆量，可选第二项方位角）
     */
    private fun parseAvatarStick(args: List<String>): DebugCommandParseResult {
        val magnitudeText = args.firstOrNull()
            ?: return DebugCommandParseResult.Rejected("avatar stick 需要一个推杆量（0…1）")
        if (magnitudeText.equals("live", ignoreCase = true) || magnitudeText == "手柄") {
            return rejectExtraArgs("avatar stick live", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarStickLive)
        }
        val magnitude = magnitudeText.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("avatar stick 的推杆量不是数字：「$magnitudeText」")
        if (!magnitude.isFinite() || magnitude < 0f || magnitude > 1f) {
            return DebugCommandParseResult.Rejected("avatar stick 的推杆量必须在 0…1 之间：$magnitude")
        }
        val yawText = args.getOrNull(1)
        val yawDegrees =
            if (yawText == null) {
                null
            } else {
                val parsed = yawText.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("avatar stick 的方位不是数字（度）：「$yawText」")
                if (!parsed.isFinite()) {
                    return DebugCommandParseResult.Rejected("avatar stick 的方位不是有限数（度）：$parsed")
                }
                parsed
            }
        return rejectExtraArgs("avatar stick", args.drop(if (yawText == null) 1 else 2))
            ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarStick(magnitude, yawDegrees))
    }

    /**
     * `avatar travel <米> [yaw°]`：**调试虚拟位移**（世界反向平移，玩家不走）。
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `avatar travel <米>` | 沿头部偏航前进（0 < 米 ≤ [AVATAR_TRAVEL_MAX_M]） |
     * | `avatar travel <米> <yaw°>` | 沿指定世界方位（0 = 正前方、+90 = 右手边） |
     *
     * 距离**不做夹取**：夹取会让"脚本写错了"表现为"走了一小段但没报错"。
     * 单次上限存在的理由见 [AVATAR_TRAVEL_MAX_M]。
     *
     * @param args `travel` 之后的参数（第一项距离，可选第二项方位角）
     */
    private fun parseAvatarTravel(args: List<String>): DebugCommandParseResult {
        val distanceText = args.firstOrNull()
            ?: return DebugCommandParseResult.Rejected("avatar travel 需要一个距离（米，> 0）")
        val distanceM = distanceText.toDoubleOrNull()
            ?: return DebugCommandParseResult.Rejected("avatar travel 的距离不是数字：「$distanceText」")
        if (!distanceM.isFinite() || distanceM <= 0.0) {
            return DebugCommandParseResult.Rejected("avatar travel 的距离必须是正数（米）：$distanceM")
        }
        if (distanceM > AVATAR_TRAVEL_MAX_M) {
            return DebugCommandParseResult.Rejected(
                "avatar travel 单次最多 ${String.format(Locale.US, "%.0f", AVATAR_TRAVEL_MAX_M)}m（收到 $distanceM）：" +
                    "连发几条即可，多条之间地形流式重建会跟上",
            )
        }
        val yawText = args.getOrNull(1)
        val yawDegrees =
            if (yawText == null) {
                null
            } else {
                val parsed = yawText.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("avatar travel 的方位不是数字（度）：「$yawText」")
                if (!parsed.isFinite()) {
                    return DebugCommandParseResult.Rejected("avatar travel 的方位不是有限数（度）：$parsed")
                }
                parsed
            }
        return rejectExtraArgs("avatar travel", args.drop(if (yawText == null) 1 else 2))
            ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarTravel(distanceM, yawDegrees))
    }

    /**
     * `avatar lamp on|off` / `avatar lamp intensity <f>`：随身隐形光源。
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `avatar lamp on` / `off` | 点亮 / 熄灭（不改强度，重新点亮回到原值） |
     * | `avatar lamp intensity <f>` | 改强度（原生量纲，0…2000，超出由模型层夹取） |
     *
     * 强度只能现场扫值（平台无单位文档），所以解析层**不**替产品值做主：
     * 允许 0（关灯）与到 2000 的上界，中间任何有限数都放行。
     *
     * @param args `lamp` 之后的参数
     */
    private fun parseAvatarLamp(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("avatar lamp 需要 on / off / intensity <f>")
        return when (subject) {
            "on", "show", "true", "1", "开", "亮" ->
                rejectExtraArgs("avatar lamp on", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetAvatarLampVisible(true))
            "off", "hide", "false", "0", "关", "灭" ->
                rejectExtraArgs("avatar lamp off", args.drop(1))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetAvatarLampVisible(false))
            "intensity", "强度" -> {
                val valueText = args.getOrNull(1)
                    ?: return DebugCommandParseResult.Rejected("avatar lamp intensity 需要一个强度值")
                val value = valueText.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("avatar lamp intensity 的强度不是数字：「$valueText」")
                if (!value.isFinite() || value < 0f) {
                    return DebugCommandParseResult.Rejected("avatar lamp intensity 必须是非负有限数：$value")
                }
                rejectExtraArgs("avatar lamp intensity", args.drop(2))
                    ?: DebugCommandParseResult.Accepted(DebugCommand.SetAvatarLampIntensity(value))
            }
            else -> DebugCommandParseResult.Rejected(
                "不认识的 avatar lamp 子指令「$subject」（支持 on / off / intensity <f>）",
            )
        }
    }

    /**
     * `avatar probe hold <骨> <度>`：按指定骨 / 角度布下跨帧保持探针。
     *
     * `<骨>` 只接受 [AVATAR_PROBE_BONES] 里的口语名（手 / 头 / 脊椎 / 臂 / 腿）与 VRM 节点名：
     * 探针是调试手段，允许写错骨名会让"读数一直是 0°"伪装成"关节可写"，
     * 所以这里宁可拒得死一点（同 `avatar body` 的理由）。
     *
     * @param args `probe hold` 之后的参数（骨名，可选角度）
     */
    private fun parseAvatarProbeHold(args: List<String>): DebugCommandParseResult {
        val boneText = args.firstOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "avatar probe hold 需要骨名（${AVATAR_PROBE_BONES.keys.joinToString(" / ")} 或 VRM 节点名）",
            )
        val boneName = AVATAR_PROBE_BONES[boneText.lowercase(Locale.US)] ?: boneText
        if (!boneName.startsWith("J_Bip_")) {
            return DebugCommandParseResult.Rejected(
                "不认识的骨「$boneText」（口语名：${AVATAR_PROBE_BONES.keys.joinToString(" / ")}；" +
                    "也可以直接写 VRM 节点名，形如 J_Bip_C_Head）",
            )
        }
        val angleText = args.getOrNull(1)
        val yawDegrees =
            if (angleText == null) {
                AVATAR_PROBE_DEFAULT_DEGREES
            } else {
                val parsed = angleText.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("avatar probe hold 的角度不是数字（度）：「$angleText」")
                if (!parsed.isFinite() || parsed <= -180f || parsed >= 180f) {
                    return DebugCommandParseResult.Rejected("avatar probe hold 的角度必须在 ±180° 之间：$parsed")
                }
                parsed
            }
        return rejectExtraArgs("avatar probe hold", args.drop(if (angleText == null) 1 else 2))
            ?: DebugCommandParseResult.Accepted(DebugCommand.AvatarJointHold(boneName, yawDegrees))
    }

    /**
     * `surface relief [<倍率>|on|off|status]`：改近景视差（R1）的深度倍率。
     *
     * 为什么是这个形态：要证明"视差起了作用"，除倍率以外的一切都得逐位相同
     * （同一机位、同一种子、同一太阳相位）。编译期常量做不到 —— 改一次要重打
     * bundle + 重装，摆位跟着重跑（`BUG-0220` 那一类"读数不可比"）。
     *
     * @param args `relief` 之后的参数：无参 = `on`（倍率 1），`status` = 只读当前值
     */
    private fun parseSurfaceRelief(args: List<String>): DebugCommandParseResult {
        val text = args.firstOrNull()?.lowercase(Locale.US) ?: "on"
        if (text == "status" || text == "state") {
            return rejectExtraArgs("surface relief", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.SetTerrainReliefDepth(scale = null))
        }
        val scale =
            when (text) {
                "on", "true", "default" -> 1f
                "off", "false" -> 0f
                else -> {
                    val parsed = text.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected(
                            "surface relief 需要倍率（0–2 的数）或 on / off / status（收到「$text」）",
                        )
                    if (!parsed.isFinite() || parsed < 0f || parsed > 2f) {
                        return DebugCommandParseResult.Rejected("surface relief 的倍率必须在 0–2（收到 $parsed）")
                    }
                    parsed
                }
            }
        return rejectExtraArgs("surface relief", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetTerrainReliefDepth(scale))
    }

    /**
     * `surface texture [<权重>|on|off|status]`：改照片细节贴图（T4）的混合权重。
     *
     * 与 `surface relief` 同一动机：要证明"照片贴图本身起了作用"，除权重以外的一切都得
     * 逐位相同（同一机位、同一太阳相位）。权重 0 是基准帧（与 T4 之前同貌），
     * 权重 1 是产品值，中间值用来看"贴图是否存在过强的嫌疑"。
     *
     * @param args `texture` 之后的参数：无参 = `on`（权重 1），`status` = 只读当前值
     */
    private fun parseSurfaceTexture(args: List<String>): DebugCommandParseResult {
        val text = args.firstOrNull()?.lowercase(Locale.US) ?: "on"
        if (text == "status" || text == "state") {
            return rejectExtraArgs("surface texture", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.SetTerrainDetailTextureMix(weight = null))
        }
        val weight =
            when (text) {
                "on", "true", "default" -> 1f
                "off", "false" -> 0f
                else -> {
                    val parsed = text.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected(
                            "surface texture 需要权重（0–1 的数）或 on / off / status（收到「$text」）",
                        )
                    if (!parsed.isFinite() || parsed < 0f || parsed > 1f) {
                        return DebugCommandParseResult.Rejected("surface texture 的权重必须在 0–1（收到 $parsed）")
                    }
                    parsed
                }
            }
        return rejectExtraArgs("surface texture", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetTerrainDetailTextureMix(weight))
    }

    /**
     * `surface macro [<强度>|on|off|status]`：改照片细节贴图**宏观层**的强度（2026-11-29）。
     *
     * 为什么要独立于 `surface texture`：细节层（3 m 一格）与宏观层（≈11 m 一格）解决的是
     * 两个不同问题 —— 前者管"近处像不像土"，后者管"30 m 外有没有网格"。不分开就永远说不清
     * 是换图起的作用还是宏变化起的作用。0 = 只留细节层（与加宏观层之前逐位相同）。
     *
     * @param args `macro` 之后的参数：无参 = `on`（产品强度），`status` = 只读当前值
     */
    private fun parseSurfaceMacro(args: List<String>): DebugCommandParseResult {
        val text = args.firstOrNull()?.lowercase(Locale.US) ?: "on"
        if (text == "status" || text == "state") {
            return rejectExtraArgs("surface macro", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.SetTerrainDetailMacroStrength(strength = null))
        }
        val strength =
            when (text) {
                "on", "true", "default" -> GroundDetailTextures.MACRO_STRENGTH
                "off", "false" -> 0f
                else -> {
                    val parsed = text.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected(
                            "surface macro 需要强度（0–1 的数）或 on / off / status（收到「$text」）",
                        )
                    if (!parsed.isFinite() || parsed < 0f || parsed > 1f) {
                        return DebugCommandParseResult.Rejected("surface macro 的强度必须在 0–1（收到 $parsed）")
                    }
                    parsed
                }
            }
        return rejectExtraArgs("surface macro", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetTerrainDetailMacroStrength(strength))
    }

    /**
     * `surface lamp [<增益>|on|off|status]`：改**载具照明灯**的增益（2026-12-11）。
     *
     * 灯只照夜面近场（`ShipLamp.FALLOFF_M = 600 m` 的 1/(1+x²) 衰减），白天与高空都看不出，
     * 所以判"亮度对不对"只能在**同一机位**上扫：0 = 基准帧（与加灯之前逐位相同），
     * `on` = 产品默认值（`ShipLamp.DEFAULT_GAIN = 0.45`）。
     *
     * @param args `lamp` 之后的参数：无参 = `on`（产品增益），`status` = 只读当前值
     */
    private fun parseSurfaceLamp(args: List<String>): DebugCommandParseResult {
        val text = args.firstOrNull()?.lowercase(Locale.US) ?: "on"
        if (text == "status" || text == "state") {
            return rejectExtraArgs("surface lamp", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.SetShipLampGain(gain = null))
        }
        val gain =
            when (text) {
                "on", "true", "default" -> ShipLamp.DEFAULT_GAIN
                "off", "false" -> 0f
                else -> {
                    val parsed = text.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected(
                            "surface lamp 需要增益（0–${ShipLamp.MAX_GAIN} 的数）或 on / off / status（收到「$text」）",
                        )
                    if (!parsed.isFinite() || parsed < 0f || parsed > ShipLamp.MAX_GAIN) {
                        return DebugCommandParseResult.Rejected(
                            "surface lamp 的增益必须在 0–${ShipLamp.MAX_GAIN}（收到 $parsed）",
                        )
                    }
                    parsed
                }
            }
        return rejectExtraArgs("surface lamp", args.drop(1))
            ?: DebugCommandParseResult.Accepted(DebugCommand.SetShipLampGain(gain))
    }

    private fun parseSurfaceArgs(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
            // 单选 `surface` 保留了旧语义（= `nearstar`：贴到中心天体表面刷高度）。
            ?: return DebugCommandParseResult.Accepted(DebugCommand.PlaceAtCenterBodySurface())
        // 纯数字 = 指定离地高度（米）。放在子指令判断之前：`surface 5` 不能落到
        // "不认识的子指令"分支，否则贴星面验收只能靠产品刷回临界高度。
        val requestedAltitudeM = subject.toDoubleOrNull()
        if (requestedAltitudeM != null) {
            if (!requestedAltitudeM.isFinite() || requestedAltitudeM <= 0.0) {
                return DebugCommandParseResult.Rejected("离地高度必须是正数（米）：$subject")
            }
            return rejectExtraArgs("surface", args.drop(1))
                ?: DebugCommandParseResult.Accepted(
                    DebugCommand.PlaceAtCenterBodySurface(altitudeM = requestedAltitudeM),
                )
        }
        if (subject == "depth") return parseSurfaceDepth(args.drop(1))
        if (subject == "mm" || subject == "millimeter" || subject == "millimetre") {
            return parseSurfaceMillimeter(args.drop(1))
        }
        if (subject == "pin" || subject == "pinning") return parseSurfacePin(args.drop(1))
        if (subject == "where" || subject == "nav" || subject == "geo") {
            return rejectExtraArgs("surface where", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.SurfaceWhere)
        }
        if (subject == "attitude" || subject == "pose" || subject == "orient") {
            return parseSurfaceAttitude(args.drop(1))
        }
        if (subject == "world" || subject == "地表") return parseSurfaceWorld(args.drop(1))
        if (subject == "vehicle" || subject == "hover" || subject == "飞行器" || subject == "行星飞行器") {
            return parseSurfaceVehicle(args.drop(1))
        }
        if (subject == "relief" || subject == "parallax") return parseSurfaceRelief(args.drop(1))
        if (subject == "texture" || subject == "tex") return parseSurfaceTexture(args.drop(1))
        if (subject == "macro") return parseSurfaceMacro(args.drop(1))
        if (subject == "lamp" || subject == "ship lamp" || subject == "载具灯") return parseSurfaceLamp(args.drop(1))
        // `surface ladder`：真机编译阶梯（`ShaderCompileLadder`）。无参数。
        if (subject == "ladder" || subject == "台阶") {
            return rejectExtraArgs("surface ladder", args.drop(1))
                ?: DebugCommandParseResult.Accepted(DebugCommand.RunShaderCompileLadder)
        }
        if (subject != "gpu" && subject != "shader") {
            return DebugCommandParseResult.Rejected(
                "不认识的 surface 子指令「$subject」（支持 `surface gpu [on|off] [debug 0-${DEBUG_MODE_MAX.toInt()}] [preset near|far|gas]` / " +
                    "`surface where` / `surface attitude <航向°> <俯仰°> [翻滚°]` / " +
                    "`surface world [terrain|dome|cloud|ship|indicator|sun] [on|off]` / " +
                    "`surface relief [<倍率 0-2>|on|off]` / " +
                    "`surface texture [<权重 0-1>|on|off]` / " +
                    "`surface macro [<强度 0-1>|on|off]` / " +
                    "`surface lamp [<增益 0-1.5>|on|off]` / " +
                    "`surface depth [on|off] [distance <m>]` / `surface mm [distance <m>] [cos <c>] [angle <mrad>] [gap]` / " +
                    "`surface pin [run] [alt <m>] [cruise <m>] [frames <n>] [slots <n>]` / " +
                    "`surface ladder`）",
            )
        }
        var visible: Boolean? = null
        var debugMode: Float? = null
        var preset: String? = null
        var product: Boolean? = null
        var halo: Boolean? = null
        var index = 1
        while (index < args.size) {
            val key = args[index].lowercase(Locale.US)
            when (key) {
                "on", "show", "true", "1" -> {
                    visible = true
                    index += 1
                }
                "off", "hide", "false", "0" -> {
                    visible = false
                    index += 1
                }
                "status", "state" -> index += 1
                "product", "window", "porthole" -> {
                    val raw = args.getOrNull(index + 1)?.lowercase(Locale.US)
                    product =
                        when (raw) {
                            "on", "true", "1" -> true
                            "off", "false", "0" -> false
                            else -> {
                                return DebugCommandParseResult.Rejected(
                                    "surface gpu product 需要 on / off（收到「${args.getOrNull(index + 1)}」）",
                                )
                            }
                        }
                    index += 2
                }
                "halo", "limb", "glow" -> {
                    val raw = args.getOrNull(index + 1)?.lowercase(Locale.US)
                    halo =
                        when (raw) {
                            "on", "true", "1" -> true
                            "off", "false", "0" -> false
                            else -> {
                                return DebugCommandParseResult.Rejected(
                                    "surface gpu halo 需要 on / off（收到「${args.getOrNull(index + 1)}」）",
                                )
                            }
                        }
                    index += 2
                }
                "debug", "mode" -> {                    val raw = args.getOrNull(index + 1)
                    val value = raw?.toFloatOrNull()
                    if (value == null || value < 0f || value > DEBUG_MODE_MAX) {
                        return DebugCommandParseResult.Rejected(
                            "surface gpu debug 需要 0–${DEBUG_MODE_MAX.toInt()} 的数（收到「$raw」）",
                        )
                    }
                    debugMode = value
                    index += 2
                }
                "preset" -> {
                    val raw = args.getOrNull(index + 1)
                    val parsed = raw?.let { PlanetSurfaceGpuProbe.Preset.parse(it) }
                    if (parsed == null) {
                        return DebugCommandParseResult.Rejected(
                            "surface gpu preset 需要 near / far / gas（收到「$raw」）",
                        )
                    }
                    preset = parsed.commandName
                    index += 2
                }
                else -> return DebugCommandParseResult.Rejected(
                    "surface gpu 只接受 on / off / product on|off / halo on|off / debug 0-${DEBUG_MODE_MAX.toInt()} / " +
                        "preset near|far|gas（收到「${args[index]}」）",
                )
            }
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.TunePlanetSurfaceProbe(
                visible = visible,
                debugMode = debugMode,
                preset = preset,
                product = product,
                halo = halo,
            ),
        )
    }

    /**
     * `surface depth [on|off]` / `surface depth <米> [behind] [room]` / `surface depth distance <米> [behind] [room]`：
     * V3 深度精度图卡。
     *
     * 无参数 = 一行状态。距离是**被验的变量**，换距离必须重建（距离烘在顶点里），
     * 所以这条指令天然是"发一次、拍一张"。
     *
     * `behind` 把蓝块退到红块**后面**，是深度测试本身的对照：正常摆法下"格心蓝"分不清
     * "分辨得出"与"深度测试没在跑"，加了 `behind` 就只有前者会变红。
     * 后退量取距离的 10%（不是列间隔），否则会被深度量化掉（见 `BEHIND_OFFSET_SHARE`）。
     *
     * `room` 只把图卡挂在房间容器上、不迁进宇宙世界：同一个图卡在两条渲染路径上的读数
     * 不同，就能判定"深度测试是在 Portal 那条路径上失效还是根本没开"。
     *
     * @param args `depth` 之后的参数
     */
    private fun parseSurfaceDepth(args: List<String>): DebugCommandParseResult {
        val tokens = args.map { it.lowercase(Locale.US) }
        val behind = tokens.any { it == "behind" || it == "back" }
        val room = tokens.any { it == "room" || it == "content" }
        // `sep <米>`：覆盖三格的间隔（0 = 完全共面）。要整体摘掉两个 token 再解析其余部分
        val sepIndex = tokens.indexOfFirst { it == "sep" || it == "separation" }
        val separation: Float? =
            if (sepIndex >= 0) {
                val raw = args.getOrNull(sepIndex + 1)
                    ?: return DebugCommandParseResult.Rejected("surface depth sep 后面必须跟一个米数（0 = 完全共面）")
                val parsed = raw.toFloatOrNull()
                if (parsed == null || parsed < 0f) {
                    return DebugCommandParseResult.Rejected("surface depth sep 必须是非负米数（收到「$raw」）")
                }
                parsed
            } else {
                null
            }
        val skipped = buildSet {
            if (sepIndex >= 0) {
                add(sepIndex)
                add(sepIndex + 1)
            }
        }
        val rest = args.filterIndexed { index, _ ->
            val token = tokens[index]
            index !in skipped &&
                token != "behind" && token != "back" && token != "room" && token != "content"
        }
        val first = rest.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(
                DebugCommand.ShowDepthPrecisionChart(
                    null,
                    nearBehind = behind,
                    hostInRoom = room,
                    separationM = separation,
                ),
            )
        when (first) {
            "on", "show", "true", "1" ->
                return DebugCommandParseResult.Accepted(
                    DebugCommand.ShowDepthPrecisionChart(
                        true,
                        nearBehind = behind,
                        hostInRoom = room,
                        separationM = separation,
                    ),
                )
            "off", "hide", "false", "0" ->
                return DebugCommandParseResult.Accepted(DebugCommand.ShowDepthPrecisionChart(false))
            "status", "state" ->
                return DebugCommandParseResult.Accepted(
                    DebugCommand.ShowDepthPrecisionChart(
                        null,
                        nearBehind = behind,
                        hostInRoom = room,
                        separationM = separation,
                    ),
                )
        }
        // `distance <米>` 与裸 `<米>` 两种写法：前者可读，后者便于脚本里直接换距离
        val rawDistance =
            when (first) {
                "distance", "dist", "d" -> {
                    if (rest.size > 2) {
                        return DebugCommandParseResult.Rejected(
                            "surface depth distance 只接一个距离（收到 ${rest.size - 1} 个）",
                        )
                    }
                    rest.getOrNull(1)
                }
                else -> {
                    if (rest.size > 1) {
                        return DebugCommandParseResult.Rejected(
                            "surface depth 只接受 on / off / 距离（米）/ behind / room / sep <米>" +
                                "（收到「${rest.joinToString(" ")}」）",
                        )
                    }
                    first
                }
            }
        val distance = rawDistance?.toFloatOrNull()
        if (distance == null || distance <= 0f) {
            return DebugCommandParseResult.Rejected("surface depth 的距离必须是正的米数（收到「$rawDistance」）")
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.ShowDepthPrecisionChart(
                visible = true,
                distanceM = distance,
                nearBehind = behind,
                hostInRoom = room,
                separationM = separation,
            ),
        )
    }

    /**
     * `surface mm [distance <米>] [cos <余弦>] [angle <毫弧度>] [gap]`：毫米档读数。
     *
     * ## 为什么不读当前场景状态
     *
     * 读数要能**两次下发之间可比**（截图 A/B 的纪律）：眼位在真机上一直在动、在模拟器里
     * 恒为 0（KB C58），把它混进输入会让"同一个问题"在两次读数里给出不同数字。
     * 三个输入不给时按"档半径 30 m / 正对 / 1 mrad"取值，回执里会写出实际用了哪一组。
     *
     * ## 子指令
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `surface mm` / `surface mm status` | 打整段读数（档半径 / 量子 / 余量 / 让位 / 可见特征） |
     * | `surface mm distance <米>` | 把考察距离从 30 m 改成别处（判"这一档还够不够 1 mm"） |
     * | `surface mm cos <余弦>` | 给入射余弦（掠射时让位要放大） |
     * | `surface mm angle <毫弧度>` | 给一个像素的张角（判"多细的起伏还有 1 px"） |
     * | `surface mm used <毫米>` | 给某个薄壳**实际用的**法线让位，回执末尾追加合规判定（M3） |
     * | `surface mm gap` | 只回薄壳落位，以及"这一层该不该画"（超 50 mm / 1 km 时拒绝） |
     *
     * 裸数字按距离处理（与 `surface depth <米>` 的写法一致），便于脚本里直接换距离。
     *
     * @param args `mm` 之后的参数
     */
    private fun parseSurfaceMillimeter(args: List<String>): DebugCommandParseResult {
        var distanceM: Double? = null
        var incidenceCosine: Double? = null
        var angularTexelRad: Double? = null
        var usedNormalOffsetMm: Double? = null
        var placementOnly = false
        var index = 0
        while (index < args.size) {
            val token = args[index].lowercase(Locale.US)
            when (token) {
                "status", "state" -> index += 1
                "gap", "placement", "shell" -> {
                    placementOnly = true
                    index += 1
                }
                "used", "actual" -> {
                    if (usedNormalOffsetMm != null) {
                        return DebugCommandParseResult.Rejected("surface mm 的 used 给定了两次")
                    }
                    val raw = args.getOrNull(index + 1)
                    val parsed = raw?.toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed < 0.0) {
                        return DebugCommandParseResult.Rejected(
                            "surface mm used 需要非负的毫米数（薄壳实际用的法线让位，收到「$raw」）",
                        )
                    }
                    usedNormalOffsetMm = parsed
                    index += 2
                }
                "distance", "dist", "d" -> {
                    if (distanceM != null) {
                        return DebugCommandParseResult.Rejected("surface mm 的距离给定了两次")
                    }
                    val raw = args.getOrNull(index + 1)
                    val parsed = raw?.toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                        return DebugCommandParseResult.Rejected("surface mm distance 需要正的米数（收到「$raw」）")
                    }
                    distanceM = parsed
                    index += 2
                }
                "cos", "cosine" -> {
                    if (incidenceCosine != null) {
                        return DebugCommandParseResult.Rejected("surface mm 的 cos 给定了两次")
                    }
                    val raw = args.getOrNull(index + 1)
                    val parsed = raw?.toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0 || parsed > 1.0) {
                        return DebugCommandParseResult.Rejected("surface mm cos 需要 (0, 1] 的数（收到「$raw」）")
                    }
                    incidenceCosine = parsed
                    index += 2
                }
                "angle", "texel" -> {
                    if (angularTexelRad != null) {
                        return DebugCommandParseResult.Rejected("surface mm 的 angle 给定了两次")
                    }
                    val raw = args.getOrNull(index + 1)
                    val parsed = raw?.toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                        return DebugCommandParseResult.Rejected(
                            "surface mm angle 需要正的毫弧度（1 mrad ≈ 产品窗一个像素，收到「$raw」）",
                        )
                    }
                    angularTexelRad = parsed / 1_000.0
                    index += 2
                }
                else -> {
                    val parsed = token.toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                        return DebugCommandParseResult.Rejected(
                            "不认识的 surface mm 参数「${args[index]}」" +
                                "（支持 distance <米> / cos <余弦> / angle <毫弧度> / used <毫米> / gap / status）",
                        )
                    }
                    if (distanceM != null) {
                        return DebugCommandParseResult.Rejected("surface mm 只接一个距离（收到「${args[index]}」）")
                    }
                    distanceM = parsed
                    index += 1
                }
            }
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.ShowMillimeterTier(
                distanceM = distanceM,
                incidenceCosine = incidenceCosine,
                angularTexelRad = angularTexelRad,
                usedNormalOffsetMm = usedNormalOffsetMm,
                placementOnly = placementOnly,
            ),
        )
    }

    /**
     * `surface pin [run] [alt <米>] [cruise <米>] [frames <n>] [slots <n>]`：T3 流式调度的设备侧探针。
     *
     * ## 为什么是"起一次 + 读回执"两条指令
     *
     * 装配槽位要建 9 份 625 顶点网格（模拟器上约 0.5 s/份），跑三段还要一百多帧；
     * 同步等这条 HTTP 请求会把调试通道拖到超时。所以 `run` 只**启动**，
     * 结果留在探针里，再发一次不带 `run` 的 `surface pin` 读整段回执。
     *
     * ## 子指令
     *
     * | 写法 | 含义 |
     * | --- | --- |
     * | `surface pin` | 打最近一次回执（没跑过会说明怎么起） |
     * | `surface pin run` | 起一次（异步），按默认 9 m / 305 m 各 90 帧、9 槽位 |
     * | `surface pin alt <米>` | 悬停段高度（判"贴地那个高度常驻有几块"） |
     * | `surface pin cruise <米>` | 巡航段高度（判"离地远了常驻归零"） |
     * | `surface pin frames <n>` | 每段帧数（帧越多 LRU 跑得越久） |
     * | `surface pin slots <n>` | 槽位数（小于块数时能读出"丢="的槽位裁剪） |
     *
     * @param args `pin` 之后的参数
     */
    private fun parseSurfacePin(args: List<String>): DebugCommandParseResult {
        var run = false
        var hoverAltitudeM: Double? = null
        var cruiseAltitudeM: Double? = null
        var framesPerPhase: Int? = null
        var slotCapacity: Int? = null
        var index = 0
        while (index < args.size) {
            when (val token = args[index].lowercase(Locale.US)) {
                "run", "start", "go" -> {
                    run = true
                    index += 1
                }
                "status", "state" -> index += 1
                "alt", "hover", "altitude" -> {
                    if (hoverAltitudeM != null) {
                        return DebugCommandParseResult.Rejected("surface pin 的悬停高度给定了两次")
                    }
                    val raw = args.getOrNull(index + 1)
                    val parsed = raw?.toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                        return DebugCommandParseResult.Rejected(
                            "surface pin alt 需要正的米数（悬停高度，收到「$raw」）",
                        )
                    }
                    hoverAltitudeM = parsed
                    index += 2
                }
                "cruise", "far" -> {
                    if (cruiseAltitudeM != null) {
                        return DebugCommandParseResult.Rejected("surface pin 的巡航高度给定了两次")
                    }
                    val raw = args.getOrNull(index + 1)
                    val parsed = raw?.toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                        return DebugCommandParseResult.Rejected(
                            "surface pin cruise 需要正的米数（巡航高度，收到「$raw」）",
                        )
                    }
                    cruiseAltitudeM = parsed
                    index += 2
                }
                "frames", "frame" -> {
                    if (framesPerPhase != null) {
                        return DebugCommandParseResult.Rejected("surface pin 的帧数给定了两次")
                    }
                    val raw = args.getOrNull(index + 1)
                    val parsed = raw?.toIntOrNull()
                    if (parsed == null || parsed <= 0) {
                        return DebugCommandParseResult.Rejected(
                            "surface pin frames 需要正整数（收到「$raw」）",
                        )
                    }
                    framesPerPhase = parsed
                    index += 2
                }
                "slots", "capacity" -> {
                    if (slotCapacity != null) {
                        return DebugCommandParseResult.Rejected("surface pin 的槽位数给定了两次")
                    }
                    val raw = args.getOrNull(index + 1)
                    val parsed = raw?.toIntOrNull()
                    if (parsed == null || parsed <= 0) {
                        return DebugCommandParseResult.Rejected(
                            "surface pin slots 需要正整数（收到「$raw」）",
                        )
                    }
                    slotCapacity = parsed
                    index += 2
                }
                else -> return DebugCommandParseResult.Rejected(
                    "不认识的 surface pin 参数「${args[index]}」" +
                        "（支持 run / alt <米> / cruise <米> / frames <n> / slots <n>）",
                )
            }
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.ShowTerrainPinning(
                run = run,
                hoverAltitudeM = hoverAltitudeM,
                cruiseAltitudeM = cruiseAltitudeM,
                framesPerPhase = framesPerPhase,
                slotCapacity = slotCapacity,
            ),
        )
    }

    /**
     * `surface attitude <航向°> <俯仰°> [翻滚°]`：解算并执行天体表面姿态。
     *
     * 角度**不在这里取模 / 钳位**，只校验"是有限数、在物理可解释范围内"：
     * - 航向：任意有限数（执行端按 360° 取模，`-90` = `270`）；
     * - 俯仰：`-90…90`（超过 90 已越过天顶，航向翻转，读数不再是同一种含义）；
     * - 翻滚：`-180…180`。
     *
     * 越界直接拒而不是悄悄钳制：钳制会让人以为"指令生效了但画面没变"。
     *
     * @param args `attitude` 之后的参数
     */
    private fun parseSurfaceAttitude(args: List<String>): DebugCommandParseResult {
        if (args.size < 2 || args.size > 3) {
            return DebugCommandParseResult.Rejected(
                "surface attitude 需要 2–3 个角度（度）：航向 俯仰 [翻滚]，例如 `surface attitude 90 0`",
            )
        }
        val angles =
            args.map { text ->
                text.toDoubleOrNull()?.takeIf { it.isFinite() }
                    ?: return DebugCommandParseResult.Rejected("角度必须是数字（当前「$text」）")
            }
        val heading = angles[0]
        val pitch = angles[1]
        val roll = angles.getOrElse(2) { 0.0 }
        if (pitch < -90.0 || pitch > 90.0) {
            return DebugCommandParseResult.Rejected("俯仰必须在 −90…90 度之间（当前 $pitch）")
        }
        if (roll < -180.0 || roll > 180.0) {
            return DebugCommandParseResult.Rejected("翻滚必须在 −180…180 度之间（当前 $roll）")
        }
        return DebugCommandParseResult.Accepted(
            DebugCommand.SurfaceAttitudeCommand(
                headingDegrees = heading,
                pitchDegrees = pitch,
                rollDegrees = roll,
            ),
        )
    }

    /**
     * `galaxy disk [blend <add|opaque|alpha>] [debug <0-10>]`：底盘着色器的运行期体检。
     *
     * 两个开关可以单给也可以一起给；都不给时只回提示（没有状态可打：混合方式
     * 平台侧读不回来）。
     *
     * @param args `disk` 之后的参数
     */
    private fun parseGalaxyDiskShader(args: List<String>): DebugCommandParseResult {
        if (args.isEmpty()) {
            return DebugCommandParseResult.Rejected(
                "galaxy disk 需要参数：`galaxy disk blend add|opaque|alpha` 或 `galaxy disk debug 0-10`",
            )
        }
        var blend: String? = null
        var debugMode: Float? = null
        var index = 0
        while (index < args.size) {
            when (val key = args[index].lowercase(Locale.US)) {
                "blend" -> {
                    val value = args.getOrNull(index + 1)?.lowercase(Locale.US)
                        ?: return DebugCommandParseResult.Rejected("galaxy disk blend 需要一个模式（add / opaque / alpha）")
                    if (value != "add" && value != "opaque" && value != "alpha" && value != "transparent") {
                        return DebugCommandParseResult.Rejected("不认识的混合模式「$value」（add / opaque / alpha）")
                    }
                    blend = value
                    index += 2
                }
                "debug" -> {
                    val value = args.getOrNull(index + 1)?.toFloatOrNull()
                        ?: return DebugCommandParseResult.Rejected("galaxy disk debug 需要一个 0–10 的数")
                    debugMode = value
                    index += 2
                }
                else -> return DebugCommandParseResult.Rejected("galaxy disk 不认识的参数「$key」（blend / debug）")
            }
        }
        return DebugCommandParseResult.Accepted(DebugCommand.TuneGalaxyDiskShader(blend, debugMode))
    }

    /**
     * `galaxy chart [on|off]` / `galaxy chart <距离…>`：距离测试图（P0 探针）。
     *
     * 无参数 = 一行状态。带数字 = 按这套距离**重建**（验远平面的拐点时改距离表即可，
     * 不必改代码重装）。建一次要一次 `createWithMeshModel`（实测 29 ms），
     * 所以显隐与重建是两件事：`on` 建好之后就只是显示。
     *
     * @param args `chart` 之后的参数（一个 on / off，或 1–6 个距离米数）
     */
    private fun parseGalaxyDistanceChart(args: List<String>): DebugCommandParseResult {
        val first = args.firstOrNull()?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Accepted(DebugCommand.ShowGalaxyDistanceChart(null))
        val distances = args.mapNotNull { it.toFloatOrNull() }
        if (distances.size == args.size) {
            if (distances.any { it <= 0f }) {
                return DebugCommandParseResult.Rejected("galaxy chart 的距离必须为正（米）")
            }
            return DebugCommandParseResult.Accepted(
                DebugCommand.ShowGalaxyDistanceChart(visible = true, distancesM = distances),
            )
        }
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected("galaxy chart 只接受一个 on / off，或一串距离（米）")
        }
        return when (first) {
            "on", "show", "true", "1" ->
                DebugCommandParseResult.Accepted(DebugCommand.ShowGalaxyDistanceChart(true))
            "off", "hide", "false", "0" ->
                DebugCommandParseResult.Accepted(DebugCommand.ShowGalaxyDistanceChart(false))
            else -> DebugCommandParseResult.Rejected("galaxy chart 只接受 on / off 或距离表（收到「$first」）")
        }
    }

    /**
     * `galaxy approach [星系id] [倍率]` / `galaxy approach off`：逼近演示。
     *
     * 星系 id 里可能有 `:`（`galaxy:xxx`），而参数按空格切，所以 id 不含空格即可；
     * 只给一个数字时按倍率解释（`galaxy approach 0.5` = 放慢一倍、目标用当前锁定的）。
     *
     * @param args `approach` 之后的参数
     */
    /**
     * `galaxy sky [星系id]`：只烘一次内部天图，返回耗时与锚点读数。
     *
     * @param args `sky` 之后的参数（最多一个 id）
     */
    private fun parseGalaxySky(args: List<String>): DebugCommandParseResult {
        if (args.size > 1) return DebugCommandParseResult.Rejected("galaxy sky 最多一个参数：星系id")
        return DebugCommandParseResult.Accepted(DebugCommand.BakeGalaxySky(args.firstOrNull()))
    }

    /**
     * `sky follow status`：只读地打一行天球跟随状态。
     *
     * 为什么单独一个动词而不是挂在 `galaxy` 下面：跟随的对象是**天球**，
     * 已经与"给某个星系烘一张图"是两件事；将来还会有 `sky follow reset` 这类动作。
     *
     * @param args `sky` 之后的参数，目前只接受 `follow status`
     */
    private fun parseSky(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        if (subject == "cloud") {
            // `sky cloud <on|off>`：云穹顶 A/B 取证（见 `SetCloudDomeVisible` 的理由）
            val value = args.getOrNull(1)?.lowercase(Locale.US) ?: "status"
            if (args.size > 2) return DebugCommandParseResult.Rejected("sky cloud 只接一个 on|off")
            return when (value) {
                "on" -> DebugCommandParseResult.Accepted(DebugCommand.SetCloudDomeVisible(true))
                "off" -> DebugCommandParseResult.Accepted(DebugCommand.SetCloudDomeVisible(false))
                else -> DebugCommandParseResult.Rejected("sky cloud 只接 on / off")
            }
        }
        if (subject == "puffs") {
            // `sky puffs <on|off>`：云团粒子层的单独 A/B（与 `sky cloud` 分开的理由见 DebugCommand）
            val value = args.getOrNull(1)?.lowercase(Locale.US) ?: "status"
            if (args.size > 2) return DebugCommandParseResult.Rejected("sky puffs 只接一个 on|off")
            return when (value) {
                "on" -> DebugCommandParseResult.Accepted(DebugCommand.SetCloudPuffsVisible(true))
                "off" -> DebugCommandParseResult.Accepted(DebugCommand.SetCloudPuffsVisible(false))
                else -> DebugCommandParseResult.Rejected("sky puffs 只接 on / off")
            }
        }
        if (subject == "air") {
            // `sky air <on|off>`：空气透视层的单独 A/B（恒等性判据见 `SetAirDomeVisible`）
            val value = args.getOrNull(1)?.lowercase(Locale.US) ?: "status"
            if (args.size > 2) return DebugCommandParseResult.Rejected("sky air 只接一个 on|off")
            return when (value) {
                "on" -> DebugCommandParseResult.Accepted(DebugCommand.SetAirDomeVisible(true))
                "off" -> DebugCommandParseResult.Accepted(DebugCommand.SetAirDomeVisible(false))
                else -> DebugCommandParseResult.Rejected("sky air 只接 on / off")
            }
        }
        if (subject == "procedural") {
            if (args.size > 1) return DebugCommandParseResult.Rejected("sky procedural 不接受参数")
            return DebugCommandParseResult.Accepted(DebugCommand.ApplyProceduralSkyProbe)
        }
        if (subject == "fail") {
            // `sky fail [星系id]`：把天图判成烘不出来，验"失败就改黑底"这条支路
            if (args.size > 2) return DebugCommandParseResult.Rejected("sky fail 最多一个参数：星系id")
            return DebugCommandParseResult.Accepted(DebugCommand.SkyBakeFail(args.getOrNull(1)))
        }
        if (subject != "follow") {
            return DebugCommandParseResult.Rejected(
                "不认识的 sky 子指令「${subject ?: ""}」（支持 `sky follow status` / `sky procedural` / `sky fail`）",
            )
        }
        val rest = args.drop(1)
        if (rest.size == 1 && rest[0].lowercase(Locale.US) == "status") {
            return DebugCommandParseResult.Accepted(DebugCommand.ShowSkyFollowStatus)
        }
        return DebugCommandParseResult.Rejected("sky follow 目前只支持 `status`")
    }

    /**
     * `shear curtain <normal|flip>`：把红移 / 蓝移水幕相对航向翻 180°。
     *
     * ## 为什么是"shear curtain"而不是单独一个动词
     *
     * `shear` 是疾驰档（[com.spacetraveler.warp.WarpShearVision]）的调试面，
     * 水幕只是它下面的一个部件。将来 `shear status` / `shear lens` 这类读数也挂这里，
     * 不必每加一项就占一个顶级动词。
     *
     * 只认两个字面值：这里没有数值可调，"翻不翻"是二值，多一个别名就多一条没验证的路径。
     *
     * @param args `shear` 之后的参数
     */
    private fun parseShear(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        if (subject == "tier") {
            val name = args.getOrNull(1)?.lowercase(Locale.US)
                ?: return DebugCommandParseResult.Rejected("shear tier 需要档位名，或用 auto 恢复")
            if (args.size > 2) {
                return DebugCommandParseResult.Rejected("shear tier 只接受一个参数（多了 ${args.size - 2} 个）")
            }
            if (name == "auto" || name == "off" || name == "real") {
                return DebugCommandParseResult.Accepted(DebugCommand.SetShearCurtainTier(null))
            }
            val tier =
                resolveTierName(name)
                    ?: return DebugCommandParseResult.Rejected("不认识的档位「$name」（或写 auto）")
            return DebugCommandParseResult.Accepted(DebugCommand.SetShearCurtainTier(tier))
        }
        if (subject != "curtain") {
            return DebugCommandParseResult.Rejected(
                "不认识的 shear 子指令「${subject ?: ""}」" +
                    "（支持 `shear curtain normal|flip` / `shear tier <档位名|auto>`）",
            )
        }
        val mode = args.getOrNull(1)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected("shear curtain 需要 normal 或 flip")
        if (args.size > 2) {
            return DebugCommandParseResult.Rejected("shear curtain 只接受一个参数（多了 ${args.size - 2} 个）")
        }
        return when (mode) {
            "normal", "auto", "off" -> DebugCommandParseResult.Accepted(DebugCommand.SetShearCurtainFlip(false))
            "flip", "reverse", "on" -> DebugCommandParseResult.Accepted(DebugCommand.SetShearCurtainFlip(true))
            else -> DebugCommandParseResult.Rejected("shear curtain 只接受 normal / flip（收到「$mode」）")
        }
    }

    private fun parseGalaxyApproach(args: List<String>): DebugCommandParseResult {        val first = args.firstOrNull()?.lowercase(Locale.US)
        if (first == "off" || first == "stop" || first == "clear") {
            if (args.size > 1) return DebugCommandParseResult.Rejected("galaxy approach off 不接受参数")
            return DebugCommandParseResult.Accepted(DebugCommand.StopGalaxyApproachDemo)
        }
        if (args.size > 2) return DebugCommandParseResult.Rejected("galaxy approach 最多两个参数：星系id、倍率")
        var galaxyId: String? = null
        var speed = 1.0
        for (argument in args) {
            val parsedSpeed = argument.toDoubleOrNull()
            if (parsedSpeed != null) {
                if (parsedSpeed < 0.1 || parsedSpeed > 4.0) {
                    return DebugCommandParseResult.Rejected("倍率要在 0.1–4.0 之间（收到「$argument」）")
                }
                speed = parsedSpeed
            } else {
                galaxyId = argument
            }
        }
        return DebugCommandParseResult.Accepted(DebugCommand.PlayGalaxyApproachDemo(galaxyId, speed))
    }

    /**
     * `galaxy boundary [status|cross]`：盘外边界（需求 1b 的产品触发条件）。
     *
     * - `status`（缺省）：一行读数（是否跟踪 / 原始半径 / 边界 / 已飞里程）
     * - `cross`：立即按"飞出盘外"的规则清层级 —— 真的飞出去要几小时，取证不能等
     *
     * @param args `boundary` 之后的参数（最多一个）
     */
    private fun parseGalaxyBoundary(args: List<String>): DebugCommandParseResult {
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected("galaxy boundary 最多一个参数：status / cross")
        }
        val action = args.firstOrNull()?.lowercase(Locale.US) ?: "status"
        return when (action) {
            "status" -> DebugCommandParseResult.Accepted(DebugCommand.ShowGalaxyBoundaryStatus)
            "cross" -> DebugCommandParseResult.Accepted(DebugCommand.CrossGalaxyBoundary)
            else -> DebugCommandParseResult.Rejected(
                "galaxy boundary 只认 status / cross（收到「$action」）",
            )
        }
    }

    /**
     * `galaxy leave [星系id] [倍率] [hold <秒>]` / `galaxy leave off`：星系离别演示（需求 1b）。
     *
     * ## 星系 id 里有空格怎么办
     *
     * 星系 id 是形如 `galaxy:Milky Way` 的字符串（**带空格**），而指令按空格切词。
     * 所以这里把"不是数字的那些词"重新拼回一个 id：`galaxy leave Milky Way 0.5`
     * 等价于 `galaxy leave galaxy:Milky Way 0.5`（缺 `galaxy:` 前缀时补上）。
     * 逼近指令没有做这件事（它只接受单 token id）—— 那条路径的 id 通常来自
     * 锁定目标，不需要手打。
     *
     * @param args `leave` 之后的参数
     */
    private fun parseGalaxyDeparture(args: List<String>): DebugCommandParseResult {
        val first = args.firstOrNull()?.lowercase(Locale.US)
        if (first == "off" || first == "stop" || first == "clear") {
            if (args.size > 1) return DebugCommandParseResult.Rejected("galaxy leave off 不接受参数")
            return DebugCommandParseResult.Accepted(DebugCommand.StopGalaxyDepartureDemo)
        }
        var speed = 1.0
        var holdSeconds: Double? = null
        val idWords = mutableListOf<String>()
        val tokens = ArrayDeque(args)
        while (tokens.isNotEmpty()) {
            val argument = tokens.removeFirst()
            if (argument.lowercase(Locale.US) == "hold") {
                val next = tokens.firstOrNull()
                    ?: return DebugCommandParseResult.Rejected("`galaxy leave … hold` 后面要跟秒数（0–5）")
                val seconds = next.toDoubleOrNull()
                    ?: return DebugCommandParseResult.Rejected("hold 的秒数必须是数字（收到「$next」）")
                if (seconds < 0.0 || seconds > 5.0) {
                    return DebugCommandParseResult.Rejected("hold 的秒数要在 0–5 之间（收到「$next」）")
                }
                holdSeconds = seconds
                tokens.removeFirst()
                continue
            }
            val parsedSpeed = argument.toDoubleOrNull()
            if (parsedSpeed != null) {
                if (parsedSpeed < 0.1 || parsedSpeed > 4.0) {
                    return DebugCommandParseResult.Rejected("倍率要在 0.1–4.0 之间（收到「$argument」）")
                }
                speed = parsedSpeed
            } else {
                idWords += argument
            }
        }
        if (idWords.isEmpty()) {
            // 不带 id = 用当前所在星系（最常用：它就是"刚离开的那一颗"）
            return DebugCommandParseResult.Accepted(
                DebugCommand.PlayGalaxyDepartureDemo(null, speed, holdSeconds),
            )
        }
        val joined = idWords.joinToString(" ")
        val galaxyId = if (joined.contains(':')) joined else "galaxy:$joined"
        return DebugCommandParseResult.Accepted(
            DebugCommand.PlayGalaxyDepartureDemo(galaxyId, speed, holdSeconds),
        )
    }

    /**
     * `walk <米>`：舱内观察位沿当前视线水平前移（**调试用**）。
     *
     * 模拟器头位挪不动（KB C34），而出舱圆盖要求「站到盖子上」（距离 ≤ 0.45 m）。
     * 这里只改观察位，圆盖距离与弹窗仍然走产品判定；`walk 0` 复位。
     *
     * @param args 子指令之后的参数（恰好一个距离）
     */
    private fun parseCabinWalk(args: List<String>): DebugCommandParseResult {
        if (args.size != 1) {
            return DebugCommandParseResult.Rejected(
                "walk 需要一个距离（米），例如 `walk 1.2` 前移到出舱盖上；`walk 0` 复位",
            )
        }
        val forwardM = args[0].toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("walk 的距离必须是数字（当前「${args[0]}」）")
        if (!forwardM.isFinite()) {
            return DebugCommandParseResult.Rejected("walk 的距离必须是有限数")
        }
        return DebugCommandParseResult.Accepted(DebugCommand.CabinWalk(forwardM))
    }

    /**
     * `cabin hand ...`：舱内**调试手**（只在舱内 Stage 生效，模拟器取证用）。
     *
     * 语法：
     * - `cabin hand <x> <y> <z> [偏航°] [俯仰°] [滚转°] [fist|open]`
     * - `cabin hand off`
     *
     * 三个位置参数是**米**（Stage 坐标），三个角度是**度**。省略角度 = 0；
     * 省略手势 = 握拳（模拟器上最常见的取证目标就是"握拳抓住"）。
     *
     * 为什么要有：模拟器不派发手部关节（KB C37），而"抓住之后跟手腕转"
     * 需要一只位置与腕姿态都可控的手；它只替换输入，去抖 / 分类 / 抓握状态机仍走产品路径。
     *
     * @param args `hand` 之后的参数
     */
    private fun parseCabin(args: List<String>): DebugCommandParseResult {
        val sub = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "cabin 需要子指令：hand <x> <y> <z> [偏航] [俯仰] [滚转] [fist|open] / hand off",
            )
        if (sub != "hand" && sub != "手") {
            return DebugCommandParseResult.Rejected("不认识的 cabin 子指令「$sub」（支持 hand ...）")
        }
        val rest = args.drop(1)
        if (rest.isEmpty()) {
            return DebugCommandParseResult.Rejected(
                "cabin hand 需要掌心位置（米），例如 `cabin hand 0.4 1.1 -0.6 30 0 0 fist`；" +
                    "或 `cabin hand off` 关闭",
            )
        }
        val first = rest[0].lowercase(Locale.US)
        if (first == "off" || first == "clear" || first == "none") {
            if (rest.size > 1) return DebugCommandParseResult.Rejected("cabin hand off 不接受参数")
            return DebugCommandParseResult.Accepted(DebugCommand.ClearCabinHandProbe)
        }
        if (rest.size < 3) {
            return DebugCommandParseResult.Rejected("cabin hand 需要三个坐标（米）：x y z")
        }
        val x = rest[0].toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("cabin hand 的 x 必须是数字（当前「${rest[0]}」）")
        val y = rest[1].toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("cabin hand 的 y 必须是数字（当前「${rest[1]}」）")
        val z = rest[2].toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("cabin hand 的 z 必须是数字（当前「${rest[2]}」）")
        // 手势词允许出现在角度之后；把它先摘出来，剩下的按角度解析
        val gestureWord = rest.drop(3).firstOrNull { it.lowercase(Locale.US) in HAND_PROBE_GESTURES }
        val angleWords = rest.drop(3).filter { it != gestureWord }
        if (angleWords.size > 3) {
            return DebugCommandParseResult.Rejected("cabin hand 最多三个角度（偏航 / 俯仰 / 滚转）")
        }
        val degrees =
            angleWords.map { word ->
                word.toFloatOrNull()
                    ?: return DebugCommandParseResult.Rejected("cabin hand 的角度必须是数字（当前「$word」）")
            }
        val values = listOf(x, y, z) + degrees
        if (values.any { !it.isFinite() }) {
            return DebugCommandParseResult.Rejected("cabin hand 的位置与角度都必须是有限数")
        }
        val fist =
            when (gestureWord?.lowercase(Locale.US)) {
                null -> true
                "fist", "握拳" -> true
                else -> false
            }
        // 捏合是第三种手形：它既不是握拳也不是张开，必须单列一个标志，
        // 否则"捏起铃铛"在模拟器上永远造不出来（分类器只会看到 FIST / OPEN_PALM）。
        val pinch = gestureWord?.lowercase(Locale.US)?.let { it == "pinch" || it == "捏合" || it == "捏" } == true
        // 掌心朝上 = 张开手 + 几何镜像（合成手默认是"掌心朝下"的一面，见 `CompanionHand.kt`）
        val palmUp = gestureWord?.lowercase(Locale.US)?.let { it == "palmup" || it == "掌心向上" || it == "掌上" } == true
        // 指向（握拳伸出食指）：蜂鸟"绕食指飞"的取证手形
        val point = gestureWord?.lowercase(Locale.US)?.let { it == "point" || it == "指向" || it == "食指" } == true
        return DebugCommandParseResult.Accepted(
            DebugCommand.SetCabinHandProbe(
                xM = x,
                yM = y,
                zM = z,
                yawDegrees = degrees.getOrElse(0) { 0f },
                pitchDegrees = degrees.getOrElse(1) { 0f },
                rollDegrees = degrees.getOrElse(2) { 0f },
                fist = fist,
                pinch = pinch,
                palmUp = palmUp,
                point = point,
            ),
        )
    }

    /**
     * `hud ray <方位°> <仰角°>` / `hud ray off`：注入一条假的手柄射线（**调试用**）。
     * 只在模拟器上有意义（真机的手柄本来就能动，KB C37）：它验的是"指向 → 命中 → 展开 / 锁定"
     * 这条链路的**后半段**，把"模拟器手柄位姿是死的"这个平台限制挡在输入层之外。
     *
     * @param args 子指令之后的参数
     */
    private fun parseHudRay(args: List<String>): DebugCommandParseResult {
        val first = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "hud ray 需要方位与仰角（度），例如 `hud ray 0 -20`；或 `hud ray off` 关掉",
            )
        if (first == "off" || first == "clear" || first == "none") {
            if (args.size > 1) return DebugCommandParseResult.Rejected("hud ray off 不接受参数")
            return DebugCommandParseResult.Accepted(
                DebugCommand.SetHudRay(azimuthDegrees = null, elevationDegrees = null),
            )
        }
        if (args.size != 2) {
            return DebugCommandParseResult.Rejected(
                "hud ray 需要两个角度：方位° 与 仰角°，例如 `hud ray 0 -20`",
            )
        }
        val azimuth = first.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("hud ray 的方位必须是数字（当前「$first」）")
        val elevation = args[1].toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected("hud ray 的仰角必须是数字（当前「${args[1]}」）")
        return DebugCommandParseResult.Accepted(
            DebugCommand.SetHudRay(azimuthDegrees = azimuth, elevationDegrees = elevation),
        )
    }

    /**
     * 解析 `hud <子指令> <度>`（方位角与仰角共用）。
     *
     * 角度**不在这里钳位**：钳位规则只能有一处（`HudPanelSpec.*`），
     * 解析层再拒一次就会出现两套说法（"指令被拒" vs "指令生效了但值被改了"）。
     * 所以这里只要求"是个数"。
     *
     * @param rest 子指令之后的参数
     * @param name 子指令名（用于拼拒绝原因）
     * @param hint 单位与方向的提示（拼进拒绝原因）
     * @param build 把角度变成指令
     */
    private fun parseHudAngle(
        rest: List<String>,
        name: String,
        hint: String,
        build: (Float) -> DebugCommand,
    ): DebugCommandParseResult {
        if (rest.size > 1) {
            return DebugCommandParseResult.Rejected("hud $name 只接受一个角度（度），例如 `hud $name -40`")
        }
        val degrees =
            rest.getOrNull(0)?.toFloatOrNull()
                ?: return DebugCommandParseResult.Rejected(
                    "hud $name 需要一个角度（度），例如 `hud $name 25`；$hint",
                )
        return DebugCommandParseResult.Accepted(build(degrees))
    }

    private fun parseTabletPage(args: List<String>): DebugCommandParseResult {        val name = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "tablet page 需要页面：overview / shape / frame / save / list / copy",
            )
        if (args.size > 1) {
            return DebugCommandParseResult.Rejected("tablet page 只接受一个页面名")
        }
        val page =
            when (name) {
                "overview", "home" -> PortholePage.OVERVIEW
                "shape", "size" -> PortholePage.SHAPE
                "frame", "border" -> PortholePage.FRAME
                "save", "merge" -> PortholePage.SAVE
                "list", "all" -> PortholePage.LIST
                "copy", "clone" -> PortholePage.COPY
                else -> return DebugCommandParseResult.Rejected("不认识的舷窗页面「$name」")
            }
        return DebugCommandParseResult.Accepted(DebugCommand.ShowTabletPage(page))
    }

    private fun parseTabletAxis(args: List<String>): DebugCommandParseResult {
        val name = args.getOrNull(0)?.lowercase(Locale.US)
            ?: return DebugCommandParseResult.Rejected(
                "tablet axis 需要轴名：yaw / pitch / roll / strafe_h / strafe_v",
            )
        val value = args.getOrNull(1)?.toFloatOrNull()
            ?: return DebugCommandParseResult.Rejected(
                "tablet axis 需要 -1..1 的数值，例如 `tablet axis yaw 0.4`",
            )
        if (value < -1f || value > 1f) {
            return DebugCommandParseResult.Rejected("tablet axis 的数值必须在 -1..1（当前 $value）")
        }
        val axis =
            when (name) {
                "yaw", "turn" -> FlightAxis.YAW
                "pitch" -> FlightAxis.PITCH
                "roll" -> FlightAxis.ROLL
                "strafe_h", "strafe", "horizontal" -> FlightAxis.STRAFE_HORIZONTAL
                "strafe_v", "vertical", "lift" -> FlightAxis.STRAFE_VERTICAL
                else -> return DebugCommandParseResult.Rejected(
                    "不认识的轴「$name」（支持 yaw / pitch / roll / strafe_h / strafe_v）",
                )
            }
        return DebugCommandParseResult.Accepted(DebugCommand.TabletAxis(axis, value))
    }

    /**
     * 不接受参数的动词：多给一个词就是拼错了，直接报错而不是默默忽略。
     *
     * @return 有错时返回 [DebugCommandParseResult.Rejected]，没错返回 `null`
     */
    private fun rejectExtraArgs(
        verb: String,
        args: List<String>,
    ): DebugCommandParseResult.Rejected? =
        if (args.isEmpty()) {
            null
        } else {
            DebugCommandParseResult.Rejected("$verb 不接受参数（当前多了「${args.joinToString(" ")}」）")
        }

    /** 半角上限：90° 时 `d = R / sinθ` 退化成"船在天体球心"，没有意义。 */
    private const val MAX_HALF_ANGLE_DEG = 89.9

    /** `arrival` 的默认半角：与产品到站约定一致（`SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG` = 30°，全角 60°）。 */
    private const val DEFAULT_ARRIVAL_HALF_ANGLE_DEG = 30.0

    /** 单轴转向上限（度）：超过半圈等价于反方向转，只会让人误判符号对不对。 */
    private const val MAX_TURN_DEGREES = 180f

    /**
     * `light intensity` 的上限（引擎的**物理级**光度单位）。
     *
     * 单位不是 0–1 的"相对亮度"：官方《动态光照》示例给红色立方体打光用的是
     * `DirectionalLightComponent(Color4.WHITE, 2000f)`。实测（2026-11-08）在 1.2 这个量级
     * 下开启 / 关闭平行光，整帧逐像素差 0.005 —— 也就是**完全不可见**。
     * 上限取 200000：约等于"1 AU 阳光的 100 倍"，再大只会把画面打成纯白，
     * 超限直接拒，不悄悄钳制。
     */
    private const val MAX_LIGHT_INTENSITY = 200_000f

    /**
     * `porthole side back|room` 的默认试算距离（米）。
     *
     * 0.5 m：比墙厚（房间扫描的墙通常 10–20 cm）大一倍以上，保证试算点确实在另一侧；
     * 又比房间进深（3–4 m）小得多，不会跑到"另一间房"的语境里。
     */
    private const val PORTHOLE_PROBE_STANDOFF_M = 0.5f

    /**
     * `door walk` 的默认推进距离（米）。
     *
     * 1.2 m：正好是舱内门默认离玩家的距离（`PairedPortalModel.CABIN_DOOR_DISTANCE_M`），
     * 从"站在门前"走到"越过门平面并继续半步"，一轮就能覆盖跨越点。
     */
    private const val DOOR_WALK_DEFAULT_DISTANCE_M = 1.2f

    /** `cabin hand ...` 末尾允许出现的手势词（小写比较）：其余位置参数按角度解析。 */
    private val HAND_PROBE_GESTURES: Set<String> =
        setOf(
            "fist", "open", "pinch", "palmup", "point",
            "握拳", "张开", "捏合", "捏", "掌心向上", "掌上", "指向", "食指",
        )

    /**
     * `porthole move` 单次位移上限（米）。
     *
     * 5 m 大于任何舱内墙面半宽：正常"挪一步"是 5 cm（平板按钮的步长），
     * 超过 5 m 只可能是把单位写错（0.05 写成 5）—— 那种输入会让窗飞出房间。
     */
    private const val MAX_PORTHOLE_MOVE_M = 5f

    /**
     * `porthole stack` 单条指令最多叠几次。
     *
     * 12 = 两倍图元上限（6）：一次请求就能把"叠到上限被拒"整条路径走完，
     * 又不至于让手滑输入（`stack 1000`）在模拟器上连跑几千次编辑。
     */
    private const val MAX_PORTHOLE_STACK = 12

    /**
     * `porthole attach` 的方位别名 → `SurfaceKind` 枚举名。
     *
     * 值必须是 `SurfaceKind.valueOf` 认识的名字；中文别名只为现场手敲方便，不另造一套方位。
     */
    private val PORTHOLE_WALL_ALIASES: Map<String, String> =
        mapOf(
            "front" to "FRONT",
            "前" to "FRONT",
            "前墙" to "FRONT",
            "back" to "BACK",
            "rear" to "BACK",
            "后" to "BACK",
            "后墙" to "BACK",
            "left" to "LEFT",
            "左" to "LEFT",
            "左墙" to "LEFT",
            "right" to "RIGHT",
            "右" to "RIGHT",
            "右墙" to "RIGHT",
            "floor" to "FLOOR",
            "地" to "FLOOR",
            "地板" to "FLOOR",
            "ceiling" to "CEILING",
            "顶" to "CEILING",
            "天花板" to "CEILING",
        )

    /**
     * `surface gpu debug` 的档位上限。
     *
     * 必须与两份 GLSL 的 `debugMode` 分支数和
     * `PlanetSurfaceShaderSurface.DEBUG_MODE_MAX` 一致
     * （当前 32 = 天空射线 8 步中点密度（V2b 取证，2026-11-27）；31 = 视线在云带里的区间；30 = 云带端口本身；
     * 29 = 程序化地貌单元可视化（P2-B5b）；28 = 真实反照率采样原样输出（P2-B4 标定）；27 = `gl_FragCoord` 通道体检（BUG-0154 取证）；26 = 逐片元 `fragPos` 本身；
     * 25 = 中心/北/东三路采样原样输出（P3）；
     * 24 = 真实高程开关（P3）；
     * 23 = 邻域采样对拍（P3 · N1）；22 = 整幅 DEM 预览（P2）；21 = DEM 灰度 ×0.5（P2 传输标定）；
     * 20 = DEM 高程灰度（P2）；19 = 节点图 uv 对拍（P1）；18 = 贴图连线求值阶段（P0）；
     * 17 = 窗心方向与是否命中；16 = 眼→球心方向）。
     * 超范围直接拒，不悄悄钳制：钳到 0 会让人误以为"换档没生效"。
     */
    private const val DEBUG_MODE_MAX = 32f

    /**
     * GPU 云穹顶的最高调试档（`cloud debug <n>`，`SURF-13`）。
     *
     * 11 = 高云单独不透明度（2026-11-28 第五次标定加的最高一档）；多写的档在着色器里
     * 会落到同一个 `else` 分支（表现为"换档没反应"），所以在解析层就拒掉。
     *
     * 5–8 是 2026-11-28 排障加的一梯：5 区间有无（绿/红）、6 进入距离、7 离开距离、
     * 8 区间中点密度。它们只回答"步进到底跑没跑"，产品路径不用，但**留着**——
     * 下一次"天空没有云"时，四条读数能在两分钟内分清"区间错 / 密度错 / 光照错"。
     *
     * 9–11 是同一轮的**分层**梯：低云 / 中云 / 高云各自的不透明度。`1 − T` 是全三层
     * 合成值，"整片天被打白"分不出是谁的账；三档一遍就能定位到层。
     */
    private const val CLOUD_DEBUG_MODE_MAX = 11f

    /**
     * `avatar probe hold` 拆开面用的探针默认角度（度）。
     *
     * 60°：数值判据上"读回值明显变过"，又不会让关节翻折到穿模。
     * 视觉取证（第三人称看形象转没转）已随第三人称一起退场（2026-12-10）。
     */
    private const val AVATAR_PROBE_DEFAULT_DEGREES = 60f

    /**
     * `avatar travel` 单次允许的最大前进距离（米）。
     *
     * 400 m：足以走到飞船范围之外并留出观察距离，又让"打错一位数"（例如 4000）在解析层
     * 就被拒；地形流式块按 1–2 km 的带宽铺，单次 400 m 之后下一帧的调度就能跟上。
     * 需要走更远时连发几条 —— 这样每一段都经过一次地形采样与竖直对齐。
     */
    internal const val AVATAR_TRAVEL_MAX_M: Double = 400.0

    /**
     * `avatar probe hold <骨>` 的口语名 → VRM 节点名。
     *
     * 只覆盖 V1 / 视觉取证真正会用到的几根：手（逐指手势的根）、头（最直观的视觉判据）、
     * 脊椎（整体上身前倾 / 转身）、上臂与大腿（肢体伸展类手势）。
     * 不认识的词一律拒绝，避免"骨名写错 ⇒ 探针静默不改任何东西 ⇒ 误判成关节不可写"。
     */
    private val AVATAR_PROBE_BONES: Map<String, String> =
        mapOf(
            "hand" to AvatarRig.Bones.HAND_L,
            "手" to AvatarRig.Bones.HAND_L,
            "head" to AvatarRig.Bones.HEAD,
            "头" to AvatarRig.Bones.HEAD,
            "spine" to AvatarRig.Bones.SPINE,
            "脊椎" to AvatarRig.Bones.SPINE,
            "arm" to "J_Bip_L_UpperArm",
            "臂" to "J_Bip_L_UpperArm",
            "leg" to "J_Bip_L_UpperLeg",
            "腿" to "J_Bip_L_UpperLeg",
        )

    /**
     * `scene` / `scene objects` / `scene objects log [on|off|<秒>|status]`：
     * **当前场景物体类别与分布**的读数，以及"按类别打印已实例化物体状态"的周期日志。
     *
     * ## 为什么分成"读一次"和"开日志"两档
     *
     * 一次读到的是**这一帧**的清单，适合"摆好机位看一眼"。而"这类物体是什么时候消失的"
     * 只能靠时间轴，所以另有周期日志。日志只列**已实例化**的类别（同一份分类结果），
     * 场景里没有的类别一个字都不打 —— 这正是"天空有没有云"最省事的判据。
     *
     * 只认 `objects` 这一个子指令：本通道的动词已经很多（`surface` / `sc` 这类缩写
     * 容易与 GPU 表面探针撞名，见 `parse()` 里 `nearstar` 的注释），所以不复用缩写。
     *
     * @param args `scene` 之后的参数
     */
    private fun parseScene(args: List<String>): DebugCommandParseResult {
        val subject = args.firstOrNull()?.lowercase(Locale.US)
        if (subject == null || subject == "objects" || subject == "object") {
            val rest = args.drop(1)
            if (rest.isEmpty()) {
                return DebugCommandParseResult.Accepted(DebugCommand.SceneObjectsStatus)
            }
            return parseSceneLog(rest)
        }
        return DebugCommandParseResult.Rejected(
            "不认识的 scene 子指令「$subject」（只支持 `scene objects` 与 `scene objects log ...`）",
        )
    }

    /**
     * `scene objects log` / `scene objects log on [秒]` / `off` / `status`。
     *
     * 裸发与 `status` 都只读：本项目其它读数指令（`tier status` / `log status`）都是这个写法。
     * 间隔夹取到 `1…60 s`，超范围**接受并夹取**而不是拒绝 —— 取证时手敲 `600`
     * 想的是"尽量慢"，拒绝会让人以为通道坏了。
     *
     * @param args `objects` 之后的参数（`args[0]` 一定是 `log`）
     */
    private fun parseSceneLog(args: List<String>): DebugCommandParseResult {
        if (args.firstOrNull()?.lowercase(Locale.US) != "log") {
            return DebugCommandParseResult.Rejected(
                "scene objects 只支持 `log`（收到「${args.first()}」）",
            )
        }
        val action = args.getOrNull(1)?.lowercase(Locale.US)
        if (action == null || action == "status" || action == "状态" || action == "读") {
            if (args.size > 2) {
                return DebugCommandParseResult.Rejected("scene objects log status 不收多余参数")
            }
            return DebugCommandParseResult.Accepted(DebugCommand.SetSceneObjectLog(enabled = null))
        }
        when (action) {
            "on", "开" -> {
                val seconds = args.getOrNull(2)
                if (args.size > 3) {
                    return DebugCommandParseResult.Rejected("scene objects log on 只接受一个间隔（秒）")
                }
                val interval = seconds?.toFloatOrNull()
                if (seconds != null && interval == null) {
                    return DebugCommandParseResult.Rejected("scene objects log on 的间隔必须是秒数（收到「$seconds」）")
                }
                return DebugCommandParseResult.Accepted(
                    DebugCommand.SetSceneObjectLog(
                        enabled = true,
                        intervalSeconds = interval?.coerceIn(
                            SCENE_LOG_MIN_INTERVAL_SECONDS,
                            SCENE_LOG_MAX_INTERVAL_SECONDS,
                        ),
                    ),
                )
            }
            "off", "关" -> {
                if (args.size > 2) {
                    return DebugCommandParseResult.Rejected("scene objects log off 不收多余参数")
                }
                return DebugCommandParseResult.Accepted(DebugCommand.SetSceneObjectLog(enabled = false))
            }
            else ->
                return DebugCommandParseResult.Rejected(
                    "scene objects log 只接受 on / off / status（收到「$action」）",
                )
        }
    }

    /**
     * 按空白分词，但允许用**成对引号**把含空格的参数包成一个 token。
     *
     * 为什么需要：母星系返航目标的 id 是 `galaxy:Milky Way`（星系名本身带空格）。
     * 旧实现按空白硬切，`warp lock galaxy:Milky Way` 会被拆成两个参数而拒绝，
     * 结果"从别的星系飞回太阳系"在调试通道里只能改用 `target lock 太阳` 绕过
     * （2026-11-25 模拟器实测，见 `docs/bugs/BUG-0195-warp-lock-cannot-express-space-id.md`）。
     *
     * 规则：
     * - `"..."` 与 `'...'` 都支持，引号本身不进 token；
     * - 引号内的空白保留；
     * - **引用未闭合**时不抛异常：已积累的内容按一个 token 收下（保持"解析器不失败"的旧约定）。
     *
     * @param text 已 trim 的指令原文
     * @return 分词结果；不会有空 token
     */
    private fun tokenize(text: String): List<String> {
        val tokens = ArrayList<String>()
        val current = StringBuilder()
        var quote: Char? = null
        for (character in text) {
            when {
                quote != null -> if (character == quote) quote = null else current.append(character)
                character == '"' || character == '\'' -> quote = character
                character.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        tokens.add(current.toString())
                        current.clear()
                    }
                }
                else -> current.append(character)
            }
        }
        if (current.isNotEmpty()) tokens.add(current.toString())
        return tokens
    }
}

/**
 * `telescope eye` 允许的**最负**距离（米）：`-0.15`。
 *
 * 目镜筒底在锚点 `-0.108 m`（`TelescopeEyepiecePlane.BORE_BOTTOM_OFFSET_Y_M`），
 * 负值就是"玩家的头伸进筒里"。给到 `-0.15` 是为了验"跟随 → 触底"还有 4 cm 余量；
 * 再深会越过 [TelescopeEyepiecePlane.ENGAGE_LOWEST_EYE_Y_M]（筒底再下 5 cm），
 * 产品口径会把那种眼位判成"站在望远镜下方、不在看孔里"，跟随反而不会发生。
 */
internal const val MIN_FORCED_EYE_M: Double = -0.15
