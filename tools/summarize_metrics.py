"""Offline CSV statistics; no invented experiment values. Uses Python standard library only.
Example: python tools/summarize_metrics.py results --warmup 5
"""
from pathlib import Path
import argparse, csv, json, math, statistics
from collections import defaultdict


def percentile(values, p):
    if not values: return None
    values=sorted(values)
    return values[max(0, math.ceil(len(values)*p)-1)]


def summarize(paths, warmup=0):
    report=[]
    for path in paths:
        rows=list(csv.DictReader(path.open(encoding='utf-8-sig',newline='')))
        groups=defaultdict(list)
        for row in rows:
            groups[(row['config'],row.get('epoch','0'))].append(row)
        for (config, epoch), events in groups.items():
            if not any(e['event'] in ('frame_arrival','window_start','display','verification_result') for e in events):
                continue
            start=next((int(e['t_ns']) for e in events if e['event']=='window_start'),None)
            stop=next((int(e['t_ns']) for e in events if e['event']=='window_end'),None)
            if start is not None:
                arrivals={e['seq'] for e in events if e['event']=='frame_arrival' and int(e['frame_ns'] or e['t_ns'])>=start}
                events=[e for e in events if (e['seq']=='0' or e['seq'] in arrivals) and int(e['t_ns'])>=start and (stop is None or int(e['t_ns'])<=stop)]
            display=list({e['seq']:e for e in events if e['event']=='display' and e['e2e_ms']}.values())[warmup:]
            lat=[float(e['e2e_ms']) for e in display]
            record={'file':str(path),'config':config,'epoch':epoch,'n':len(lat),'warmup_discarded':warmup}
            if lat:
                record.update(mean_ms=statistics.mean(lat),p50_ms=percentile(lat,.5),p95_ms=percentile(lat,.95))
            # A terminal decision alone does not define a sampling window.
            seconds=(stop-start)/1e9 if start and stop and stop>start else None
            detected={e['seq'] for e in events if e['event']=='detect_end'}
            full={e['seq'] for e in events if e['event']=='display' and e['e2e_ms']}
            record.update(window_s=seconds,detect_fps=len(detected)/seconds if seconds else None,
                          effective_fps=len(full)/seconds if seconds else None,
                          sample_skips=sum(e['event']=='sample_skip' for e in events),
                          waiting_for_model=sum(e['event']=='model_wait' for e in events))
            samples=[e for e in events if e['event']=='resources']
            cpu=[float(e['cpu_pct']) for e in samples if e.get('cpu_pct')]
            if samples:
                record.update(cpu_pct=statistics.mean(cpu) if cpu else None,
                              peak_pss_mb=max(int(e['pss_kb']) for e in samples)/1024,
                              slow_frames=int(samples[-1]['slow_frames']),ui_frames=int(samples[-1]['ui_frames']))
            for stage,event in [('detect','detect_end'),('live','live_pass'),('recog','recognized')]:
                values=[float(e['stage_ms']) for e in events if e['event'] in ((event,'live_fail') if stage=='live' else (event,)) and e['stage_ms']][warmup:]
                record[stage]={'n':len(values),'mean_ms':statistics.mean(values) if values else None,'p50_ms':percentile(values,.5),'p95_ms':percentile(values,.95)}
            received=[e for e in events if e['event']=='ipc_receive' and e['sent_ns'] and e['recv_ns']]
            ipc=[(int(e['recv_ns'])-int(e['sent_ns']))/1e6 for e in received][warmup:]
            record['ipc_one_way_ms']={'n':len(ipc),'mean':statistics.mean(ipc) if ipc else None,'p50':percentile(ipc,.5),'p95':percentile(ipc,.95)}
            # Each posted/start pair gives application queue wait, not kernel scheduling latency.
            by_seq=defaultdict(dict)
            for e in events: by_seq[e['seq']][e['event']]=e
            for stage in ['detect','live','recog']:
                waits=[]
                for chain in by_seq.values():
                    queued=chain.get(stage+'_queued');running=chain.get(stage+'_running')
                    if queued and running:
                        waits.append((int(running['t_ns'])-int(queued['t_ns']))/1e6)
                waits=waits[warmup:]
                record[stage+'_queue_ms']={'n':len(waits),'mean':statistics.mean(waits) if waits else None,'p95':percentile(waits,.95)}
            arrivals=sum(e['event']=='frame_arrival' for e in events)
            drops=sum(e['event'] in ('detect_drop','client_drop','busy','timeout') for e in events)
            record['sampled_arrivals']=arrivals;record['drop_or_timeout_events']=drops
            dropped_seq={e['seq'] for e in events if e['event'] in ('detect_drop','client_drop','busy','timeout')}
            record['unique_dropped_requests']=len(dropped_seq)
            record['application_drop_fraction']=len(dropped_seq)/arrivals if arrivals else None
            capacity={e['seq'] for e in events if e['event'] in ('detect_drop','client_drop','busy')}
            record['capacity_drop_pct']=100*len(capacity)/arrivals if arrivals else None
            record['timeout_events']=sum(e['event']=='timeout' for e in events)
            # Not a CameraX total drop rate: KEEP_ONLY_LATEST drops are invisible to the analyzer.
            report.append(record)
    return report


def main():
    ap=argparse.ArgumentParser(description=__doc__);ap.add_argument('path',type=Path);ap.add_argument('--warmup',type=int,default=0)
    args=ap.parse_args()
    if args.warmup<0: ap.error('warmup must be >= 0')
    paths=sorted(args.path.glob('*.csv')) if args.path.is_dir() else [args.path]
    print(json.dumps(summarize(paths,args.warmup),ensure_ascii=False,indent=2))

if __name__=='__main__': main()
