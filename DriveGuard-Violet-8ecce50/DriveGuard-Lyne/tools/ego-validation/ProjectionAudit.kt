package com.lyne.adas.l1.replay

/** Test DG1 parsing and mode selection. Intrinsics are a fixture, not KITTI calibration. */
internal fun auditProjection(history: List<EgoSample>) {
    val csv = buildString {
        appendLine("DG1,80,48,1.4,3")
        appendLine("pts_us,speed_mps,yaw_left_rad_s")
        for (s in history) appendLine("${s.us},${s.speed},${s.yaw}")
    }
    val log = EgoLog.read(csv.byteInputStream())
    val counts = mutableMapOf<ProjectionMode,Int>()
    for ((i,s) in history.withIndex()) {
        val projection = log.project(s.us,true)
        val base = log.project(s.us,false)
        val a = EgoForecast.trend(history,i)
        val rate = EgoForecast.yawTrend(history,i,a)
        val expected = when {
            EgoForecast.at(s.speed,s.yaw,1.0) == null -> ProjectionMode.INVALID
            projection.points.isEmpty() -> ProjectionMode.HIDDEN
            a == 0.0 && rate == 0.0 -> ProjectionMode.BASE
            rate == 0.0 -> ProjectionMode.SPEED
            a == 0.0 -> ProjectionMode.TURN
            else -> ProjectionMode.BOTH
        }
        check(projection.mode == expected)
        if (expected == ProjectionMode.BASE) check(projection == base)
        check(base.mode in setOf(ProjectionMode.BASE,ProjectionMode.HIDDEN,ProjectionMode.INVALID))
        check(projection.points.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 })
        counts[expected] = (counts[expected] ?: 0) + 1
    }
    System.err.println("DG1," + ProjectionMode.values().joinToString(",") { "$it=${counts[it] ?: 0}" })
}
