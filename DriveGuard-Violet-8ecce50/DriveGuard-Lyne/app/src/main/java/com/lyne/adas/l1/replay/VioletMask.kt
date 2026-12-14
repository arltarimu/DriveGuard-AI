package com.lyne.adas.l1.replay

import kotlin.math.*

/** A tapered visualization of measured samples, never a predicted route. */
internal fun ReplayLaneGeometry.violetMasks():List<List<ReplayPoint>> {
    if (visibilityLimited) return emptyList()
    return listOf(left,right).mapNotNull(::paintRibbon)
}

private fun paintRibbon(samples:List<ReplayPoint>):List<ReplayPoint>? {
    if (samples.size<2 || samples.any { it.x !in 0.0..1.0 || it.y !in 0.0..1.0 } ||
        samples.zipWithNext().any { (a,b)-> b.y<=a.y || b.y-a.y>.13 }) return null
    val slopes=samples.zipWithNext { a,b -> (b.x-a.x)/(b.y-a.y) }
    fun tangent(i:Int):Double {
        if (i==0) return slopes.first()
        if (i==slopes.size) return slopes.last()
        val a=slopes[i-1]
        val b=slopes[i]
        return if (a*b<=0) 0.0 else 2*a*b/(a+b)
    }
    val l=ArrayList<ReplayPoint>()
    val r=ArrayList<ReplayPoint>()
    for (i in slopes.indices) {
        val a=samples[i]
        val b=samples[i+1]
        val dy=b.y-a.y
        val steps=ceil(dy*144).toInt().coerceIn(1,20)
        for (j in (if (i==0) 0 else 1)..steps) {
            val t=j.toDouble()/steps
            val u=1-t
            val y=a.y+dy*t
            val x=(a.x+(b.x-a.x)*t*t*(3-2*t)+dy*t*u*(u*tangent(i)-t*tangent(i+1)))
                .coerceIn(min(a.x,b.x),max(a.x,b.x))
            val depth=((y-.49)/.44).coerceIn(0.0,1.0)
            val half=.0012+.009*depth*depth
            l.add(ReplayPoint(max(0.0,x-half),y))
            r.add(ReplayPoint(min(1.0,x+half),y))
        }
    }
    return l+r.asReversed()
}
