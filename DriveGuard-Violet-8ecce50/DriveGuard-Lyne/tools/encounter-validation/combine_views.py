"""Offline multiview replay of the same frame at two scales. No label inputs."""
import json
from pathlib import Path
import sys
from tracked import iou


def combine(wide,tiles):
    # Retain the full-frame observation unless a tile is substantially more confident.
    merged=list(wide)
    for hit in sorted(tiles,key=lambda t:-t['score']):
        scores=[iou(hit['box'],x['box']) if hit['class']==x['class'] else 0 for x in merged]
        if max(scores,default=0)<.35:
            if hit['score']>=.4:
                merged.append(hit)
            continue
        i=scores.index(max(scores))
        old=merged[i]
        if hit['score']>=old['score']+.12 or old['score']<.4<=hit['score']:
            merged[i]=hit
    return sorted(merged,key=lambda t:-t['score'])


def run(root,seq):
    def read(mode):
        return map(json.loads,(root/f'seq{seq}-full--{mode}.ndjson').read_text().splitlines())
    with (root/f'seq{seq}-full--combined.ndjson').open('x') as stream:
        for a,b in zip(read('letterbox'),read('tiles'),strict=True):
            if any(a[k]!=b[k] for k in ('width','height','pts_ms')):
                raise ValueError('Views do not represent the same frame')
            a['detections']=combine(a['detections'],b['detections'])
            print(json.dumps(a),file=stream)


if __name__=='__main__':
    for seq in (0,20):
        run(Path(sys.argv[1]),seq)
