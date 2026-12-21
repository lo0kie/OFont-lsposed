package com.lookie.ofont

internal object FontHistoryRules {
    fun upsertByMd5(
        entries: List<FontHistoryEntry>,
        candidate: FontHistoryEntry,
        limit: Int = FONT_HISTORY_LIMIT,
    ): List<FontHistoryEntry> {
        val existingIndex =
            entries.indexOfFirst { entry -> entry.md5.isNotEmpty() && entry.md5 == candidate.md5 }
        if (existingIndex < 0) {
            return (listOf(candidate) + entries).take(limit)
        }
        val existing = entries[existingIndex]
        val source = mergeSourceIdentity(existing, candidate)
        val updated =
            candidate.copy(
                id = existing.id,
                name = existing.name,
                mime = existing.mime,
                fileName = existing.fileName,
                sourceSha256 = source?.sha256.orEmpty(),
                sourceFaceCount = source?.faceCount ?: 0,
            )
        return entries.toMutableList().apply {
            this[existingIndex] = updated
        }.take(limit)
    }

    fun findSingleFaceSources(
        entries: List<FontHistoryEntry>,
        sourceSha256: String,
    ): List<FontHistoryEntry> {
        if (!isValidSha256(sourceSha256)) return emptyList()
        return entries.filter { entry ->
            entry.sourceFaceCount == 1 &&
                entry.sourceSha256 == sourceSha256 &&
                isValidSha256(entry.sourceSha256)
        }
    }

    fun isValidSha256(value: String): Boolean =
        value.length == 64 &&
            value.all { character ->
                character in '0'..'9' || character in 'a'..'f'
            }

    fun promote(
        entries: List<FontHistoryEntry>,
        id: String,
        limit: Int = FONT_HISTORY_LIMIT,
    ): List<FontHistoryEntry> {
        val entry = entries.firstOrNull { it.id == id } ?: return entries.take(limit)
        return (listOf(entry) + entries.filterNot { it.id == id }).take(limit)
    }

    fun resolveAppliedId(
        entries: List<FontHistoryEntry>,
        storedAppliedId: String?,
        activeId: String?,
        currentTypefaceName: String?,
    ): String? {
        if (currentTypefaceName != null) {
            return entries
                .firstOrNull { it.id == storedAppliedId && it.name == currentTypefaceName }
                ?.id
                ?: entries
                    .firstOrNull { it.id == activeId && it.name == currentTypefaceName }
                    ?.id
                ?: entries.firstOrNull { it.name == currentTypefaceName }?.id
        }
        if (!storedAppliedId.isNullOrBlank() && entries.any { it.id == storedAppliedId }) {
            return storedAppliedId
        }
        return null
    }

    fun combinedDisplayName(sourceName: String, faceName: String): String {
        val face = faceName.trim()
        if (face.isEmpty() || sourceName.contains(face, ignoreCase = true)) return sourceName
        return "$sourceName · $face"
    }

    private fun mergeSourceIdentity(
        existing: FontHistoryEntry,
        candidate: FontHistoryEntry,
    ): SourceIdentity? {
        val existingSource = sourceIdentity(existing)
        val candidateSource = sourceIdentity(candidate)
        return when {
            candidateSource?.faceCount == 1 -> candidateSource
            existingSource?.faceCount == 1 -> existingSource
            candidateSource != null -> candidateSource
            else -> existingSource
        }
    }

    private fun sourceIdentity(entry: FontHistoryEntry): SourceIdentity? =
        if (entry.sourceFaceCount > 0 && isValidSha256(entry.sourceSha256)) {
            SourceIdentity(entry.sourceSha256, entry.sourceFaceCount)
        } else {
            null
        }

    private data class SourceIdentity(
        val sha256: String,
        val faceCount: Int,
    )
}
