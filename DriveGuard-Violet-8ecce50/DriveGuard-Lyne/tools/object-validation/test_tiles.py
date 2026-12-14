import unittest
from replay import spans, restore_tiles, suppress


class TileTest(unittest.TestCase):
    def test_restore_and_merge(self):
        a,b = spans(1000,True)
        self.assertEqual((a,b),((0,600),(400,1000)))
        hit = {'class':'CAR','box':[.75,.1,11/12,.8],'score':.8}
        right = dict(hit,box=[1/12,.1,.25,.8],score=.5)
        first = restore_tiles([hit],*a,1000)
        second = restore_tiles([right],*b,1000)
        self.assertEqual(first[0]['box'],[.45,.1,.55,.8])
        self.assertEqual(suppress(second+first),first)
        self.assertEqual(restore_tiles([dict(hit,box=[.4,.1,1,.8])],*a,1000),[])

    def test_outer_edge(self):
        hit = {'class':'CAR','box':[0,.1,.3,.8],'score':.8}
        self.assertEqual(len(restore_tiles([hit],0,600,1000)),1)
        self.assertEqual(restore_tiles([hit],400,1000,1000),[])

    def test_triple(self):
        self.assertEqual(spans(1000,True,True),[(0,440),(280,720),(560,1000)])
        for width in [1241,1242]:
            cuts=spans(width,True,True)
            self.assertEqual(cuts[0][0],0)
            self.assertEqual(cuts[-1][-1],width)
            self.assertTrue(all(left[1]>right[0] for left,right in zip(cuts,cuts[1:])))
