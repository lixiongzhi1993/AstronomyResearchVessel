# 修复回归用例与步骤

沿用[功能清单](features.md)与[首轮报告](report.md)的预期。下列为实际执行的步骤，按批次区分，分号分开操作，数字代表等待秒数。各批隔离偏好，开场启动后等待约 17 秒，docked 通过第一条 restart 冷启。控制通道启动后再取读数。flight5 和 direct 均在黑洞交接后结束，另等 2 秒读状态并全停。

- awaitSearch 每 250 毫秒查询一次星图状态，最多 60 次，离开处理中后继续。
- dock 每 2 秒查询自动降落，最多 26 次，进入 DOCKED 后继续。
- snap- 后是截图文件名。用项目 shot.py 四连拍，剔除局部合成帧。截图期间帧率单列。
- W、Z 验证目标层级、贴脸次数、模型距离、离场方向和黑洞交接。相同编号在首轮和本次复测中含义可能不同，以本页为准。
- R3–R6 每次都先确认航线处于 SEEKING，再操作并确认运行变为 false。R9 要求全停后 2 秒与 4 秒均为零速。R14–R16 要求停靠 5 米并能恢复。V1 与 R10–R12 要求同一星系由小到大，盘面没有圆形断色。

## flight5

```text
W0|跨团导航起飞|panel hide;tablet hide;hud hide;status;target lock 星系群 PGC 1014;lever 1;status
W1|跨团航行 1|status;3;status
W2|跨团航行 2|status;3;status
W3|跨团航行 3|status;3;status
W4|跨团航行 4|status;3;status
W5|跨团航行 5|status;3;status
W6|跨团航行 6|status;3;status
W7|跨团航行 7|status;3;status
W8|跨团航行 8|status;3;status
W9|跨团航行 9|status;3;status
W10|跨团航行 10|status;3;status
W11|跨团航行 11|status;3;status
W12|跨团航行 12|status;3;status
W13|跨团航行 13|status;3;status
W14|跨团航行 14|status;3;status
W15|跨团航行 15|status;3;status
W16|跨团航行 16|status;3;status
W17|跨团航行 17|status;3;status
W18|跨团航行 18|status;3;status
W19|跨团航行 19|status;3;status
W20|跨团航行 20|status;3;status
W21|跨团航行 21|status;3;status
W22|跨团航行 22|status;3;status
W23|跨团航行 23|status;3;status
W24|跨团航行 24|status;3;status
W25|跨团航行 25|status;3;status
W26|跨团航行 26|status;3;status
W27|跨团航行 27|status;3;status
W28|跨团航行 28|status;3;status
W29|跨团航行 29|status;3;status
W30|跨团航行 30|status;3;status
W31|跨团航行 31|status;3;status
W32|跨团航行 32|status;3;status
W33|跨团航行 33|status;3;status
W34|跨团航行 34|status;3;status
W35|跨团航行 35|status;3;status
W36|跨团航行 36|status;3;status
W37|跨团航行 37|status;3;status
W38|跨团航行 38|status;3;status
W39|跨团航行 39|status;3;status
W40|跨团航行 40|status;3;status
W41|跨团航行 41|status;3;status
W42|跨团航行 42|status;3;status
W43|跨团航行 43|status;3;status
W44|跨团航行 44|status;3;status
W45|跨团航行 45|status;3;status
W46|跨团航行 46|status;3;status
W47|跨团航行 47|status;3;status
W48|跨团航行 48|status;3;status
W49|跨团航行 49|status;3;status
```

## search

```text
P2|静止|panel hide;tablet hide;hud hide;status;4
G8|冷查1014|chart find 1014;awaitSearch;chart find 1014
G9|热查1014|chart find 1014;chart status
G10|打开结果|chart open 0;chart status
G11|快速连续输入|chart find 10;chart find 101;chart find 1014;awaitSearch;chart status;chart find 1014;chart open 0
G12|确认零结果|chart find xxyyzzaa;awaitSearch;chart open 0
```

## visual

```text
V1|光点与立体星系|panel hide;tablet hide;hud hide;target lock 星系群 PGC 1014;lever 1;17;status;tablet stop;3;status;galaxy approach galaxy:MilkyWay 0.125;23;snap-point;8;snap-grow;8;snap-face;galaxy approach off
```

## cases

