package com.lyne.adas.l1.inference

/** Decodes the raw YOLO head for both Android and offline replay. */
internal class ObjectOutputDecoder(
    shape: IntArray,
    labels: List<String>,
    private val inputWidth: Int,
    private val inputHeight: Int,
    private val scoreThreshold: Float,
    private val nmsIouThreshold: Float,
    private val maxDetections: Int,
) {
    private val classTable = LabelMap.tableFor(labels)
    init {
        require(shape.size == 3 && shape[0] == 1 && minOf(shape[1], shape[2]) > 4)
        require(inputWidth > 0 && inputHeight > 0 && maxDetections > 0)
    }
    private val channelsFirst = shape[1] <= shape[2]
    private val numChannels = if (channelsFirst) shape[1] else shape[2]
    private val numBoxes = if (channelsFirst) shape[2] else shape[1]
    private val numClasses = (numChannels - 4).coerceAtLeast(1)
    val elementCount = shape.fold(1) { a, b -> a * b }

    fun decode(scratch: FloatArray): List<Detection> {
        require(scratch.size == elementCount)
        val dets = ArrayList<Detection>(16)
        val thr = scoreThreshold * 0.65f // tracker keeps tracks alive on weaker hits
        for (n in 0 until numBoxes) {
            var best = -1
            var bestScore = 0f
            for (c in 0 until numClasses) {
                val s = at(scratch, 4 + c, n)
                if (s > bestScore) { bestScore = s; best = c }
            }
            if (bestScore < thr || best < 0) continue
            var xc = at(scratch, 0, n); var yc = at(scratch, 1, n); var w = at(scratch, 2, n); var h = at(scratch, 3, n)
            // Normalize if the export emits input-pixel coordinates.
            if (xc > 1.5f || w > 1.5f) {
                val iw = inputWidth.toFloat(); val ih = inputHeight.toFloat()
                xc /= iw; w /= iw; yc /= ih; h /= ih
            }
            val box = BBox(
                (xc - w / 2f).coerceIn(0f, 1f),
                (yc - h / 2f).coerceIn(0f, 1f),
                (xc + w / 2f).coerceIn(0f, 1f),
                (yc + h / 2f).coerceIn(0f, 1f),
            )
            if (!(box.area > 0f)) continue
            dets.add(Detection(mapClass(best), bestScore, box))
        }
        // A person sitting on a motorcycle/bicycle is its rider, not a pedestrian.
        return RiderMerge.merge(nms(dets))
    }

    /** Read element [channel, box] from the dequantized scratch honoring layout. */
    private fun at(scratch: FloatArray, channel: Int, box: Int): Float =
        if (channelsFirst) scratch[channel * numBoxes + box] else scratch[box * numChannels + channel]

    private fun mapClass(idx: Int): ObjectClass = if (idx in classTable.indices) classTable[idx] else ObjectClass.UNKNOWN

    private fun nms(dets: ArrayList<Detection>): ArrayList<Detection> {
        if (dets.size <= 1) return dets
        dets.sortByDescending { it.score }
        val keep = ArrayList<Detection>(dets.size.coerceAtMost(maxDetections))
        val removed = BooleanArray(dets.size)
        for (i in dets.indices) {
            if (removed[i]) continue
            val a = dets[i]
            keep.add(a)
            if (keep.size >= maxDetections) break
            for (j in i + 1 until dets.size) {
                if (removed[j]) continue
                val b = dets[j]
                // Vehicles are NMS'd as one group: the model often scores the same truck as both "truck"
                // and "bus" (or an SUV as car/truck); class-wise NMS kept both and split the track.
                if (nmsGroup(a.cls) == nmsGroup(b.cls) && a.box.iou(b.box) > nmsIouThreshold) removed[j] = true
            }
        }
        return keep
    }

    private fun nmsGroup(c: ObjectClass): Int = when {
        c.isVehicle -> 1
        c == ObjectClass.MOTORCYCLE || c == ObjectClass.BICYCLE -> 2
        c == ObjectClass.ANIMAL -> 3 // own group: never suppresses (or is suppressed by) a road user
        else -> 10 + c.ordinal
    }

}
