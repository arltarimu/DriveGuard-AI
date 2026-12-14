package com.lyne.adas.l1.replay

import java.io.DataInputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.security.MessageDigest
import java.util.TreeMap
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.roundToInt

/** Optional MP4-only visual layer. Never consumed by tracking or alerts. */
internal class VioletArchive private constructor(
    val width:Int, val height:Int, private val frames:TreeMap<Long,ByteArray>
) {
    fun pixels(us:Long,w:Int,h:Int):IntArray? {
        if (w<=0 || h<=0 || us<0 || abs(width.toDouble()*h/(height.toDouble()*w)-1)>.01) return null
        val pair=listOfNotNull(frames.floorEntry(us),frames.ceilingEntry(us)).minByOrNull { abs(it.key-us) }
            ?: return null
        if (abs(pair.key-us)>1000) return null
        val alpha=ByteArray(width*height)
        val inflater=Inflater()
        try {
            inflater.setInput(pair.value)
            if (inflater.inflate(alpha)!=alpha.size || !inflater.finished() || inflater.remaining!=0) return null
        } catch (_:java.util.zip.DataFormatException) {
            return null
        } finally {
            inflater.end()
        }
        val colors=IntArray(height) { y ->
            val depth=((y.toDouble()/height-.38)/.53).coerceIn(0.0,1.0)
            ((207-39*depth).roundToInt() shl 16) or ((137-67*depth).roundToInt() shl 8) or 255
        }
        return IntArray(alpha.size) { i -> (alpha[i].toInt() shl 24) or colors[i/width] }
    }

    companion object {
        fun read(stream:InputStream, video:InputStream, active:()->Unit):VioletArchive {
            val sha=MessageDigest.getInstance("SHA-256")
            val input=PushbackInputStream(stream.buffered(),33)
            val data=DataInputStream(java.security.DigestInputStream(input,sha))
            require(data.readInt()==0x44475631)
            val source=ByteArray(32).also { data.readFully(it) }
            val width=data.readUnsignedShort()
            val height=data.readUnsignedShort()
            require(width in 1..640 && height in 1..640)
            val frames=TreeMap<Long,ByteArray>()
            val buf=ByteArray(32768)
            val look=ByteArray(33)
            var bytes=40
            var last=-1L
            while (true) {
                active()
                DataInputStream(input).readFully(look,0,32)
                val next=input.read()
                if (next<0) {
                    require(look.copyOf(32).contentEquals(sha.digest()))
                    break
                }
                look[32]=next.toByte()
                input.unread(look)
                val t=data.readLong()
                val n=data.readInt()
                require(t>last && n in 1..420000 && frames.size<3600)
                bytes+=12+n
                require(bytes<=16*1024*1024)
                frames[t]=ByteArray(n).also { data.readFully(it) }
                last=t
            }
            require(frames.isNotEmpty())
            val movie=MessageDigest.getInstance("SHA-256")
            while (true) {
                active()
                val n=video.read(buf)
                if (n<0) break
                require(n>0)
                movie.update(buf,0,n)
            }
            require(source.contentEquals(movie.digest()))
            return VioletArchive(width,height,frames)
        }
    }
}
