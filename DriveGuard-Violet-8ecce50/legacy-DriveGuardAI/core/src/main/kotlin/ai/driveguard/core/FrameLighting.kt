package ai.driveguard.core

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class LightingReason { NONE, LOW_LIGHT, LOW_CONTRAST, OVEREXPOSED, MIXED_CLIPPING }
enum class Preprocessing(val logName: String) { RAW("raw"), GAMMA("gamma_0.7") }

data class FrameLighting(val visibility: Visibility, val reason: LightingReason)

fun measureLighting(pixels: IntArray, width: Int, height: Int): FrameLighting {
    require(width > 0 && height > 0 && width.toLong() * height == pixels.size.toLong())
    var count = 0
    var dark = 0
    var bright = 0
    var sum = 0L
    var squared = 0L
    for (row in 0 until height step 4) {
        for (column in 0 until width step 4) {
            val pixel = pixels[row * width + column]
            val luma = (77 * (pixel shr 16 and 255) + 150 * (pixel shr 8 and 255) + 29 * (pixel and 255)) / 256
            if (luma <= 24) dark++
            if (luma >= 248) bright++
            sum += luma
            squared += luma * luma
            count++
        }
    }
    val mean = sum.toDouble() / count
    val deviation = sqrt((squared.toDouble() / count - mean * mean).coerceAtLeast(0.0))
    return when {
        mean > 245.0 -> FrameLighting(Visibility.LIMITED, LightingReason.OVEREXPOSED)
        deviation < 8.0 -> FrameLighting(Visibility.LIMITED, LightingReason.LOW_CONTRAST)
        dark.toDouble() / count >= 0.50 && bright.toDouble() / count >= 0.10 ->
            FrameLighting(Visibility.LIMITED, LightingReason.MIXED_CLIPPING)
        mean < 52.0 -> FrameLighting(Visibility.LOW_LIGHT, LightingReason.LOW_LIGHT)
        else -> FrameLighting(Visibility.NORMAL, LightingReason.NONE)
    }
}

private val gammaLut = IntArray(256) { (255 * (it / 255.0).pow(0.7)).roundToInt() }

fun Preprocessing.channel(value: Int): Byte =
    (if (this == Preprocessing.GAMMA) gammaLut[value] else value).toByte()
