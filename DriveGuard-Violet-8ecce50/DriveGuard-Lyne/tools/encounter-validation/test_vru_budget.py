import unittest
from unittest.mock import patch
from vru_budget import schedule
from bench_vru_budget import run


class BudgetTest(unittest.TestCase):
    def setUp(self):
        self.row=dict(width=640,height=360,detections=[
            {'class':'PEDESTRIAN','score':.8,'box':[.1,.1,.2,.3]},
            {'class':'BICYCLE','score':.9,'box':[.1,.1,.6,.9]},
            {'class':'PEDESTRIAN','score':.6,'box':[.7,.3,.8,.8]}])

    def test_no_primary_suppression(self):
        with patch('bench_vru_budget.probe',return_value=[]) as check:
            result=run(self.row,None,None,1)
            self.assertEqual(check.call_count,1)
            self.assertEqual(result['detections'],self.row['detections'])
            self.assertEqual(schedule(self.row,1)[0][1],[2])
            self.assertEqual(run(self.row,None,None,0)['crops'],0)

    def test_duplicate_area(self):
        self.row['detections'].append(self.row['detections'][2].copy())
        self.assertEqual(schedule(self.row,1)[0][1],[2,3])

    def test_invalid_input(self):
        self.row['detections'][2]['box'][1]=float('nan')
        self.assertEqual(schedule(self.row,1)[0][1],[0])
        with self.assertRaises(ValueError):
            schedule(self.row,-1)
