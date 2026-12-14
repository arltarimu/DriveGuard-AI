package com.lyne.adas.l1.inference

import java.io.DataInputStream
import java.io.File

// One big-endian float32 model output in, one compact line of normalized detections out.
fun main(args: Array<String>) {
    require(args.size == 7) { "labels height width axis1 axis2 score_threshold box_limit" }
    val labels = File(args[0]).readLines().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }
    val decoder = ObjectOutputDecoder(
        shape = intArrayOf(1, args[3].toInt(), args[4].toInt()),
        labels = labels,
        inputWidth = args[2].toInt(),
        inputHeight = args[1].toInt(),
        scoreThreshold = args[5].toFloat(),
        nmsIouThreshold = 0.50f,
        maxDetections = args[6].toInt(),
    )
    val data = DataInputStream(System.`in`.buffered())
    val floats = FloatArray(decoder.elementCount)
    // Each request starts with a marker, so an incomplete tensor fails instead of ending silently.
    while (true) {
        val marker = data.read()
        if (marker == -1) break
        require(marker == 1)
        for (i in floats.indices) floats[i] = data.readFloat()
        val decoded = decoder.decode(floats).joinToString(";") { hit ->
            val b = hit.box
            "${hit.cls},${hit.score},${b.left},${b.top},${b.right},${b.bottom}"
        }
        println(decoded)
        System.out.flush()
    }
}
