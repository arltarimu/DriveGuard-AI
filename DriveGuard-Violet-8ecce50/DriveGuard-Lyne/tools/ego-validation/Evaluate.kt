package com.lyne.adas.l1.replay

import java.io.File
import kotlin.math.*

fun main(args: Array<String>) {
    val poses = File(args[0]).readLines().map { line ->
        line.trim().split(Regex("\\s+")).map(String::toDouble).also { require(it.size==12 && it.all(Double::isFinite)) }
    }
    val times = File(args[1]).readLines().map { it.trim().toDouble() }
    require(times.size==poses.size && times.zipWithNext().all { (a,b) -> b>a })
    println("frame,yaw_left_rad_s,right_m,forward_m,predicted_right_m,predicted_forward_m,straight_forward_m,adjusted_right_m,adjusted_forward_m,acceleration,turn_right_m,turn_forward_m,yaw_trend")
    val history = mutableListOf<EgoSample>()
    // KITTI reference poses transform camera coordinates into the sequence frame.
    fun relative(i:Int, j:Int): GroundPoint {
        val a=poses[i]
        val b=poses[j]
        fun axis(k:Int) = (0..2).sumOf { r -> a[4*r+k]*(b[4*r+3]-a[4*r+3]) }
        return GroundPoint(axis(0),axis(2))
    }
    for(i in 3 until poses.size-10) {
        val recent = relative(i-3,i)
        val elapsed = times[i]-times[i-3]
        val speed = hypot(recent.right,recent.forward)/elapsed
        val a = poses[i-3]
        val b = poses[i]
        fun dot(k:Int) = (0..2).sumOf { r -> a[4*r+k]*b[4*r+2] }
        val yaw = -atan2(dot(0),dot(2))/elapsed
        val sample = EgoSample((times[i]*1e6).roundToLong(),speed,yaw)
        history.add(sample)
        val p = EgoForecast.at(speed,yaw,1.0) ?: continue
        val trend = EgoForecast.trend(history,history.lastIndex)
        val adjusted = requireNotNull(EgoForecast.adjusted(sample, trend, 1.0))
        val rate = EgoForecast.yawTrend(history,history.lastIndex,trend)
        val turning = requireNotNull(EgoForecast.turning(sample,trend,rate,1.0))
        val target = times[i]+1.0
        val next = (i+1..i+10).firstOrNull { times[it]>=target } ?: continue
        if (times[next]-times[next-1] > .15) continue
        val weight = (target-times[next-1])/(times[next]-times[next-1])
        val before = relative(i,next-1)
        val after = relative(i,next)
        val actual = GroundPoint(before.right*(1-weight)+after.right*weight,
            before.forward*(1-weight)+after.forward*weight)
        println(listOf(i,yaw,actual.right,actual.forward,p.right,p.forward,speed,adjusted.right,adjusted.forward,trend,turning.right,turning.forward,rate).joinToString(","))
    }
    auditProjection(history)
}
