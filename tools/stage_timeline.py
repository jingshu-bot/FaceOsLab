"""Stage intersections for a single app clock window and matching kernel trace."""
import csv
from html import escape
from collections import defaultdict

def timeline(out, prefix, events, frames, segments, changes, lost):
    epoch = next(r['epoch'] for r in events if r['event']=='window_start')
    by_frame = defaultdict(dict)
    for r in events:
        if r['seq'] in frames:
            by_frame[r['seq']][r['event']] = r
    tracks = []
    missing = []
    with (out/f'{prefix}-switch.csv').open('w',newline='') as f:
        w = csv.writer(f)
        w.writerow(['trial','epoch','time_ns','tid','event','cpu','prev_state'])
        for t,tid,op,cpu,state in sorted(changes):
            w.writerow([prefix,epoch,t,tid,['out','waking','in'][op],cpu,state if op==0 else ''])
    with (out/f'{prefix}-stages.csv').open('w',newline='') as f:
        w = csv.writer(f)
        w.writerow(['trial','epoch','seq','stage','pid','tid','start_ns','stop_ns','state','cpu'])
        for seq,(a,b) in frames.items():
            e = by_frame[seq]
            rows = []
            for role,done in [('detect','detect_end'),('live','live_pass'),('recog','recognized')]:
                try:
                    queued,start,end = (e[k] for k in (role+'_queued',role+'_start',done))
                    t,x,y = [int(r['t_ns']) for r in (queued,start,end)]
                    pid,tid = int(start['pid']),int(start['tid'])
                    if not (a<=t<=x<y<=b and (pid,tid)==(int(end['pid']),int(end['tid']))):
                        raise ValueError()
                except (KeyError,ValueError):
                    missing.append((seq,role))
                    continue
                parts = [(t,x,'queue','')]
                cursor = x
                for left,right,state,cpu in segments[tid]:
                    left,right = max(x,left),min(y,right)
                    if right<=left: continue
                    if left<cursor: raise ValueError('Overlapping scheduler intervals')
                    if left>cursor: parts.append((cursor,left,'unknown',''))
                    parts.append((left,right,state,cpu))
                    cursor = right
                if cursor<y: parts.append((cursor,y,'unknown',''))
                assert sum(v-u for u,v,_,_ in parts)==y-t
                for part in parts:
                    w.writerow([prefix,epoch,seq,role,pid,tid,*part])
                rows.append((role,pid,tid,parts))
            if len(rows)==3: tracks.append((b-a,seq,a,rows))
    with (out/f'{prefix}-coverage.txt').open('w') as f:
        print('lost_ftrace_bundles',lost,'complete',len(tracks),'missing',missing,file=f)
    if not tracks: raise ValueError('No aligned detection, liveness and recognition stages')
    duration,seq,a,rows = sorted(tracks)[len(tracks)//2]
    colors={'queue':'#ac92db','running':'#208574','ready':'#da563a','sleep':'#7d95c2','unknown':'#dedee9'}
    svg=['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1120 450" width="1120" height="450" font-family="Microsoft YaHei, sans-serif" fill="#242844"><rect width="1120" height="450" fill="#fafbff"/>']
    def label(x,y,value,size=15):
        svg.append(f'<text x="{x}" y="{y}" font-size="{size}">{escape(str(value))}</text>')
    label(34,42,f'{prefix}    /    帧 #{seq}    从相机交付到界面回调   {duration/1e6:.2f} ms',24)
    label(34,74,f'会话 {epoch}   ·   按整帧延迟取中间样本   ·   内核丢事件标记 {lost} 组')
    for i,text in enumerate(['任务排队','CPU 运行','就绪等待','休眠 / 阻塞','未覆盖']):
        svg.append(f'<rect x="{34+i*188}" y="99" width="16" height="16" rx="3" fill="{list(colors.values())[i]}"/>')
        label(58+i*188,113,text)
    for i in range(6):
        x=221+i*168
        svg.append(f'<path d="M{x} 150V392" stroke="#dcdfea"/>')
        label(x-9,143,f'{duration*i/5e6:.1f}')
    for i,(role,pid,tid,parts) in enumerate(rows):
        y=170+i*80
        label(34,y+12,['人脸检测','活体判断','身份识别'][i],18)
        label(34,y+37,f'PID {pid}  /  TID {tid}',13)
        for u,v,state,cpu in parts:
            left=221+(u-a)*840/duration
            width=(v-u)*840/duration
            svg.append(f'<rect x="{left}" y="{y}" width="{width}" height="22" fill="{colors[state]}"><title>{state} {cpu} · {(v-u)/1e6:.4f} ms</title></rect>')
        label(221,y+45,'     '.join(f'{title} {sum(v-u for u,v,s,_ in parts if s==k)/1e6:.3f} ms' for k,title in [('queue','排队'),('running','运行'),('ready','就绪')]),14)
    label(34,426,'横轴单位 ms。仅统计各阶段工作线程；空白为阶段以外的时间。悬停可查运行核心与片段时长。',14)
    (out/f'{prefix}-timeline.svg').write_text(''.join(svg)+'</svg>',encoding='utf-8')
