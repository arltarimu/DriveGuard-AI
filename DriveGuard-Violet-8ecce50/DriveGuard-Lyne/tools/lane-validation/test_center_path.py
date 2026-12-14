import tempfile
from pathlib import Path
from unittest import TestCase
from center_path import measure


class CenterPathTest(TestCase):
    def test_missing_is_retained_and_shift_is_detected(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            (root/'point-results.csv').write_text(
                'clip,request_us,y_px,version,side,expected_x_px\n'
                'clip,0,200,candidate,left,120\nclip,0,200,candidate,right,359\n'
                'clip,0,100,candidate,left,120\nclip,0,100,candidate,right,359\n')
            table = root/'comparison.csv'
            text = ('clip,request_us,candidate_left,candidate_right,band,center_path\n'
                    'clip.rgb,0,0.25:0.6;0.25:0.9,0.75:0.6;0.75:0.9,true,0.5:0.6;0.5:0.9\n')
            table.write_text(text)
            result = measure(root)
            self.assertEqual(result['paired'],2)
            self.assertEqual(result['within10'],1)
            self.assertEqual(result['missing'],1)
            table.write_text(text.replace('0.5:', '0.6:'))
            with self.assertRaises(ValueError):
                measure(root)
