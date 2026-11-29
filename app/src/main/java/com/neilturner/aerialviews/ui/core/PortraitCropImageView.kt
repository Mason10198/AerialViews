package com.neilturner.aerialviews.ui.core

import android.content.Context
import android.graphics.Matrix
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import com.neilturner.aerialviews.providers.immich.ImmichFaceBox

internal class PortraitCropImageView(
    context: Context,
) : AppCompatImageView(context) {
    private var faces: List<ImmichFaceBox> = emptyList()

    fun frame(
        type: ImageView.ScaleType,
        boxes: List<ImmichFaceBox>,
    ) {
        faces = boxes
        scaleType = if (type == ImageView.ScaleType.CENTER_CROP && boxes.isNotEmpty()) ImageView.ScaleType.MATRIX else type
        adjustCrop()
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        adjustCrop()
    }

    private fun adjustCrop() {
        if (scaleType != ImageView.ScaleType.MATRIX) return
        val image = drawable ?: return
        val crop = portraitCrop(image.intrinsicWidth, image.intrinsicHeight, width, height, faces) ?: return
        imageMatrix =
            Matrix().apply {
                setScale(crop.scale, crop.scale)
                postTranslate(crop.x, crop.y)
            }
    }
}
