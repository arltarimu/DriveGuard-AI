import unittest
from tracked import match, iou


class MatchingTest(unittest.TestCase):
    def setUp(self):
        self.labels = {'one':('Van',[0,0,10,10],10),'two':('Car',[1,1,11,11],12)}
        self.track = {'class':'CAR','box':[0,0,.5,.5],'id':1}

    def test_one_to_one(self):
        self.assertEqual(match(self.labels,[self.track],20,20),{'one':self.track})
        two = dict(self.track,id=2,box=[.05,.05,.55,.55])
        self.assertEqual(match(self.labels,[two,self.track],20,20),{'two':two,'one':self.track})

    def test_bad_class_or_location(self):
        for track in [dict(self.track,**{'class':'PEDESTRIAN'}),dict(self.track,box=[.6,.6,.8,.8])]:
            self.assertFalse(match(self.labels,[track],20,20))

    def test_half(self):
        self.assertEqual(iou([0,0,10,10],[5,0,10,10]),.5)
        self.assertEqual(iou([0,0,10,10],[10,0,20,10]),0)


class RateIntegrationTest(unittest.TestCase):
    def test_known_and_unscored_outputs(self):
        import json
        from pathlib import Path
        import tempfile
        from unittest.mock import patch
        import zipfile
        from tracked import evaluate
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            times = [0,3,5,8,10]
            labels = ''.join(f'{i} 7 Car 0 0 0 20 40 40 70 1 1 1 0 0 {20-i}\n' for i in times)
            with zipfile.ZipFile(root/'label_2.zip','w') as z:
                z.writestr('training/label_02/0000.txt',labels)
            with zipfile.ZipFile(root/'calib.zip','w') as z:
                z.writestr('training/calib/0000.txt','P2: 50 0 50 0 0 50 50 0 0 0 1 0')
            tracks = [dict(id=i,confirmed=True,box=[x,.4,x+.2,.7],**{'class':'CAR'})
                      for i,x in enumerate([.2,.6])]
            f = root/'tracks'
            f.write_text(''.join(json.dumps(dict(pts_ms=t*100,tracks=tracks))+'\n' for t in times))
            with patch('tracked.subprocess.run') as runner:
                runner.return_value.stdout='9,10\n1,2\n'
                data=evaluate(root,'testing',0,f,100,100)
                self.assertEqual(data['unscored_outputs'],1)
                self.assertEqual(data['counts']['estimated'],1)
                self.assertEqual(data['ground']['mae_mps'],1)
                self.assertEqual(data['expansion']['mae_mps'],0)