```text
A1|冷启空间可读且扫描有墙|status;room status;room surfaces;porthole list;spaceframe status;panel hide
A2|重扫两次监听不增长|room retry;1;room retry;2;room status;porthole list
A3|演示跳过保存后恢复|room demo;porthole save;room retry;2;porthole list
B1|编辑器各页切换|tablet show;tablet porthole;tablet page overview;tablet page shape;tablet page points;tablet page frame;tablet page save;tablet page list;tablet page copy;tablet status
B2|叠加受限可撤销|porthole stack 8;porthole list;porthole undo;porthole redo;porthole list
C1|主页驾驶帮助返回|tablet home;tablet flight;tablet help;tablet back;tablet status
C2|语言字号切换并保留英文|tablet settings;locale zh;locale en;textscale small;textscale large;textscale standard;locale
C3|画质与视界切换|preset flow;preset fine;preset standard;ring horizon off;ring horizon on;ring status;tablet hide
D1|杆位与模式回中|cockpit status;cockpit lever 0.6;cockpit mode roll;cockpit stick 10 0;cockpit mode strafe;cockpit mode turn;cockpit stick 0 0;cockpit lever 0.5;cockpit status
D2|抓移松手与起落架|cockpit grab throttle;cockpit move 0.05 0 0;cockpit release;cockpit gear on;cockpit gear off;cockpit gear auto;cockpit status
D3|屏幕点击与平板刹停|cockpit screen points;cockpit screen tap 0.5 0.5;cockpit screen status;tablet axis yaw 0.5;tablet axis yaw 0;tablet stop;status
E1|HUD展收定位与指针|hud show;hud expand;hud orient manual;hud azimuth 45;hud elevation -20;hud pointer controller;hud pointer gaze;hud ray 10 0;hud click;hud release;hud ray off;hud status
E2|导航球锚点及瞄准|hud orient auto;hud pointer auto;hud collapse;hud hide;nav radius 2;nav lines on;nav anchor show;nav anchor rot 30 10;nav aim window;nav status;nav lines auto;nav anchor hide
F1|倍率逐档单调且封顶|telescope status;telescope field 0;telescope field 1;telescope field 2;telescope field 3;telescope field 4;telescope field 5;telescope field 6;telescope zoom in;telescope zoom out
F2|转筒目镜及支架|telescope slide yaw 0.5;telescope tube grab;telescope tube turn 10 0;telescope tube release;telescope eye on;telescope image on;telescope status;telescope image off;telescope eye off;telescope reset
F3|对准锁定与解除|telescope field 0;telescope aim body 0;telescope snap;telescope lock;telescope crosshair;status
G1|星图旋转缩放与图层|tablet show;tablet navigation;starmap status;starmap layer table off;starmap layer table on;starmap view 0.2;starmap orbit 40 20;starmap status
G2|搜索收藏|starmap search 1014;starmap bookmark 1014;starmap search 1014
G3|沉浸展开与点选|chart status;chart expand;2;chart list;chart select 0;chart status
G4|缩放平移与航点|chart scale 1.2;chart pan 0.1 0 0;chart squeeze 0.12;chart release;chart hud route;chart wp;chart wp confirm;chart hud dump;chart status
G5|检索与复位|chart hud search;chart find 1014;awaitSearch;chart open 0;chart slider 0.5;chart slider release;chart collapse;chart reset;chart status;tablet hide
L1|购买限购与取放|tablet store;store status;store buy pet_hummingbird;store buy pet_hummingbird;store take pet_hummingbird;store buy celestial_card;store collect 地球;store status
L2|召唤对话和补给|bird summon;bird mic status;bird say 你好;bird hunger 20;bird flower;bird bloom on;store buy star_nectar;store use star_nectar;bird status;bird perch;bird off;store put pet_hummingbird
M1|召唤与切换乐器|store buy turntable_piano;store take turntable_piano;music summon;music demo;music info;music instrument pipa;music info
M2|天体制盘与收起|music bodies;music build 地球;music orbits;music stop;music dismiss;tablet hide
M3|媒体控制与影院|media open;2;media bar on;media tap 0.5;media pinch;media theater on;media status;media theater off;media close
H1|目标与航线增删启动|target find 地球;target lock 地球;target angle;route clear;route add 地球;route add 火星;route remove 1;route draft;route start;route status
H2|运行中修改和手动接管|route add 金星;route remove 0;cockpit stick 5 0;route status;cockpit stick 0 0;route stop;route clear;route add 火星;porthole save
N1|冷启核对语言航线舷窗和船位|restart;15;locale;route draft;porthole list;status;locale zh;panel hide;tablet hide
I1|分级与注视|render tiers;render tier;render gaze 8;render gaze;render tier force c;render tier force auto;light;scene objects
I2|近行星与卫星|planet 80 2;face body 3;status;moon 45;status
J1|气巨降落限制|planet 80 5;landing start;landing status;landing cancel
J2|地球高空姿态和取消|land 1000 2;surface where;surface attitude 30 10 5;terrain status;landing start;1;landing cancel;landing status
J3|贴地自动降落|land 100 2;2;landing start;15;landing status;surface where
J4|停靠拒绝推杆与跃迁|landing status;lever 0.99;shipops tier jump_stellar;shipops abort;status;lever 0.5;door status
N2|冷启恢复停靠|restart;15;landing status;door status;panel hide;tablet hide
K1|出舱与地表图层|egress;3;surface world;door status
K2|地表行走与移门|avatar aim 20;avatar travel 20;door move start;door place 3 0;door move end;door status;surface world cloud off;surface world cloud on
K3|回舱恢复|board;3;landing status;status
J5|起飞脱离停靠|landing takeoff;3;landing status;surface where
D4|超巡和跃迁档覆盖解除|arrival;tier super;tier lock jump_stellar;status;tier hold jump_stellar;tier auto;lever 0;status
H3|星系锁定加速与中止|target find galaxy:Milky Way;target lock galaxy:Milky Way;target angle;lever 1;3;status;lever 0;shipops abort
I3|星系逼近|galaxy approach;3;status;galaxy approach off
I4|星系离开|galaxy leave;3;status;galaxy leave off
I5|天球切换与失败回退|sky follow status;sky procedural;sky fail;sky follow status
H4|越界后重查|galaxy boundary status;galaxy boundary cross;target find galaxy:Milky Way;galaxy boundary status
I6|黑洞和致密天体|bh;face star;status;scene objects
P1|资源和开关回读|log status;perf modules;perf degrade status;res
```

