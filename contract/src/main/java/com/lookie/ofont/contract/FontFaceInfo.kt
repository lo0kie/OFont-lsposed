package com.lookie.ofont.contract

data class FontFaceInfo(
    val index: Int,
    val familyName: String,
    val styleName: String,
    val format: SfntFormat,
) {
    val displayName: String
        get() =
            if (styleName.isBlank() || styleName.equals(familyName, ignoreCase = true)) {
                familyName
            } else {
                "$familyName · $styleName"
            }
}
