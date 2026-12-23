create temp view win as select start_ts+3000000000 lo,start_ts+6000000000 hi from trace_bounds;
create temp view app as select upid from process where name='io.github.audiz.yandexdownloader';
create temp view f as select a.*, d.ts+d.dur shown from actual_frame_timeline_slice a join app using(upid) left join actual_frame_timeline_slice d on d.display_frame_token=a.display_frame_token and d.layer_name is null and d.dur>0,win where a.layer_name like '%MainActivity%' and a.dur>0 and a.ts>=lo and a.ts<hi;
create temp view vals as select t.name,ts,value,lag(value) over(partition by t.id order by ts) prev from process_counter_track t join app using(upid) join counter c on c.track_id=t.id,win where ts>=lo and ts<hi and t.name in ('RenderRate','Heap size (KB)','mem.rss');
create temp view presents as select shown,(shown-lag(shown) over(order by shown))/1e6 gap from (select distinct shown from f where shown is not null and present_type!='Dropped Frame');
select count(*) frames, (select round((count(*)-1)*1.0e9/(max(shown)-min(shown)),2) from presents) fps, sum(shown is null) unpaired, sum(present_type='Dropped Frame') dropped, sum(jank_type like '%App Deadline Missed%') misses, sum(present_type='Late Present') late, sum(jank_type like '%Buffer Stuffing%') stuffed,
round(percentile(dur/1e6,50),2) ft50,round(percentile(dur/1e6,95),2) ft95,round(percentile(dur/1e6,99),2) ft99,
(select round(percentile(gap,50),2) from presents) gap50,(select round(percentile(gap,95),2) from presents) gap95,(select round(percentile(gap,99),2) from presents) gap99,
(select round(sum(min(ts+dur,hi)-max(ts,lo))/3e6,2) from sched join thread using(utid) join app using(upid),win where ts<hi and ts+dur>lo and dur>0) cpu_ms_s,
(select round(sum(min(ts+dur,hi)-max(ts,lo))/3e6,2) from sched join thread using(utid) join app using(upid) join process using(upid),win where ts<hi and ts+dur>lo and dur>0 and tid=pid) main_ms_s,
(select round(sum(min(ts+dur,hi)-max(ts,lo))/3e6,2) from sched join thread using(utid) join app using(upid),win where ts<hi and ts+dur>lo and dur>0 and thread.name='RenderThread') rt_ms_s,
(select round(sum(max(value-prev,0))/3072,2) from vals where name='Heap size (KB)') heap_growth_mib_s,
(select round(avg(value)/1048576,1) from vals where name='mem.rss') rss_mib,
(select count(*) from slice s join thread_track tt on tt.id=s.track_id join thread using(utid) join app using(upid),win where ts>=lo and ts<hi and s.name glob '* GC' and dur>0) gc,
(select group_concat(distinct round(value,2)) from vals where name='RenderRate') render_hz,
(select round((max(value)-min(value)),0) from counter c join counter_track t on t.id=c.track_id where t.name='batt.charge_uah') charge_delta_uah,
(select sum(value) from stats where severity='data_loss' and value>0) loss
from f;
