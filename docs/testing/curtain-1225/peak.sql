-- Runtime threads active during the single longest completed endFrame in case 12.
WITH peak AS (
 SELECT s.ts AS start, s.ts+s.dur AS stop FROM slice s
 JOIN thread_track tr ON tr.id=s.track_id
 JOIN thread t USING(utid) JOIN process p USING(upid)
 WHERE p.name='com.spacetraveler' AND t.tid=p.pid AND s.name='endFrame' AND s.dur>0
 ORDER BY s.dur DESC LIMIT 1
)
SELECT CASE WHEN p.name='com.spacetraveler' THEN 'app' ELSE t.name END AS role, z.state,
 coalesce(z.blocked_function,'') AS blocked,
 round(sum(min(stop,z.ts+z.dur)-max(start,z.ts))/1e6,3) AS ms
FROM peak, thread_state z JOIN thread t USING(utid) JOIN process p USING(upid)
WHERE z.dur>0 AND z.ts<stop AND z.ts+z.dur>start AND (
 (p.name='com.spacetraveler' AND t.tid=p.pid)
 OR (p.name='com.pico.spatial.runtime' AND t.name IN ('Spatial_Main','Thread-5'))
 OR (p.name='com.pico.xr.openxr_runtime' AND t.name='compositor'))
GROUP BY role, z.state, blocked ORDER BY role, ms DESC;
