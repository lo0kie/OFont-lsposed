package com.lookie.ofont

data class FontHistoryEntry(
    val id: String,
    val name: String,
    val mime: String,
    val fileName: String,
    val md5: String = "",
    val sizeBytes: Long = 0L,
    val sourceSha256: String = "",
    val sourceFaceCount: Int = 0,
    val isCurrent: Boolean = false,
)

internal data class PreparedFontSelection(
    val enabled: Boolean,
    val fontName: String?,
    val mime: String?,
    val activeHistoryId: String?,
    val appliedHistoryId: String?,
    val pendingHistoryId: String?,
    val hadStoredFont: Boolean,
)

internal const val FONT_HISTORY_LIMIT = 5
