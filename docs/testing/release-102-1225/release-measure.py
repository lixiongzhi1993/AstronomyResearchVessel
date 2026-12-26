from pathlib import Path
import sys, re, csv, math, statistics as st, json
from collections import defaultdict
out=Path(__file__).resolve().parents[3] / 'artifacts/rel102-1225'
folder=out/sys.argv[1] if len(sys.argv)>1 else out/'release'
rows=list(csv.DictReader((folder/'samples.csv').open(encoding='utf-8-sig')))
offset=st.median(float(r['epoch'])-float(r['uptime']) for r in rows)
marks={n:float(t) for t,n in [s.strip().split() for s in (folder/'release-marks.txt').read_text().splitlines()]}
if folder.name=='release':
 log=(folder/'live.log').read_text(encoding='utf-8-sig',errors='replace').splitlines()
 starts=[float(x.split()[0]) for x in log if 'ROUTE: 开始' in x and '1014' in x]
 if starts:
    marks['pgcStartReal']=starts[-1]
    arrived=[float(x.split()[0]) for x in log if ('DOCK: 停靠 chart:group/1014/' in x or ('ROUTE: 航线完成' in x and '1014' in x)) and float(x.split()[0])>starts[-1]]
    if arrived: marks['pgcArrive']=arrived[0]
src=defaultdict(list)
windows={}
for file in sorted(folder.glob('*.jsonl')):
 if file.stem=='extra':continue
 for line in file.read_text(encoding='utf-8-sig').splitlines():
    try:r=json.loads(line)
    except ValueError: continue
    if not isinstance(r,dict) or 'samples_ns' not in r: continue
    assert r['frames']>=len(r['samples_ns'])
    windows[r['session'],r['time_ms']]=r
for (_,t),v in sorted(windows.items(),key=lambda r:r[0][1]):
 assert v['frames']==len(src[v['session']])+len(v['samples_ns']), (v['time_ms'],len(src[v['session']]), v['frames'],len(v['samples_ns']))
 for end,delta,body in v['samples_ns']:
    if delta>0:src[v['session']].append((offset+end/1e9,delta/1e6,body/1e6,v['session']))
allframes=sorted(row for frames in src.values() for row in frames)
assert allframes
def write(n,r):
 if not r:return
 with (out/(folder.name+'-'+n+'.csv')).open('w',encoding='utf-8-sig',newline='') as f:
    w=csv.DictWriter(f,list(r[0]));w.writeheader();w.writerows(r)
stats=[]
def make(label,frames):
 if not frames:return
 dt=sorted(x[1] for x in frames);n=len(dt)
 def low(m):return round(1000/st.mean(dt[-math.ceil(n/m):]),2) if n>=m else ''
 def pct(p):return round(dt[math.ceil(n*p)-1],3)
 osdata=[x for x in rows if frames[0][0]<=float(x['epoch'])<=frames[-1][0]]
 def measure(k,fn=max):
    a=[float(x[k]) for x in osdata if x[k]]
    return round(fn(a),2) if a else ''
 stats.append(dict(scene=label,n=n,seconds=round(sum(dt)/1000,2),mean_Hz=low(1),low1=low(100),low01=low(1000),p50_ms=pct(.5),p95_ms=pct(.95),p99_ms=pct(.99),max_ms=pct(1),gt50=sum(x>50 for x in dt),gt100=sum(x>100 for x in dt),body_avg_ms=round(st.mean(x[2] for x in frames),2),samples=len(osdata),pss_mean_MiB=measure('pss_mib',st.mean),pss_peak_MiB=measure('pss_mib'),rss_peak_MiB=measure('rss_mib'),cpu_pct_one_core=measure('cpu_pct_one_core',st.mean),thermal=measure('thermal')))
