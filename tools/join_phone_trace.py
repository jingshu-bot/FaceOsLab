from pathlib import Path
import argparse, collections, csv, math, statistics
from perfetto.protos.perfetto.trace.perfetto_trace_pb2 import Trace

def analyze(folder, prefix='mi160', out=None):
    out = out or folder
    out.mkdir(parents=True,exist_ok=True)
    events=list(csv.DictReader((folder/f'{prefix}-live.csv').open(encoding='utf-8-sig')))
    start,stop=[int(r['t_ns']) for r in events if r['event'].startswith('window_')]
    epochs={r['epoch'] for r in events if r['event']=='window_start'}
    if len(epochs)!=1 or stop<=start:
        raise ValueError("Expected one capture window and one epoch")
    events=[r for r in events if r['epoch'] in epochs]
    frames={r['seq']:(int(r['frame_ns']),int(r['t_ns'])) for r in events if r['event']=='display' and start<=int(r['frame_ns'])<=int(r['t_ns'])<=stop}
    tids={int(r['tid']):r['event'] for r in events if r['event'] in ['frame_arrival','detect_start','live_start','recog_start','ipc_send','ipc_receive','display']}
    changes=[]
    trace=Trace.FromString((folder/f'{prefix}-live.perfetto-trace').read_bytes())
    lost=0
    for packet in trace.packet:
        if not packet.HasField('ftrace_events'):continue
        b=packet.ftrace_events
        lost+=int(b.lost_events)
        for e in b.event:
            ts=e.timestamp
            if e.HasField('sched_switch'):
                s=e.sched_switch
                if s.prev_pid in tids: changes.append((ts,s.prev_pid,0,b.cpu,s.prev_state))
                if s.next_pid in tids: changes.append((ts,s.next_pid,2,b.cpu,0))
            elif e.HasField('sched_waking') and e.sched_waking.pid in tids:
                changes.append((ts,e.sched_waking.pid,1,b.cpu,0))
    # Slice running and ready intervals at the app window, excluding blocked time.
    on={};ready={};segments=collections.defaultdict(list)
    sleeping={}
    for ts,tid,op,cpu,state in sorted(changes):
        if op==0:
            if tid in on:
                prev,core=on.pop(tid)
                if core==cpu:segments[tid].append((prev,ts,'running',cpu))
            sleeping.pop(tid,None)
            if state in (0,256):ready[tid]=ts
            else:
                ready.pop(tid,None)
                if state in (1,2):sleeping[tid]=ts
        elif op==1:
            if tid in sleeping:segments[tid].append((sleeping.pop(tid),ts,'sleep',''))
            if tid not in on:ready.setdefault(tid,ts)
        else:
            sleeping.pop(tid,None)
            if tid in ready:segments[tid].append((ready.pop(tid),ts,'ready',''))
            on[tid]=(ts,cpu)
    def totals(tid,a,b):
        return [round(sum(max(0,min(b,y)-max(a,x)) for x,y,k,_ in segments[tid] if k==kind)/1e6,5) for kind in ('running','ready')]
    if not frames or not all(any(y > start and x < stop for x,y,_,_ in segments[t]) for t in tids):
        raise ValueError('No complete frames or missing thread intervals. Check that both files are from the same trial.')
    latency = sorted((end - begin) / 1e6 for begin, end in frames.values())
    print(prefix, len(frames), 'full frames, P50/P95 (ms)', statistics.median(latency), latency[math.ceil(.95*len(latency))-1])
    print('Rejected frames (including warm-up):', collections.Counter(r['note'] for r in events if r['event']=='task_end'))
    times = {(r['seq'],r['event']): int(r['t_ns']) for r in events}
    for first, last in [('recog_start','recognized'), ('recog_model_end','recognized'), ('recognized','display')]:
        delays = [(times[seq,last] - times[seq,first])/1e6 for seq in frames if (seq,first) in times and (seq,last) in times]
        if delays:
            print(first, 'to', last, 'P50 (ms)', statistics.median(delays))
    from stage_timeline import timeline
    timeline(out,prefix,events,frames,segments,changes,lost)
    with (out/f'{prefix}-scheduled.csv').open('w',newline='') as f:
        wr=csv.writer(f)
        wr.writerow(['seq','tid','role','begin_ns','end_ns','running_ms','ready_ms'])
        for seq,(a,b) in [('all',(start,stop)),*frames.items()]:
            for tid,role in tids.items():
                row=[seq,tid,role,a,b,*totals(tid,a,b)]
                if seq=='all':print(row)
                wr.writerow(row)

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description="Join a phone trial with its matching Perfetto trace.")
    parser.add_argument('prefix', nargs='?', default='mi160', help='File prefix before -live.csv')
    parser.add_argument('--folder', type=Path, default=Path('output'))
    parser.add_argument('--out', type=Path)
    args = parser.parse_args()
    analyze(args.folder, args.prefix, args.out)
