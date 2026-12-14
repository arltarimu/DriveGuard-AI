"""Run after all.sh with the data directory and report JSON. Requires Pillow and numpy."""
import sys
import json
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFont

root = Path(sys.argv[1])/'08'
data = json.loads(Path(sys.argv[2]).read_text())['additional_01_10']['all']
rows = np.loadtxt(root/'positions.csv', skiprows=1, delimiter=',')
poses = np.loadtxt(root/'poses.txt').reshape(-1,3,4)
times = np.loadtxt(root/'times.txt')
im = Image.new('RGB',(1040,840),'#0b1421')
d = ImageDraw.Draw(im)
white, grey, old, new = '#f4f7fe','#aabdd1','#ffb357','#41dbc7'
def label(x,y,s,n=18,c=white):
    font=ImageFont.truetype('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc',n,index=1)
    d.text((x,y),s,font=font,fill=c)
label(32,17,'DriveGuard AI    /    1초 뒤 자차 위치 예측',32)
label(32,71,f"KITTI  01–10     ·     {data['n']:,}개 시점     ·     오차가 작을수록 정확",19,grey)
for j,(key,name) in enumerate([('position_mean_m','평균 위치 오차'),('position_p95_m','위치 오차 95백분위'),('lateral_mean_m','평균 좌우 오차')]):
    x=30+j*332
    d.rounded_rectangle((x,120,x+315,221),12,'#18283b')
    label(x+18,132,name,17,grey)
    label(x+18,163,"%.3f"%data['constant_turn'][key],27,old)
    label(x+117,164,'→',25)
    label(x+166,163,"%.3f m"%data['adjusted'][key],27,new)
for x,s,c in [(35,'기준 궤적',white),(280,'기존 등속 예측',old),(594,'가속도 반영 실험',new)]:
    label(x,243,'●   '+s,20,c)
for j,i in enumerate([1856,1633]):
    r=rows[rows[:,0]==i][0]
    x=30+j*498
    d.rounded_rectangle((x,300,x+482,764),12,'#132237')
    label(x+18,311,('개선 사례' if not j else '악화 사례')+f'     /     08  ·  {i} 프레임',20)
    def project(u,z):
        return x+385+196*u,674-34*z
    for z in (0,2,4,6,8):
        y=project(0,z)[1]
        d.line((x+56,y,x+455,y),'#2c425a')
        label(x+10,y-12,str(z)+' m',15,grey)
    q=(poses[i:i+11,:,3]-poses[i,:,3])@poses[i,:,:3]
    t=times[i:i+11]-times[i]
    actual=[project(u,z) for (u,_,z),dt in zip(q,t) if dt<1]+[project(*r[2:4])]
    d.line(actual,white,4)
    for u,v in actual:
        d.ellipse((u-4,v-4,u+4,v+4),fill=white)
    for k,c in enumerate((old,new)):
        a=r[9]*k
        w=r[1]
        points=[]
        for dt in np.linspace(0,1,41):
            b=dt*w
            u=r[6]*(np.cos(b)-1)/w+a*(b*np.cos(b)-np.sin(b))/w**2
            z=r[6]*np.sin(b)/w+a*(b*np.sin(b)+np.cos(b)-1)/w**2
            points.append(project(u,z))
        target=r[4:6] if not k else r[7:9]
        assert np.allclose([u,z],target)
        for h in range(k*2,40,4):
            d.line(points[h:h+3],c,4)
        u,v=points[-1]
        d.ellipse((u-7,v-7,u+7,v+7),outline=c,width=4)
        label(x+20+220*k,705,('기존' if not k else '실험')+'   %.2f m'%np.linalg.norm(target-r[2:4]),22,c)
label(30,783,'위쪽은 전방, 가로축은 약 5.8배 확대     ·     08번 회전 구간의 변화가 큰 두 사례',17,grey)
im.save(sys.argv[3])
