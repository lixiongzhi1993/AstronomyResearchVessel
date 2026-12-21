"""Read raw receipts for changed requirements and follow-up cases, independent of HTTP 200."""
from pathlib import Path
import csv,json,re,sys
p=Path('artifacts/rc101')
out=Path(__file__).resolve().parent
aux=p/'aux'
def read(f):return f.read_text(encoding='utf-8-sig',errors='replace')
checks=[]
def check(key,desc,condition,src):
    checks.append([key,desc,'PASS' if condition else 'REVIEW',str(src)])
def query(group,case,cmd):
    return [text for c,k,e,t,text in map(json.loads,read(aux/group/'responses.jsonl').splitlines()) if c==case and cmd==k and e==200 and 'pending=' not in text]
def seq(rows,patterns):
    it=iter(rows)
    return all(any(re.search(pattern,row) for row in it) for pattern in patterns)
def ui(folder,label,part,state=None):
    data=json.loads(read(p/folder/(label+'-ui.json')))['data']
    return any(part in v.get('name','') and (not state or state in v.get('state',[])) for v in data['controls']+data.get('content',[]))
for name in ['deniedscreen','persistscreen']:
    check('R03','教程冷启保持取消',ui('release',name,'从新手教程开始','unchecked'),name)
check('R15','火星完成',ui('release','arrival3','航点=1/1 跳过=0 已完成 1 站'),'release/arrival3-ui.json')
check('R19A','跨团航线结束','航线=已结束 · 航点=1/1 跳过=0' in read(p/'release/postPGC.log'),'release/postPGC.log')
check('R22','升级保留两扇窗',ui('upgrade','windowAfter','舷窗 2') and ui('upgrade','postUpgrade','舷窗 2'),'upgrade/postUpgrade-ui.json')
check('R23','升级前后教程选择一致',all(ui('upgrade',v,'从新手教程开始','unchecked') for v in ('unchecked','postUpdateStart')),'upgrade/postUpdateStart-ui.json')
check('R24','新版再次保存成功',ui('upgrade','verifyRestart','从新手教程开始','unchecked'),'upgrade/verifyRestart-ui.json')
for log in [p/'release/end.log',aux/'profile/log.txt',aux/'retest/log.txt',aux/'control/log.txt']:
    ll=read(log).splitlines()
    def stamp(s):return float(s.split()[0])
    def stamps(term):return [stamp(x) for x in ll if term in x]
    t=stamps('TRANSIT → IDLE 目标=无')[-1]
    first=[v for v in stamps('FLIGHT-VOICE: slow ') if abs(t-v)<2]
    shifts=[v for v in stamps('SUPERCRUISE → SUBLIGHT') if t-1<v<t+35]
    nexts=[v for v in stamps('FLIGHT-VOICE: slow ') if t+2<v<t+35]
    check('R20a','退出时选择 slow',len(first)==1,log)
    check('R20b','播报与档位同步且未重复',bool(first and shifts and abs(first[0]-shifts[0])<1 and not nexts),log)
    print(log,t,first,shifts,nexts)
bird=query('clean','L3','bird status')
check('L3','切换保持窗口且自动到期',seq(bird,['任务=绕指飞行.*手势=INDEX_POINT.*等手势剩','任务=过来等手势.*手势=无','任务=落在手上.*手势=BACK_UP','任务=落在手上.*手势=PALM_UP','任务=绕指飞行.*等手势剩','任务=巡视']) and '等手势剩' not in bird[-1],'clean/L3')
check('L4','栖杆垂直位移 12 cm 再复位',seq(query('clean','L4','bird perch'),[r'-0.55, 0.46, -0.96',r'-0.55, 0.58, -0.96',r'-0.55, 0.46, -0.96']),'clean/L4')
check('L5','改写语句逐一命中且无唤醒词忽略',seq(read(aux/'clean/log.txt').splitlines(),['BIRD-GUIDE: '+k+' ' for k in ['discseek','chatvoyagecompany','chatvoyagepair','perchmove','howpetitema']]) and '未呼叫' in query('clean','L5','bird say 过来')[0],'clean/L5')
check('BIRD1','非固定巡游航点与物体停留','栖停=true 网格=true' in read(aux/'patrol-evidence.log') and '任务=巡视停留' in read(aux/'patrol.log'),'aux/patrol.log')
check('HE05','命中与脱靶的显示状态序列',[int('背板=显示中' in l) for l in read(aux/'retry.log').splitlines() if 'tablet status' in l]==[0,1,1,1,0,0,0,0,0,0,1,1,0,0],'aux/retry.log')
for group,key,n in [('profile','T28',1),('retest','S12',1),('control','V15',1),('control','V16',2)]:
    check(key,'运行、完成、零跳站、清空草稿',seq(query(group,key,'route status'),['运行=true',f'运行=false 阶段=FINISHED 航点={n}/{n} .*跳过=0']) and seq(query(group,key,'route draft'),['航点=0 运行=false 上次结束=true 跳过=0']),group)
if (aux/'supplement.exit').exists():
    check('X01','两次复扫就绪',seq(query('supplement','X01','room status'),['READY.*演示=否']*3),'supplement')
    for key in ('X21','X22'):
        check(key,'在火星航线运行中实际接管',seq(query('supplement',key,'route status'),['运行=true.*火星','运行=false']),'supplement')
    check('X21','运行中拒绝删除','先停止自动驾驶' in query('supplement','X21','route remove 1')[0],'supplement')
    check('X22','手动杆位与全停',seq(query('supplement','X22','status'),['杆位=0.61','速度=0.0km/s.*杆位=0.50']),'supplement')
for sub in ('video','isolate'):
    check(sub+'-gpu','媒体播放不出现进程崩溃','Fatal signal' not in read(aux/sub/'log.txt'),sub+'/log.txt')
check('X03','亚光速可全停',ui('aux','stopped','0 km/s') and ui('aux','stopped','已悬停'),'aux/stopped-ui.json')
check('Z02','驾驶页超巡全停后为零速',ui('aux','cruiseResult','已悬停') and '档位=SUBLIGHT 速度=0.0km/s' in read(aux/'cruise-end.log').splitlines()[0],'aux/cruiseResult-ui.json')
check('W01','桌面沙盘装配并切换图层',seq(query('desktop','W01','starmap status'),['锚点=']) and '隐藏' in query('desktop','W01','starmap layer table off')[0] and '显示' in query('desktop','W01','starmap layer table on')[0],'desktop')
check('Y02','网页视频控制与捏合后控制条显示',seq(query('video','Y02','media status'),['phase=PAUSED','vis=false.*phase=PLAYING','vis=true.*phase=PLAYING','音量=100%']),'video')
check('Y04','定位 6 秒且恢复后从定位处继续',seq(query('verify','Y04','media status'),['phase=PAUSED.*进度=6.0','phase=PLAYING.*进度=[6-9]']),'verify')
check('M10','捏停和钳位测试全部通过','PASS' in read(aux/'pinch.log') and read(aux/'pinch.exit').strip()=='0','aux/pinch.log')
with (out/'latest.csv').open('w',encoding='utf-8-sig',newline='') as f:
    w=csv.writer(f)
    w.writerow(['case','expected','result','source'])
    w.writerows(checks)
print(len(checks),'checks. Review',[r[0] for r in checks if r[2]!='PASS'])
if any(r[2]!='PASS' for r in checks):sys.exit(1)
