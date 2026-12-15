-- Perfetto gfx + android.surfaceflinger.frametimeline, one visible KDE desktop.
-- Desktop buffer updates include cursor/panel changes. Never count a latch alone.
WITH desktop AS (
  SELECT DISTINCT a.ts + a.dur AS t
  FROM actual_frame_timeline_slice a
  JOIN slice c ON c.name = 'commit ' || a.display_frame_token
  JOIN slice l ON l.ts BETWEEN c.ts AND c.ts + c.dur
              AND l.name LIKE 'latchBuffer%DesktopSessionActivity%BLAST%'
  WHERE a.layer_name IS NULL AND a.dur > 0
    AND a.present_type IN ('On-time Present','Early Present','Late Present')
), density AS (
  SELECT t, count(*) OVER (
    ORDER BY t RANGE BETWEEN CURRENT ROW AND 1000000000 FOLLOWING
  ) AS n FROM desktop
), playback AS (
  -- Three consecutive 3 s clips. Skip the first second of sustained activity.
  SELECT min(t) AS start_ns FROM density WHERE n > 40
), sample AS (
  SELECT t, lag(t) OVER (ORDER BY t) AS prev
  FROM desktop, playback
  WHERE t BETWEEN start_ns + 1000000000 AND start_ns + 9000000000
)
SELECT count(*) AS updates, min(t) AS first_ns, max(t) AS last_ns,
       round((count(*) - 1) * 1e9 / (max(t) - min(t)), 2) AS desktop_fps,
       round(max(t - prev) / 1e6, 3) AS max_gap_ms
FROM sample HAVING max(t) - min(t) >= 7900000000;
