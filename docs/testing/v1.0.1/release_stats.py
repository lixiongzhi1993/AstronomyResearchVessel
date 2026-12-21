"""Run from project root with the isolated signed-build capture."""
import csv, json, statistics, math, sys
from collections import defaultdict, Counter
from pathlib import Path
from bisect import bisect_left

root = Path(sys.argv[1] if len(sys.argv)>1 else "artifacts/rc101/release")
out = Path(__file__).resolve().parent
marks = {s:float(t) for t,s in (x.split() for x in (root/"release-marks.txt").read_text().splitlines())}
osrows = list(csv.DictReader((root/"samples.csv").open(encoding="utf-8-sig")))
offset = statistics.median(float(i["epoch"])-float(i["uptime"]) for i in osrows)
raw = [json.loads(l) for l in (root/"after-restart.jsonl").read_text().splitlines()]
groups, counts = defaultdict(list), Counter()
for r in raw:
    for end,delta,body in r["samples_ns"]:
        groups[r["session"]].append((offset+end/1e9,delta/1e6,body/1e6,end))
    counts[r["session"]] += len(r["samples_ns"])
    assert counts[r["session"]]==r["frames"]
assert len(groups)==2
def write(name,data):
    with (out/name).open("w",encoding="utf-8-sig",newline="") as f:
        w=csv.DictWriter(f,list(data[0]))
        w.writeheader()
        w.writerows(data)
stats, rare, bins = [], [], []
bands = [16.67,33.34,50,66.67,83.34,100,150,250,500,1000]
limits = ["le_"+str(v) for v in bands]+["gt_1000"]
def make(label,rows):
    dt=sorted(x[1] for x in rows)
    n=len(dt)
    def low(m):
        return round(1000/statistics.mean(dt[-math.ceil(n/m):]),2) if n>=m else ""
    def pct(p):return round(dt[math.ceil(n*p)-1],3)
    osdata=[x for x in osrows if rows[0][0]<=float(x["epoch"])<=rows[-1][0]]
    def stat(k,fn=max):
        a=[float(x[k]) for x in osdata if x[k]]
        return round(fn(a),2) if a else ""
    slow=[x for x in rows if x[1]>50]
    stats.append(dict(scene=label,n=n,seconds=round(sum(dt)/1000,3),mean_Hz=low(1),low1=low(100),low01=low(1000),
        p50_ms=pct(.5),p95_ms=pct(.95),p99_ms=pct(.99),max_ms=pct(1),gt50=len(slow),pct_gt50=round(100*len(slow)/n,2),gt100=sum(x>100 for x in dt),
        gt50_prev_body_gt20=sum(x[2]>20 for x in slow),gt50_prev_body_ge_half=sum(x[2]>=x[1]/2 for x in slow),
        samples=len(osdata),pss_mean_MiB=stat("pss_mib",statistics.mean),pss_peak_MiB=stat("pss_mib"),rss_peak_MiB=stat("rss_mib"),
        cpu_pct_one_core=stat("cpu_pct_one_core",statistics.mean),thermal_max=stat("thermal")))
    hist=Counter(bisect_left(bands,x) for x in dt)
    bins.append(dict(scene=label,n=n,**{key:hist[i] for i,key in enumerate(limits)}))
ranges = [
    [("监测开启与返回","home"),("首页单窗静置","idleEnd"),("首页截图","window"),("新建舷窗","flightApp"),("驾驶帮助唱片商店","mediaApp"),
     ("媒体首次挂载授权","playSample"),("本地视频含截图","backMedia"),("返回与导航准备","startMars"),("火星启航","flying"),
     ("火星途中","flying",25),("飞行截图与界面","navAgain"),("火星接近与到站","navEnd"),("离开导航","end")],
    [("冷启至开始探索","persistbegin"),("进舱与录音权限窗","persistMic-response"),("拒绝录音后恢复","steadyStart"),("双窗静置","steadyEnd"),
     ("双窗截图","finalSettings"),("校准与返回","disableSettings")]]
for j,(uid,rows) in enumerate(groups.items()):
    make("会话"+str(j+1),rows)
    used=0
    for key,name,*more in ranges[j]:
        hi=marks[name]+sum(more)
        begin=used
        while used<len(rows) and rows[used][0]<hi:
            end,delta,body,ns=rows[used]
            if delta>50:
                rare.append(dict(session=j+1,scene=key,epoch=round(end,4),interval_ms=round(delta,4),previous_body_ms=round(body,4),end_ns=ns))
            used+=1
        if begin<used: make(key,rows[begin:used])
    assert used==len(rows)
make("全样本",sum(groups.values(),[]))
write("release-stats.csv",stats)
write("release-bins.csv",bins)
write("release-slow.csv",sorted(rare,key=lambda x:-x["interval_ms"]))

# At the cutoff, break equal intervals by sample time. Low Hz is invariant to ties.
ordered=sorted(rare,key=lambda r:(-r["interval_ms"],r["end_ns"]))
n=stats[-1]['n']
tail=[]
for div in (100,1000):
    count=math.ceil(n/div)
    assert len(ordered)>=count
    for name in dict.fromkeys(x['scene'] for x in rare):
        selected=[x for x in ordered[:count] if x['scene']==name]
        tail.append(dict(slowest_pct=100/div,scene=name,n=len(selected),total_n=count,
            share_pct=round(100*len(selected)/count,2),
            sum_ms=round(sum(x['interval_ms'] for x in selected),2),
            prev_body_gt20=sum(x["previous_body_ms"]>20 for x in selected)))
write('release-tail.csv',tail)
