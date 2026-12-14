import unittest
import cv2
import numpy as np
from stereo_roi import infer, region, peak
from stereo_road import triangulate


class RoiTest(unittest.TestCase):
    def setUp(self):
        self.p=[100,0,15,0,0,100,10,0,0,0,1,0]
        self.q=self.p.copy()
        self.q[3]=-50
        self.left=np.random.default_rng(997).integers(0,256,(112,720),dtype=np.uint8)
        self.right=np.zeros_like(self.left)
        self.right[:,:-10]=self.left[:,10:]
        self.box=(310,20,410,90)

    def run_mode(self,mode,boxes):
        return infer(*(cv2.cvtColor(im,cv2.COLOR_GRAY2BGR) for im in (self.left,self.right)),
                     boxes,self.p,self.q,mode)

    def test_shift(self):
        for mode in ('crop','sparse','full'):
            self.assertAlmostEqual(self.run_mode(mode,[self.box])[0],5.,delta=.07)

    def test_absolute_pixel_coordinates(self):
        self.p[11]=.003
        self.q[11]=.007
        d=np.full((2,500),12.)
        original=triangulate(d,self.p,self.q)
        cropped=triangulate(d[:,300:],self.p,self.q,300)
        np.testing.assert_allclose(cropped,original[:,300:])

    def test_missing_and_invalid(self):
        self.assertIsNone(region([],720,112))
        for mode in ('crop','sparse'):
            self.assertEqual(self.run_mode(mode,[]),[])
            self.assertEqual(self.run_mode(mode,[(-3,0,10,4)]),[None])
            self.right.fill(0)
            self.assertEqual(self.run_mode(mode,[self.box]),[None])

    def test_repeated_patterns(self):
        strip=np.tile(self.left[:9,:10],(1,10))
        self.assertIsNone(peak(strip,strip[:,4:13]))

    def test_bad_calibration(self):
        self.q[3]=10
        for mode in ('crop','sparse'):
            with self.assertRaises(ValueError):
                self.run_mode(mode,[self.box])
