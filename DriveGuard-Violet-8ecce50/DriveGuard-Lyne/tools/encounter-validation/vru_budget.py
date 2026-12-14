"""Bound extra inference without suppressing any primary detections."""
def crop(box,w,h):
    l,t,r,b=box
    size=min(w,h,max(96,round(max((r-l)*w,(b-t)*h)*1.8)))
    x=min(w-size,max(0,round((l+r)*w/2-size/2)))
    y=min(h-size,max(0,round((t+b)*h/2-size/2)))
    return x,y,size


def schedule(row,limit):
    if not isinstance(limit,int) or limit<0:
        raise ValueError('Nonnegative crop count required')
    areas={}
    for i,hit in enumerate(row['detections']):
        if hit['class']!='PEDESTRIAN':
            continue
        l,t,r,b=hit['box']
        if not (0<=l<r<=1 and 0<=t<b<=1):
            continue
        key=crop(hit['box'],row['width'],row['height'])
        areas.setdefault(key,[]).append(i)
    def priority(area):
        def rank(i):
            det=row['detections'][i]
            return det['box'][3]-det['box'][1],det['score']
        return max(map(rank,areas[area]))
    return [(area,areas[area]) for area in sorted(areas,key=priority,reverse=True)[:limit]]