phases=[("1.0.1 双窗对照","v101-start","v101-end"),("1.0.2 双窗对照","v102-start","v102-end"),("1.0.2 双窗复测","v102b-start","v102b-end"),
 ('单窗静置','home','idleEnd'),('截图开销','idleEnd','step-window'),('舷窗新增和保存','step-window','step-tabs2'),('驾驶与帮助','step-tabs2','step-books'),('唱片与商店','step-books','step-media'),('首次进入媒体与授权','step-media','playSample'),('本机播放与截图','playSample','backMedia'),('导航准备','step-flight','startMars'),('火星启航','startMars','flying'),('飞行途中','flying',25),('火星接近及落位','navAgain','navEnd'),('重启到座舱','beforeRestart','steadyStart'),('双窗静置','steadyStart','steadyEnd'),('重校准和返回','finalSettings','disableSettings'),('跨团在航','pgcStartReal','pgcArrive'),('两窗对照','twoWindows','stableEnd'),('冷启动原包','freshStart','freshReady'),('热启动对照','warmIdle','warmDone')]
if folder.name=='upgrade':
 for name in ('v101','v102','v102b'):
    if name+'-start' not in marks:continue
    for i in range(6):
        key=name+'-interval'+str(i)
        marks[key]=marks[name+'-start']+2.5+10*i
        phases.append((f'{name} 第{i+1}个10秒',key,10))
for j,g in enumerate(src.values(),1): make(f'会话 {j}',g)
rare=[]
buckets=[]
for label,a,b in phases:
 if a not in marks or (isinstance(b,str) and b not in marks):continue
 l,h=marks[a],marks[b] if isinstance(b,str) else marks[a]+b
 frames=[x for x in allframes if x[0]-x[1]/1000>=l and x[0]<h]
 make(label,frames)
 if folder.name=='upgrade' and '双窗' in label and frames:
    missed=[x for x in frames if x[1]>25]
    short=[x for x in missed if x[2]<8]
    buckets.append(dict(scene=label,n=len(frames),le25=sum(x[1]<=25 for x in frames),
        gt25_to42=sum(25<x[1]<=42 for x in frames),gt42_to59=sum(42<x[1]<=59 for x in frames),
        gt59=sum(x[1]>59 for x in frames),gt25pct=round(100*len(missed)/len(frames),2),
        priorBodyUnder8OfGt25=len(short),priorBodyUnder8Pct=round(100*len(short)/len(missed),2) if missed else '',
        priorBodyWorst_ms=round(max(x[2] for x in frames),3)))
 for t,d,body,session in frames:
    if d>50:rare.append(dict(scene=label,end=round(t,4),interval_ms=round(d,3),prior_body_ms=round(body,3),session=session))
if folder.name=='release' and 'pgcArrive' in marks:
 swaps=[float(l.split()[0]) for l in (folder/'live.log').read_text(encoding='utf-8-sig',errors='replace').splitlines() if 'SKY-FOLLOW: 已换上' in l and marks['pgcStartReal'] <=float(l.split()[0])<marks['pgcArrive']]
 print('swap count',len(swaps))
 for near,label in [(True,'在航换图前后各1秒'),(False,'在航其余时间')]:
    w=[x for x in allframes if x[0]-x[1]/1000>=marks['pgcStartReal'] and x[0]<marks['pgcArrive'] and any(abs(x[0]-t)<1 for t in swaps)==near]
    make(label,w)
    if w:
       stats[-1]['seconds']=round(sum(x[1] for x in w)/1000,2)
       for key in list(stats[-1])[13:]:stats[-1][key]=''
       stats[-1]['samples']=''
make('全样本',allframes)
write('stats',stats);write('slow',rare);write('buckets',buckets)
print('sessions',len(src),'windows',len(windows),'numeric gpu windows',sum(w.get('gpu_pct') is not None for w in windows.values()))
for r in stats:
 print(r['scene'],*[r[k] for k in ['n','mean_Hz','p95_ms','p99_ms','max_ms','gt50','gt100','pss_peak_MiB']])
