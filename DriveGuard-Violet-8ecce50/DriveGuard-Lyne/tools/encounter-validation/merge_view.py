"""Crop actual KITTI frames and draw public IDs from paired Kotlin tracker exports."""
import io
import json
import subprocess
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

root,old,new = map(Path,sys.argv[1:4])
sheet = Image.new('RGB',(1100,530),'#101a29')
draw = ImageDraw.Draw(sheet)
def text(x,y,s,n=18,c='white'):
    draw.text((x,y),s,font=ImageFont.truetype('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc',n,index=1),fill=c)
text(20,12,'DriveGuard AI    /    보행자 겹침 이후 추적 번호',27)
text(20,62,'KITTI 17   ·   같은 검출 상자에서 번호 표시 방식 비교',17,'#b9c9db')
def load(folder):
    return {int(r['pts_ms']):r['tracks'] for r in map(json.loads,
        (folder/'seq17-full--verified-track.ndjson').read_text().splitlines())}
a,b=load(old),load(new)
for j,ts in enumerate([800,1000,1300,1500]):
    data=subprocess.check_output(['ffmpeg','-v','error','-i',str(root/'seq17.mkv'),
        '-vf',f'select=eq(n\\,{ts//100})','-frames:v','1','-threads','1','-c:v','png','-f','image2pipe','-'])
    im=Image.open(io.BytesIO(data)).convert('RGB')
    hit=next(h for h in a[ts] if h['id']==(1 if j==0 else 3))
    second=next(h for h in b[ts] if h['box']==hit['box'])
    rect=[v*s for v,s in zip(hit['box'],im.size*2)]
    ImageDraw.Draw(im).rectangle(rect,outline='#53ebd1',width=3)
    x=16+j*270
    sheet.paste(im.crop((482,98,742,370)),(x,111))
    text(x,396,f'{ts/1000:.1f}초',18)
    for k,h in enumerate([hit,second]):
        label=f"#{h['id']}" if h['confirmed'] else '번호 보류'
        text(x,433+k*36,('기존    ' if k==0 else '수정    ')+label,19,['#fbb669','#53ebd1'][k])
sheet.save(sys.argv[4])
