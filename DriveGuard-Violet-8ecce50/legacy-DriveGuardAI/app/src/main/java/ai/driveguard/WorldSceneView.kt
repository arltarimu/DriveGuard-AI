package ai.driveguard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.view.View
import ai.driveguard.core.MarkingColor
import ai.driveguard.core.RoadClass
import ai.driveguard.core.WorldFrame
import kotlin.math.min

/** A perspective illustration. Coordinates and object dimensions are arbitrary display units. */
class WorldSceneView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = Path()
    private var world: WorldFrame? = null

    fun show(frame: WorldFrame?) {
        world = frame
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0xff0a1720.toInt())
        val frame = world ?: return
        val textSize = 15 * resources.displayMetrics.scaledDensity
        val titleY = 62 * resources.displayMetrics.density
        paint.textSize = textSize
        paint.color = 0xffc0d7df.toInt()
        canvas.drawText("3D 영상 개요 · 거리 미측정", textSize, titleY, paint)
        if (!frame.canDrawScene) {
            canvas.drawText("시야 제한 · 공간 표시 보류", textSize, titleY + textSize * 1.6f, paint)
            return
        }

        // The grid is part of the illustration, irrespective of detected road geometry.
        for (z in listOf(3f, 4f, 5.5f, 8f, 12f, 18f)) {
            line(canvas, project(-0.9f * z, 0f, z), project(0.9f * z, 0f, z), 0xff203440.toInt(), 1f)
        }
        frame.lane?.let { lane ->
            for (edge in listOfNotNull(lane.left, lane.right)) {
                val color = if (edge.color == MarkingColor.YELLOW) 0xffffc66b.toInt() else 0xffe7edf0.toInt()
                for ((start, end) in edge.points.zipWithNext()) {
                    line(canvas, ground(start.x.toFloat(), start.y.toFloat()),
                        ground(end.x.toFloat(), end.y.toFloat()), color, 3f)
                }
            }
        }
        for (track in frame.objects.tracks.sortedBy { it.detection.box.bottom }) {
            val detection = track.detection
            val box = detection.box
            val z = depth(box.bottom)
            val x = (box.centerX - 0.5f) * z * 1.65f
            val halfWidth = (box.width * z * 0.55f).coerceIn(0.09f, 1.25f)
            val blockHeight = if (detection.kind == RoadClass.PERSON) 0.88f else 0.55f
            val frontLeft = project(x - halfWidth, 0f, z)
            val frontRight = project(x + halfWidth, 0f, z)
            val topLeft = project(x - halfWidth, blockHeight, z)
            val topRight = project(x + halfWidth, blockHeight, z)
            val backLeft = project(x - halfWidth, blockHeight, z + 0.8f)
            val backRight = project(x + halfWidth, blockHeight, z + 0.8f)
            val color = if (frame.objects.candidates.any { it.trackId == track.id }) {
                0xffab7741.toInt()
            } else 0xff387e85.toInt()
            polygon(canvas, color, frontLeft, frontRight, topRight, topLeft)
            polygon(canvas, 0xff2b5460.toInt(), topLeft, topRight, backRight, backLeft)
            line(canvas, topLeft, topRight, 0xffb5e4e0.toInt(), 2f)
            paint.color = 0xffe3f1f1.toInt()
            paint.textSize = textSize * 0.8f
            val label = "${detection.kind.ko} #${track.id}"
            val margin = textSize * 0.4f
            canvas.drawText(label, topLeft.x.coerceIn(margin, (width - paint.measureText(label) - margin)
                .coerceAtLeast(margin)), (min(backLeft.y, topLeft.y) - 6).coerceAtLeast(titleY + textSize), paint)
        }
    }

    private fun depth(imageY: Float): Float {
        val far = 1f - imageY
        return 2.8f + far * far * 13f
    }

    private fun ground(imageX: Float, imageY: Float): PointF {
        val z = depth(imageY)
        return project((imageX - 0.5f) * z * 1.65f, 0f, z)
    }

    private fun project(x: Float, y: Float, z: Float): PointF {
        val focal = min(width * 0.69f, height * 1.19f)
        return PointF(width / 2f + focal * x / z, height * 0.27f + focal * (1.4f - y) / z)
    }

    private fun line(canvas: Canvas, from: PointF, to: PointF, color: Int, stroke: Float) {
        paint.color = color
        paint.strokeWidth = stroke
        canvas.drawLine(from.x, from.y, to.x, to.y, paint)
    }

    private fun polygon(canvas: Canvas, color: Int, vararg points: PointF) {
        face.reset()
        face.moveTo(points[0].x, points[0].y)
        for (point in points.drop(1)) face.lineTo(point.x, point.y)
        face.close()
        paint.color = color
        canvas.drawPath(face, paint)
    }
}
