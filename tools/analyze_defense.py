"""Rebuild the defense experiments from recorded events. No third-party dependencies."""
import argparse
import csv
import hashlib
import json
import math
from collections import defaultdict
from pathlib import Path
from statistics import mean, median




def read(path):
    with path.open(encoding='utf-8-sig', newline='') as f:
        return list(csv.DictReader(f))


def save(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)


def dist(xs):
    s = sorted(xs)
    return dict(n=len(s), mean=mean(s), min=s[0], max=s[-1],
                p50=median(s), p95=s[math.ceil(.95*len(s))-1])


def camera(root, out, name):
    events = read(root / (name+'-live.csv'))
    start, = [int(e['t_ns']) for e in events if e['event']=='window_start']
    stop, = [int(e['t_ns']) for e in events if e['event']=='window_end']
    frames = defaultdict(dict)
    for e in events:
        if e['seq']=='0':
            continue
        key = (e['epoch'], e['seq'])
        if e['event']=='display':
            assert 'display' not in frames[key]
        frames[key][e['event']] = e
    rows = []
    for (epoch, seq), f in frames.items():
        d = f.get('display')
        if not d or not start <= int(d['frame_ns']) <= int(d['t_ns']) <= stop:
            continue
        assert all(f[k]['frame_ns']==d['frame_ns'] for k in
                   ['frame_arrival','detect_end','live_pass','recog_model_end','recognized'])
        times = dict(arrival=int(d['frame_ns']), prep=int(f['detect_post']['t_ns']),
                     queue=int(f['detect_start']['t_ns']), detect=int(f['detect_end']['t_ns']),
                     send=int(f['ipc_receive']['sent_ns']), binder=int(f['ipc_receive']['recv_ns']),
                     pre_live=int(f['live_start']['t_ns']), live=int(f['live_pass']['t_ns']),
                     pre_model=int(f['recog_start']['t_ns']), model=int(f['recog_model_end']['t_ns']),
                     post_model=int(f['recognized']['t_ns']), ui=int(d['t_ns']))
        stamps = list(times.values())
        parts = {k:(b-a)/1e6 for k,a,b in zip(list(times)[1:], stamps, stamps[1:])}
        total = (stamps[-1]-stamps[0])/1e6
        assert min(parts.values()) >= 0 and abs(total-sum(parts.values())) < 1e-6
        assert abs(total-float(d['e2e_ms'])) < .001
        rows.append(dict(epoch=epoch, seq=seq, **parts, total=total,
                         recog=parts['model']+parts['post_model'],
                         prep_to_detect=parts['prep']+parts['queue'],
                         transfer_to_model=sum(parts[k] for k in ['send','binder','pre_live','live','pre_model'])))
    save(out/(name+'-stages.csv'),rows)
    sched = {r['role']:r for r in read(root/(name+'-scheduled.csv')) if r['seq']=='all'}
    assert all(int(s['begin_ns'])==start and int(s['end_ns'])==stop for s in sched.values())
    return dict(seconds=(stop-start)/1e9, frames=len(rows), sched=sched,
                ms={k:dist(r[k] for r in rows) for k in list(rows[0])[2:]})


def work(root, out):
    groups = defaultdict(list)
    for r in read(root/'mi160-work.csv'):
        groups[(int(r['threads']),int(r['capacity']),int(r['round']))].append(r)
    assert len(groups)==12
    rounds = []
    stats = {}
    deadlines = (100,150,200,250,300,400,500)
    for t,c in sorted({(t,c) for t,c,_ in groups}):
        combined = []
        block = []
        for i in range(1,4):
            raw = groups[t,c,i]
            assert len(raw)==len({r['seq'] for r in raw})==90
            (a,b,cpu), = {(int(r['start']),int(r['finish']),float(r['cpu_ms'])) for r in raw}
            elapsed = (b-a)/1e9
            ms = [(int(r['end'])-int(r['submitted']))/1e6 for r in raw if r['end']]
            combined.extend(ms)
            block.append(dict(threads=t, capacity=c, trial=i, sent=len(raw), done=len(ms),
                              dropped=len(raw)-len(ms), seconds=elapsed, cpu_ms=cpu,
                              fps=len(ms)/elapsed, cpu_pct=cpu/(10*elapsed), p95=dist(ms)['p95'],
                              **{f'by_{d}':sum(v<=d for v in ms) for d in deadlines}))
        rounds.extend(block)
        s = sum(r['seconds'] for r in block)
        cpu = sum(r['cpu_ms'] for r in block)
        stats[f'{t}/{c}'] = dict(response_ms=dist(combined), dropped=270-len(combined),
                                 fps=len(combined)/s, cpu_pct=cpu/(10*s), cpu_per_frame=cpu/len(combined),
                                 trial_fps=dist(r['fps'] for r in block),
                                 by_ms={str(d):sum(r[f'by_{d}'] for r in block) for d in deadlines})
    save(out/'work-rounds.csv',rounds)
    return stats

