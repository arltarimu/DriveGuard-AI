package ai.driveguard

import android.content.Context
import android.graphics.Bitmap
import ai.driveguard.core.Box
import ai.driveguard.core.Detection
import ai.driveguard.core.RoadClass
import ai.driveguard.core.Visibility
import ai.driveguard.core.FrameLighting
import ai.driveguard.core.Preprocessing
import ai.driveguard.core.channel
import ai.driveguard.core.measureLighting
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

interface FrameDetector : Closeable {
    fun analyze(bitmap: Bitmap, threshold: Float, lowLightGamma: Boolean = false): Inference
}

data class Inference(val detections: List<Detection>, val lighting: FrameLighting,
                     val modelMs: Double, val preprocessing: Preprocessing)

class Detector(context: Context, threads: Int = 2) : FrameDetector {
    private val input = ByteBuffer.allocateDirect(SIDE * SIDE * 3).order(ByteOrder.nativeOrder())
    private val pixels = IntArray(SIDE * SIDE)
    private val boxes = Array(1) { Array(25) { FloatArray(4) } }
    private val classes = Array(1) { FloatArray(25) }
    private val scores = Array(1) { FloatArray(25) }
    private val count = FloatArray(1)
    private val outputs = mapOf(0 to boxes, 1 to classes, 2 to scores, 3 to count)
    private val interpreter: Interpreter

    init {
        val model = context.assets.openFd("efficientdet-lite0.tflite").use { asset ->
            FileInputStream(asset.fileDescriptor).channel.use { channel ->
                channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.declaredLength)
            }
        }
        interpreter = Interpreter(model, Interpreter.Options().setNumThreads(threads))
        try {
            val tensor = interpreter.getInputTensor(0)
            check(tensor.dataType() == DataType.UINT8 &&
                tensor.shape().contentEquals(intArrayOf(1, SIDE, SIDE, 3)))
            val expected = arrayOf(intArrayOf(1, 25, 4), intArrayOf(1, 25),
                intArrayOf(1, 25), intArrayOf(1))
            check(interpreter.outputTensorCount == expected.size)
            expected.forEachIndexed { index, shape ->
                val output = interpreter.getOutputTensor(index)
                check(output.dataType() == DataType.FLOAT32 && output.shape().contentEquals(shape))
            }
        } catch (error: RuntimeException) {
            interpreter.close()
            throw error
        }
    }

    override fun analyze(bitmap: Bitmap, threshold: Float, lowLightGamma: Boolean): Inference {
        val scaled = Bitmap.createScaledBitmap(bitmap, SIDE, SIDE, true)
        try {
            scaled.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
        val lighting = measureLighting(pixels, SIDE, SIDE)
        val preprocessing = if (lowLightGamma && lighting.visibility == Visibility.LOW_LIGHT) {
            Preprocessing.GAMMA
        } else Preprocessing.RAW
        input.clear()
        for (pixel in pixels) {
            input.put(preprocessing.channel(pixel shr 16 and 255))
                .put(preprocessing.channel(pixel shr 8 and 255))
                .put(preprocessing.channel(pixel and 255))
        }
        input.rewind()
        val start = System.nanoTime()
        interpreter.runForMultipleInputsOutputs(arrayOf(input), outputs)
        val elapsed = (System.nanoTime() - start) / 1_000_000.0
        val detections = (0 until count[0].toInt().coerceIn(0, 25)).mapNotNull { index ->
            val score = scores[0][index]
            if (!score.isFinite() || score < threshold || score > 1f) return@mapNotNull null
            val kind = RoadClass.get(classes[0][index].toInt()) ?: return@mapNotNull null
            val b = boxes[0][index]
            val box = Box.fromModel(b[0], b[1], b[2], b[3]) ?: return@mapNotNull null
            Detection(kind, score, box)
        }
        return Inference(detections, lighting, elapsed, preprocessing)
    }

    override fun close() = interpreter.close()

    private companion object {
        const val SIDE = 320
    }
}
