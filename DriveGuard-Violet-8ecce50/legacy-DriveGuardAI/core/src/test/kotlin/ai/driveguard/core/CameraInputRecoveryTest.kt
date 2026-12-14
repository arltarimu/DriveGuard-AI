package ai.driveguard.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraInputRecoveryTest {
    @Test fun requiresAFullTimeoutFromTheLastInput() {
        assertFalse(CameraInputRecovery.shouldReduceUseCases(true, false, false, true, 500, 8_499))
        assertTrue(CameraInputRecovery.shouldReduceUseCases(true, false, false, true, 500, 8_500))
    }

    @Test fun skipsActiveRecordingAnalysisInFlightAndBackgroundActivity() {
        assertFalse(CameraInputRecovery.shouldReduceUseCases(true, true, false, true, 0, 9_000))
        assertFalse(CameraInputRecovery.shouldReduceUseCases(true, false, true, true, 0, 9_000))
        assertFalse(CameraInputRecovery.shouldReduceUseCases(true, false, false, false, 0, 9_000))
        assertFalse(CameraInputRecovery.shouldReduceUseCases(false, false, false, true, 0, 9_000))
    }
}
