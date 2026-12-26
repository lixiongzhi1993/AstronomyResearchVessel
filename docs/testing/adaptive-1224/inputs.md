# 隔离模拟器回放输入

仅在专用测试设备回放。下列是本轮使用的场景参数和命令序列，不包含玩家存档。每个航次从已记录坐标启动，眼位和墙面由模拟器产生。先核对前墙平面和舷窗数量。

| 存档 | 行星系 | 位置 AU | 机头朝向 | 初始状态 |
| --- | --- | --- | --- | --- |
| 太阳系 | Sol | 0.543750359096124, 0.0000513257867141665, 0.8392692711216386 | 0.44204545, -0.5823033, 0.6822895 | 地球离场 |
| 外星系 | chart:group/1014/g0/s4 | −0.03384212, 0, −0.00454519 | 0, 0, −1 | 岩质行星航线 |
| 外星系定姿 | chart:group/1014/g0/s4 | −0.03380, 0, −0.01132 | 0.16, −0.02, 0.99 | 行星 c 上空，无航线 |

每行依次是记录号、场景、操作序列。数字是等待秒数。restart 启动新的应用进程，finish 轮询航线状态至结束，skywait 查窗外实际键，shot 在同一进程下用项目截图工具连拍选帧。星图与疾驰在上一个进程继续。截图命令均在计时区间外。

## 地球到谷神星

```text
00|冷启定位到地球与房间就绪|restart;tablet stop;tablet hide;hud show;hud collapse;panel hide;10;porthole attach 1 front;porthole force room;planet 24 2;lever 0.5;tier auto;nav face window;face window body 3;8;room status;hud status;status;sky follow status
01|航前|12
02|谷神星启航前|route clear;route add 谷神星;route draft;status;3
03|谷神星启航|route start;2;route status;28;status
04|谷神星途中|30
05|谷神星落位|finish;route status;route draft;status;res
06|定姿|hud hide;land 3100000 4 20 110;sun phase 60;nav face window;face window body 5;10;status;shot;sun phase auto
```

## 程序行星系

```text
00|冷启定位到程序行星系与房间就绪|restart;tablet stop;tablet hide;hud show;hud collapse;panel hide;10;porthole attach 1 front;porthole force room;lever 0.5;tier auto;nav face window;8;room status;hud status;status;sky follow status
01|航前|12
02|(虚拟)未知岩石行星-IV-J000000+000000-30M1X-c启航前|route clear;route add (虚拟)未知岩石行星-IV-J000000+000000-30M1X-c;route draft;status;3
03|(虚拟)未知岩石行星-IV-J000000+000000-30M1X-c启航|route start;2;route status;28;status
04|(虚拟)未知岩石行星-IV-J000000+000000-30M1X-c途中|30
05|(虚拟)未知岩石行星-IV-J000000+000000-30M1X-c落位|finish;route status;route draft;status;res
06|定姿|hud hide;nav face window;10;status;sky follow status;shot
08|等待实际天图|skywait;sky follow status;status;shot
```

## 程序行星系固定视角

```text
00|冷启定位到程序行星系与房间就绪|restart;tablet stop;tablet hide;hud show;hud collapse;panel hide;10;porthole attach 1 front;porthole force room;lever 0.5;tier auto;nav face window;8;room status;hud status;status;sky follow status
01|固定存档和光照|hud hide;nav face window;sun phase 60;15;status;sky follow status
08|等待绑定后固定机位|skywait;sky follow status;nav face window;12;status;shot;sun phase auto
```

## 沉浸式星图与疾驰

```text
10|星图进入与切页|hud show;hud collapse;hud item star_map;6;chart hud on;chart hud route;chart hud search;chart hud settings;chart hud search;chart find 1014;22;chart find 1014;3;chart open 0;6;chart status
11|星图换选与收起|chart select 0;3;chart hud settings;4;chart status;chart cancel;chart hud off;hud item star_map;3;room status
12|疾驰复核|route clear;target lock galaxy:Milky Way;target angle;lever 1;12;status;sky follow status;14;status;sky follow status;tier lock jump_galactic;lever 1;6;status;sky follow status;lever 0;tablet stop;tier auto;lever 0.5;4;status;sky follow status;res
```
