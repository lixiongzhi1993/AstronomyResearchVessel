-- Only completed app main-thread endFrame slices. One row per slice and thread.
-- SPAN_JOIN requires disjoint intervals within each partition (verified by replay).
CREATE PERFETTO TABLE frames AS
SELECT s.ts, s.dur, t.utid AS main, s.id AS frame
FROM slice s JOIN thread_track tr ON tr.id=s.track_id
JOIN thread t USING(utid) JOIN process p USING(upid)
WHERE p.name='com.spacetraveler' AND t.tid=p.pid AND s.name='endFrame' AND s.dur>0
ORDER BY s.ts;
CREATE PERFETTO TABLE observed AS
SELECT z.ts,z.dur,z.state,t.utid,CASE WHEN p.pid=t.tid THEN 'app' ELSE t.name END AS role
FROM thread_state z JOIN thread t USING(utid) JOIN process p USING(upid)
WHERE z.dur>0 AND (
 (p.name='com.spacetraveler' AND t.tid=p.pid)
 OR (p.name='com.pico.spatial.runtime' AND t.name IN ('Spatial_Main','Thread-5'))
 OR (p.name='com.pico.xr.openxr_runtime' AND t.name='compositor'))
ORDER BY t.utid,z.ts;
CREATE VIRTUAL TABLE clipped USING SPAN_JOIN(frames,observed PARTITIONED utid);
SELECT f.frame,f.ts,f.dur,c.role,c.utid,sum(c.dur) AS covered,
sum(CASE WHEN c.state='Running' THEN c.dur ELSE 0 END) AS running,
sum(CASE WHEN c.state IN ('R','R+') THEN c.dur ELSE 0 END) AS runnable,
sum(CASE WHEN c.state='S' THEN c.dur ELSE 0 END) AS sleeping
FROM clipped c JOIN frames f ON f.frame=c.frame
WHERE c.role!='app' OR c.utid=f.main
GROUP BY f.frame,c.role,c.utid ORDER BY f.ts,c.role;
