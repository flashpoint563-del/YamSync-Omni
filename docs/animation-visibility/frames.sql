-- Perfetto Trace Processor. Use a 4 s trace and the same 3 s window for each scene.
-- doFrame counts callbacks on the main thread. DrawFrame counts RenderThread
-- draws, including any unrelated UI work in the app. Neither measures display FPS.
SELECT
    COUNT(*) FILTER (
        WHERE s.name GLOB 'Choreographer#doFrame*' AND t.tid = p.pid
    ) AS do_frame,
    COUNT(*) FILTER (
        WHERE s.name GLOB 'DrawFrame*' AND t.name = 'RenderThread'
    ) AS draw_frame
FROM slice s
JOIN thread_track tr ON s.track_id = tr.id
JOIN thread t USING (utid)
JOIN process p USING (upid)
WHERE p.name = 'io.github.audiz.yandexdownloader'
    AND s.ts BETWEEN trace_start() + 500000000 AND trace_start() + 3500000000;
