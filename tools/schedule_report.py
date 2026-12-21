"""Analyze device-exported scheduling CSV. Usage: python tools/schedule_report.py schedule.csv"""
import argparse
import csv
import math
from collections import Counter, defaultdict
from pathlib import Path
from statistics import median


def summarize(rows, deadline):
    timings = sorted((r['end_ns']-r['arrival_ns']) / 1e6 for r in rows if r['status']=='done')
    waits = sorted((r['start_ns']-r['arrival_ns']) / 1e6 for r in rows if r['status']=='done')
    counts = Counter(r['status'] for r in rows)
    clocks = [r for r in rows if r['seq']==0]
    seconds = sum(r['wall_ns'] for r in clocks)/1e9
    cpu_ms = sum(r['cpu_ms'] for r in clocks)
    assert len(timings) and set(counts) <= {'done','reject','skip','evict'}
    return dict(inputs=len(rows), done=len(timings), skipped=counts['skip'], evicted=counts['evict'],
                rejected=counts['reject'], p50_ms=round(median(timings), 2),
                p95_ms=round(timings[math.ceil(len(timings)*.95)-1], 2),
                wait_p95_ms=round(waits[math.ceil(len(waits)*.95)-1], 2),
                fps=round(len(timings)/seconds,2), cpu_pct=round(cpu_ms/seconds/10,2),
                cpu_ms_per_frame=round(cpu_ms/len(timings),2),
                **{'by_'+str(d):sum(t<=d for t in timings) for d in sorted({100,150,200,250,400,deadline})},
                on_time_pct=round(sum(t<=deadline for t in timings)*100/len(rows),2),
                two_workers=sum(r['workers']==2 for r in rows),
                max_input_lag_ms=round(max(r['arrival_ns']-r['target_ns'] for r in rows)/1e6,2))


PROFILES = {
    'HIGH': [('high',45,33)],
    'MEDIUM': [('medium',24,67)],
    'LOW': [('low',9,200)],
    'BURST': [('before',6,200),('burst',45,33),('after',10,200)],
}


def timeline(load):
    offset = 0
    for phase, count, period in PROFILES[load]:
        for _ in range(count):
            yield phase, offset
            offset += period * 1_000_000


def analyze(path, deadline):
    trials = defaultdict(list)
    groups = defaultdict(list)
    with path.open(encoding='utf-8-sig', newline='') as f:
        reader = csv.DictReader(f)
        legacy = 'load' not in reader.fieldnames
        compact = 'interval_ns' not in reader.fieldnames
        for row in reader:
            r = {k:v if k in ('status','policy','load','phase') else int(v) for k,v in row.items()}
            if legacy:
                r.update(load='HIGH', phase='high')
            trials[(r['load'], r['round'], r['policy'])].append(r)
            groups[r['load'], r['policy']].append(r)
    policies = ('BASE','LATEST','DUAL') if compact else ('ABCDE' if legacy else 'ABCDEFG')
    assert trials
    for load in {key[0] for key in trials}:
        rounds = {n for l,n,p in trials if l==load}
        assert rounds == set(range(1, max(rounds)+1))
        for n in rounds:
            assert {p for l,i,p in trials if (l,i)==(load,n)} == set(policies)
    by_round = []
    stages = []
    for (load,trial,policy),block in sorted(trials.items()):
        expected = list(timeline(load))
        assert [r['seq'] for r in block] == list(range(len(expected)))
        assert len({(r['wall_ns'],r['cpu_ms']) for r in block})==1
        for r,(phase,offset) in zip(block, expected):
            assert r['target_ns']==block[0]['target_ns']+offset and r['phase']==phase
            assert r['arrival_ns']>=r['target_ns']
            assert r['workers'] in ((1,2) if policy=='E' else (2,) if policy in ('F','G','DUAL') else (1,))
            if compact:
                assert r['status']!='skip' or policy=='DUAL'
                assert r['status']!='evict' or policy=='LATEST'
            if r['status']=='done':
                assert r['arrival_ns']<=r['start_ns']<r['end_ns']<=block[0]['target_ns']+r['wall_ns']
            else:
                assert r['start_ns']==r['end_ns']==0
        by_round.append(dict(load=load,trial=trial,policy=policy,**summarize(block,deadline)))
        for phase,_,_ in PROFILES[load]:
            part=[r for r in block if r['phase']==phase]
            elapsed=[r['end_ns']-r['arrival_ns'] for r in part if r['status']=='done']
            stages.append(dict(load=load,trial=trial,policy=policy,phase=phase,inputs=len(part),
                               done=len(elapsed),on_time=sum(t<=deadline*1e6 for t in elapsed),
                               two_workers=sum(r['workers']==2 for r in part),
                               last_workers=part[-1]['workers'],
                               config=''.join(str(r['workers']) for r in part)))
    summary=[dict(load=l,policy=p,**summarize(groups[l,p],deadline)) for l,p in sorted(groups)]
    for suffix, data in [('summary',summary),('rounds',by_round),('stages',stages)]:
        with path.with_name(f'{path.stem}-{deadline}ms-{suffix}.csv').open('w',newline='',encoding='utf-8-sig') as f:
            w=csv.DictWriter(f,fieldnames=list(data[0]))
            w.writeheader()
            w.writerows(data)
    print('Load Policy Done P95(ms) CPU(%) FPS On-time/total at', deadline,'ms')
    for row in summary:
        print(row['load'],row['policy'],row['done'],row['p95_ms'],row['cpu_pct'],row['fps'],
              str(row['by_'+str(deadline)])+'/'+str(row['inputs']))


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('path',type=Path)
    parser.add_argument('--deadline',type=int,default=200)
    args=parser.parse_args()
    if args.deadline<=0:
        parser.error('deadline must be positive')
    analyze(args.path,args.deadline)
