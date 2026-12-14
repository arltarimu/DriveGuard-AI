"""Plot a paired split_budget.py report, excluding standalone mode."""
import json
import sys
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
report=json.loads(Path(sys.argv[1]).read_text())
total=report.pop('total')
im=Image.new('RGB',(940,476),'#0c1725')
d=ImageDraw.Draw(im)
def text(x,y,s,n=19,c='#f1f7ff'):
    d.text((x,y),s,font=ImageFont.truetype('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc',n,index=1),fill=c)
text(24,18,'DriveGuard AI    /    겹친 보행자 추가 분석 비용',28)
text(24,68,f"KITTI  {len(report)}개 구간   ·   {total['all']['frames']}개 시점   ·   PC 보조 모델 처리만 측정",18,'#bacbde')
for i,(name,key,unit) in enumerate([('추론 횟수','crops','회'),('평균 시간','mean_ms',' ms'),('시간 95백분위','p95_ms',' ms')]):
    y=119+93*i
    text(24,y+17,name)
    for j,(mode,color) in enumerate([('all','#ffbf76'),('gated','#48e0be')]):
        value=total[mode][key]
        top=y+j*35
        text(188,top,['전체','선별'][j],17,color)
        d.rounded_rectangle((250,top+5,250+495*value/total['all'][key],top+22),5,color)
        text(760,top,f'{value}{unit}',17,color)
diff=sum(len(r['different_frames']) for r in report.values())
text(24,417,f"검출 결과가 달라진 시점   {diff}개     /     영상 디코딩 및 기본 객체 검출 시간 제외",17)
im.save(sys.argv[2])
