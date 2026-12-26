# 12 月 25 日模拟器回放输入

使用专用 CacheLab0710 实例。首条命令前从测试夹具恢复飞行位置，经正常启动 Activity 进入舱内。夹具包含本地设置，原始 XML 留在隔离测试目录。每条按“编号 | 说明 | 以分号分隔的指令或等待秒数”解析。以下命令仅针对本地可调试包。

| 组 | 回放 |
| --- | --- |
| B F L W E 1 2 | 外星系行星 c，清开像素仓后首飞 |
| A G N U V 3 4 | 紧接上一行对应的首飞进程，进入沉浸星图后疾驰 |
| C H M X O 5 | 同一地球存档飞向谷神星，结束后固定光照、位置和视向 |
| D K T Y Z J | 保持像素仓，重启进程并串接外星系和星图疾驰两段 |
| P Q I | 固定外星系位置与光照 |
| R S | 分别接 P、I，实速疾驰，调试翻转朝向，再恢复 |

`finish` 等待航线完成，`skywait` 轮询实际的目标底图键。截图用项目的模拟器截图工具连拍后选取有效帧。系统跟踪只在 12 号用例内。最后反序复测的 3、4 没有开启系统跟踪。R 的尾段恢复后等 4 秒，S 等 8 秒。手动翻转只用于观察蓝、红两侧。

## 外星系行星 c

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

## 谷神星

```text
00|冷启定位到地球与房间就绪|restart;tablet stop;tablet hide;hud show;hud collapse;panel hide;10;porthole attach 1 front;porthole force room;planet 24 2;lever 0.5;tier auto;nav face window;face window body 3;8;room status;hud status;status;sky follow status
01|航前|12
02|谷神星启航前|route clear;route add 谷神星;route draft;status;3
03|谷神星启航|route start;2;route status;28;status
04|谷神星途中|30
05|谷神星落位|finish;route status;route draft;status;res
06|定姿|hud hide;land 3100000 4 20 110;sun phase 60;nav face window;face window body 5;10;status;shot;sun phase auto
```

## 沉浸式星图与疾驰

```text
10|星图进入与切页|hud show;hud collapse;hud item star_map;6;chart hud on;chart hud route;chart hud search;chart hud settings;chart hud search;chart find 1014;22;chart find 1014;3;chart open 0;6;chart status
11|星图换选与收起|chart select 0;3;chart hud settings;4;chart status;chart cancel;chart hud off;hud item star_map;3;room status
12|疾驰复核|route clear;target lock galaxy:Milky Way;target angle;lever 1;12;status;sky follow status;14;status;sky follow status;tier lock jump_galactic;lever 1;6;status;sky follow status;lever 0;tablet stop;tier auto;lever 0.5;4;status;sky follow status;res
```

## 外星系固定机位

```text
00|冷启定位到程序行星系与房间就绪|restart;tablet stop;tablet hide;hud show;hud collapse;panel hide;10;porthole attach 1 front;porthole force room;lever 0.5;tier auto;nav face window;8;room status;hud status;status;sky follow status
01|固定存档和光照|hud hide;nav face window;sun phase 60;15;status;sky follow status
08|等待绑定后固定机位|skywait;sky follow status;nav face window;12;status;shot;sun phase auto
```

## 朝向与恢复

```text
13|疾驰前向|hud hide;route clear;target lock galaxy:Milky Way;target angle;lever 1;18;status;shot
14|疾驰后向|shear curtain flip;2;status;shot
15|恢复|shear curtain normal;lever 0;tablet stop;tier auto;lever 0.5;8;status;res
```
