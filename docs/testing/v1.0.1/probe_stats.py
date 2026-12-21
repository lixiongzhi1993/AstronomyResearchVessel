"""Recompute low frame groups with the same callback alignment as qa_frame_stats."""
import sys, csv
from pathlib import Path
from collections import Counter, defaultdict
from bisect import bisect_left
from statistics import mean
from math import ceil
sys.path.insert(0,'tools/perf')
import qa_frame_stats as qa
root=Path('artifacts/rc101/aux')
out=Path(__file__).resolve().parent
groups=defaultdict(list)
for k in sys.argv[1:] or ('profile','retest','control'):
    for row in qa.parse(root/k):
        groups[row[0]].append(row)
fields=['case','n','seconds','mean_Hz','low1','low01','p50_ms','p95_ms','p99_ms','max_ms','gt20','pct_gt20','gt50','gt100','prev_mean','prev_p95','prev_max','gt20_body_gt20','gt20_gap_gt20','gt20_largest_slice']
def record(name,rows):
    if not rows:return
    with (out/name).open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.DictWriter(f,list(rows[0]))
        w.writeheader()
        w.writerows(rows)
wrappers={'systemCruise','cruiseSkyUpdate','starDustBake','starDustSwap'}
def salient(r):
    body=r[5]
    if body<=20: return '前帧体≤20ms'
    slices={k:v for k,v in r[-1].items() if k not in wrappers}
    label=max(slices,key=slices.get,default='mixed')
    return label if slices.get(label,0)>.25*body else '混合或未细分'
stats,bins,top=[],[],[]
bands=[16.67,33.34,50,66.67,83.34,100,150,250,500,1000]
names=['le_'+str(v) for v in bands]+['gt_1000']
allrows=[r for group in groups.values() for r in group]
for case,rows in [*groups.items(),('所有标记窗口',allrows)]:
    slow=[r for r in rows if r[4]>50]
    tail=sorted(rows,key=lambda r:-r[4])[:ceil(len(rows)/100)]
    count=Counter(salient(r) for r in slow)
    hist=Counter(bisect_left(bands,r[4]) for r in rows)
    bins.append(dict(case=case,n=len(rows),**{key:hist[i] for i,key in enumerate(names)}))
    if case!='所有标记窗口':
        for x in sorted(slow,key=lambda r:-r[4])[:8]:
            top.append(dict(case=case,pid=x[1],seq=x[2],wallEndMs=x[3],ms=round(x[4],3),previous_body_ms=round(x[5],3),outside_previous_ms=round(x[7],3),lead=salient(x),top_slices_ms=' '.join(f'{k}={v:.2f}' for k,v in sorted(x[-1].items(),key=lambda kv:-kv[1])[:7])))
    extra=dict(gt50_body_gt20=sum(x[5]>20 for x in slow),gt50_gap_gt20=sum(x[7]>20 for x in slow),
               gt50_brief_body_long_gap=sum(x[7]>20 and x[5]<=20 for x in slow),
               gt50_body_ge_half=sum(x[5]>=x[4]/2 for x in slow),
               gt50_lead=' '.join(f'{k}={v}' for k,v in count.most_common()),
               worst1_lead=' '.join(f'{k}={v}' for k,v in Counter(salient(x) for x in tail).most_common()) if len(rows)>=100 else '')
    stat=dict(zip(fields,[case,*[round(x,3) if isinstance(x,float) else x for x in qa.metrics(rows)]]))
    stats.append(dict(**stat,**extra))
record('probe-stats.csv',stats)
record('probe-bins.csv',bins)
record('probe-worst.csv',top)
