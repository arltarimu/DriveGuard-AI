import unittest
from vru_probe import crop
from vru_check import verify


class VruCheckTest(unittest.TestCase):
    def setUp(self):
        self.person=dict(idx=0,box=[.3,.1,.6,.8],score=.83)
        self.cycle=dict(idx=1,box=[.2,.6,.7,.95],score=.75)
        self.base={'class':'PEDESTRIAN','box':self.person['box'],'score':.73}

    def classify(self,*items):
        return verify(dict(self.base,check=list(items)))

    def test_require_both(self):
        for items in ([],[self.person],[self.cycle],[self.person,dict(self.cycle,score=.2)]):
            self.assertEqual(self.classify(*items),self.base)

    def test_unique_type(self):
        m=dict(self.cycle,idx=3)
        self.assertEqual(self.classify(self.person,self.cycle,m),self.base)
        self.assertEqual(self.classify(self.person,m)['class'],'MOTORCYCLE')
        hit=self.classify(self.person,self.cycle)
        self.assertEqual(hit['class'],'BICYCLE')
        self.assertEqual(hit['box'],[.2,.1,.7,.95])

    def test_neighbor(self):
        other=dict(self.cycle,box=[.55,.6,.9,.95])
        self.assertEqual(self.classify(self.person,other),self.base)

    def test_crop_bounds(self):
        for box in ([0,0,.2,.5],[.9,.8,1,1]):
            x,y,s=crop(box,1242,376)
            self.assertTrue(0<=x<=1242-s and 0<=y<=376-s)
