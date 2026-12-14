from pathlib import Path
import json
import sys
from far_score import compare


def benchmark(root,cp):
    result={}
    for seq in [0,15,16,17,20]:
        prior=None
        for mode in ('center','lite2'):
            source='narrow' if mode=='center' else mode
            rows=list(map(json.loads,(root/f'{source}-{seq}.ndjson').read_text().splitlines()))
            signature=[(r['pts_ms'],r['width'],r['height'],r['detections'],
                        [a['area'] for a in r['regions'][:3]]) for r in rows]
            if not signature or (prior is not None and prior!=signature):
                raise ValueError(f'Input mismatch: {seq}')
            prior=signature
            for n in (1,2,3):
                name=f'{mode}-{n}'
                result.setdefault(name,{})[seq]=compare(root,seq,mode,cp,n)
        for n in (1,2,3):
            result.setdefault(f'agreement-{n}',{})[seq]=compare(root,seq,'agreement',cp,n)
    return result


if __name__=='__main__':
    print(json.dumps(benchmark(Path(sys.argv[1]),sys.argv[2]),indent=2))
