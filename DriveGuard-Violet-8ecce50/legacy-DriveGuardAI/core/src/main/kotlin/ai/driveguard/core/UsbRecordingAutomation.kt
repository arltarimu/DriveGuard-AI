package ai.driveguard.core

/** Holds one pending start per USB connection and owns only recordings it starts. */
class UsbRecordingAutomation {
    private var attached = false
    private var startPending = false
    var ownsRecording = false
        private set

    /** True when disconnecting should stop an automatic recording. */
    fun powerChanged(usbAttached: Boolean): Boolean {
        if (attached == usbAttached) return false
        attached = usbAttached
        startPending = usbAttached
        if (usbAttached) return false
        val stop = ownsRecording
        ownsRecording = false
        return stop
    }

    fun claimPendingStart(): Boolean {
        if (!startPending) return false
        startPending = false
        ownsRecording = true
        return true
    }

    fun manualControl() {
        startPending = false
        ownsRecording = false
    }

    fun leaveCamera() {
        ownsRecording = false
    }

    fun reset() {
        attached = false
        manualControl()
    }
}
