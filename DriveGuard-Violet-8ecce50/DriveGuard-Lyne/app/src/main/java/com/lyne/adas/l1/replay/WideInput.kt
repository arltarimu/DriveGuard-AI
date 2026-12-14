package com.lyne.adas.l1.replay

import com.lyne.adas.l1.inference.BBox
import com.lyne.adas.l1.inference.Detection
import kotlin.math.round

/** Square model input for panoramic replay. Padding never maps onto road pixels. */
internal class WideInput private constructor(val size: Int, val rows: Int) {
    val top = (size-rows)/2
    fun restore(box: BBox): BBox? {
        fun y(v: Float) = ((v*size-top)/rows).coerceIn(0f,1f)
        val result = BBox(box.left.coerceIn(0f,1f),y(box.top),box.right.coerceIn(0f,1f),y(box.bottom))
        return result.takeIf { it.right>it.left && it.bottom>it.top }
    }

    companion object {
        fun forFrame(w: Int,h: Int,size: Int, tile: Boolean = false): WideInput? {
            require(w>0 && h>0 && size>0)
            if (w<h || (!tile && w.toDouble()/h<2.5)) return null
            return WideInput(size,round(h.toDouble()*size/w).toInt().coerceAtLeast(1))
        }
    }
}

internal data class ReplayTile(val start: Int, val end: Int, val width: Int) {
    fun restore(box: BBox): BBox? {
        if ((start>0 && box.left<=.01f) || (end<width && box.right>=.99f)) return null
        fun x(u: Float) = (start+u*(end-start))/width
        return box.copy(left=x(box.left),right=x(box.right))
    }

    companion object {
        fun split(width: Int, views: Int = 2): List<ReplayTile> {
            require(width>=4 && views in 2..3)
            if (views==3) {
                val span = round(width*.44).toInt()
                val mid = (width-span)/2
                return listOf(0,mid,width-span).map { ReplayTile(it,it+span,width) }
            }
            val span = round(width*.6).toInt()
            return listOf(ReplayTile(0,span,width), ReplayTile(width-span,width,width))
        }

        fun merge(hits: List<Detection>): List<Detection> {
            val kept = mutableListOf<Detection>()
            for (hit in hits.sortedByDescending { it.score }) {
                if (kept.none { it.cls==hit.cls && it.box.iou(hit.box)>.45f }) kept.add(hit)
            }
            return kept
        }
    }
}
