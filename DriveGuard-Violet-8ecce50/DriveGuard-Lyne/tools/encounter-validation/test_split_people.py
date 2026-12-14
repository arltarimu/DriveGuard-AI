import unittest
from split_people import split, supported


class SplitTest(unittest.TestCase):
    def setUp(self):
        self.parent = {'class':'PEDESTRIAN','box':[.3,.2,.6,.8],'score':.8,'check':[
            {'idx':0,'score':.8,'box':[.3,.2,.47,.8]},
            {'idx':0,'score':.7,'box':[.44,.2,.6,.8]}]}
        self.row = {'detections':[self.parent],'width':800,'height':480}

    def test_needs_two_distinct_recent_people(self):
        parent,kids = split(self.row)
        self.assertIsNotNone(parent)
        self.assertTrue(supported(kids,kids,300))
        self.assertFalse(supported(kids,[parent],300))
        self.assertFalse(supported(kids,kids,351))
        self.assertFalse(supported(kids,kids,0))

    def test_do_not_duplicate_existing_person(self):
        _,kids = split(self.row)
        self.row['detections'].append(kids[0])
        self.assertEqual(split(self.row),(None,[]))

    def test_reject_uncertain_or_duplicate_candidates(self):
        a,b = self.parent['check']
        b['score']=.5
        self.assertFalse(split(self.row)[1])
        b.update(a)
        self.assertFalse(split(self.row)[1])
