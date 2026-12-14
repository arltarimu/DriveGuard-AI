"""Build an offline evidence sheet at the four annotated timestamps."""
import sys,json,cv2,numpy as np
clip=cv2.VideoCapture(sys.argv[1])
tiles=[]
for line in open(sys.argv[2]):
    f=json.loads(line)
    t=f["pts_ms"]
    if t not in (1000,4000,7000,10000):
        continue
    clip.set(cv2.CAP_PROP_POS_MSEC,t)
    ok,im=clip.read()
    assert ok and abs(clip.get(cv2.CAP_PROP_POS_MSEC)-t)<2
    im=cv2.resize(im,(640,360))
    for hit in f["tracks"]:
        if not hit["confirmed"]:
            continue
        x,y,r,b=np.rint(np.array(hit["box"])*[640,360,640,360]).astype(int)
        c=(120,240,194) if hit["id"]==2 else (70,205,255)
        cv2.rectangle(im,(x,y),(r,b),c,2)
        cv2.polylines(im,[np.int32(np.array(hit["trail"])*[640,360])],False,c,2)
        cv2.rectangle(im,(x,y-20),(x+44,y),c,-1)
        cv2.putText(im,"#"+str(hit["id"]),(x+5,y-5),0,.48,(20,30,35),1,16)
    cv2.rectangle(im,(0,0),(640,35),(32,25,18),-1)
    cv2.putText(im,"DRIVEGUARD    /    MP4   +%02ds     |    256 px    /    TRACK REVIEW"%(t/1000),(15,23),0,.48,(250,250,245),1,16)
    tiles.append(im)
assert len(tiles)==4
assert cv2.imwrite(sys.argv[3],np.vstack([np.hstack(tiles[:2]),np.hstack(tiles[2:])]))
