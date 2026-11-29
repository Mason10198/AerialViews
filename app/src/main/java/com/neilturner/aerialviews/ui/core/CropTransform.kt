package com.neilturner.aerialviews.ui.core

import com.neilturner.aerialviews.providers.immich.ImmichFaceBox
import kotlin.math.abs

internal data class CropTransform(
    val scale: Float,
    val x: Float,
    val y: Float,
) {
    fun zoomAround(
        factor: Float,
        anchorX: Float,
        anchorY: Float,
    ): CropTransform = CropTransform(scale * factor, anchorX + (x - anchorX) * factor, anchorY + (y - anchorY) * factor)
}

internal fun portraitCrop(
    imageWidth: Int,
    imageHeight: Int,
    width: Int,
    height: Int,
    faces: List<ImmichFaceBox>,
    onFocus: ((Float, Float) -> Unit)? = null,
): CropTransform? {
    if (minOf(imageWidth, imageHeight, width, height) <= 0) return null
    val scale = maxOf(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
    val scaledWidth = imageWidth * scale
    val scaledHeight = imageHeight * scale
    val boxes =
        faces.mapNotNull { face ->
            if (face.imageWidth <= 0 || face.imageHeight <= 0) return@mapNotNull null
            // Reject mismatched geometry, for example an edited preview that isn't available yet.
            val faceAspect = face.imageWidth.toFloat() / face.imageHeight
            val imageAspect = imageWidth.toFloat() / imageHeight
            if (abs(faceAspect / imageAspect - 1f) > 0.035f) return@mapNotNull null

            fun x(value: Int) = (value.toFloat() / face.imageWidth).coerceIn(0f, 1f) * scaledWidth

            fun y(value: Int) = (value.toFloat() / face.imageHeight).coerceIn(0f, 1f) * scaledHeight
            val box = CropBox(x(face.boundingBoxX1), y(face.boundingBoxY1), x(face.boundingBoxX2), y(face.boundingBoxY2))
            box.takeIf { it.left < it.right && it.top < it.bottom }
        }
    val union =
        if (boxes.isEmpty()) {
            null
        } else {
            CropBox(
                boxes.minOf {
                    it.left
                },
                boxes.minOf { it.top },
                boxes.maxOf { it.right },
                boxes.maxOf { it.bottom },
            )
        }
    val focus =
        union?.takeIf { it.right - it.left <= width && it.bottom - it.top <= height }
            ?: boxes.maxByOrNull { (it.right - it.left) * (it.bottom - it.top) }

    fun offset(
        start: Float?,
        end: Float?,
        imageSize: Float,
        pane: Int,
    ): Float {
        val center = if (start != null && end != null) (start + end) / 2 else imageSize / 2
        return (pane / 2f - center).coerceIn((pane - imageSize).coerceAtMost(0f), 0f)
    }
    val crop =
        CropTransform(
            scale,
            offset(focus?.left, focus?.right, scaledWidth, width),
            offset(focus?.top, focus?.bottom, scaledHeight, height),
        )
    if (focus != null) onFocus?.invoke((focus.left + focus.right) / 2 + crop.x, (focus.top + focus.bottom) / 2 + crop.y)
    return crop
}

private data class CropBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)
