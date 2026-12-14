import unittest
import numpy as np
from stereo_road import triangulate, surface, overlaps_center, disparity


class StereoTest(unittest.TestCase):
    def setUp(self):
        self.p = [100,0,15,0,0,100,10,0,0,0,1,0]
        self.q = self.p.copy()
        self.q[3] = -50

    def test_projection_terms(self):
        self.p[11] = .01
        self.q[11] = .02
        d = np.full((1,30),5.)
        d[0,6] = np.nan
        z = triangulate(d,self.p,self.q)
        self.assertTrue(np.isnan(z[0,:5]).all())
        self.assertTrue(np.isnan(z[0,6]))
        self.assertAlmostEqual(z[0,15],(50-15*.01+10*.02)/5,places=5)

    def test_reject_geometry(self):
        with self.assertRaises(ValueError):
            triangulate(np.ones((1,30)),self.q,self.p)
        self.q[2]+=1
        with self.assertRaises(ValueError):
            triangulate(np.ones((1,30)),self.p,self.q)

    def test_mixed_and_missing_depth(self):
        z = np.full((60,60),10.)
        box = (0,0,60,60)
        self.assertEqual(surface(z,box),10)
        z[:30]=20
        self.assertIsNone(surface(z,box))
        z[:40]=np.nan
        self.assertIsNone(surface(z,box))
        self.assertTrue(overlaps_center(box,[(20,10,40,35)]))
        self.assertFalse(overlaps_center(box,[(0,5,10,20)]))

    def test_known_shift(self):
        left = np.random.default_rng(401).integers(0,256,(96,512),dtype=np.uint8)
        right = np.zeros_like(left)
        right[:,:-10]=left[:,10:]
        d = disparity(left,right)
        z = triangulate(d,self.p,self.q)
        self.assertAlmostEqual(surface(z,(160,10,350,85)),5.,places=2)
