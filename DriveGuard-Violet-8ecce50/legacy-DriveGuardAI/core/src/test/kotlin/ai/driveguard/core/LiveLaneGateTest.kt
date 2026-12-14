package ai.driveguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveLaneGateTest {
    @Test fun needsARecentFrameFromTheCurrentClock() {
        assertNull(LiveLaneGate.hold(Visibility.NORMAL, false, 100, 549))
        assertEquals(LaneStatus.STALE_FRAME, LiveLaneGate.hold(Visibility.NORMAL, false, 100, 550))
        assertEquals(LaneStatus.STALE_FRAME, LiveLaneGate.hold(Visibility.NORMAL, false, 100, 99))
    }

    @Test fun holdsGeometryUnderThermalOrVisibilityLimits() {
        assertEquals(LaneStatus.THERMAL_LIMITED, LiveLaneGate.hold(Visibility.NORMAL, true, 100, 160))
        assertEquals(LaneStatus.VISIBILITY_LIMITED, LiveLaneGate.hold(Visibility.LOW_LIGHT, false, 100, 160))
        assertEquals(LaneStatus.VISIBILITY_LIMITED, LiveLaneGate.hold(Visibility.LIMITED, false, 100, 160))
    }
}
