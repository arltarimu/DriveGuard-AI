"""Read a bounded subset of the public KITTI archive without storing the full ZIP."""
import io
import subprocess
import sys
import zipfile
import cv2
import numpy as np


class Remote(io.RawIOBase):
    def __init__(self, camera=2):
        self.camera = camera
        self.size = {2:15813146295, 3:15092936413}[camera]
    pos = 0
    start = 0
    block = b''

    def seekable(self):
        return True

    def seek(self, offset, whence=0):
        self.pos = (0,self.pos,self.size)[whence]+offset
        return self.pos

    def tell(self):
        return self.pos

    def read(self,n=-1):
        stop = self.size if n<0 else min(self.pos+n,self.size)
        if stop<=self.pos:
            return b''
        if self.pos<self.start or stop>self.start+len(self.block):
            self.start = min(self.pos,self.size-3000000)
            end = min(self.size,self.start+(3000000 if self.start==self.size-3000000 else 1200000))
            if end<stop:
                raise IOError("Unexpectedly large request")
            self.block = subprocess.check_output([
                'curl','-fsSL','--max-time','60','--retry','2','--max-filesize','8000000',
                '--range',f'{self.start}-{end-1}',
                f'https://s3.eu-central-1.amazonaws.com/avg-kitti/data_tracking_image_{self.camera}.zip'])
            if len(self.block)!=end-self.start:
                raise IOError("Incomplete range")
        i = self.pos-self.start
        self.pos = stop
        return self.block[i:stop-self.start]


def clip(seq,count,destination,start=0):
    if start<0 or count<=0:
        raise ValueError("Invalid frame window")
    writer = None
    with zipfile.ZipFile(Remote()) as archive:
        try:
            for i in range(start,start+count):
                buf = archive.read(f'training/image_02/{seq:04}/{i:06}.png')
                image = cv2.imdecode(np.frombuffer(buf,np.uint8),cv2.IMREAD_COLOR)
                h,w = image.shape[:2]
                if (h|w)&1:
                    image = cv2.copyMakeBorder(image,0,h%2,0,w%2,cv2.BORDER_REPLICATE)
                if writer is None:
                    writer = cv2.VideoWriter(destination,cv2.VideoWriter_fourcc(*'FFV1'),
                                             10,image.shape[1::-1])
                    if not writer.isOpened():
                        raise IOError("FFV1 unavailable")
                    print("Original size",w,h,flush=True)
                writer.write(image)
        finally:
            if writer:
                writer.release()


if __name__=='__main__':
    clip(int(sys.argv[1]),int(sys.argv[2]),sys.argv[3],int(sys.argv[4]) if len(sys.argv)>4 else 0)
