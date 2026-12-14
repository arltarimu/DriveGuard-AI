package com.lyne.adas.l1.replay

import java.io.InputStream
import kotlin.math.*

internal data class GroundPoint(val right: Double, val forward: Double)

/** Camera at vehicle center, forward speed in m/s, positive yaw turns left. */
internal object EgoForecast {
    // Require a continuous, plausible trend over roughly 400 ms of past data.
    fun trend(history: List<EgoSample>, index: Int): Double {
        val now = history[index]
        for (i in index - 1 downTo maxOf(0, index - 64)) {
            val old = history[i]
            val next = history[i+1]
            val dt = (next.us - old.us)/1e6
            val span = (now.us - old.us)/1e6
            if (dt <= 0 || dt > .15 || span > .55 || old.speed !in 0.0..65.0 ||
                abs(next.speed - old.speed) > 6*dt) return 0.0
            if (span < .38) continue
            val a = (now.speed - old.speed)/span
            if (a !in -4.0..3.0 || abs(a) < .2 || now.speed+a !in 0.0..65.0 ||
                (now.speed+a)*abs(now.yaw) > 9.0) return 0.0
            for (j in i+1 until index) {
                val expected = old.speed + a*((history[j].us - old.us)/1e6)
                if (abs(history[j].speed - expected) > .25) return 0.0
            }
            return a
        }
        return 0.0
    }

    // Offline experiment. Ignore interrupted, noisy or implausible turn histories.
    fun yawTrend(history: List<EgoSample>, index: Int, acceleration: Double): Double {
        val now = history[index]
        for (i in index - 1 downTo maxOf(0, index - 64)) {
            val old = history[i]
            val dt = (history[i+1].us - old.us)/1e6
            val span = (now.us - old.us)/1e6
            if (dt <= 0 || dt > .15 || span > .34 || abs(old.yaw) !in 0.0..1.2 ||
                abs(history[i+1].yaw-old.yaw) > 1.2*dt) return 0.0
            if (span < .19) continue
            val rate = (now.yaw-old.yaw)/span
            if (abs(rate) !in .03.. .8 || abs(now.yaw+rate) > 1.2 ||
                max(now.speed, now.speed+acceleration)*max(abs(now.yaw),abs(now.yaw+rate)) > 9.0)
                return 0.0
            for (j in i+1 until index) {
                val expected = old.yaw + rate*((history[j].us-old.us)/1e6)
                if (abs(history[j].yaw-expected) > .025) return 0.0
            }
            return rate
        }
        return 0.0
    }

    fun turning(sample: EgoSample, a: Double, rate: Double, seconds: Double): GroundPoint? {
        if (rate == 0.0) return adjusted(sample,a,seconds)
        if (at(sample.speed,sample.yaw,seconds) == null || abs(rate) !in 0.0.. .8 ||
            a !in -4.0..3.0 || sample.speed+a !in 0.0..65.0) return null
        val dt = seconds/20
        var x = 0.0
        var z = 0.0
        for (step in 0 until 20) {
            val t = (step+.5)*dt
            val angle = sample.yaw*t + rate*t*t/2
            val ds = (sample.speed+a*t)*dt
            x -= ds*sin(angle)
            z += ds*cos(angle)
        }
        return GroundPoint(x,z)
    }

    fun adjusted(sample: EgoSample, a: Double, seconds: Double): GroundPoint? {
        val base = at(sample.speed, sample.yaw, seconds) ?: return null
        if (a == 0.0) return base
        val angle = sample.yaw * seconds
        val change = a * seconds * seconds
        if (abs(angle) < 1e-5) return GroundPoint(base.right - change*angle/3, base.forward + change/2)
        // Integrate (v+a*t) times the rotating forward vector.
        val scale = change/(angle*angle)
        return GroundPoint(base.right + scale*(angle*cos(angle)-sin(angle)),
            base.forward + scale*(angle*sin(angle)+cos(angle)-1))
    }

    fun at(speed: Double, yaw: Double, seconds: Double): GroundPoint? {
        if (speed !in 1.0..65.0 || abs(yaw) !in 0.0..1.2 ||
            seconds !in 0.0..1.0 || speed*abs(yaw) > 9.0) return null
        val angle = yaw*seconds
        if (abs(angle) < 1e-7) return GroundPoint(0.0,speed*seconds)
        return GroundPoint(speed*(cos(angle)-1)/yaw, speed*sin(angle)/yaw)
    }
}

internal enum class ProjectionMode(val label: String) {
    BASE("기본 진로"), SPEED("가속도만"), TURN("회전율 변화만"), BOTH("가속도와 회전율 변화"),
    STALE("센서 기록 없음·만료"), INVALID("운동 범위 초과"), HIDDEN("투영 범위 부족")
}

internal data class EgoProjection(val mode: ProjectionMode, val points: List<ReplayPoint> = emptyList())

internal data class EgoSample(val us: Long, val speed: Double, val yaw: Double)

