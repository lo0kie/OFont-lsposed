package com.lookie.ofont.contract

sealed interface FontFileInfo {
    data class Single(val face: FontFaceInfo) : FontFileInfo

    data class Collection(val faces: List<FontFaceInfo>) : FontFileInfo
}
