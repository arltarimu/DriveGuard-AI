import unittest
from far_probe import windows
from far_score import combine,ranges


class FarTest(unittest.TestCase):
    def test_windows(self):
        for w,h in [(1224,370),(1242,376),(640,480)]:
            for narrow,count in [(False,3),(True,9)]:
                patches=windows(w,h,narrow)
                self.assertEqual(len(patches),count)
                for x,y,s in patches:
                    self.assertTrue(0<=x<=w-s and 0<=y<=h-s)

    def test_keep_scores_and_primary(self):
        hit=dict(idx=0,score=.32,box=[.48,.47,.49,.55])
        row=dict(width=1000,height=400,pts_ms=0,detections=[],
                 regions=[dict(area=(400,100,200),hits=[hit,hit])])
        self.assertFalse(combine(row)['detections'])
        extra=combine(row,True,True)['detections']
        self.assertEqual(len(extra),1)
        self.assertEqual(extra[0]['score'],.32)
        row['detections']=[dict(extra[0],score=.76)]
        self.assertEqual(combine(row,True,True)['detections'],row['detections'])

    def test_size_and_edge(self):
        row=dict(width=1000,height=400,pts_ms=0,detections=[],
                 regions=[dict(area=(400,100,200),hits=[
                     dict(idx=0,score=.7,box=[.4,.47,.42,.55]),
                     dict(idx=1,score=.7,box=[.48,.47,.5,.65])])])
        self.assertFalse(combine(row,True,True)['detections'])
        self.assertEqual(len(combine(row)['detections']),1)

    def test_range(self):
        self.assertEqual(ranges(40,True),'far_occluded')
        self.assertEqual(ranges(39.9,False),'near_clear')
