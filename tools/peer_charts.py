"""Export the six benchmark figures from the summary CSV files (matplotlib, Microsoft YaHei)."""
import csv, sys
from pathlib import Path
import matplotlib as mpl
mpl.use('Agg')
import matplotlib.pyplot as plt
from matplotlib import font_manager
root=Path(sys.argv[1] if len(sys.argv)>1 else 'output/peer-mi14')
def data(name):
    with (root/'results'/(name+'.csv')).open(encoding='utf-8-sig') as f:
        return list(csv.DictReader(f))
def col(rows,k): return [float(r[k]) for r in rows]
charts=root/'charts'
charts.mkdir(exist_ok=True)
purple,blue,green,red,dark,muted='#6846B2','#3574BE','#108376','#C5373F','#20243E','#525B74'
mpl.rcParams.update({'font.family':['Times New Roman','Microsoft YaHei'],'font.size':16,
    'text.color':dark,'xtick.color':muted,'ytick.color':dark,'axes.edgecolor':'white','svg.fonttype':'path'})
def setup(n,title,sub):
    global fig,ax
    fig=plt.figure(figsize=(12.8,7.2),dpi=150)
    fig.text(.05,.87,'E'+str(n),color=purple,fontsize=30,weight='bold')
    fig.text(.125,.87,title,fontsize=24,weight='bold')
    fig.text(.05,.77,sub,color=muted,fontsize=15)
    ax=fig.add_axes([.205,.15,.73,.52])
    ax.tick_params(axis='both',length=0,pad=10)
    ax.grid(axis='x',color='#E3E6F0',lw=.85)
    ax.set_axisbelow(True)
def bars(labels,values,colors,units='',digits=2):
    ax.barh(labels,values,color=colors,height=.51)
    ax.invert_yaxis()
    ax.set_xlim(0,max(values)*1.27)
    for i,v in enumerate(values):
        ax.text(v+.025*max(values),i,f'{v:.{digits}f}'+units,va='center',weight='bold',color=dark)
def finish(n):
    for ext in ('svg','png'): fig.savefig(charts/f'E{n}.{ext}')
    plt.close(fig)

w=data('windows')
setup(1,'前摄基线与重复性','小米 14  /  每轮预热至少 5 秒，计时约 15 秒  /  完整分析帧率')
bars([r['trial']+'   '+('双进程' if r['mode']=='dual' else '单进程') for r in w],col(w,'fps'),
    [purple if r['mode']=='dual' else blue for r in w],' FPS')
finish(1)
m=data('model')
setup(2,'活体模型的平均推理耗时','两张固定人脸裁剪图交替输入，每个配置测量 160 次，耗时越低越好')
bars(['FP32 · CPU','FP16 · CPU','NNAPI','NNAPI 宽松精度'], col(m,'mean_ms'),[green,purple,blue,'#7D97BD'],' ms')
finish(2)
rec=data('recovery')
cam=data('camera')
setup(3,'推理服务中断后的恢复时间',f"前摄整帧均值    单进程 {float(cam[0]['mean_ms']):.2f} ms     双进程 {float(cam[1]['mean_ms']):.2f} ms")
def stack(rows,labels,keys,names,colors,unit):
    total=[0]*len(rows)
    for k,name,c in zip(keys,names,colors):
        vals=col(rows,k)
        ax.barh(labels,vals,left=total,label=name,color=c,height=.48)
        total=[a+b for a,b in zip(vals,total)]
    ax.invert_yaxis()
    ax.set_xlim(0,max(total)*1.25)
    ax.legend(loc='lower left',bbox_to_anchor=(-.03,1.0),ncol=3,frameon=False,fontsize=14)
    for i,v in enumerate(total):
        ax.text(v+.022*max(total),i,format(v,'.0f' if unit==' 帧' else '.1f')+unit,va='center',weight='bold')
stack(rec,[f'第 {i+1} 次' for i in range(len(rec))],['down_ms','ready_ms','reply_ms'],
    ['检测到断开','重连与模型就绪','首次活体回调'],[blue,purple,green],' ms')
finish(3)
loads=data('load')
t=[r for r in loads if r['cap']=='8']
setup(4,'检测线程数与响应延迟','在途上限固定为 8，每组投递 180 帧。蓝紫色条表示已完成帧的 P95 延迟')
bars([r['workers']+' 线程' for r in t],col(t,'p95_ms'),[blue,'#6074C8',purple],' ms')
for i,r in enumerate(t):
    ax.text(.02,i+.34,f"CPU   {float(r['cpu_pct']):.1f}%       200 ms 内完成   {r['timely']} / {r['submitted']}",
            transform=ax.get_yaxis_transform(),fontsize=14,va='center',color=red)
ax.set_ylim(2.62,-.5)
finish(4)
q=[next(r for r in loads if r['workers']=='1' and r['cap']==cap) for cap in ['0','8','2']]
for r in q: r['late']=int(r['done'])-int(r['timely'])
setup(5,'限制在途任务后，多少帧能按时完成？','单线程，每 33 ms 投递一帧。按时完成指从提交到检测结束不超过 200 ms')
stack(q,['无界 FIFO','上限 8','上限 2'],['timely','late','drop'],['按时完成','超时完成','拒绝接收'],[green,'#E3A04E','#D7DFED'],' 帧')
for i,r in enumerate(q):
    for k,x,c in [('timely',int(r['timely'])/2,'white'),('late',int(r['timely'])+r['late']/2,dark),('drop',int(r['done'])+int(r['drop'])/2,dark)]:
        if int(r[k]): ax.text(x,i,str(r[k]),ha='center',va='center',color=c,weight='bold',fontsize=14)
finish(5)
d=cam[1]
groups=[['prepare'],['detect'],['align_send','delivery'],['live_wait','live'],['recog_wait','embed','lookup'],['callback']]
vals=[sum(float(d[k]) for k in group) for group in groups]
pct=(vals[0]+vals[1])*100/sum(vals)
setup(6,'一帧的时间花在哪里？',f"双进程前摄   /   {d['full']} 帧均值 {sum(vals):.2f} ms   /   准备和检测合计占 {pct:.1f}%")
bars(['准备与排队','人脸检测','对齐与投递','活体与等待','身份分析与等待','回调至主线程'],vals,[blue,purple,'#96ADCE',green,'#488A9A','#C08A45'],' ms')
finish(6)
from PIL import Image
page=Image.new('RGB',(1320,1130),'#e6e6f0')
for i in range(6):
    with Image.open(charts/f'E{i+1}.png') as im:
        page.paste(im.resize((640,360),Image.Resampling.LANCZOS),(14+i%2*652,13+i//2*372))
page.save(root/'overview.png')
