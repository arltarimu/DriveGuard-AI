package com.lyne.adas.l1.inference

import org.junit.Assert.assertEquals
import org.junit.Test

class ObjectOutputDecoderTest {
    @Test fun handlesBothLayoutsAndSuppressesDuplicateVehicleClasses() {
        val boxes = Array(7) { FloatArray(6) }
        boxes[0] = floatArrayOf(160f, 128f, 64f, 64f, 0.8f, 0.1f)
        boxes[1] = floatArrayOf(160f, 128f, 64f, 64f, 0.1f, 0.6f)
        boxes[2] = floatArrayOf(0.7f, 0.8f, 0.1f, 0.1f, 0.15f, 0.14f)
        boxes[3] = floatArrayOf(0.35f, Float.NaN, 0.1f, 0.1f, 0.9f, 0.0f)
        for (channelsFirst in listOf(true, false)) {
            val shape = if (channelsFirst) intArrayOf(1, 6, 7) else intArrayOf(1, 7, 6)
            val output = FloatArray(42) { i -> if (channelsFirst) boxes[i % 7][i / 7] else boxes[i / 6][i % 6] }
            val decoder = ObjectOutputDecoder(shape, listOf("car", "truck"), 320, 320, 0.4f, 0.5f, 50)
            val hits = decoder.decode(output)
            assertEquals(1, hits.size)
            assertEquals(ObjectClass.CAR, hits.single().cls)
            assertEquals(0.4f, hits.single().box.left, 0.0001f)
            assertEquals(0.3f, hits.single().box.top, 0.0001f)
        }
    }
}
