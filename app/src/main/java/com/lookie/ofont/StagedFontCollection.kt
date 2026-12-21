package com.lookie.ofont

import com.lookie.ofont.contract.FontFaceInfo
import java.io.File

data class StagedFontCollection(
    val displayName: String,
    val faces: List<FontFaceInfo>,
    internal val sourceFile: File,
    internal val sourceSha256: String = "",
)
