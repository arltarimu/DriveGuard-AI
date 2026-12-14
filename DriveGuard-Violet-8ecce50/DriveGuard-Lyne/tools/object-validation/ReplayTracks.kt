package com.lyne.adas.l1.replay

import com.lyne.adas.l1.inference.BBox
import com.lyne.adas.l1.inference.Detection
import com.lyne.adas.l1.inference.ObjectClass

/** One video timestamp and its detections in, one image-space world frame out. */
fun main() {
    val replay = ReplayWorldModel()
    while (true) {
        val line = readlnOrNull() ?: break
        val (timestamp, encoded) = line.split('\t', limit = 2)
        val detections = encoded.split(';').filter { it.isNotBlank() }.map {
            val fields = it.split(',')
            Detection(ObjectClass.valueOf(fields[0]), fields[1].toFloat(),
                BBox(fields[2].toFloat(), fields[3].toFloat(), fields[4].toFloat(), fields[5].toFloat()))
        }
        val tracks = replay.update(timestamp.toLong(), detections).joinToString(";") { hit ->
            val b = hit.box
            val trail = hit.trail.joinToString("|") { "${it.x}:${it.y}" }
            "${hit.id},${hit.cls},${hit.confirmed},${b.left},${b.top},${b.right},${b.bottom},$trail,${hit.motion?.future?.x ?: ""},${hit.motion?.future?.y ?: ""},${hit.motion?.inverseWidth ?: ""},${hit.motion?.approach ?: ""}"
        }
        println("$timestamp\t$tracks")
        System.out.flush()
    }
}
