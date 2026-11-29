package com.neilturner.aerialviews.ui.core

import com.neilturner.aerialviews.providers.immich.ImmichFaceBox
import kotlin.math.abs
import kotlin.math.min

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
    protectAllFaces: Boolean = false,
    onFocus: ((Float, Float, Float) -> Unit)? = null,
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
    val crop =
        CropTransform(
            scale,
            0f - bestCropStart(boxes.map { it.left..it.right }, scaledWidth, width.toFloat()),
            0f - bestCropStart(boxes.map { it.top..it.bottom }, scaledHeight, height.toFloat()),
        )
    if (protectAllFaces && (
            boxes.isEmpty() || boxes.size != faces.size ||
                boxes.any {
                    it.left + crop.x < -EPSILON || it.right + crop.x > width + EPSILON ||
                        it.top + crop.y < -EPSILON || it.bottom + crop.y > height + EPSILON
                }
        )
    ) {
        val fit = minOf(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
        onFocus?.invoke(width / 2f, height / 2f, 1f)
        return CropTransform(fit, (width - imageWidth * fit) / 2f, (height - imageHeight * fit) / 2f)
    }
    if (boxes.isNotEmpty() && onFocus != null) {
        val fullyVisible =
            boxes.filter {
                it.left + crop.x >= -EPSILON && it.right + crop.x <= width + EPSILON &&
                    it.top + crop.y >= -EPSILON && it.bottom + crop.y <= height + EPSILON
            }
        val group = fullyVisible.ifEmpty { boxes }
        val left = group.minOf { it.left } + crop.x
        val top = group.minOf { it.top } + crop.y
        val right = group.maxOf { it.right } + crop.x
        val bottom = group.maxOf { it.bottom } + crop.y
        val x = width / 2f
        val y = height / 2f
        // Zoom must not turn any fully visible face into a clipped one. If the crop
        // couldn't fit everybody, keep it static instead of making visibility worse.
        val zoom =
            if (fullyVisible.size != boxes.size) {
                1f
            } else {
                minOf(
                    zoomLimit(x, x - left),
                    zoomLimit(width - x, right - x),
                    zoomLimit(y, y - top),
                    zoomLimit(height - y, bottom - y),
                ).coerceAtLeast(1f)
            }
        onFocus(x, y, zoom)
    }
    return crop
}

private const val EPSILON = 0.001f

private fun zoomLimit(
    space: Float,
    distance: Float,
): Float = if (distance <= EPSILON) Float.POSITIVE_INFINITY else space / distance

/** Edge-to-edge fill crops on only one axis. Consider every point at which a face enters,
 * leaves, or becomes fully visible. Equal votes for every face, independent of its size. */
private fun bestCropStart(
    faces: List<ClosedFloatingPointRange<Float>>,
    image: Float,
    pane: Float,
): Float {
    val end = (image - pane).coerceAtLeast(0f)
    if (end <= EPSILON || faces.isEmpty()) return end / 2f
    // Faces constrain the crop; they do not become its center. Preserve the
    // neutral composition whenever it gives the same face visibility.
    val preferred = end / 2f
    val candidates =
        buildList {
            add(preferred)
            add(0f)
            add(end)
            for ((left, right) in faces.map { it.start to it.endInclusive }) {
                for (start in listOf(left, right, left - pane, right - pane)) add(start.coerceIn(0f, end))
            }
        }
    var best = preferred
    var bestCount = -1
    var bestCoverage = -1f
    for (start in candidates) {
        var whole = 0
        var coverage = 0f
        for (face in faces) {
            val right = face.endInclusive
            if (face.start >= start - EPSILON && right <= start + pane + EPSILON) whole++
            coverage += ((min(right, start + pane) - maxOf(face.start, start)) / (right - face.start)).coerceIn(0f, 1f)
        }
        if (whole > bestCount || (
                whole == bestCount && (
                    coverage > bestCoverage + EPSILON ||
                        (abs(coverage - bestCoverage) <= EPSILON && abs(start - preferred) < abs(best - preferred))
                )
            )
        ) {
            best = start
            bestCount = whole
            bestCoverage = coverage
        }
    }
    return best
}

private data class CropBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)
