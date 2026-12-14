package ai.driveguard

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import kotlin.math.sqrt

class PhoneSensors(context: Context, private val onAcceleration: (Sample) -> Unit = {}) : SensorEventListener, LocationListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val locations = context.getSystemService(LocationManager::class.java)
    private val accelSensor = sensors.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val gyroSensor = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    data class Sample(val magnitude: Double, val timeNanos: Long)
    data class Snapshot(val location: Location?, val acceleration: Double?, val rotation: Double?)
    @Volatile private var fix: Location? = null
    @Volatile private var acceleration: Sample? = null
    @Volatile private var rotation: Sample? = null

    var accelerationListening = false
        private set

    fun hasFreshAcceleration(): Boolean {
        val last = acceleration ?: return false
        return SystemClock.elapsedRealtimeNanos() - last.timeNanos in 0..750_000_000
    }

    @SuppressLint("MissingPermission")
    fun start(gpsAllowed: Boolean, frequentAcceleration: Boolean = false) {
        accelerationListening = accelSensor?.let {
            val interval = if (frequentAcceleration) SensorManager.SENSOR_DELAY_GAME else SensorManager.SENSOR_DELAY_UI
            sensors.registerListener(this, it, interval)
        } ?: false
        gyroSensor?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        if (gpsAllowed) {
            try {
                locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0f, this,
                    Looper.getMainLooper())
            } catch (_: SecurityException) {
                fix = null
            } catch (_: IllegalArgumentException) {
                fix = null
            }
        }
    }

    fun stop() {
        sensors.unregisterListener(this)
        accelerationListening = false
        locations.removeUpdates(this)
        fix = null
        acceleration = null
        rotation = null
    }

    fun snapshot(): Snapshot {
        val now = SystemClock.elapsedRealtimeNanos()
        return Snapshot(fix?.takeIf { now - it.elapsedRealtimeNanos in 0..4_000_000_000L },
            acceleration?.takeIf { now - it.timeNanos in 0..750_000_000 }?.magnitude,
            rotation?.takeIf { now - it.timeNanos in 0..750_000_000 }?.magnitude)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = event.values
        val magnitude = sqrt(x.toDouble() * x + y.toDouble() * y + z.toDouble() * z)
        if (!magnitude.isFinite()) return
        val sample = Sample(magnitude, event.timestamp)
        when (event.sensor.type) {
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                acceleration = sample
                onAcceleration(sample)
            }
            Sensor.TYPE_GYROSCOPE -> rotation = sample
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onLocationChanged(location: Location) { fix = Location(location) }
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) { fix = null }
    @Deprecated("Deprecated in Android") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
}
