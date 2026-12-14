"""Causal confirmation of extra detections, independent of primary track output."""
from tracked import iou


class Persistence:
    def __init__(self,required=2):
        if required not in (2,3):
            raise ValueError(required)
        self.required=required
        self.previous=[]
        self.last=None

    def update(self,pts_ms,size,candidates):
        if self.last is not None:
            time,shape=self.last
            if size!=shape or not 0<pts_ms-time<=350:
                self.previous=[]
        self.last=(pts_ms,size)
        edges=[]
        for i,hit in enumerate(candidates):
            for j,(old,_) in enumerate(self.previous):
                if hit['class']!=old['class']:
                    continue
                score=iou(hit['box'],old['box'])
                if score>=.25:
                    edges.append((score,i,j))
        used=set()
        streaks={}
        for _,i,j in sorted(edges,reverse=True):
            if i not in streaks and j not in used:
                streaks[i]=min(self.required,self.previous[j][1]+1)
                used.add(j)
        self.previous=[(t,streaks.get(i,1)) for i,t in enumerate(candidates)]
        return [t for t,count in self.previous if count>=self.required]
