package com.aether.camera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Live luminance histogram fed by the analysis stream (Pro mode). */
class HistogramView(context: Context) : View(context) {
    @Volatile private var bins: IntArray = IntArray(32)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6F5F2EA.toInt() }
    private val clipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6E84848.toInt() }

    fun setData(newBins: IntArray) {
        bins = newBins.copyOf(32)
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, 10f, 10f, bgPaint)
        val max = (bins.maxOrNull() ?: 1).coerceAtLeast(1)
        val barW = width / 32f
        for (i in 0 until 32) {
            val h = (bins[i].toFloat() / max.toFloat()) * (height - 12f)
            if (h <= 0f) continue
            val paint = if (i >= 30) clipPaint else barPaint
            val left = i * barW + 1f
            canvas.drawRect(left, height - 6f - h, left + barW - 2f, height - 6f, paint)
        }
    }
}

/**
 * Focus-peaking overlay: edge points (analysis coordinates) drawn as small
 * marks. This is a preview-resolution edge approximation, not a depth map —
 * it highlights the strongest luminance edges, which correlate with focus.
 */
class PeakingView(context: Context) : View(context) {
    @Volatile private var points: FloatArray = FloatArray(0)
    @Volatile private var srcW: Int = 1
    @Volatile private var srcH: Int = 1
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD54A.toInt()
        style = Paint.Style.FILL
    }

    fun setPoints(newPoints: FloatArray, width: Int, height: Int) {
        points = newPoints
        srcW = width.coerceAtLeast(1)
        srcH = height.coerceAtLeast(1)
        postInvalidate()
    }

    fun clear() {
        points = FloatArray(0)
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pts = points
        if (pts.isEmpty() || width == 0 || height == 0) return
        val sx = width.toFloat() / srcW.toFloat()
        val sy = height.toFloat() / srcH.toFloat()
        val half = maxOf(1.5f, width / 420f)
        var i = 0
        while (i + 1 < pts.size) {
            val x = pts[i] * sx
            val y = pts[i + 1] * sy
            canvas.drawRect(x - half, y - half, x + half, y + half, paint)
            i += 2
        }
    }
}

/** Tap-to-focus / tap-to-meter rectangle shown briefly after a tap. */
class FocusBoxView(context: Context) : View(context) {
    private var cx = -1f
    private var cy = -1f
    private var visibleBox = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF5F2EA.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val hideRunnable = Runnable {
        visibleBox = false
        invalidate()
    }

    fun showAt(x: Float, y: Float) {
        cx = x
        cy = y
        visibleBox = true
        invalidate()
        removeCallbacks(hideRunnable)
        postDelayed(hideRunnable, 1400)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!visibleBox || cx < 0f) return
        val half = maxOf(60f, width / 7f)
        canvas.drawRect(cx - half, cy - half, cx + half, cy + half, paint)
        canvas.drawCircle(cx, cy, 5f, paint)
    }
}
