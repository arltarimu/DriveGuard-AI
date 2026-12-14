import unittest
from persistence import Persistence
from far_score import combine


class PersistenceTest(unittest.TestCase):
    def setUp(self):
        self.hit={'class':'PEDESTRIAN','box':[.4,.4,.42,.48],'score':.67}
        self.size=(1280,720)

    def test_causal_and_exclusive(self):
        gate=Persistence(3)
        self.assertEqual(gate.update(0,self.size,[self.hit]),[])
        self.assertEqual(gate.update(250,self.size,[self.hit]),[])
        result=gate.update(500,self.size,[self.hit,self.hit])
        self.assertEqual(result,[self.hit])
        self.assertEqual(gate.update(750,self.size,[]),[])
        self.assertEqual(gate.update(1000,self.size,[self.hit]),[])

    def test_reset(self):
        for time,size in [(50,self.size),(100,self.size),(451,self.size),(250,(640,480))]:
            gate=Persistence()
            gate.update(100,self.size,[self.hit])
            self.assertFalse(gate.update(time,size,[self.hit]))

    def test_class_and_geometry(self):
        for changed in [dict(self.hit,**{'class':'BICYCLE'}),dict(self.hit,box=[.3,.4,.34,.48])]:
            gate=Persistence()
            gate.update(100,self.size,[self.hit])
            self.assertFalse(gate.update(300,self.size,[changed]))

    def test_keep_primary_and_actual_score(self):
        gate=Persistence()
        primary={'class':'CAR','score':.8,'box':[0,0,.1,.1]}
        region=dict(area=(400,200,300),hits=[dict(idx=0,score=.67,box=self.hit['box'])])
        row=dict(width=1280,height=720,pts_ms=0,detections=[primary],regions=[region])
        self.assertEqual(combine(row,True,False,gate)['detections'],[primary])
        row['pts_ms']=250
        self.assertEqual(combine(row,True,False,gate)['detections'],[primary,self.hit])

    def test_independent_support(self):
        from far_score import agree
        from copy import deepcopy
        hit=dict(idx=0,score=.51,box=self.hit['box'])
        region=dict(area=(400,200,300),hits=[hit,hit],ms=1.)
        row=dict(width=1280,height=720,pts_ms=0,detections=[],regions=[region])
        other=deepcopy(row)
        other['regions'][0]['hits']=[hit]
        self.assertEqual(agree(row,other)['regions'][0]['hits'],[hit])
        other['regions'][0]['hits']=[dict(hit,idx=1)]
        self.assertFalse(agree(row,other)['regions'][0]['hits'])
        other['pts_ms']=1
        with self.assertRaises(ValueError):
            agree(row,other)
