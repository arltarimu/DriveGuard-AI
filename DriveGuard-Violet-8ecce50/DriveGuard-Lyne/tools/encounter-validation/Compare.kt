package com.lyne.adas.l1.replay

fun main(args: Array<String>) {
    val height = args.getOrNull(0)?.toDouble() ?: 1.65
    val pitch = args.getOrNull(1)?.toDouble() ?: 0.0
    val camera = EgoLog.read("DG1,90,90,$height,$pitch\npts_us,speed_mps,yaw_left_rad_s\n0,1,0".byteInputStream())
    generateSequence(::readLine).forEach { line ->
        val values = line.split(',').map(String::toDouble)
        val times = when (args.getOrNull(2)) {
            "rate5" -> listOf(0,2,5,7,10)
            "tracked" -> values.subList(15,20).map { it.toInt() }
            else -> listOf(0,2,4,6)
        }
        val past = times.indices.mapNotNull {
            val x = values[it*2]
            val z = values[it*2+1]
            val point = if (values.last()==0.0) GroundPoint(x,z) else camera.ground(ReplayPoint(x,z))
            point?.let { p -> Observation(times[it]*100000L,p) }
        }
        if (args.getOrNull(2) in listOf("rate","rate5","tracked")) {
            if (past.size != times.size) println("skip") else {
                val baseline = (past.first().point.forward-past.last().point.forward)/(times.last()*.1)
                val rate = ClosingRate.estimate(past,values.subList(times.size*2,times.size*3))
                println("$baseline,$rate")
            }
            return@forEach
        }
        val result = PathEncounter.compare(past) { us ->
            val i = (us/100000).toInt()
            EgoSample(i*100000L,values[8+i*2],values[9+i*2])
        }
        if (result==null) println("skip") else println("${result.entrySeconds ?: -1.0},${result.endpoint.right},${result.endpoint.forward}")
    }
}
