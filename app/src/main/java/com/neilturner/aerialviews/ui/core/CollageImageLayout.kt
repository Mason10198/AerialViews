package com.neilturner.aerialviews.ui.core

import android.content.Context
import android.view.ViewGroup
import kotlin.math.roundToInt

internal class CollageImageLayout(
    context: Context,
    photos: List<PortraitCropImageView>,
) : ViewGroup(context) {
    var aspects: List<Float> = emptyList()
        set(value) {
            field = value
            requestLayout()
        }

    private fun tiles(
        w: Int,
        h: Int,
    ): List<CollageTile> = if (aspects.size == count && h > 0) adaptiveCollageTiles(aspects, w.toFloat() / h) else collageTiles(count)

    var count = 1
        set(value) {
            field = value
            requestLayout()
        }

    init {
        photos.forEach { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        tiles(w, h).forEachIndexed { i, tile ->
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec((w * tile.right).roundToInt() - (w * tile.left).roundToInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((h * tile.bottom).roundToInt() - (h * tile.top).roundToInt(), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        tiles(width, height).forEachIndexed { i, tile ->
            getChildAt(i).layout(
                (width * tile.left).roundToInt(),
                (height * tile.top).roundToInt(),
                (width * tile.right).roundToInt(),
                (height * tile.bottom).roundToInt(),
            )
        }
    }
}
