"""Summarize attended Android front-camera experiments, without mixing sampling rates."""
import argparse
import csv
import re
from collections import defaultdict
from pathlib import Path
from statistics import median, mean
from math import ceil

NAMES = {'BASE':'原有限流','LATEST':'最新帧优先','DUAL':'固定双线程'}


def read_window(path):
    with path.open(encoding='utf-8-sig',newline='') as f:
        rows=list(csv.DictReader(f))
    begin, = [r for r in rows if r['event']=='window_start']
    end, = [r for r in rows if r['event']=='window_end']
    a,b = int(begin['t_ns']),int(end['t_ns'])
    if b<=a or begin['epoch']!=end['epoch']:
        raise ValueError('Inconsistent measurement window: '+path.name)
    by_seq=defaultdict(dict)
    cpu=[]
    for r in rows:
        t=int(r['t_ns'])
        if not (a<=t<=b) or r['epoch']!=begin['epoch']:
            continue
        if r['event']=='resources' and r['cpu_pct']:
            cpu.append(float(r['cpu_pct']))
        if int(r['seq'])>0:
            by_seq[r['seq']].setdefault(r['event'],r)
    elapsed=(b-a)/1e9
    frames=[]
    for events in by_seq.values():
        first=events.get('frame_arrival',events.get('sample_skip'))
        if first and a<=int(first['frame_ns'])<=b:
            frames.append(events)
    def count(event):
        return sum(event in e for e in frames)
    times=[]
    stage=[]
    for e in frames:
        if 'display' in e:
            d=e['display']
            if int(d['frame_ns'])<a or int(d['frame_ns'])>int(d['t_ns']):
                raise ValueError('Incorrect frame clock')
            times.append((int(d['t_ns'])-int(d['frame_ns']))/1e6)
            names=('detect_queued','detect_start','detect_end','display')
            if all(k in e for k in names):
                stamps=[int(d['frame_ns'])]+[int(e[k]['t_ns']) for k in names]
                if stamps==sorted(stamps):
                    stage.append([(y-x)/1e6 for x,y in zip(stamps,stamps[1:])])
    return dict(seconds=elapsed,callbacks=len(frames),skips=count('sample_skip'),
                submitted=count('detect_queued'),dropped=count('detect_drop'),
                detected=count('detect_end'),quality_stop=count('task_end'),live_fail=count('live_fail'),
                live_pass=count('live_pass'),errors=count('error'),full=len(times),
                by200=sum(t<=200 for t in times)),times,cpu,stage


def summarize(folder):
    meta=(folder/'device.txt').read_text(encoding='utf-8').strip()
    phase, = re.findall(r'cameraDaily|cameraStress',meta)
    data={}
    for r in range(1,4):
        for p in NAMES:
            path=folder/f'{phase}-r{r}-{p}-live.csv'
            if path.exists():
                data[r,p]=read_window(path)
    if not data:
        raise ValueError('No completed windows')
    lines=['# 前摄调度对照 · '+('日常 120 ms' if phase=='cameraDaily' else '不限速压力测试'),
           '',meta,'',f'已采集 {len(data)} / 9 个窗口，有完整回调的窗口 {sum(v[0]["full"]>0 for v in data.values())} 个。每次单独预热，按帧号去重。','',
           '|策略|窗口数|检测|活体未通过|完整帧|200 ms 内|按时帧/秒|P50 ms|P95 ms|CPU %|',
           '|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|']
    def stats(times,cpu):
        return (round(median(times),2) if times else '—',
                round(sorted(times)[ceil(.95*len(times))-1],2) if times else '—',
                round(mean(cpu),2) if cpu else '—')
    keys=list(next(iter(data.values()))[0])
    with (folder/'camera-rounds.csv').open('w',encoding='utf-8',newline='') as f:
        w=csv.writer(f)
        w.writerow(['round','policy',*keys,'p50_ms','p95_ms','cpu_pct','cpu_samples'])
        for (r,p),(v,t,c,_) in data.items():
            w.writerow([r,p,*v.values(),*stats(t,c),len(c)])
        for p,name in NAMES.items():
            runs=[v for (r,k),v in data.items() if k==p]
            if not runs:
                continue
            totals={k:sum(v[k] for v,_,_,_ in runs) for k in keys}
            times=[t for _,ts,_,_ in runs for t in ts]
            cpu=[c for _,_,cs,_ in runs for c in cs]
            w.writerow(['all',p,*totals.values(),*stats(times,cpu),len(cpu)])
            cells=[name,len(runs),totals['detected'],totals['live_fail'],totals['full'],
                   totals['by200'],round(totals['by200']/totals['seconds'],2),*stats(times,cpu)]
            lines.append('|'+'|'.join(map(str,cells))+'|')
    lines+=['','完整帧从相机回调计到界面收到识别结果，不代表身份通过。按时帧/秒为 200 ms 内返回帧数除以计时窗口总秒数。CPU 为双进程合计，按有效采样点均值统计。窗口结束时尚未返回的帧不计入完整帧。','',
            '各策略按轮换顺序拍摄，无法保证光照、姿态和输入速率完全相同。未完成或无完整回调的窗口需单独核实。']
    lines+=['','## 完整帧分段均值（ms）','','仅统计带有全部事件且时间有序的完整帧。入队前包含相机帧转换，检测后包括裁剪、通信、活体、身份和回调。排队指应用任务等待，不代表内核就绪等待。','',
            '|轮次|策略|分段帧数|入队前|排队|检测|检测后至回调|','|---|---|---:|---:|---:|---:|---:|']
    for (r,p),(_,_,_,parts) in data.items():
        cells=[str(r),NAMES[p],str(len(parts))]
        cells+=([f'{mean(col):.2f}' for col in zip(*parts)] if parts else ['—']*4)
        lines.append('|'+'|'.join(cells)+'|')
    (folder/'camera-report.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
    print('\n'.join(lines))


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('folder',type=Path)
    summarize(parser.parse_args().folder)
