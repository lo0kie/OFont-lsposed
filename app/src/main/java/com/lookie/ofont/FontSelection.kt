package com.lookie.ofont

data class FontSelection(
    val enabled: Boolean,
    val fontName: String?,
    val mime: String?,
    val hasFont: Boolean,
    val token: String,
)
