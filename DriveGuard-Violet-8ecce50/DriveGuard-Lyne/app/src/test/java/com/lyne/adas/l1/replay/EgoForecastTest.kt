package com.lyne.adas.l1.replay

import org.junit.Assert.*
import org.junit.Test

class EgoForecastTest {
    private fun log(rows:String) = EgoLog.read(("DG1,80,48,1.4,3\npts_us,speed_mps,yaw_left_rad_s\n"+rows).byteInputStream())

    @Test fun straightAndTurnSigns() {
        assertEquals(GroundPoint(0.0,8.0),EgoForecast.at(8.0,0.0,1.0))
        val left = EgoForecast.at(10.0,.2,1.0)!!
        val right = EgoForecast.at(10.0,-.2,1.0)!!
        assertEquals(-.99667,left.right,.0001)
        assertEquals(left.right,-right.right,.0001)
        assertEquals(9.93347,left.forward,.0001)
    }

    @Test fun rejectUnknownStoppedAndImpossible() {
        assertNull(EgoForecast.at(Double.NaN,0.0,1.0))
        assertNull(EgoForecast.at(12.0,Double.NaN,1.0))
        assertNull(EgoForecast.at(.1,.1,1.0))
        assertNull(EgoForecast.at(30.0,.6,1.0))
    }

    @Test fun timeAlignmentNeverLooksAhead() {
        val trace=log("100000,12,0.2\n400000,12,-0.2\n")
        assertTrue(trace.path(99999).isEmpty())
        assertTrue(trace.path(250000).last().x < .5)
        assertTrue(trace.path(250001).isEmpty())
        assertTrue(trace.path(400000).last().x > .5)
        assertTrue(trace.path(550001).isEmpty())
    }

    @Test fun malformedLogRejected() {
        for (bad in listOf("0,NaN,0","5,10,0\n4,10,0","1,10,0\n1,10,0","1,3","2".repeat(170))) {
            assertTrue(runCatching { log(bad) }.isFailure)
        }
    }

    private fun targets(markers: String) = EgoLog.read(
        "DG2,90,90,1.6,$markers\npts_us,speed_mps,yaw_left_rad_s\n0,10,0".byteInputStream())

    @Test fun recoverMountPitchAndRoundTrip() {
        for (deg in listOf(-4.0,0.0,7.5)) {
            val markers = listOf(4,8,16).joinToString(",") {
                val y = .5+.5*Math.tan(Math.atan(1.6/it)-Math.toRadians(deg))
                "$it,$y"
            }
            val camera = targets(markers)
            val y = .5+.5*Math.tan(Math.atan(.16)-Math.toRadians(deg))
            assertEquals(y,camera.path(0).last().y,1e-9)
            assertEquals(10.0,camera.ground(ReplayPoint(.5,y))!!.forward,1e-9)
            assertNull(camera.ground(ReplayPoint(.5,.2)))
        }
    }

    @Test fun rejectInconsistentOrUnusableMarkers() {
        for (s in listOf("4,.7,8,.6,16,.53","4,.7,4,.7,16,.55","4,.7,5,.66,8,.6",
            "4,.7,8,.6,16,NaN","4,.7,8,.6","16,.55,8,.6,4,.7")) {
            assertTrue(runCatching { targets(s) }.isFailure)
        }
    }

    @Test fun speedTrendIsCausalAndRejectsGapsAndSpikes() {
        val rows = (0..5).map { EgoSample(it*100000L, 10.0+.2*it, .15) }.toMutableList()
        rows[5] = rows[5].copy(speed=40.0)
        assertEquals(2.0, EgoForecast.trend(rows,4), 1e-8)
        assertEquals(0.0, EgoForecast.trend(rows,3), 0.0)
        assertEquals(0.0, EgoForecast.trend(rows,5), 0.0)
        rows.removeAt(2)
        assertEquals(0.0, EgoForecast.trend(rows,3), 0.0)
    }

    @Test fun accelerationIntegratesWithTurnAndBraking() {
        val sample = EgoSample(0,10.0,0.0)
        assertEquals(GroundPoint(0.0,8.5), EgoForecast.adjusted(sample,-3.0,1.0))
        val left = EgoForecast.adjusted(sample.copy(yaw=.2),2.0,1.0)!!
        val right = EgoForecast.adjusted(sample.copy(yaw=-.2),2.0,1.0)!!
        assertEquals(-left.right,right.right,1e-8)
        assertEquals(10.92349,left.forward,1e-4)
        assertEquals(-1.12947,left.right,1e-4)
        assertNull(EgoForecast.adjusted(sample,2.0,1.1))
    }

    @Test fun changingTurnUsesPastSamplesOnlyAndRejectsDiscontinuities() {
        val data = (0..3).map { EgoSample(it*100000L, 8.0, it*.04) }.toMutableList()
        data[3] = data[3].copy(yaw=-1.0)
        assertEquals(.4, EgoForecast.yawTrend(data,2,0.0),1e-8)
        assertEquals(0.0, EgoForecast.yawTrend(data,3,0.0),0.0)
        assertEquals(0.0, EgoForecast.yawTrend(data,2,20.0),0.0)
        data[1] = data[1].copy(yaw=.0)
        assertEquals(0.0, EgoForecast.yawTrend(data,2,0.0),0.0)
        data.removeAt(1)
        assertEquals(0.0, EgoForecast.yawTrend(data,1,0.0),0.0)
    }

    @Test fun changingYawIntegratesSymmetricallyAndKeepsFallback() {
        val s = EgoSample(0, 8.0, .08)
        val left = EgoForecast.turning(s,0.0,.4,1.0)!!
        val right = EgoForecast.turning(s.copy(yaw=-.08),0.0,-.4,1.0)!!
        assertEquals(left.right,-right.right,1e-8)
        assertEquals(left.forward,right.forward,1e-8)
        assertTrue(left.right < -.8)
        assertEquals(EgoForecast.adjusted(s,1.0,1.0),EgoForecast.turning(s,1.0,0.0,1.0))
        assertNull(EgoForecast.turning(s,0.0,Double.NaN,1.0))
    }

    @Test fun projectedExperimentRequiresFreshHistoryAndLeavesDefaultIntact() {
        val sensor = log((0..5).joinToString("\n") { "${it*100000},10.0,${it*.04}" })
        val original = sensor.path(500000)
        assertTrue(original.isNotEmpty())
        assertNotEquals(original,sensor.path(500000,true))
        assertEquals(original,sensor.path(500000,false))
        assertEquals(sensor.path(0),sensor.path(0,true))
        assertTrue(sensor.path(660000,true).isEmpty())
    }

    @Test fun projectionReportsOnlyCorrectionsUsedInTheDisplayedPath() {
        fun result(dv: Double, dw: Double) = log((0..5).joinToString("\n") {
            "${it*100000},${10+dv*it},${dw*it}"
        }).project(500000,true)
        assertEquals(ProjectionMode.BASE,result(.0,.0).mode)
        assertEquals(ProjectionMode.SPEED,result(.2,.0).mode)
        assertEquals(ProjectionMode.TURN,result(.0,.04).mode)
        assertEquals(ProjectionMode.BOTH,result(.2,.04).mode)
        val single = log("0,10,0")
        assertEquals(ProjectionMode.BASE,single.project(150000,true).mode)
        assertEquals(ProjectionMode.STALE,single.project(150001,true).mode)
        assertEquals(ProjectionMode.INVALID,log("0,70,0").project(0,true).mode)
        assertEquals(ProjectionMode.HIDDEN,log("0,1,0").project(0,true).mode)
    }
}
