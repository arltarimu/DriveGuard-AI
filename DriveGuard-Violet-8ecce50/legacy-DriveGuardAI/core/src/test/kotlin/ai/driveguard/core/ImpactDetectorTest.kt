package ai.driveguard.core

import org.junit.Assert.*
import org.junit.Test

class ImpactDetectorTest {
    @Test fun requiresTwoHighFreshSamplesAndRecordsPeak() {
        val detector = ImpactDetector()
        assertNull(sample(detector, 100, 16.0))
        assertNull(sample(detector, 105, 22.0))
        val event = sample(detector, 120, 18.0)
        assertEquals(ImpactCandidate(120_000_000L, 22.0), event)
    }

    @Test fun discardsSingleSpikeAndRejectsWidelySeparatedSamples() {
        val detector = ImpactDetector()
        assertNull(sample(detector, 100, 32.0))
        assertNull(sample(detector, 120, 3.0))
        assertNull(sample(detector, 200, 24.0))
        assertNull(sample(detector, 400, 24.0))
        assertNotNull(sample(detector, 417, 16.0))
    }

    @Test fun ignoresOldFutureDuplicateAndInvalidInput() {
        val detector = ImpactDetector()
        assertNull(sample(detector, 100, 20.0, now = 400))
        assertNull(sample(detector, 800, 20.0, now = 799))
        assertNull(sample(detector, 110, Double.NaN))
        assertNull(sample(detector, 120, 20.0))
        assertNull(sample(detector, 119, 20.0, now = 120))
        assertNull(sample(detector, 120, 20.0))
        assertNotNull(sample(detector, 140, 20.0))
    }

    @Test fun sustainedSignalAndShortRepeatAreSuppressed() {
        val detector = ImpactDetector()
        assertNull(sample(detector, 100, 20.0))
        assertNotNull(sample(detector, 120, 20.0))
        assertNull(sample(detector, 10_300, 20.0))
        assertNull(sample(detector, 10_330, 24.0))
        assertNull(sample(detector, 10_350, 2.0))
        assertNull(sample(detector, 10_390, 20.0))
        assertNotNull(sample(detector, 10_410, 21.0))

        assertNull(sample(detector, 10_450, 4.0))
        assertNull(sample(detector, 10_500, 30.0))
        assertNull(sample(detector, 10_530, 30.0))
        detector.reset()
        assertNull(sample(detector, 50, 19.0))
        assertNotNull(sample(detector, 70, 20.0))
    }

    private fun sample(detector: ImpactDetector, time: Long, input: Double, now: Long = time) =
        detector.sample(time * 1_000_000, input, now * 1_000_000)
}
