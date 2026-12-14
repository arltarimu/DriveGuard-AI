import unittest
from split_budget import schedule


def person(x):
    return dict(box=[x,.2,x+.14,.8],score=.8,**{'class':'PEDESTRIAN'})


class ScheduleTest(unittest.TestCase):
    def setUp(self):
        self.previous=[person(.3),person(.46)]
        self.row=dict(width=960,height=480,detections=[dict(person(.3),box=[.3,.2,.6,.8])])

    def test_one_crop_only_with_two_recent_overlaps(self):
        self.assertEqual(len(schedule(self.row,self.previous,350)),1)
        for elapsed in (-1,0,351):
            self.assertFalse(schedule(self.row,self.previous,elapsed))
        self.assertFalse(schedule(self.row,self.previous[:1],250))
        self.assertFalse(schedule(self.row,[person(.1),person(.32)],250))

    def test_hard_cap_and_non_people(self):
        self.row['detections']*=3
        self.assertEqual(len(schedule(self.row,self.previous,250)),1)
        self.row['detections'][0]['class']='CAR'
        self.assertFalse(schedule(self.row,self.previous,250))
