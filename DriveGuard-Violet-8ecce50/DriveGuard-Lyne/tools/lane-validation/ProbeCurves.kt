package com.lyne.adas.l1.replay

import com.lyne.adas.l1.inference.LaneLineCore
import com.lyne.adas.l1.inference.LaneLines
import java.io.DataInputStream
import java.io.File

fun main(paths: Array<String>) {
    val compareLowContrast = paths.firstOrNull() == "--compare-low-contrast"
    for (path in if (compareLowContrast) paths.drop(1) else paths.toList()) {
        val file = File(path)
        val timestamps = File("$path.us").readLines().map(String::toLong)
        val w = 192; val h = 108
        val frameSize = w * h * 3
        val samples = linkedMapOf<Long, IntArray>()
        DataInputStream(file.inputStream().buffered()).use { input ->
            var index = 0
            val rgb = ByteArray(frameSize)
            while (input.readNBytes(rgb, 0, rgb.size) == rgb.size) {
                samples[timestamps[index]] = IntArray(w * h) { i ->
                    ((rgb[i * 3].toInt() and 255) shl 16) or ((rgb[i * 3 + 1].toInt() and 255) shl 8) or
                        (rgb[i * 3 + 2].toInt() and 255)
                }
                index++
            }
            check(index == timestamps.size)
        }
        var detector = LaneLineCore()
        val history = CurveHistory()
        var previous: Long? = null
        var lines = LaneLines.NONE
        for (time in 0L..samples.keys.last() step ReplayTimeline.STEP_MS * 1_000) {
            val selected = ReplayTimeline.trackingTimes(samples.keys.filter { it in time - 1_250_000..time + 250_000 }, time)
            val current = selected.last()
            val last = previous
            val inputTimes = when {
                last == current -> emptyList()
                last != null && ReplayTimeline.continuesTracking(last, current) -> listOf(current)
                else -> {
                    detector = LaneLineCore()
                    selected
                }
            }
            for (timestamp in inputTimes) lines = detector.detect(samples.getValue(timestamp), w, h)
            previous = current
            val frame = samples.getValue(current)
            val standardCurve = ReplayCurveEstimator.review(frame)
            val baseline = ReplayLaneGeometry.from(if (compareLowContrast) standardCurve else ReplayCurveReview(), lines)
            val curve = if (compareLowContrast) ReplayCurveEstimator.review(frame, useLowContrast = true) else standardCurve
            val candidate = ReplayLaneGeometry.from(history.update(current, curve), lines)
            val stripe = candidate.centerStripe()
            check(stripe.size == candidate.band.size)
            for ((i,center) in candidate.laneFollowingPath().withIndex()) {
                val a = stripe[i]
                val b = stripe[stripe.lastIndex-i]
                check(a.y == center.y && b.y == center.y)
                check(a.x < center.x && center.x < b.x)
                check(candidate.band[i].x < a.x && b.x < candidate.band[stripe.lastIndex-i].x)
                check(kotlin.math.abs((a.x+b.x)*.5-center.x)<1e-9)
            }
            fun geometry(points: List<ReplayPoint>) = points.joinToString(";") { "${it.x}:${it.y}" }
            println(listOf(file.name, time, current, geometry(baseline.left), geometry(baseline.right),
                geometry(candidate.left), geometry(candidate.right), candidate.band.isNotEmpty(), candidate.visibilityLimited, candidate.limit?.name.orEmpty(), candidate.boosted, geometry(candidate.laneFollowingPath())).joinToString(","))
        }
    }
}
