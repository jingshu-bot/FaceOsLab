import matplotlib.pyplot as plt
from matplotlib.font_manager import FontProperties
import csv
from pathlib import Path
fig,ax=plt.subplots(figsize=(9,5.35),dpi=180)
c=FontProperties(fname='C:/Windows/Fonts/msyh.ttc',size=14)
t=FontProperties(fname='C:/Windows/Fonts/times.ttf',size=14)
d=list(csv.DictReader(open("output/mi160-scales.csv",encoding="utf-8-sig")))
ax.axhline(.70,color="#867399",linestyle='--',linewidth=1.4)
for label,marker,color,legend in [('',"o","#9671cf","无真假标签"),("bona_fide","s","#147e70","真人样本"),("attack","X","#ae375c","攻击样本")]:
 r=[s for s in d if s['pad']==label and s['fused']]
 ax.scatter([float(s['width'])*100 for s in r],[float(s['fused']) for s in r],c=color,marker=marker,s=78 if label else 46,alpha=.94 if label else .68,label=legend,edgecolors="white",linewidths=.5)
ax.text(54,.72,'0.70',color="#65527d",ha='right',fontproperties=t)
ax.annotate("误放样本",xy=(28.29,.996),xytext=(35,.84),color="#ae375c",fontproperties=c,arrowprops=dict(arrowstyle='->',color="#ae375c"))
ax.set(xlim=(0,55),ylim=(-.05,1.08))
ax.set_xlabel("人脸宽度占画面宽度的比例（%）",fontproperties=c)
ax.set_ylabel("活体分数",fontproperties=c)
ax.set_axisbelow(True)
ax.grid(axis='y',color='#ebe7f4')
for key in ['right','top']:ax.spines[key].set_visible(False)
for key in ['left','bottom']:ax.spines[key].set_color('#cbc3da')
for k in ax.get_xticklabels()+ax.get_yticklabels():k.set_fontproperties(t)
ax.legend(loc='lower center',bbox_to_anchor=(.5,1.00),ncol=3,prop=c,frameon=False)
fig.tight_layout(pad=.4)
Path("output/光栈-1.6.1").mkdir(exist_ok=True,parents=True)
fig.savefig("output/光栈-1.6.1/活体分数与人脸占比.png")
