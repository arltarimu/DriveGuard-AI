package com.lyne.adas.l1.replay

import com.lyne.adas.l1.inference.*
import kotlin.math.*

internal data class PersonCrop(val x:Int, val y:Int, val size:Int)
internal data class SplitReview(val hits:List<Detection>, val status:String)

internal object PersonSplit {
    private val person = ObjectClass.PEDESTRIAN

    fun review(width:Int, height:Int, elapsedUs:Long, previous:List<Detection>,
               hits:List<Detection>, infer:(PersonCrop)->List<Detection>): SplitReview {
        val skip = SplitReview(hits,"대기")
        if (elapsedUs !in 1L..350000L || min(width,height)<1) return skip
        val prior = previous.filter { it.cls==person && it.score>=.4f }
        if (prior.size<2) return skip
        val people = hits.filter { it.cls==person }
        var best = .1f
        var selected:Detection? = null
        for (hit in people) {
            val b=hit.box
            if (hit.score<.4f || b.height<.18f || b.width*width<.5f*b.height*height ||
                b.left<0 || b.right>1 || b.top<0 || b.bottom>1) continue
            val score = prior.map { b.iou(it.box) }.sortedDescending()[1]
            if (score>=best) {
                best=score
                selected=hit
            }
        }
        val parent=selected ?: return skip
        val p=parent.box
        val size=round(max(p.width*width,p.height*height)*1.8).toInt().coerceAtLeast(96).coerceAtMost(min(width,height))
        val area=PersonCrop(round(p.cx*width-size*.5).toInt().coerceIn(0,width-size),
            round(p.cy*height-size*.5).toInt().coerceIn(0,height-size),size)
        val candidates=try {
            infer(area)
        } catch (e:java.util.concurrent.CancellationException) {
            throw e
        } catch (_:Exception) {
            return SplitReview(hits,"실패 · 기본 유지")
        }
        val children=candidates.filter {
            val b=it.box
            it.cls==person && it.score in .6f..1f && b.left>=0 && b.right<=1 && b.top>=0 && b.bottom<=1 &&
                b.width in .28f*p.width.. .85f*p.width && b.height in .78f*p.height..1.2f*p.height &&
                abs(p.bottom-b.bottom)<.15f*p.height && abs(p.top-b.top)<.15f*p.height &&
                b.cx>p.left && b.cx<p.right
        }.sortedBy { it.box.left }
        val keep=SplitReview(hits,"기본 유지")
        if (children.size!=2) return keep
        val a=children[0].box
        val b=children[1].box
        if (a.iou(b)>.32f || abs(p.left-a.left)>.2f*p.width || abs(p.right-b.right)>.2f*p.width ||
            people.any { it!==parent && max(it.box.iou(a),it.box.iou(b))>.35f }) return keep
        if (prior.none { left -> left.box.iou(a)>=.2f &&
                prior.any { right -> right!==left && right.box.iou(b)>=.2f } }) return keep
        return SplitReview(hits.filterNot { it===parent }+children,"2명 후보")
    }
}