## confirm

```text
R1|静止读数|panel hide;tablet hide;hud hide;status;room status;porthole list;5
R2|冷查和热查|chart find 1014;awaitSearch;chart find 1014;chart open 0;chart reset
R3|摇杆切断|route clear;route add 火星;route start;1;route status;cockpit stick 15 0;1;route status;cockpit stick 0 0;tablet stop
R4|平板切断|route start;1;route status;tablet axis yaw 0.5;1;route status;tablet axis yaw 0;tablet stop
R5|抓杆切断|route start;1;route status;cockpit grab joystick.lever;cockpit move 0.04 0 0;1;route status;cockpit release;tablet stop
R6|全停切断|route start;1;route status;tablet stop;1;route status;status
R7|窗口媒体|media open;3;media status;media tap 0.67;media pinch;media theater off;media status;media close
R8|启动跃迁|target lock 星系群 PGC 1014;lever 1;18;status
R9|跃迁中全停|status;tablet stop;2;status;2;status
R10|光点阶段|galaxy approach galaxy:MilkyWay 0.125;21;snap-finalpoint
R11|立体放大|10;snap-finalgrow
R12|贴脸水幕|17;snap-finalface;galaxy approach off
```

## docked

```text
R13|重启并在地球接近|restart;21;panel hide;tablet hide;hud hide;land 100 2;3;landing start;landing status
R14|等待停靠|dock;surface where
R15|停靠限制|landing status;lever 0.99;shipops tier jump_stellar;shipops abort;landing status;surface where;lever 0.5;egress
R16|停靠重启|restart;19;landing status;surface where;panel hide;tablet hide
R17|起飞|landing takeoff;5;landing status;surface where
R18|离地|6;landing status;surface where
```

## direct

```text
Z0|最终包跨团导航起飞|panel hide;tablet hide;hud hide;status;target lock 星系群 PGC 1014;lever 1;status
Z1|最终包跨团航行 1|status;3;status
Z2|最终包跨团航行 2|status;3;status
Z3|最终包跨团航行 3|status;3;status
Z4|最终包跨团航行 4|status;3;status
Z5|最终包跨团航行 5|status;3;status
Z6|最终包跨团航行 6|status;3;status
Z7|最终包跨团航行 7|status;3;status
Z8|最终包跨团航行 8|status;3;status
Z9|最终包跨团航行 9|status;3;status
Z10|最终包跨团航行 10|status;3;status
Z11|最终包跨团航行 11|status;3;status
Z12|最终包跨团航行 12|status;3;status
Z13|最终包跨团航行 13|status;3;status
Z14|最终包跨团航行 14|status;3;status
Z15|最终包跨团航行 15|status;3;status
Z16|最终包跨团航行 16|status;3;status
Z17|最终包跨团航行 17|status;3;status
Z18|最终包跨团航行 18|status;3;status
Z19|最终包跨团航行 19|status;3;status
Z20|最终包跨团航行 20|status;3;status
Z21|最终包跨团航行 21|status;3;status
Z22|最终包跨团航行 22|status;3;status
Z23|最终包跨团航行 23|status;3;status
Z24|最终包跨团航行 24|status;3;status
Z25|最终包跨团航行 25|status;3;status
Z26|最终包跨团航行 26|status;3;status
Z27|最终包跨团航行 27|status;3;status
Z28|最终包跨团航行 28|status;3;status
Z29|最终包跨团航行 29|status;3;status
Z30|最终包跨团航行 30|status;3;status
Z31|最终包跨团航行 31|status;3;status
Z32|最终包跨团航行 32|status;3;status
Z33|最终包跨团航行 33|status;3;status
Z34|最终包跨团航行 34|status;3;status
Z35|最终包跨团航行 35|status;3;status
Z36|最终包跨团航行 36|status;3;status
Z37|最终包跨团航行 37|status;3;status
Z38|最终包跨团航行 38|status;3;status
Z39|最终包跨团航行 39|status;3;status
Z40|最终包跨团航行 40|status;3;status
Z41|最终包跨团航行 41|status;3;status
Z42|最终包跨团航行 42|status;3;status
Z43|最终包跨团航行 43|status;3;status
Z44|最终包跨团航行 44|status;3;status
Z45|最终包跨团航行 45|status;3;status
Z46|最终包跨团航行 46|status;3;status
Z47|最终包跨团航行 47|status;3;status
Z48|最终包跨团航行 48|status;3;status
Z49|最终包跨团航行 49|status;3;status
```