def ipc(root, out):
    rows = []
    for path in sorted((root/'benchmarks/extra-20261215/raw').glob('IPC-*.csv')):
        es = read(path)
        a,b = [int(e['t_ns']) for e in es if e['event'] in ('window_start','window_end')]
        times = [(int(e['t_ns'])-int(e['frame_ns']))/1e6 for e in es
                 if e['event']=='display' and a<=int(e['frame_ns'])<=int(e['t_ns'])<=b]
        recorded = json.loads(path.with_suffix('.json').read_text(encoding='utf8'))
        assert recorded['valid'] and recorded['full']==len(times)
        assert abs(mean(times)-recorded['mean'])<.001
        rows.append(dict(file=path.name, mode=recorded['config'].split('_')[0],
                         n=len(times), latency=mean(times), fps=len(times)*1e9/(b-a),
                         pss=recorded['memory'], binder=recorded['ipc']))
    assert len(rows)==6
    save(out/'ipc-rounds.csv',rows)
    return {mode:{k:dist(r[k] for r in rows if r['mode']==mode)
                  for k in ('latency','fps','pss','binder')} for mode in ['single','dual']}


def paired(rows):
    items = defaultdict(dict)
    for r in rows:
        assert r['faces']=='1'
        key = r['id'],r['round']
        assert r['variant'] not in items[key]
        items[key][r['variant']]=r
    assert len(items)==66 and len({k[0] for k in items})==22
    changes = faster = 0
    by_image = defaultdict(list)
    for (img,_),pair in items.items():
        a,b = pair['0'], pair['1']
        changes += (float(a['live_score'])>=.70)!=(float(b['live_score'])>=.70)
        diff = float(a['live_ms'])-float(b['live_ms'])
        faster += diff>0
        by_image[img].append(diff)
    assert all(len(v)==3 for v in by_image.values())
    probes = [r for r in rows if r['variant']=='0' and r['round']=='1']
    pad = {r['id']:(r['pad_label'],float(r['live_score']),r['match']) for r in probes if r['pad_label']}
    known = [r for r in probes if r['role']=='test' and r['expected']!='_unknown']
    unknown = [r for r in probes if r['role']=='test' and r['expected']=='_unknown']
    return dict(version=rows[0]['version'],old=dist(float(p['0']['live_ms']) for p in items.values()),
                new=dist(float(p['1']['live_ms']) for p in items.values()),faster=faster,
                faster_images=sum(mean(v)>0 for v in by_image.values()),changed=changes,pad=pad,
                correct_known=sum(r['match']==r['expected'] for r in known),known=len(known),
                rejected_unknown=sum(r['match']=='未知身份' for r in unknown),unknown=len(unknown))


def trials(out):
    records = []
    manifests = set()
    for i in range(1,6):
        folder = out/f'run{i}'
        for phase in ['course','paired']:
            log = (folder/(phase+'.log')).read_bytes()
            assert b'PASS:' in log and b'FAIL:' not in log
        manifests.add(hashlib.sha256((folder/'manifest.json').read_bytes()).hexdigest())
        r, = read(folder/'recovery.csv')
        assert len({int(r[k]) for k in ('main_pid','before_pid','after_pid')})==3
        ts = [int(r[k+'_ns']) for k in ['start','down','ready','callback']]
        assert sorted(ts)==ts
        p = paired(read(folder/'paired.csv'))
        assert p['version']=='1.6.1'
        burst = read(folder/'burst.csv')
        records.append(dict(trial=i,main=r['main_pid'],before=r['before_pid'],after=r['after_pid'],
                            down=(ts[1]-ts[0])/1e6, ready=(ts[2]-ts[0])/1e6, result=(ts[3]-ts[0])/1e6,
                            old=p['old']['mean'],new=p['new']['mean'],changed=p['changed'],
                            faster_images=p['faster_images'],faster=p['faster'],
                            correct_known=p['correct_known'],rejected_unknown=p['rejected_unknown'],
                            burst17=sum(bool(row['end_ns']) for row in burst if row['capacity']=='17'),
                            burst2=sum(bool(row['end_ns']) for row in burst if row['capacity']=='2')))
    assert len(manifests)==1
    save(out/'emulator-rounds.csv',records)
    return dict(recovery_ms=dist(r['result'] for r in records),
                old_ms=mean(r['old'] for r in records),new_ms=mean(r['new'] for r in records),
                wins=sum(r['new']<r['old'] for r in records),
                changed=sum(r['changed'] for r in records),last=p,manifest=manifests.pop())

def compare(rows):
    old = [int(r['old_ns'])/1e6 for r in rows]
    new = [int(r['new_ns'])/1e6 for r in rows]
    return dict(old=dist(old),new=dist(new),wins=sum(a>b for a,b in zip(old,new)),
                saved_ms=dist(a-b for a,b in zip(old,new)))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root',type=Path,default=Path('output'))
    parser.add_argument('--out',type=Path,default=Path('output/audit/20261217'))
    args = parser.parse_args()
    root, out = args.root, args.out
    query = read(root/'mi161-index.csv')
    rotation = read(root/'mi160-transform.csv')
    report = dict(camera={n:camera(root,out,n) for n in ['mi160','mi161-solo']},
                  ipc=ipc(root,out),work=work(root,out),emulator=trials(out),
                  prior=paired(read(root/'audit/20261216/paired.csv')),
                  query=compare(query),transform=compare(rotation),
                  by_angle={str(a):compare([r for r in rotation if int(r['rotation'])==a])
                            for a in [0,90,180,270]},
                  query_order={name:compare([r for r in query if int(r['round'])%2==i])
                               for i,name in enumerate(['old_first','new_first'])})
    (out/'summary.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print('Recomputed E1-E6 and five independent invocations:',out/'summary.json')


if __name__=='__main__':
    main()
