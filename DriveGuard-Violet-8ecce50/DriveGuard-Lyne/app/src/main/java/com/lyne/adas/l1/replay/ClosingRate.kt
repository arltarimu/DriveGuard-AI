package com.lyne.adas.l1.replay

import kotlin.math.abs

/** Camera-axis closing rate over the preceding interval. Offline evaluation only. */
internal object ClosingRate {
    private fun median(values: List<Double>): Double {
        val a = values.sorted()
        return (a[(a.size-1)/2]+a[a.size/2])/2
    }

    fun estimate(points: List<Observation>, heights: List<Double>): Double? {
        if (points.size !in 4..5 || heights.size != points.size ||
            heights.any { it !in .025.. .95 } ||
            points.any { it.us < 0 || it.point.forward !in 2.0..40.0 }) return null
        if (points.zipWithNext().any { (a,b) -> b.us-a.us !in 50000..500000 } ||
            points.last().us-points.first().us !in 600000..1500000) return null
        // Constant physical height. Ground estimates supply only the robust metric scale.
        val scale = median(points.mapIndexed { i,p -> heights[i]*p.point.forward })
        val depth = heights.map { scale/it }
        if (points.indices.any { abs(points[it].point.forward-depth[it]) > depth[it]*.2 }) return null
        val speed = median(points.indices.flatMap { i ->
            (i+1 until points.size).map { j ->
                (depth[i]-depth[j])*1e6/(points[j].us-points[i].us)
            }
        })
        val intercept = points.indices.map {
            depth[it]+speed*((points[it].us-points.first().us)*1e-6)
        }
        val center = median(intercept)
        return speed.takeIf { abs(it)<=55 && intercept.all { z -> abs(z-center)<=.04*center } }
    }
}
