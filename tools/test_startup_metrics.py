import unittest
from startup_metrics import fully_drawn, summarize

# Fixed Android log contract: never derive fixtures from the parser under test.
ANDROID_EVENT = "Fully drawn dev.wilson.pacewatch/.MainActivity: +"

class StartupMetricsTest(unittest.TestCase):
    def test_stale_missing_and_other_activity_are_not_samples(self):
        old = '100.000 I ' + ANDROID_EVENT + '300ms'
        self.assertIsNone(fully_drawn([old], {old}))
        self.assertIsNone(fully_drawn([], set()))
        self.assertIsNone(fully_drawn(['101 I Fully drawn other/.MainActivity: +1ms'], set()))

    def test_only_new_event_is_selected(self):
        old = '100 I ' + ANDROID_EVENT + '300ms'
        new = '101 I ' + ANDROID_EVENT + '1s234ms'
        self.assertEqual((new, 1234), fully_drawn([old, new], {old}))

    def test_ambiguous_or_malformed_events_fail(self):
        with self.assertRaises(ValueError):
            fully_drawn(['1 I '+ANDROID_EVENT+'1ms', '2 I '+ANDROID_EVENT+'2ms'], set())
        for value in ['', '-1ms', '1.2s', '10ms garbage']:
            with self.subTest(value=value), self.assertRaises(ValueError):
                fully_drawn(['1 I '+ANDROID_EVENT+value], set())

    def test_all_ten_samples_including_slow_first_are_retained(self):
        self.assertEqual({'median': 5.5, 'p90': 9, 'maximum': 9999}, summarize([9999,1,2,3,4,5,6,7,8,9]))
        for values in [[], [1]*9, [1]*11, [-1]+[1]*9]:
            with self.assertRaises(ValueError):
                summarize(values)

if __name__ == '__main__':
    unittest.main()