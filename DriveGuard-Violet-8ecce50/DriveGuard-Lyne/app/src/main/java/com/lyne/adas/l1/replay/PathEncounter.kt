package com.lyne.adas.l1.replay

import kotlin.math.*

internal data class Observation(val us: Long, val point: GroundPoint)
internal data class Encounter(val entrySeconds: Double?, val endpoint: GroundPoint)

/** Diagnostic only. No classification of driver intent or collision probability. */
internal object PathEncounter {
    private fun rotate(p: GroundPoint, angle: Double): GroundPoint =
        GroundPoint(cos(angle)*p.right + sin(angle)*p.forward,
                    cos(angle)*p.forward - sin(angle)*p.right)

    // Move an older observation into the current camera coordinate system.
    private fun align(obs: Observation, now: Long, sensor: (Long) -> EgoSample?): GroundPoint? {
        var t = obs.us
        var p = obs.point
        while (t < now) {
            val s = sensor(t) ?: return null
            val end = min(now, t+50000L)
            val dt = (end-t)*1e-6
            val shift = EgoForecast.at(s.speed,s.yaw,dt) ?: return null
            p = rotate(GroundPoint(p.right-shift.right,p.forward-shift.forward),s.yaw*dt)
            t = end
        }
        return p
    }

    fun compare(history: List<Observation>, sensor: (Long) -> EgoSample?): Encounter? {
        if (history.size !in 4..5 || history.any { it.us < 0 || it.point.forward !in 2.0..40.0 ||
                abs(it.point.right) !in 0.0..25.0 }) return null
        if (history.zipWithNext().any { (a,b) -> b.us-a.us !in 1..500000 }) return null
        val now = history.last().us
        if (now-history.first().us !in 600000..1500000) return null
        val ego = sensor(now) ?: return null
        val current = history.last().point
        val past = history.dropLast(1).map { (it.us-now)*1e-6 to (align(it,now,sensor) ?: return null) }
        val denom = past.sumOf { it.first*it.first }
        val vx = past.sumOf { (t,p) -> t*(p.right-current.right) } / denom
        val vz = past.sumOf { (t,p) -> t*(p.forward-current.forward) } / denom
        if (hypot(vx,vz)>55 || past.any { (t,p) ->
                abs(p.right-current.right-vx*t) > .45 || abs(p.forward-current.forward-vz*t) > 1.2
            }) return null
        var entry: Double? = null
        var relative = current
        for (step in 1..20) {
            val t = step*.05
            val shift = EgoForecast.at(ego.speed,ego.yaw,t) ?: return null
            relative = rotate(GroundPoint(current.right+vx*t-shift.right,
                current.forward+vz*t-shift.forward),ego.yaw*t)
            if (entry == null && abs(current.right)>1.8 && abs(relative.right)<=1.8 &&
                relative.forward in 0.0..5.0) entry = t
        }
        return Encounter(entry,relative)
    }
}
