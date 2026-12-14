"""Render a matched pair from the cached KITTI tracking replay."""
import io
import json
from pathlib import Path
import subprocess
import sys
import zipfile
from PIL import Image,ImageDraw,ImageFont
from score import lines
from identity import evaluate

root = Path(sys.argv[1])
seq = int(sys.argv[2])
event = next(e for e in evaluate(root,seq,'verified')[1]['changes'] if not e['missed_samples'])
frames = [event['prior_frame'],event['frame']]
with zipfile.ZipFile(root/'label_2.zip') as z:
    truth = {int(row[0]):row for row in lines(z,'label_02',seq) if int(row[1])==event['object']}
tracks = {int(r['pts_ms']/100):r['tracks'] for r in map(json.loads,
          (root/f'seq{seq}-full--verified-track.ndjson').read_text().splitlines())}
sheet=Image.new('RGB',(1010,525),'#0b1725')
draw=ImageDraw.Draw(sheet)
def label(x,y,s,n=19,c='#f1f6ff'):
    draw.text((x,y),s,font=ImageFont.truetype('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc',n,index=1),fill=c)
label(20,12,f"DriveGuard AI    /    KITTI {seq:02}    ·    동일 객체의 추적 번호 변경",26)
label(20,63,f"기준 객체  {truth[frames[0]][2]}  #{event['object']}",19,'#51e9ce')
label(512,63,"추적기 검출 상자",19,'#ffbf5b')
for j,frame in enumerate(frames):
    png=subprocess.check_output(['ffmpeg','-v','error','-i',str(root/f'seq{seq}.mkv'),
            '-vf',f'select=eq(n\\,{frame})','-frames:v','1','-threads','1','-c:v','png','-f','image2pipe','-'])
    image=Image.open(io.BytesIO(png)).convert('RGB')
    gt=list(map(float,truth[frame][6:10]))
    tid=event['new' if j else 'old']
    hit=next(t for t in tracks[frame] if t['id']==tid)
    box=[v*s for v,s in zip(hit['box'],image.size*2)]
    left=max(0,min(image.width-480,int((gt[0]+gt[2])/2)-240))
    canvas=ImageDraw.Draw(image)
    canvas.rectangle(gt,outline='#51e9ce',width=3)
    canvas.rectangle(box,outline='#ffbf5b',width=2)
    x=20+j*492
    sheet.paste(image.crop((left,0,left+480,image.height)),(x,101))
    label(x,481,f'{frame/10:.1f}초    /    ID {tid}',21,'#ffbf5b')
sheet.save(sys.argv[3])
