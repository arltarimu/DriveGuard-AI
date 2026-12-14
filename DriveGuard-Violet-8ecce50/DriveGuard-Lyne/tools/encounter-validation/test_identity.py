import unittest

from identity import continuity


class IdentityTest(unittest.TestCase):
    def test_gap_and_direct_changes_are_separate(self):
        result = continuity([(0,{1:2}), (3,{1:4}), (5,{}), (8,{1:5}), (10,{2:5})])
        self.assertEqual(result['counts'],dict(matched=4,adjacent=1,adjacent_changed=1,
                                            returned=1,returned_changed=1,reassigned=1))
        self.assertEqual([row['missed_samples'] for row in result['changes']], [0,1])

    def test_rejects_duplicate_tracker_ids_and_frame_reversal(self):
        with self.assertRaises(ValueError):
            continuity([(1,{1:2,2:2})])
        with self.assertRaises(ValueError):
            continuity([(2,{}),(1,{})])
