package ai.driveguard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import ai.driveguard.core.Assessment
import ai.driveguard.core.LaneReview
import ai.driveguard.core.MarkingColor
import ai.driveguard.core.ObservedLaneRibbon
import ai.driveguard.core.Visibility
import kotlin.math.min
import kotlin.math.max

class FrameCanvas(context: Context) : View(context) {
    private var frame: Bitmap? = null
    private var assessment: Assessment? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var lane: LaneReview? = null
    private var slices = emptyList<ObservedLaneRibbon.Slice>()
    private var overlayExpiresMs: Long? = null
    private val laneArea = Path()
    private val laneStroke = Path()
    private val centerRibbon = Path()
    private val trackCorners = Path()
    private val imageRect = RectF()
    private val trackRect = RectF()

    fun show(bitmap: Bitmap?, result: Assessment?, laneReview: LaneReview? = null, expiresMs: Long? = null) {
        frame = bitmap
        assessment = result
        lane = laneReview
        slices = laneReview?.let(ObservedLaneRibbon::slices).orEmpty()
        overlayExpiresMs = expiresMs
        invalidate()
        if (expiresMs != null && bitmap != null) {
            postInvalidateDelayed((expiresMs - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
    }

    fun clearLane() {
        lane = null
        slices = emptyList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0xff081019.toInt())
        val image = frame ?: return
        val scale = max(width.toFloat() / image.width, height.toFloat() / image.height)
        val left = (width - image.width * scale) / 2
        val top = (height - image.height * scale) * 0.64f
        imageRect.set(left, top, left + image.width * scale, top + image.height * scale)
        canvas.drawBitmap(image, null, imageRect, bitmapPaint)
        if (overlayExpiresMs?.let { SystemClock.elapsedRealtime() >= it } == true) return
        lane?.let { drawLane(canvas, it) }
        val result = assessment ?: return
        if (result.visibility == Visibility.LIMITED) return
        for (track in result.tracks) {
            val box = track.detection.box
            val color = when {
                result.candidates.any { it.trackId == track.id } -> 0xffffbd69.toInt()
                result.visibility != Visibility.NORMAL -> 0xffc2c7cf.toInt()
                else -> 0xff5ad9c5.toInt()
            }
            trackRect.set(left + box.left * imageRect.width(), top + box.top * imageRect.height(),
                left + box.right * imageRect.width(), top + box.bottom * imageRect.height())
            val text = if (overlayExpiresMs == null) "${track.detection.kind.ko} #${track.id}" else track.detection.kind.ko
            if (trackRect.right <= 0 || trackRect.left >= width || trackRect.bottom <= 0 || trackRect.top >= height) continue
            drawTrack(canvas, trackRect, color, text)
        }
    }

    private fun drawTrack(canvas: Canvas, rect: RectF, color: Int, text: String) {
        val density = resources.displayMetrics.density
        val span = min(rect.width(), rect.height()) * 0.26f
        fun corner(x: Float, y: Float, horizontal: Float, vertical: Float) {
            trackCorners.moveTo(x + span * horizontal, y)
            trackCorners.lineTo(x, y)
            trackCorners.lineTo(x, y + span * vertical)
        }
        trackCorners.reset()
        corner(rect.left, rect.top, 1f, 1f)
        corner(rect.right, rect.top, -1f, 1f)
        corner(rect.left, rect.bottom, 1f, -1f)
        corner(rect.right, rect.bottom, -1f, -1f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 3.7f * density
        paint.color = 0xcc0b1720.toInt()
        canvas.drawPath(trackCorners, paint)
        paint.strokeWidth = 1.6f * density
        paint.color = color
        canvas.drawPath(trackCorners, paint)
        paint.style = Paint.Style.FILL
        if (rect.width() < 28 * density) return
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        val y = (rect.top - 5 * density).coerceAtLeast(paint.textSize + 5 * density)
        val labelWidth = paint.measureText(text) + 12 * density
        val labelX = min(rect.left, width - labelWidth).coerceAtLeast(0f)
        paint.color = 0xe60e202a.toInt()
        canvas.drawRoundRect(labelX, y - paint.textSize, labelX + labelWidth, y + 4 * density,
            4 * density, 4 * density, paint)
        paint.color = color
        canvas.drawText(text, labelX + 6 * density, y, paint)
    }

    private fun drawLane(canvas: Canvas, review: LaneReview) {
        fun x(value: Double) = imageRect.left + value.toFloat() * imageRect.width()
        fun y(value: Double) = imageRect.top + value.toFloat() * imageRect.height()
        val left = review.left
        val right = review.right
        if (slices.size >= 2) {
            laneArea.reset()
            centerRibbon.reset()
            val first = slices.first()
            laneArea.moveTo(x(first.left), y(first.y))
            centerRibbon.moveTo(x(first.ribbonLeft), y(first.y))
            for (slice in slices) {
                laneArea.lineTo(x(slice.left), y(slice.y))
                centerRibbon.lineTo(x(slice.ribbonLeft), y(slice.y))
            }
            for (slice in slices.asReversed()) {
                laneArea.lineTo(x(slice.right), y(slice.y))
                centerRibbon.lineTo(x(slice.ribbonRight), y(slice.y))
            }
            laneArea.close()
            centerRibbon.close()
            paint.style = Paint.Style.FILL
            val top = y(first.y)
            val bottom = y(slices.last().y)
            paint.shader = LinearGradient(0f, top, 0f, bottom, 0x0927b3b3, 0x322cb4a8, Shader.TileMode.CLAMP)
            canvas.drawPath(laneArea, paint)
            paint.shader = LinearGradient(0f, top, 0f, bottom, 0x1246dacf, 0xb245d5c2.toInt(), Shader.TileMode.CLAMP)
            canvas.drawPath(centerRibbon, paint)
            paint.shader = null
        }
        for (edge in listOfNotNull(left, right)) {
            laneStroke.reset()
            laneStroke.moveTo(x(edge.top.x), y(edge.top.y))
            for (point in edge.points.drop(1)) laneStroke.lineTo(x(point.x), y(point.y))
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = 0xc016282a.toInt()
            paint.strokeWidth = 5f * resources.displayMetrics.density
            canvas.drawPath(laneStroke, paint)
            paint.color = if (edge.color == MarkingColor.YELLOW) 0xffffd570.toInt() else 0xffedfffa.toInt()
            paint.strokeWidth = 2.25f * resources.displayMetrics.density
            canvas.drawPath(laneStroke, paint)
            paint.style = Paint.Style.FILL
        }
    }
}
