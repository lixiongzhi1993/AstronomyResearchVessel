-- Run with trace_processor_shell -q schedule.sql trace.pftrace.
-- Keep long endFrame examples independent from the in-app frame log.
CREATE PERFETTO TABLE flow_slices AS
SELECT s.ts,s.ts+s.dur AS stop,s.dur,s.name,t.utid,t.tid,t.name AS thr,p.name AS proc,p.pid
FROM slice s JOIN thread_track tt ON s.track_id=tt.id JOIN thread t USING(utid) JOIN process p USING(upid)
WHERE s.dur > 0 AND p.name IN ('com.spacetraveler','com.pico.spatial.runtime','com.pico.xr.openxr_runtime','com.pxr.scenarioprovider');
CREATE PERFETTO TABLE flow_largest AS
SELECT * FROM flow_slices WHERE name='endFrame' AND tid=pid AND proc='com.spacetraveler' AND dur>=100000000 ORDER BY dur DESC LIMIT 3;
CREATE PERFETTO TABLE flow_windows AS
SELECT * FROM flow_largest UNION ALL
SELECT * FROM flow_slices WHERE proc='com.spacetraveler' AND name IN ('ST/proxySample','ST/proxyModel','ST/proxyUpload','ST/windowReserve','ST/windowUpload','ST/albedoAcquire','ST/albedoBind');
CREATE PERFETTO TABLE flow_states AS
SELECT z.ts,z.ts+z.dur AS stop,z.state,t.utid,t.tid,t.name AS thr,p.name AS proc,p.pid
FROM thread_state z JOIN thread t USING(utid) JOIN process p USING(upid)
WHERE z.dur>0 AND p.name IN ('com.spacetraveler','com.pico.spatial.runtime','com.pico.xr.openxr_runtime','com.pxr.scenarioprovider');
CREATE PERFETTO TABLE flow_parts AS
SELECT a.ts AS start,a.dur,a.name,b.proc,b.thr,b.tid,b.state,min(a.stop,b.stop)-max(a.ts,b.ts) AS covered
FROM flow_windows a JOIN flow_states b ON a.ts<b.stop AND a.stop>b.ts
WHERE (a.utid=b.utid OR (a.name='endFrame' AND (b.thr IN ('Spatial_Main','Thread-5','gpu_frame_end','compositor','GPU completion','UnityGfxDeviceW','RenderThread','ST-Proxy'))));
SELECT 'threads' AS section,round(start/1e6,3) AS start_ms,name,round(dur/1e6,3) AS length_ms,proc,thr,tid,
round(sum(iif(state='Running',covered,0))/1e6,3) AS running_ms,
round(sum(iif(state GLOB 'R*' AND state != 'Running',covered,0))/1e6,3) AS ready_ms,
round(sum(iif(state='S',covered,0))/1e6,3) AS sleep_ms,
round(sum(iif(state GLOB 'D*',covered,0))/1e6,3) AS uninterruptible_ms
FROM flow_parts GROUP BY start,name,tid ORDER BY start,proc,thr;
SELECT 'cpu' AS section,round(a.ts/1e6,3) AS start_ms,round(a.dur/1e6,3) AS endFrame_ms,
s.cpu,round(100.0*sum((s.utid!=0)*(min(a.stop,s.ts+s.dur)-max(a.ts,s.ts)))/a.dur,2) AS busy_pct,
round(100.0*sum(min(a.stop,s.ts+s.dur)-max(a.ts,s.ts))/a.dur,2) AS coverage_pct
FROM flow_largest a JOIN sched s ON s.ts<a.stop AND s.ts+s.dur>a.ts AND s.dur>0 GROUP BY a.ts,s.cpu ORDER BY a.ts,s.cpu;
-- Run after schedule.sql in the same Perfetto trace processor session.
-- Bound to the largest endFrame and each worker sample.
CREATE PERFETTO TABLE flow_focus AS
SELECT * FROM (SELECT * FROM flow_largest ORDER BY dur DESC LIMIT 1)
UNION ALL SELECT * FROM flow_windows WHERE name='ST/proxySample';
CREATE PERFETTO TABLE flow_load AS
SELECT a.name,a.ts,a.dur,s.cpu,s.utid,s.priority,
min(a.stop,s.ts+s.dur)-max(a.ts,s.ts) AS spent
FROM flow_focus a JOIN sched s ON s.ts<a.stop AND s.ts+s.dur>a.ts AND s.dur>0;
SELECT 'contention' AS section,l.name,round(l.ts/1e6,3) AS start_ms,round(l.dur/1e6,3) AS length_ms,l.cpu,
coalesce(p.name,'kernel') AS proc, CASE WHEN t.tid=0 THEN 'idle' ELSE coalesce(t.name,'unknown') END AS thread,
t.tid,min(l.priority) AS min_prio,round(sum(l.spent)/1e6,3) AS run_ms
FROM flow_load l JOIN thread t ON t.utid=l.utid LEFT JOIN process p USING(upid)
GROUP BY l.name,l.ts,l.cpu,l.utid HAVING sum(l.spent)>l.dur/20 OR t.name IN ('Thread-5','ST-Proxy','Spatial_Main','AndroidUI') OR t.tid=0 ORDER BY l.ts,l.cpu,run_ms DESC;
SELECT 'fences' AS section,name,count(*) AS n FROM ftrace_event WHERE name GLOB '*fence*' GROUP BY name
UNION ALL SELECT 'fences','all_dma_fence_events',count(*) FROM ftrace_event WHERE name GLOB 'dma_fence*';
SELECT 'wakes' AS section,a.name,round(a.ts/1e6,3) AS start_ms,round(a.dur/1e6,3) AS length_ms,
t.name AS waker,t.tid AS waker_tid,round(z.dur/1e6,3) AS blocked_ms, z.blocked_function AS blocked_function
FROM flow_focus a JOIN thread_state z ON z.ts<a.stop AND z.ts+z.dur>a.ts AND z.utid=a.utid
LEFT JOIN thread t ON t.utid=z.waker_utid WHERE z.state='S' AND z.dur>20000000 ORDER BY z.ts;
-- On the same trace after schedule.sql, isolate SDK worker contention.
CREATE PERFETTO TABLE flow_over100 AS
SELECT * FROM flow_slices WHERE name='endFrame' AND tid=pid AND proc='com.spacetraveler' AND dur>100000000;
CREATE PERFETTO TABLE flow_workers AS
SELECT t.utid,t.name AS thr,t.tid,p.name AS proc,p.pid FROM thread t JOIN process p USING(upid)
WHERE p.name='com.spacetraveler' AND (t.name GLOB 'Slow*' OR t.name='EarthTexture' OR t.name='ST-Proxy');
CREATE PERFETTO TABLE flow_shares AS
SELECT a.ts,a.dur,w.thr,w.tid,s.priority,s.cpu,
min(a.stop,s.ts+s.dur)-max(a.ts,s.ts) AS spent
FROM flow_over100 a JOIN sched s ON s.ts<a.stop AND s.ts+s.dur>a.ts AND s.dur>0
JOIN flow_workers w ON w.utid=s.utid;
SELECT 'shares' AS section, round(a.ts/1e6,3) AS start_ms,round(a.dur/1e6,3) AS endFrame_ms,
round(100.0*sum(iif(t.thr GLOB 'Slow*',t.spent,0))/(4*a.dur),3) AS slow_all_cores_pct,
round(100.0*sum(iif(t.thr GLOB 'Slow*' AND t.priority<100,t.spent,0))/(4*a.dur),3) AS slow_prio_lt100_pct,
round(100.0*sum(iif(t.thr='ST-Proxy',t.spent,0))/(4*a.dur),3) AS proxy_pct,
round(100.0*sum(iif(t.thr='EarthTexture',t.spent,0))/(4*a.dur),3) AS earth_pct
FROM flow_over100 a LEFT JOIN flow_shares t USING(ts) GROUP BY a.ts ORDER BY a.ts;
SELECT 'work' AS section,round(a.ts/1e6,3) AS start_ms,round(a.dur/1e6,3) AS endFrame_ms,s.thr,s.tid,s.name,count(*) AS n,
round(sum(min(a.stop,s.stop)-max(a.ts,s.ts))/1e6,3) AS wall_overlap_ms
FROM flow_largest a JOIN flow_slices s ON s.ts<a.stop AND s.stop>a.ts AND s.proc='com.spacetraveler' AND s.thr GLOB 'Slow*'
GROUP BY a.ts,s.thr,s.name ORDER BY a.ts,wall_overlap_ms DESC;
