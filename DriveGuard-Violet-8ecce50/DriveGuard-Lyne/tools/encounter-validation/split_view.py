"""KITTI 17 close-up from the two Kotlin tracking runs."""
import cv2
import json
from pathlib import Path
import sys
from PIL import Image, ImageDraw, ImageFont

root = Path(sys.argv[1])
sheet = Image.new('RGB',(980,760),'#101a29')
d = ImageDraw.Draw(sheet)
def text(x,y,s,n=18,c='white'):
    d.text((x,y),s,font=ImageFont.truetype('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc',n,index=1),fill=c)

text(22,12,'DriveGuard AI    /    겹친 보행자 분리 실험',28)
text(22,62,'KITTI 17   ·   실제 영상과 Kotlin 추적 결과   ·   PC 재생',18,'#bdccdf')
cap=cv2.VideoCapture(str(root/'seq17.mkv'))
images={}
for i in range(16):
    ok,im=cap.read()
    assert ok and abs(cap.get(cv2.CAP_PROP_POS_MSEC)-100*i)<.1
    images[i]=Image.fromarray(cv2.cvtColor(im,cv2.COLOR_BGR2RGB))
cap.release()
for j,mode in enumerate(['triple','verified']):
    frames={int(r['pts_ms']/100):r['tracks'] for r in map(json.loads,
        (root/f'seq17-full--{mode}-track.ndjson').read_text().splitlines())}
    text(20,101+j*310,['기존 검출','부분 영상 재분석 + 직전 두 객체 확인'][j],19,['#ffc46c','#4be8bb'][j])
    for k,i in enumerate([10,13,15]):
        im=images[i].copy()
        canvas=ImageDraw.Draw(im)
        people=sorted([t for t in frames[i] if t['class']=='PEDESTRIAN' and
                       .4<t['box'][0]<.6 and t['box'][3]-t['box'][1]>.45],key=lambda t:t['box'][0])
        for z,hit in enumerate(people):
            coords=[v*s for v,s in zip(hit['box'],im.size*2)]
            canvas.rectangle(coords,outline=['#4be8bb','#78baff'][z] if j else '#ffc46c',width=3)
        x=20+316*k
        sheet.paste(im.crop((480,125,786,370)),(x,140+310*j))
        text(x+8,146+310*j,f'{i/10:.1f}초',16)
        print(i, mode, [(p['id'],p['confirmed']) for p in people])
sheet.save(sys.argv[2])
