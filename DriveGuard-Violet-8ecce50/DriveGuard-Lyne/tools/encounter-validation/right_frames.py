"""Cache only right-hand samples used by the recorded replay evaluation."""
from pathlib import Path
import sys
import zipfile
from clip import Remote


def fetch(root):
    with zipfile.ZipFile(Remote(3)) as archive:
        for seq,end in [(20,60),(0,100)]:
            for i in range(end+1):
                if i%5 not in (0,3):
                    continue
                name = f'training/image_03/{seq:04}/{i:06}.png'
                target = root/f'right-{seq}-{i}.png'
                if target.exists() and zipfile.crc32(target.read_bytes())==archive.getinfo(name).CRC:
                    continue
                target.write_bytes(archive.read(name))
                print(seq,i,flush=True)


if __name__=='__main__':
    fetch(Path(sys.argv[1]))
