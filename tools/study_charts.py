"""Plot 1.8.0 phone exports: python tools/study_charts.py FIXED_DIR [DAILY_DIR STRESS_DIR]."""
import csv
import sys
from pathlib import Path
import matplotlib as mpl
mpl.use('Agg')
import matplotlib.pyplot as plt

ink,muted,blue,teal,purple,red='#20243E','#535C78','#2C6EBB','#087E72','#714CC0','#C23446'
mpl.rcParams.update({'font.family':['Times New Roman','Microsoft YaHei'],'font.size':15,
                     'text.color':ink,'xtick.color':muted,'ytick.color':ink,'axes.edgecolor':'none',
                     'svg.fonttype':'path','axes.unicode_minus':False})


def data(path):
    with path.open(encoding='utf-8-sig',newline='') as f:
        return list(csv.DictReader(f))


def setup(title,subtitle):
    fig=plt.figure(figsize=(13.6,6.8))
    fig.text(.046,.883,title,fontsize=24,weight='bold')
    fig.text(.046,.797,subtitle,fontsize=15,color=muted)
    axes=[]
    for x in [.174,.624]:
        ax=fig.add_axes([x,.145,.32,.505])
        ax.set_axisbelow(True)
        ax.grid(axis='x',color='#E2E5F1',lw=1)
        ax.tick_params(axis='both',length=0,pad=12)
        axes.append(ax)
    return fig,axes


def save(fig,out):
    fig.savefig(out.with_suffix('.png'),dpi=155)
    fig.savefig(out.with_suffix('.svg'))
    plt.close(fig)


def fixed(folder):
    rows=[r for r in data(folder/'rounds.csv') if r['period_ms']=='33']
    if sum(r['round']=='all' and int(r['planned'])==300 for r in rows)!=4:
        raise ValueError('Expected a complete five-round study')
    fig,axes=setup('高负载下，哪种方案等待更短、按时完成更多？',
                   '小米 14   /   固定输入每 33 ms 一帧   /   单线程、两个在途名额   /   每组 5 轮，共 300 帧')
    labels=['原始配置','只改检测尺度','只改调度','两项同时启用']
    for j,(key,title) in enumerate([('p95_ms','完成帧 P95（ms） · 越低越好'),('pct200','200 ms 内完成比例 · 越高越好')]):
        ax=axes[j]
        ax.set_title(title,fontsize=16,pad=19,loc='left',color=ink)
        ax.set_ylim(3.5,-.5)
        ax.set_yticks(range(4),labels if j==0 else ['']*4)
        ax.set_xlim((65,238) if j==0 else (25,89))
        ax.set_xticks([80,120,160,200] if j==0 else [30,45,60,75])
        for i,(variant,c) in enumerate(zip(['base','algorithm','system','both'],[muted,blue,teal,purple])):
            group=[r for r in rows if r['variant']==variant]
            vals=[float(r[key]) for r in group if r['round']!='all']
            val=float(next(r[key] for r in group if r['round']=='all'))
            ax.plot([min(vals),max(vals)],[i,i],lw=4,color=c,alpha=.35,solid_capstyle='round')
            ax.scatter(vals,[i]*len(vals),s=47,color=c,alpha=.5)
            ax.scatter(val,i,s=128,marker='D',color=c,edgecolor='white',lw=1.3,zorder=4)
            label=f'{val:.2f}' if j==0 else f'{val:.1f}%'
            ax.annotate(label,(max(vals+[val]),i),xytext=(12,0),textcoords='offset points',
                        va='center',color=red if (j,i) in [(0,3),(1,1)] else ink,weight='bold')
    fig.text(.046,.035,'圆点表示单轮，菱形表示五轮合并结果。按时率分母含被拒绝和被替换的帧。',fontsize=13,color=muted)
    save(fig,folder/'fixed-tradeoff')


def camera(daily,stress):
    fig,axes=setup('前摄实测：每秒有多少帧能在 200 ms 内返回？',
                   '小米 14   /   原始 640 检测模型   /   每种策略轮换 3 轮，每轮计时约 15 秒   /   单位：帧/秒')
    names=['原有限流','最新帧优先','固定双线程']
    for j,folder in enumerate([daily,stress]):
        rows=data(folder/'camera-rounds.csv')
        ax=axes[j]
        ax.set_title(['日常采样（120 ms）','不限速压力测试'][j],fontsize=17,pad=20,loc='left',color=ink)
        ax.set_ylim(2.55,-.55)
        ax.set_yticks(range(3),names if j==0 else ['']*3)
        ax.set_xlim(-.3,18)
        ax.set_xticks([0,4,8,12,16])
        for i,(policy,c) in enumerate(zip(['BASE','LATEST','DUAL'],[muted,teal,purple])):
            group={r['round']:int(r['by200'])/float(r['seconds']) for r in rows if r['policy']==policy}
            vals=[group[str(k)] for k in range(1,4)]
            val=group['all']
            ax.plot([min(vals),max(vals)],[i,i],lw=4,color=c,alpha=.33,solid_capstyle='round')
            ax.scatter(vals,[i]*3,s=60,color=c,alpha=.6)
            ax.scatter(val,i,s=130,marker='D',color=c,edgecolor='white',lw=1.3,zorder=4)
            ax.annotate(f'{val:.2f}',(max(vals+[val]),i),xytext=(12,0),textcoords='offset points',
                        va='center',color=ink,weight='bold')
    fig.text(.046,.035,'圆点表示单轮，菱形表示三轮合并结果。计时从相机回调至界面收到结果，帧数不代表通过核验的人次。',fontsize=13,color=muted)
    save(fig,stress/'camera-comparison')


if __name__=='__main__':
    fixed(Path(sys.argv[1]))
    if len(sys.argv)==4:
        camera(Path(sys.argv[2]),Path(sys.argv[3]))
