import unittest
from miss_audit import reason
from combine_views import combine


class AuditTest(unittest.TestCase):
    def test_priority(self):
        ref=('Van',[0,0,10,10],12.)
        hits=[]
        for expected,cls,score,x in [('no_close_candidate','CAR',.9,.6),
                                      ('partial_overlap','CAR',.9,.25),
                                      ('different_group','PEDESTRIAN',.7,0),
                                      ('weak_candidate','CAR',.3,0),
                                      ('strong_candidate','TRUCK',.4,0)]:
            hits.append({'class':cls,'score':score,'box':[x,0,x+.5,.5]})
            self.assertEqual(reason(ref,hits,20,20),expected)

    def test_combine(self):
        base={'class':'CAR','score':.5,'box':[.1,.1,.5,.5]}
        high=dict(base,score=.9)
        weak=dict(base,score=.3)
        self.assertEqual(combine([base],[high]),[high])
        self.assertEqual(combine([weak],[base]),[base])
        self.assertEqual(combine([],[weak]),[])
        self.assertEqual(combine([base],[dict(base,score=.55)]),[base])