/** Local synchronized simulation only. Assumes centered rectified intrinsics, no mount roll. */
internal class EgoLog private constructor(
    private val data: List<EgoSample>, private val tanH: Double, private val tanV: Double,
    private val height: Double, private val pitch: Double
) {
    fun sampleAt(frameUs: Long): EgoSample? {
        val index = data.binarySearchBy(frameUs) { it.us }
        val sample = data.getOrNull(if (index >= 0) index else -index-2) ?: return null
        return sample.takeIf { frameUs - sample.us in 0..150000 }
    }

    fun ground(point: ReplayPoint): GroundPoint? {
        if (point.x !in .01.. .99 || point.y !in .01.. .99) return null
        val u = (point.x-.5)*2*tanH
        val v = (point.y-.5)*2*tanV
        val down = sin(pitch)+v*cos(pitch)
        if (down <= .01) return null
        val scale = height/down
        return GroundPoint(scale*u,scale*(cos(pitch)-v*sin(pitch))).takeIf { it.forward in 2.0..40.0 }
    }

    fun path(frameUs: Long, experiment: Boolean = false): List<ReplayPoint> =
        project(frameUs, experiment).points

    fun project(frameUs: Long, experiment: Boolean): EgoProjection {
        val sample = sampleAt(frameUs) ?: return EgoProjection(ProjectionMode.STALE)
        if (EgoForecast.at(sample.speed,sample.yaw,1.0) == null) return EgoProjection(ProjectionMode.INVALID)
        val index = if (experiment) data.binarySearchBy(sample.us) { it.us } else -1
        val a = if (experiment) EgoForecast.trend(data,index) else 0.0
        val rate = if (experiment) EgoForecast.yawTrend(data,index,a) else 0.0
        val c = cos(pitch)
        val s = sin(pitch)
        val points = (1..20).mapNotNull { step ->
            val p = EgoForecast.turning(sample,a,rate,step/20.0) ?: return@mapNotNull null
            val z = p.forward*c + height*s
            if (z <= 0.1) return@mapNotNull null
            val x = .5 + p.right/(2*tanH*z)
            val y = .5 + (height*c-p.forward*s)/(2*tanV*z)
            ReplayPoint(x,y).takeIf { x in 0.0..1.0 && y in 0.0..1.0 }
        }
        if (points.size < 2) return EgoProjection(ProjectionMode.HIDDEN)
        val mode = when {
            a != 0.0 && rate != 0.0 -> ProjectionMode.BOTH
            a != 0.0 -> ProjectionMode.SPEED
            rate != 0.0 -> ProjectionMode.TURN
            else -> ProjectionMode.BASE
        }
        return EgoProjection(mode, points)
    }

    companion object {
        fun read(input: InputStream): EgoLog {
            val reader = input.bufferedReader()
            fun next(): String? {
                val line = StringBuilder()
                while (true) {
                    val ch = reader.read()
                    if (ch == -1 && line.isEmpty()) return null
                    if (ch == -1 || ch == 10) return line.toString().removeSuffix("\r")
                    require(line.length < 160)
                    line.append(ch.toChar())
                }
            }
            val meta = requireNotNull(next()).split(',')
            require((meta.size == 5 && meta[0] == "DG1") || (meta.size == 10 && meta[0] == "DG2"))
            val (hf,vf,h) = meta.subList(1,4).map(String::toDouble)
            require(hf in 25.0..130.0 && vf in 15.0..110.0 && h in .5..3.5)
            val tilt = if (meta[0]=="DG1") meta[4].toDouble() else {
                // Three surveyed level-ground targets, sorted by forward distance.
                val markers = meta.drop(4).map(String::toDouble).chunked(2)
                require(markers.zipWithNext().all { (a,b) -> b[0]-a[0]>=1 && b[1]<a[1] })
                require(markers.last()[0]-markers.first()[0]>=6)
                val angles = markers.map { (distance,y) ->
                    require(distance in 2.0..40.0 && y in .01.. .99)
                    Math.toDegrees(atan2(h,distance)-atan((2*y-1)*tan(Math.toRadians(vf/2))))
                }.sorted()
                require(angles.last()-angles.first() <= .35)
                angles[1]
            }
            require(tilt in -15.0..25.0)
            require(next()=="pts_us,speed_mps,yaw_left_rad_s")
            val rows = ArrayList<EgoSample>()
            while (true) {
                val fields = (next() ?: break).split(',')
                require(fields.size==3 && rows.size < 100000)
                val row = EgoSample(fields[0].toLong(), fields[1].toDouble(), fields[2].toDouble())
                require(row.us > (rows.lastOrNull()?.us ?: -1L) && row.speed.isFinite() && row.yaw.isFinite())
                rows.add(row)
            }
            require(rows.isNotEmpty())
            return EgoLog(rows,tan(Math.toRadians(hf/2)),tan(Math.toRadians(vf/2)),h,Math.toRadians(tilt))
        }
    }
}
