"""Validate and summarize a single jointFixed or jointSmoke export. Standard library only."""
import argparse
import csv
from collections import Counter, defaultdict
from math import ceil
from pathlib import Path
from statistics import median


def group(rows, *cols):
    groups = defaultdict(list)
    for row in rows:
        groups[tuple(row[c] for c in cols)].append(row)
    return groups


def p95(items):
    return sorted(items)[ceil(.95 * len(items)) - 1]


def require(ok, msg):
    if not ok:
        raise ValueError(msg)


def report(folder):
    def read(name):
        with (folder / (name+'.csv')).open(encoding='utf-8-sig', newline='') as f:
            return list(csv.DictReader(f))
    meta = (folder/'device.txt').read_text(encoding='utf-8').strip()
    n = int(meta.split('rounds=')[-1])
    require(n in (1,5), 'Unexpected round count')
    lines = ['# 固定输入对照', '', meta, '',
             '**流程检查，仅用于验证代码，不作为设备性能结论。**' if n == 1 else '每个条件 5 轮，按时率分母为该条件全部计划帧。',
             '', '## 算法优化', '', (folder/'quality.txt').read_text().strip(), '']
    alg = read('algorithm')
    pairs = group(alg,'round','sample')
    require(len(pairs)==5*n, 'Missing samples')
    for pair in pairs.values():
        require([r['size'] for r in pair]==['640','480'], 'Unpaired size')
    for size in ['640','480']:
        rows = [r for r in alg if r['size']==size]
        ms = [int(r['detect_ns'])/1e6 for r in rows]
        lines.append(f"- {size}：检测 P50 / P95 {median(ms):.2f} / {p95(ms):.2f} ms，人数符合构造预期 {sum(r['expected']==r['faces'] for r in rows)}/{len(rows)}。")
    diff = [abs(float(a['live'])-float(b['live'])) for a,b in pairs.values() if a['live'] and b['live']]
    lines.append(f"- 两种尺度的单人活体分数最大差 {max(diff):.5f}，综合判定变化 {sum(a['decision']!=b['decision'] for a,b in pairs.values())} 对。")
    live = read('live')
    require(len(live)==(4 if n==1 else 40*n),'Missing live pairs')
    lines.append(f"- 活体图 {len(live)} 对，原图 / 合并图中位耗时 " +
                 ' / '.join(f"{median(int(r[k]) for r in live)/1e6:.3f}" for k in ['base_ns','fused_ns']) +
                 f" ms，阈值翻转 {sum(r['flip']=='true' for r in live)} 对。")
    lines += ['', '两张公开照片及其变换仅作一致性对照，未标注攻击类型。', '', '## 系统优化：进程间传图', '',
              '每次传输 56,832 字节，计至接收方拿到两组数组，另列含内容校验的往返时间。', '']
    ipc = group(read('transfer'),'mode')
    require({('local',),('binder',)}<=set(ipc),'Missing IPC mode')
    for (mode,),rows in ipc.items():
        require(len(rows)==100*n, 'Incomplete IPC comparison')
        ms = [int(r['input_ns'])/1e6 for r in rows]
        ack = [int(r['ack_ns'])/1e6 for r in rows]
        lines.append(f"- {mode}：{len(ms)} 次，就绪 P50 / P95 {median(ms):.3f} / {p95(ms):.3f} ms，往返 P50 {median(ack):.3f} ms。")
    if ('shared',) not in ipc:
        lines.append('- 本次无共享内存数据。')
    lines += ['', '## 联合验证', '', '单进程固定图：检测、裁剪、活体、特征和临时模板比对。始终计算特征以便对照；不触发业务核验。', '',
              '|间隔 ms|配置|按时 / 计划|按时率|完成 P95 ms|排队 P95 ms|拒绝 / 替换|CPU %|三帧确认次数|',
              '|---:|---|---:|---:|---:|---:|---:|---:|---:|']
    joint = read('joint')
    require(len({r['candidate'] for r in joint})==1,'Mixed algorithms')
    groups = group(joint,'period_ms','variant')
    details = []
    for period in ['120','33']:
        for variant in ['base','algorithm','system','both']:
            runs = group(groups[period,variant],'round')
            require(set(runs)=={(str(i+1),) for i in range(n)}, 'Incomplete rounds')
            expected = 6 if n==1 else 18 if period=='120' else 60
            for (rnd,),run in runs.items():
                require([int(r['seq']) for r in run]==list(range(expected)), 'Frame sequence mismatch')
                for i,r in enumerate(run):
                    require(int(r['target_ns'])==int(run[0]['target_ns'])+i*int(period)*1000000,'Bad input cadence')
                    require(r['status'] in ('done','reject','evict'),'Unexpected frame outcome')
                    if r['status']=='evict':
                        by = int(r['evicted_by'])
                        require(i<by<len(run) and run[by]['arrival_ns'] and int(run[by]['arrival_ns'])<=int(r['retired_ns'])<=int(run[by]['decision_ns']), 'Invalid eviction time')
            for rnd,rows in [(k[0],v) for k,v in runs.items()]+[('all',groups[period,variant])]:
                done = [r for r in rows if r['status']=='done']
                require(done, 'No finished frames')
                times = [(int(r['end_ns'])-int(r['arrival_ns']))/1e6 for r in done]
                waits = [(int(r['start_ns'])-int(r['arrival_ns']))/1e6 for r in done]
                lag = [(int(r['arrival_ns'])-int(r['target_ns']))/1e6 for r in rows]
                first = [r for r in rows if r['seq']=='0']
                cpu = sum(int(r['cpu_ms']) for r in first)
                pct = cpu*1e8/sum(int(r['wall_ns']) for r in first)
                counts = Counter(r['status'] for r in rows)
                timely = sum(t<=200 for t in times)
                rate = 100*timely/len(rows)
                confirms = sum(r['confirmed']=='true' for r in done)
                details.append([period,variant,rnd,len(rows),len(done),timely,rate,sum(t<=100 for t in times),
                                p95(times),p95(waits),counts['reject'],counts['evict'],pct,cpu/len(done),max(lag),
                                sum(r['who']!=r['sample'] for r in done),sum(r['decision']=='live_fail' for r in done),confirms])
                if rnd=='all':
                    lines.append(f"|{period}|{variant}|{timely}/{len(rows)}|{rate:.1f}%|{p95(times):.2f}|{p95(waits):.2f}|{counts['reject']} / {counts['evict']}|{pct:.1f}|{confirms}|")
    lines += ['', 'base 为原始配置，algorithm 只改算法，system 只改调度，both 同时启用。按时指从实际到达到计算完成 ≤ 200 ms；CPU 以单核为 100%。各轮投递偏差、100 ms 对照及身份一致性见 rounds.csv。']
    with (folder/'rounds.csv').open('w',encoding='utf-8',newline='') as f:
        writer = csv.writer(f)
        writer.writerow('period_ms variant round planned done by200 pct200 by100 p95_ms wait_p95_ms reject evict cpu_pct cpu_ms_per_done max_lag_ms identity_diff live_fail confirmations'.split())
        writer.writerows(details)
    (folder/'report.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
    print(folder/'report.md')


if __name__ == '__main__':
    p = argparse.ArgumentParser()
    p.add_argument('folder',type=Path)
    report(p.parse_args().folder)
