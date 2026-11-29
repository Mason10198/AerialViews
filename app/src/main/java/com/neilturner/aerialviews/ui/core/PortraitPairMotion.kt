package com.neilturner.aerialviews.ui.core

internal enum class PortraitPairMotion {
    OFF,
    DRIFT,
    PUSH,
    ;

    companion object {
        fun fromPreference(value: String): PortraitPairMotion =
            when (value) {
                "drift" -> DRIFT
                "push" -> PUSH
                else -> OFF
            }
    }

    fun zoom(
        progress: Float,
        filled: Boolean,
        reverse: Boolean,
    ): Float {
        if (this == OFF) return 1f
        val phase = progress.coerceIn(0f, 1f).let { if (this == DRIFT && reverse) 1f - it else it }
        val amount = if (this == PUSH) 0.07f else 0.04f
        return if (filled) 1f + amount * phase else 1f - amount * (1f - phase)
    }
}
