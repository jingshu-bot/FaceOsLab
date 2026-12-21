"""Summarize a single matched fixed-input study and camera study. No external packages."""
import argparse
import csv
from collections import Counter, defaultdict
from math import ceil
from pathlib import Path
from statistics import mean, median

p = argparse.ArgumentParser()
p.add_argument('root', type=Path, nargs='?', default=Path('output/peer-mi14'))
p.add_argument('--fixed')
p.add_argument('--camera')
args = p.parse_args()
root = args.root
out = root / 'results'
out.mkdir(exist_ok=True)

def study(name, pattern):
    candidates = [d for d in root.glob(name or 'peer-*') if (d/'complete.txt').exists() and list(d.glob(pattern))]
    if len(candidates) != 1:
        raise ValueError(f'Expected one complete {pattern} folder. Specify --fixed and --camera.')
    return candidates[0]

def read(path):
    with path.open(encoding='utf-8-sig') as f:
        return list(csv.DictReader(f))

def save(name, rows):
    with (out/(name+'.csv')).open('w',encoding='utf-8-sig', newline='') as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        for row in rows:
            w.writerow({k:round(v,5) if isinstance(v,float) else v for k,v in row.items()})
    if len(rows)<20:
        print(name, (out/(name+'.csv')).read_text(encoding='utf-8-sig'))

def p95(nums):
    return sorted(nums)[ceil(len(nums)*.95)-1]

def diff(row, a, b):
    return (int(row[b])-int(row[a]))/1e6

fixed = study(args.fixed, 'model.csv')
model = read(fixed/'model.csv')
providers = (fixed/'providers.txt').read_text()
baseline = {r['input']:float(r['score']) for r in model if r['variant']=='FP32'}
summary = []
for v in dict.fromkeys(r['variant'] for r in model):
    rows = [r for r in model if r['variant']==v]
    assert len({(r['round'],r['iteration']) for r in rows}) == len(rows)
    times = [int(r['ns'])/1e6 for r in rows]
    summary.append(dict(variant=v, n=len(rows), mean_ms=mean(times), median_ms=median(times),
        p95_ms=p95(times), max_score_delta=max(abs(float(r['score'])-baseline[r['input']]) for r in rows),
        flips=sum((float(r['score'])>=.7)!=(baseline[r['input']]>=.7) for r in rows),
        nnapi_profile=any(line.startswith(v+' {') and 'NnapiExecutionProvider/' in line for line in providers.splitlines())))
save('model',summary)

loads = defaultdict(list)
def load_stats(rows):
    valid = [r for r in rows if r['end']]
    end = [diff(r,'arrival','end') for r in valid]
    wait = [diff(r,'arrival','begin') for r in valid]
    trials = {r['round']:r for r in rows}
    assert len(rows)==60*len(trials) and min(wait)>=0
    wall = sum(int(r['wall_ns']) for r in trials.values())/1e9
    tail = [max(0,(max(int(r['end']) for r in valid if r['round']==k)-int(t['arrival']))/1e6) for k,t in trials.items()]
    return dict(workers=rows[0]['threads'], cap=rows[0]['capacity'], submitted=len(rows),done=len(valid),
                drop=len(rows)-len(valid), timely=sum(t<=200 for t in end),p95_ms=p95(end),wait95_ms=p95(wait),
                fps=len(valid)/wall,cpu_pct=sum(int(t['cpu_ms']) for t in trials.values())/10/wall,
                drain_ms=mean(tail), jitter95_ms=p95([diff(r,'target','arrival') for r in rows]))
rounds=[]
for file in sorted(fixed.glob('load-*.csv')):
    rows=read(file)
    r=rows[0]
    rounds.append(dict(trial=r['round'],**load_stats(rows)))
    loads[r['threads'],r['capacity']].extend(rows)
assert len(rounds)==15 and len(loads)==5
save('load-rounds',rounds)
save('load',[load_stats(x) for x in loads.values()])
recover=[]
for path in sorted(root.glob('recovery-*.csv')):
    r,=read(path)
    assert len({r[k] for k in ['main_pid','before_pid','after_pid']})==3
    recover.append(dict(run=path.stem, main=r['main_pid'], before=r['before_pid'], after=r['after_pid'],
        down_ms=diff(r,'start_ns','down_ns'),ready_ms=diff(r,'down_ns','ready_ns'),
        reply_ms=diff(r,'ready_ns','callback_ns'),total_ms=diff(r,'start_ns','callback_ns')))
