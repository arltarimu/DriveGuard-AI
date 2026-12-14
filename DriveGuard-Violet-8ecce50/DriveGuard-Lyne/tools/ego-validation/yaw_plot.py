"""Compare recorded KITTI error distributions from summary.py. Requires Pillow."""
import json
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

report = json.loads(Path(sys.argv[1]).read_text())['additional_01_10']
image = Image.new('RGB', (990,565), '#0c1523')
d = ImageDraw.Draw(image)
def text(x,y,value,size=17,color='#eef6ff'):
    font = ImageFont.truetype('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc',size,index=1)
    d.text((x,y),value,font=font,fill=color)

text(30,18,'DriveGuard AI    /    1초 뒤 좌우 위치 오차',31)
text(30,72,'KITTI  01–10      •      평균 절대 오차 (cm)      •      짧을수록 정확',18,'#a5bdd5')
for i,(group,name) in enumerate([('all','전체'),('turn','회전'),('low_turn','낮은 회전율')]):
    data = report[group]
    y = 125+i*134
    d.rounded_rectangle((24,y,965,y+125),10,'#162436')
    text(42,y+22,name,21)
    text(42,y+56,f"{data['n']:,}개 시점",15,'#b8cadc')
    for j,(key,label,color) in enumerate([('constant_turn','기존','#afc4e0'),
                                        ('adjusted','가속도','#ffb357'),
                                        ('yaw_adjusted','가속도 + 회전율 변화','#45dcc4')]):
        v = data[key]['lateral_mean_m']*100
        top = y+15+35*j
        text(196,top,label,16,color)
        d.rounded_rectangle((370,top+5,370+v*14,top+21),5,color)
        text(382+v*14,top-1,f'{v:.1f}',18,color)
text(32,532,'과거 자세로 속도·회전율 산출     /     기기 센서 및 실시간 경고 검증 대기',15,'#afc4e0')
image.save(sys.argv[2])
