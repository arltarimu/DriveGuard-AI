package ai.driveguard.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbRecordingAutomationTest {
    @Test fun onlyOneStartAndStopPerConnection() {
        val automation = UsbRecordingAutomation()
        assertFalse(automation.claimPendingStart())
        assertFalse(automation.powerChanged(true))
        assertTrue(automation.claimPendingStart())
        assertFalse(automation.powerChanged(true))
        assertFalse(automation.claimPendingStart())
        assertTrue(automation.powerChanged(false))
        assertFalse(automation.powerChanged(false))
    }

    @Test fun pendingStartIsCancelledIfPowerIsRemovedBeforeCameraIsReady() {
        val automation = UsbRecordingAutomation()
        automation.powerChanged(true)
        assertFalse(automation.powerChanged(false))
        assertFalse(automation.claimPendingStart())
        automation.powerChanged(true)
        assertTrue(automation.claimPendingStart())
    }

    @Test fun manualRecordingAndManualStopTakeOwnershipAway() {
        val automation = UsbRecordingAutomation()
        automation.powerChanged(true)
        automation.manualControl()
        assertFalse(automation.claimPendingStart())
        assertFalse(automation.powerChanged(false))
        automation.powerChanged(true)
        assertTrue(automation.claimPendingStart())
        automation.manualControl()
        assertFalse(automation.claimPendingStart())
        assertFalse(automation.powerChanged(false))
    }

    @Test fun leavingCameraClearsOwnershipAndAnOptOutResetsState() {
        val automation = UsbRecordingAutomation()
        automation.powerChanged(true)
        assertTrue(automation.claimPendingStart())
        automation.leaveCamera()
        assertFalse(automation.ownsRecording)
        assertFalse(automation.claimPendingStart())
        automation.reset()
        assertFalse(automation.powerChanged(false))
        automation.powerChanged(true)
        assertTrue(automation.claimPendingStart())
    }
}
