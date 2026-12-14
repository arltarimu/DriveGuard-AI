package com.lyne.adas.l1.replay

import org.junit.Assert.*
import org.junit.Test

class PathEncounterTest {
    private fun tracks(z:Double, vx:Double = -3.0) = (0..3).map {
        val t=(it-3)*.2
        Observation(it*200000L, GroundPoint(3.0+vx*t,z-10*t))
    }

    private fun sensor(us:Long) = EgoSample(us,10.0,0.0)

    @Test fun samePlaceAtDifferentTimesIsNotAnEncounter() {
        val near = PathEncounter.compare(tracks(10.0),::sensor)!!
        assertEquals(.5,near.entrySeconds!!,.051)
        assertEquals(0.0,near.endpoint.right,.0001)
        assertNull(PathEncounter.compare(tracks(21.0),::sensor)!!.entrySeconds)
        assertNull(PathEncounter.compare(tracks(10.0,0.0),::sensor)!!.entrySeconds)
    }

    @Test fun rejectsMissingSensorDiscontinuityAndInconsistentTrack() {
        val samples=tracks(10.0)
        assertNull(PathEncounter.compare(samples) { if (it==250000L) null else sensor(it) })
        assertNull(PathEncounter.compare(samples.reversed(),::sensor))
        assertNull(PathEncounter.compare(samples.drop(1),::sensor))
        assertNull(PathEncounter.compare(samples.toMutableList().apply {
            this[1]=Observation(200000,GroundPoint(10.0,14.0))
        },::sensor))
    }

    @Test fun cameraGroundProjectionAndStaleness() {
        val log=EgoLog.read("DG1,90,90,1.5,0\npts_us,speed_mps,yaw_left_rad_s\n0,10,0".byteInputStream())
        val p=log.ground(ReplayPoint(.65,.575))!!
        assertEquals(3.0,p.right,.0001)
        assertEquals(10.0,p.forward,.0001)
        assertNull(log.ground(ReplayPoint(.65,.5)))
        assertNull(PathEncounter.compare(tracks(10.0),log::sampleAt))
    }

    @Test fun stationaryObjectDuringLeftTurnStaysAtFixedWorldPosition() {
        val history=(0..3).map {
            val t=(it-3)*.2
            val angle=.2*t
            val dx=3.0-50*(kotlin.math.cos(angle)-1)
            val dz=15.0-50*kotlin.math.sin(angle)
            Observation(it*200000L,GroundPoint(dx*kotlin.math.cos(angle)+dz*kotlin.math.sin(angle),
                dz*kotlin.math.cos(angle)-dx*kotlin.math.sin(angle)))
        }
        val result=PathEncounter.compare(history) { EgoSample(it,10.0,.2) }!!
        assertEquals(53*kotlin.math.cos(.2)+15*kotlin.math.sin(.2)-50,result.endpoint.right,.001)
        assertEquals(15*kotlin.math.cos(.2)-53*kotlin.math.sin(.2),result.endpoint.forward,.001)
    }
}
