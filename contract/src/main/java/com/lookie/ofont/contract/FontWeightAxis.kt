package com.lookie.ofont.contract

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

data class FontWeightAxis(
    val minimum: Float,
    val defaultValue: Float,
    val maximum: Float,
) {
    fun resolve(weight: Int): Int =
        clamp(if (weight == 400) defaultValue.roundToInt() else weight)

    fun clamp(weight: Int): Int {
        val requested = weight.coerceIn(1, 1000)
        val lower = ceil(minimum.toDouble()).toInt().coerceIn(1, 1000)
        val upper = floor(maximum.toDouble()).toInt().coerceIn(1, 1000)
        return if (lower > upper) requested else requested.coerceIn(lower, upper)
    }
}
