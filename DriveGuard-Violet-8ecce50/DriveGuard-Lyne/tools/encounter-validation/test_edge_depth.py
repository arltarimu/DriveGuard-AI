import unittest
import numpy as np
from edge_depth import recover


class EdgeDepthTest(unittest.TestCase):
    def setUp(self):
        self.p = [100,0,15,0,0,100,10,0,0,0,1,0]
        self.q = self.p.copy()
        self.q[3] = -50
        self.left = np.random.default_rng(167).integers(0,256,(104,640,3),dtype=np.uint8)
        self.right = np.zeros_like(self.left)
        self.right[:,:-10] = self.left[:,10:]

    def test_both_edges_and_center(self):
        boxes = [(0,0,100,100),(540,0,640,100),(230,10,310,90)]
        primary,values = recover(self.left,self.right,boxes,self.p,self.q)
        self.assertEqual(primary[:2],[None,None])
        self.assertEqual(primary[2],values[2])
        for z in values:
            self.assertAlmostEqual(z,5.,places=2)

    def test_unobservable_and_invalid(self):
        boxes = [(0,10,10,90),(-1,10,60,90),(640,10,660,90)]
        _,values = recover(self.left,self.right,boxes,self.p,self.q)
        self.assertEqual(values,[None,None,None])

    def test_no_texture(self):
        self.left.fill(100)
        self.right.fill(100)
        self.assertEqual(recover(self.left,self.right,[(0,0,90,100)],self.p,self.q),([None],[None]))
