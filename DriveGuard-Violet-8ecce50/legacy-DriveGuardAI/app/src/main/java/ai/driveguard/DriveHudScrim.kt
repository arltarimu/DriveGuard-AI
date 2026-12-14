package ai.driveguard

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View

/** Keeps the corners legible without dimming the center of the driving image. */
internal class DriveHudScrim(context: Context) : View(context) {
    private val paint = Paint()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (h <= 0) return
        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xae06141d.toInt(), 0x0006141d, 0x0006141d, 0xcb06141d.toInt()),
            floatArrayOf(0f, 0.28f, 0.68f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
}
