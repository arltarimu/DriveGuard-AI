package com.lyne.adas.l1.replay

import android.graphics.*
import com.lyne.adas.l1.inference.*
import org.tensorflow.lite.Interpreter
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

internal class PersonWeights private constructor(val buffer:ByteBuffer) {
    companion object {
        private const val SHA="2e04c53bfeac0ac2a30c057c7e2a777594ce39baaac35a92f74fb1e8c4fc4e0b"
        fun read(input:InputStream, checkActive:()->Unit):PersonWeights {
            val bytes=ByteBuffer.allocateDirect(4563519).order(ByteOrder.nativeOrder())
            val digest=MessageDigest.getInstance("SHA-256")
            val chunk=ByteArray(16384)
            while (bytes.hasRemaining()) {
                checkActive()
                val n=input.read(chunk,0,minOf(chunk.size,bytes.remaining()))
                require(n>0)
                digest.update(chunk,0,n)
                bytes.put(chunk,0,n)
            }
            require(input.read()==-1 && digest.digest().joinToString("") { "%02x".format(it) }==SHA)
            bytes.rewind()
            return PersonWeights(bytes)
        }
    }
}

/** Only accessed from the replay inference worker. */
internal class PersonInterpreter(val weights:PersonWeights):AutoCloseable {
    private val target=Bitmap.createBitmap(320,320,Bitmap.Config.ARGB_8888)
    private val canvas=Canvas(target)
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private val rgb=IntArray(320*320)
    private val input=ByteBuffer.allocateDirect(rgb.size*3).order(ByteOrder.nativeOrder())
    private val boxes=Array(1){Array(25){FloatArray(4)}}
    private val classes=Array(1){FloatArray(25)}
    private val scores=Array(1){FloatArray(25)}
    private val count=FloatArray(1)
    private val engine=Interpreter(weights.buffer,Interpreter.Options().setNumThreads(2))

    fun detect(image:Bitmap,area:PersonCrop):List<Detection> {
        val (x,y,size)=area
        canvas.drawBitmap(image,Rect(x,y,x+size,y+size),Rect(0,0,320,320),paint)
        target.getPixels(rgb,0,320,0,0,320,320)
        input.clear()
        for (c in rgb) input.put((c shr 16).toByte()).put((c shr 8).toByte()).put(c.toByte())
        input.rewind()
        engine.runForMultipleInputsOutputs(arrayOf(input),mapOf<Int,Any>(0 to boxes,1 to classes,2 to scores,3 to count))
        require(count[0] in 0f..25f)
        fun horizontal(a:Float)=(x+size*a.coerceIn(0f,1f))/image.width
        fun vertical(a:Float)=(y+size*a.coerceIn(0f,1f))/image.height
        return (0 until count[0].toInt()).mapNotNull { i ->
            if (classes[0][i]!=0f || scores[0][i]<.6f) return@mapNotNull null
            val (t,l,b,r)=boxes[0][i]
            Detection(ObjectClass.PEDESTRIAN,scores[0][i],BBox(horizontal(l),vertical(t),horizontal(r),vertical(b)))
        }
    }

    override fun close() {
        target.recycle()
        engine.close()
    }
}