save('recovery',recover)

cam = study(args.camera, 'camera-*.csv')
device = (cam/'complete.txt').read_text()
assert device == (fixed/'complete.txt').read_text()
print(device, fixed, cam)
stages = ['prepare','detect','align_send','delivery','live_wait','live','recog_wait','embed','lookup','callback']
all_frames, windows = [], []
for i,mode in enumerate(['dual','single','single','dual','dual','single'],1):
    data = read(cam/f'camera-{i}-{mode}.csv')
    start, = [int(r['t_ns']) for r in data if r['event']=='window_start']
    stop, = [int(r['t_ns']) for r in data if r['event']=='window_end']
    assert stop - start >= 15e9
    grouped=defaultdict(dict)
    counts=Counter()
    resources=[]
    for r in data:
        if not start <= int(r['t_ns']) <= stop: continue
        kind=r['event']
        if kind=='resources': resources.append(r)
        if int(r['seq'])<=0 or int(r['frame_ns'] or start)<start: continue
        counts[kind]+=1
        grouped[int(r['seq'])][kind]=r
    frames=[]
    for seq,g in grouped.items():
        if 'display' not in g: continue
        def t(k): return int(g[k]['t_ns'])
        req=g['ipc_receive']
        marks=[int(g['display']['frame_ns']), t('detect_start'),t('detect_end'),int(req['sent_ns']),
               int(req['recv_ns']),t('live_start'),t('live_pass'),t('recog_start'),t('recog_model_end'),
               t('recognized'),t('display')]
        assert marks[0]<=t('detect_post')<=marks[1]
        assert marks==sorted(marks) and int(g['ipc_send']['sent_ns'])==marks[3]
        assert (g['display']['pid']!=req['pid'])==(mode=='dual')
        spans={k:(b-a)/1e6 for k,a,b in zip(stages,marks,marks[1:])}
        total=(marks[-1]-marks[0])/1e6
        assert abs(total-sum(spans.values()))<1e-6 and abs(total-float(g['display']['e2e_ms']))<1e-6
        frames.append(dict(trial=i,mode=mode,seq=seq,main=g['display']['pid'],service=req['pid'],
            det_tid=g['detect_start']['tid'],live_tid=g['live_start']['tid'],rec_tid=g['recog_start']['tid'],
            total=total,convert_to_post=(t('detect_post')-marks[0])/1e6,
            post_to_start=(marks[1]-t('detect_post'))/1e6,**spans))
    assert len(frames)==counts['display'] and frames, f'No complete frames in window {i}'
    all_frames.extend(frames)
    windows.append(dict(trial=i,mode=mode,seconds=(stop-start)/1e9,arrived=counts['frame_arrival'],
        detected=counts['detect_end'],skip=counts['sample_skip'],live_fail=counts['live_fail'],
        failures=sum(counts[k] for k in ('error','timeout','busy','client_drop','detect_drop')),
        full=len(frames),fps=len(frames)*1e9/(stop-start),p95_ms=p95([r['total'] for r in frames]),
        mean_ms=mean(r['total'] for r in frames),delivery_ms=mean(r['delivery'] for r in frames),
        cpu_pct=mean(float(r['cpu_pct']) for r in resources if r['cpu_pct']),
        pss_peak_mib=max(int(r['pss_kb']) for r in resources)/1024))
save('frames',all_frames)
save('windows',windows)
modes=[]
for mode in ('single','dual'):
    f=[r for r in all_frames if r['mode']==mode]
    w=[r for r in windows if r['mode']==mode]
    tt=[r['total'] for r in f]
    modes.append(dict(mode=mode,full=len(f),fps=len(f)/sum(r['seconds'] for r in w),
        mean_ms=mean(tt),p50_ms=median(tt),p95_ms=p95(tt),cpu_pct=mean(r['cpu_pct'] for r in w),
        peak_mib=max(r['pss_peak_mib'] for r in w),
        convert_to_post=mean(r['convert_to_post'] for r in f),post_to_start=mean(r['post_to_start'] for r in f),
        **{k:mean(r[k] for r in f) for k in stages}))
save('camera',modes)
