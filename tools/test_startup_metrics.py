import importlib.util
import unittest
from unittest.mock import patch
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

class StartupOracleIndependenceTest(unittest.TestCase):
    def test_wrong_activity_marker_is_caught_by_contract_assertions(self):
        # Run the real contract tests against a wrong production marker. If their
        # fixtures start importing MARKER again, this guard must fail too.
        result = unittest.TestResult()
        with patch('startup_metrics.MARKER', 'Fully drawn BROKEN/.MainActivity: +'):
            # Reload fixtures after the fault so imported constants cannot hide
            # their dependence on the production marker at module-load time.
            spec = importlib.util.spec_from_file_location('_startup_oracle_contract', __file__)
            contract = importlib.util.module_from_spec(spec)
            spec.loader.exec_module(contract)
            suite = unittest.defaultTestLoader.loadTestsFromTestCase(contract.StartupMetricsTest)
            suite.run(result)
        self.assertFalse(result.errors, 'Setup/runtime errors do not kill a mutation')
        self.assertFalse(result.skipped, 'Skipped contracts cannot verify an oracle')
        self.assertEqual(
            {
                'test_only_new_event_is_selected',
                'test_ambiguous_or_malformed_events_fail',
            },
            {test.id().rsplit('.', 1)[-1] for test, _ in result.failures},
            'The independent Android log fixtures must reject the wrong activity',
        )

if __name__ == '__main__':
    unittest.main()
