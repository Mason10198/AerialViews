package com.neilturner.aerialviews.ui.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import com.neilturner.aerialviews.providers.immich.ImmichFaceBox

internal class PortraitCropImageView(
    context: Context,
) : AppCompatImageView(context) {
    private var faces: List<ImmichFaceBox> = emptyList()
    private var fill = false
    private var protectFaces = false
    private var motion = false
    private var base: CropTransform? = null
    private var anchorX = 0f
    private var anchorY = 0f
    private var zoom = 1f
    private var maxZoom = Float.POSITIVE_INFINITY
    private val drawMatrix = Matrix()
    private var backdrop: Bitmap? = null
    private val backdropPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val backdropBounds = RectF()

    override fun onDraw(canvas: Canvas) {
        val bitmap = backdrop
        if (bitmap != null) {
            val zoom = maxOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
            val x = (width - bitmap.width * zoom) / 2f
            val y = (height - bitmap.height * zoom) / 2f
            backdropBounds.set(x, y, width - x, height - y)
            canvas.save()
            canvas.clipRect(0, 0, width, height)
            canvas.drawBitmap(bitmap, null, backdropBounds, backdropPaint)
            canvas.drawColor(0x42000000)
            canvas.restore()
        }
        super.onDraw(canvas)
    }

    private fun updateBackdrop(enabled: Boolean) {
        backdrop =
            if (enabled) {
                drawable?.let { source ->
                    val w = source.intrinsicWidth
                    val h = source.intrinsicHeight
                    if (w <= 0 || h <= 0) return@let null
                    val aspect = w.toFloat() / h
                    val thumb = Bitmap.createBitmap((12 * aspect).toInt().coerceIn(3, 24), 12, Bitmap.Config.ARGB_8888)
                    thumb.eraseColor(Color.DKGRAY)
                    val old = android.graphics.Rect(source.bounds)
                    try {
                        source.setBounds(0, 0, thumb.width, thumb.height)
                        source.draw(Canvas(thumb))
                        thumb
                    } catch (_: IllegalArgumentException) {
                        thumb
                    } finally {
                        source.bounds = old
                    }
                }
            } else {
                null
            }
    }

    fun frame(
        type: ImageView.ScaleType,
        boxes: List<ImmichFaceBox>,
        animated: Boolean,
        protectFaces: Boolean = false,
    ) {
        updateBackdrop(protectFaces || type == ImageView.ScaleType.FIT_CENTER)
        faces = boxes
        this.protectFaces = protectFaces
        fill = type == ImageView.ScaleType.CENTER_CROP
        motion = animated
        zoom = 1f
        scaleType = if (motion || (fill && (boxes.isNotEmpty() || protectFaces))) ImageView.ScaleType.MATRIX else type
        calculateBase()
    }

    fun motionZoom(value: Float) {
        if (!motion) return
        zoom = value
        applyTransform()
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        calculateBase()
    }

    fun clearBackdrop() {
        backdrop = null
    }

    private fun calculateBase() {
        base = null
        if (scaleType != ImageView.ScaleType.MATRIX) return
        val image = drawable ?: return
        if (minOf(image.intrinsicWidth, image.intrinsicHeight, width, height) <= 0) return
        maxZoom = Float.POSITIVE_INFINITY
        anchorX = width / 2f
        anchorY = height / 2f
        base =
            if (fill) {
                portraitCrop(
                    image.intrinsicWidth,
                    image.intrinsicHeight,
                    width,
                    height,
                    faces,
                    protectAllFaces = protectFaces,
                ) { x, y, safeZoom ->
                    maxZoom = safeZoom
                    anchorX = x.coerceIn(0f, width.toFloat())
                    anchorY = y.coerceIn(0f, height.toFloat())
                }
            } else {
                val scale = minOf(width.toFloat() / image.intrinsicWidth, height.toFloat() / image.intrinsicHeight)
                CropTransform(scale, (width - image.intrinsicWidth * scale) / 2, (height - image.intrinsicHeight * scale) / 2)
            }
        applyTransform()
    }

    private fun applyTransform() {
        val transform = base?.zoomAround(zoom.coerceAtMost(maxZoom), anchorX, anchorY) ?: return
        drawMatrix.setScale(transform.scale, transform.scale)
        drawMatrix.postTranslate(transform.x, transform.y)
        imageMatrix = drawMatrix
    }
}
