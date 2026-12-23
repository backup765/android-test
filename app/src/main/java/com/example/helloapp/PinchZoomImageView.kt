package com.example.helloapp

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView

class PinchZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val zoomMatrix = Matrix()
    private val matrixValues = FloatArray(9)
    private var scaleFactor = 1f
    private var lastPanX = 0f
    private var lastPanY = 0f
    private var isPanning = false

    private val minScale = 1f
    private val maxScale = 5f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val previousScale = scaleFactor
                val targetScale = (scaleFactor * detector.scaleFactor).coerceIn(minScale, maxScale)
                val factor = targetScale / previousScale
                scaleFactor = targetScale
                zoomMatrix.postScale(factor, factor, detector.focusX, detector.focusY)
                clampTranslation()
                imageMatrix = zoomMatrix
                return true
            }
        }
    )

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setFrame(l: Int, t: Int, r: Int, b: Int): Boolean {
        val changed = super.setFrame(l, t, r, b)
        resetZoom()
        return changed
    }

    fun resetZoom() {
        scaleFactor = 1f
        zoomMatrix.reset()
        val d = drawable ?: return
        val viewW = (width - paddingLeft - paddingRight).toFloat()
        val viewH = (height - paddingTop - paddingBottom).toFloat()
        val drawW = d.intrinsicWidth.toFloat()
        val drawH = d.intrinsicHeight.toFloat()
        if (viewW <= 0f || viewH <= 0f || drawW <= 0f || drawH <= 0f) return

        val fitScale = minOf(viewW / drawW, viewH / drawH)
        val dx = paddingLeft + (viewW - drawW * fitScale) * 0.5f
        val dy = paddingTop + (viewH - drawH * fitScale) * 0.5f
        zoomMatrix.postScale(fitScale, fitScale)
        zoomMatrix.postTranslate(dx, dy)
        imageMatrix = zoomMatrix
    }

    private fun clampTranslation() {
        val d = drawable ?: return
        val bounds = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        zoomMatrix.mapRect(bounds)

        val viewW = width.toFloat()
        val viewH = height.toFloat()
        var dx = 0f
        var dy = 0f

        if (bounds.width() <= viewW) {
            dx = (viewW - bounds.width()) * 0.5f - bounds.left
        } else {
            if (bounds.left > 0f) dx = -bounds.left
            if (bounds.right < viewW) dx = viewW - bounds.right
        }

        if (bounds.height() <= viewH) {
            dy = (viewH - bounds.height()) * 0.5f - bounds.top
        } else {
            if (bounds.top > 0f) dy = -bounds.top
            if (bounds.bottom < viewH) dy = viewH - bounds.bottom
        }

        zoomMatrix.postTranslate(dx, dy)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastPanX = event.x
                lastPanY = event.y
                isPanning = scaleFactor > 1.01f
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                isPanning = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress && scaleFactor > 1.01f) {
                    if (!isPanning) {
                        lastPanX = event.x
                        lastPanY = event.y
                        isPanning = true
                    } else {
                        val dx = event.x - lastPanX
                        val dy = event.y - lastPanY
                        lastPanX = event.x
                        lastPanY = event.y
                        zoomMatrix.postTranslate(dx, dy)
                        clampTranslation()
                        imageMatrix = zoomMatrix
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isPanning = false
                if (scaleFactor <= 1.02f) {
                    resetZoom()
                }
            }
        }

        zoomMatrix.getValues(matrixValues)
        return true
    }
}