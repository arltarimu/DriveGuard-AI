package com.lyne.adas.l1.replay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.lyne.adas.l1.inference.CameraFrame
import com.lyne.adas.l1.inference.Detection
import com.lyne.adas.l1.inference.ObjectDetector
import com.lyne.adas.l1.logging.Log
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** The model and interpreter live on one worker and are released after any in-flight invocation. */
internal class ReplayObjectRuntime : AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "driveguard-replay-objects") }
    private val dispatcher = executor.asCoroutineDispatcher()
    private var loaded: VerifiedReplayModel? = null
    private var square: Bitmap? = null
    private var detector: ObjectDetector? = null

    suspend fun analyze(model: VerifiedReplayModel, bitmap: Bitmap, views: Int = 1): List<Detection>? = withContext(dispatcher) {
        if (loaded !== model) {
            unload()
            loaded = model
            detector = runCatching { ObjectDetector.forReplay(model.bytes, ReplayModel.labels) }.getOrElse {
                Log.w(TAG, "replay object model initialization failed", it)
                null
            }
        }
        val current = detector ?: return@withContext null
        try {
            val size = model.spec.inputPixels
            val fit = WideInput.forFrame(bitmap.width,bitmap.height,size)
            if (fit == null) current.detect(CameraFrame(bitmap)) else {
                val target = square ?: Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
                    .also { square = it }
                val canvas = Canvas(target)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                fun detect(tile: ReplayTile, input: WideInput): List<Detection> {
                    target.eraseColor(0xff727272.toInt())
                    canvas.drawBitmap(bitmap,Rect(tile.start,0,tile.end,bitmap.height),
                        Rect(0,input.top,size,input.top+input.rows),paint)
                    return current.detect(CameraFrame(target)).mapNotNull { hit ->
                        input.restore(hit.box)?.let(tile::restore)?.let { hit.copy(box=it) }
                    }
                }
                if (views == 1) detect(ReplayTile(0,bitmap.width,bitmap.width),fit)
                else ReplayTile.merge(ReplayTile.split(bitmap.width,views).flatMap { tile ->
                    detect(tile,requireNotNull(WideInput.forFrame(tile.end-tile.start,bitmap.height,size,true)))
                })
            }
        } catch (failure: Exception) {
            Log.w(TAG, "replay object inference failed", failure)
            unload()
            loaded = model
            null
        }
    }

    private var people: PersonInterpreter? = null

    suspend fun refine(weights:PersonWeights, bitmap:Bitmap, delta:Long,
                       prior:List<Detection>, hits:List<Detection>) = withContext(dispatcher) {
        PersonSplit.review(bitmap.width,bitmap.height,delta,prior,hits) { area ->
            try {
                if (people?.weights !== weights) {
                    releasePeople()
                    people=PersonInterpreter(weights)
                }
                requireNotNull(people).detect(bitmap,area)
            } catch (failure:Exception) {
                releasePeople()
                throw failure
            }
        }
    }

    private fun releasePeople() {
        val old=people
        people=null
        runCatching { old?.close() }.onFailure { Log.w(TAG,"secondary close failed",it) }
    }

    fun dropPeople() {
        if (!executor.isShutdown) executor.execute { releasePeople() }
    }

    suspend fun clear() = withContext(dispatcher) { unload() }

    private fun unload() {
        releasePeople()
        val current = detector
        square?.recycle()
        square = null
        detector = null
        loaded = null
        runCatching { current?.close() }.onFailure { Log.w(TAG, "replay object close failed", it) }
    }

    override fun close() {
        executor.execute { unload() }
        dispatcher.close()
    }

    companion object {
        private const val TAG = "ReplayObjects"
    }
}
