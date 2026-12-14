package com.lyne.adas.l1.inference

import android.content.Context
import com.lyne.adas.l1.config.AdasConfig
import com.lyne.adas.l1.config.BackendPreference
import com.lyne.adas.l1.logging.Log
import org.tensorflow.lite.DataType
import java.nio.ByteBuffer

/**
 * YOLOv8n INT8 object detector. Handles both common export layouts ([1,C,N] channels-first and
 * [1,N,C]) and both coordinate conventions (normalized 0..1 or input-pixel). All scratch buffers
 * are allocated once and reused; only the small result list is created per frame.
 */
class ObjectDetector private constructor(
    private val engine: LiteRtEngine,
    labels: List<String>,
    config: AdasConfig,
) : Detector<List<Detection>> {

    constructor(
        context: Context,
        modelPath: String,
        labelsPath: String,
        config: AdasConfig,
        pref: BackendPreference,
        threads: Int,
    ) : this(
        LiteRtEngine.create(ModelAssets.loadModel(context, modelPath), pref, threads),
        ModelAssets.loadLabels(context, labelsPath),
        config,
    )

    override val name = "yolov8n"
    override val isStub = false

    override val backend: Backend get() = engine.backend

    private val pre = TensorPreprocessor(engine.inputShape, engine.inputDataType, engine.inputScale, engine.inputZeroPoint)

    private val decoder = ObjectOutputDecoder(
        shape = engine.outputShapes.first(),
        labels = labels,
        inputWidth = engine.inputShape[2],
        inputHeight = engine.inputShape[1],
        scoreThreshold = config.objectScoreThreshold,
        nmsIouThreshold = config.nmsIouThreshold,
        maxDetections = config.maxDetections,
    )
    private val scratch = FloatArray(decoder.elementCount)

    init {
        Log.i(name, "out=${engine.outputShapes.first().joinToString("x")} backend=$backend")
    }

    override fun detect(frame: CameraFrame): List<Detection> {
        pre.fill(frame.bitmap, engine.inputBuffer)
        engine.run()
        dequantizeOutput(engine.outputBuffers[0], engine.outputDataTypes[0], engine.outputScales[0], engine.outputZeroPoints[0])
        return decoder.decode(scratch)
    }

    /** Mean frame luminance (0..1) sampled during preprocessing of the last [detect] call. */
    val lastMeanLuma: Float get() = pre.meanLuma

    private fun dequantizeOutput(buf: ByteBuffer, type: DataType, scale: Float, zp: Int) {
        buf.rewind()
        when (type) {
            DataType.FLOAT32 -> { val fb = buf.asFloatBuffer(); var i = 0; while (i < scratch.size) { scratch[i] = fb.get(); i++ } }
            DataType.UINT8 -> { var i = 0; while (i < scratch.size) { scratch[i] = ((buf.get().toInt() and 0xFF) - zp) * scale; i++ } }
            else -> { var i = 0; while (i < scratch.size) { scratch[i] = (buf.get().toInt() - zp) * scale; i++ } } // INT8
        }
        buf.rewind()
    }

    override fun close() = engine.close()

    companion object {
        internal fun forReplay(model: ByteBuffer, labels: List<String>): ObjectDetector {
            val engine = LiteRtEngine.createReplayCpu(model)
            return try {
                ObjectDetector(engine, labels, AdasConfig())
            } catch (failure: Throwable) {
                engine.close()
                throw failure
            }
        }
    }
}
