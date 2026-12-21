package com.lookie.ofont

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FontHistoryRulesTest {
    @Test
    fun upsertAddsNewEntryAtFrontAndEvictsOverLimit() {
        val entries = (1..5).map { entry("id$it", "hash$it") }
        val result =
            FontHistoryRules.upsertByMd5(
                entries = entries,
                candidate = entry("new", "newHash"),
            )

        assertEquals(listOf("new", "id1", "id2", "id3", "id4"), result.map { it.id })
    }

    @Test
    fun upsertSameMd5KeepsExistingIdentityPositionAndMetadata() {
        val entries = listOf(entry("a", "same", name = "First"), entry("b", "other"))
        val result =
            FontHistoryRules.upsertByMd5(
                entries = entries,
                candidate =
                    entry(
                        id = "new-id",
                        md5 = "same",
                        name = "Renamed",
                        sizeBytes = 2048,
                    ),
            )

        assertEquals(listOf("a", "b"), result.map { it.id })
        assertEquals("First", result.first().name)
        assertEquals(2048L, result.first().sizeBytes)
    }

    @Test
    fun upsertSameNameAndMimeWithDifferentMd5KeepsBothEntries() {
        val existing = entry("first", "hash-a", name = "font.ttf", mime = "font/ttf")
        val second = entry("second", "hash-b", name = "font.ttf", mime = "font/ttf")

        val result = FontHistoryRules.upsertByMd5(listOf(existing), second)

        assertEquals(listOf("second", "first"), result.map { it.id })
    }

    @Test
    fun upsertSameMd5UpdatesKnownSingleFaceSource() {
        val oldSource = "a".repeat(64)
        val newSource = "b".repeat(64)
        val existing =
            entry(
                "a",
                "same",
                sourceSha256 = oldSource,
                sourceFaceCount = 3,
            )
        val candidate =
            entry(
                "new-id",
                "same",
                sourceSha256 = newSource,
                sourceFaceCount = 1,
            )

        val result = FontHistoryRules.upsertByMd5(listOf(existing), candidate)

        assertEquals(newSource, result.single().sourceSha256)
        assertEquals(1, result.single().sourceFaceCount)
    }

    @Test
    fun upsertSameMd5DoesNotReplaceSingleFaceSourceWithCollection() {
        val singleSource = "a".repeat(64)
        val collectionSource = "b".repeat(64)
        val existing =
            entry(
                "a",
                "same",
                sourceSha256 = singleSource,
                sourceFaceCount = 1,
            )
        val candidate =
            entry(
                "new-id",
                "same",
                sourceSha256 = collectionSource,
                sourceFaceCount = 4,
            )

        val result = FontHistoryRules.upsertByMd5(listOf(existing), candidate)

        assertEquals(singleSource, result.single().sourceSha256)
        assertEquals(1, result.single().sourceFaceCount)
    }

    @Test
    fun upsertSameMd5NeverCombinesSourceHashWithAnotherFaceCount() {
        val sourceSha256 = "a".repeat(64)
        val existing =
            entry(
                "a",
                "same",
                sourceSha256 = sourceSha256,
                sourceFaceCount = 3,
            )
        val candidate =
            entry(
                "new-id",
                "same",
                sourceSha256 = "",
                sourceFaceCount = 1,
            )

        val result = FontHistoryRules.upsertByMd5(listOf(existing), candidate)

        assertEquals(sourceSha256, result.single().sourceSha256)
        assertEquals(3, result.single().sourceFaceCount)
    }

    @Test
    fun findSingleFaceSourcesIgnoresCollectionsAndOtherHashes() {
        val sourceA = "a".repeat(64)
        val sourceB = "b".repeat(64)
        val single =
            entry(
                "single",
                "md5-a",
                sourceSha256 = sourceA,
                sourceFaceCount = 1,
            )
        val collection =
            entry(
                "collection",
                "md5-b",
                sourceSha256 = sourceB,
                sourceFaceCount = 3,
            )
        val entries = listOf(collection, single)

        assertEquals(
            listOf("single"),
            FontHistoryRules.findSingleFaceSources(entries, sourceA).map { it.id },
        )
        assertTrue(FontHistoryRules.findSingleFaceSources(entries, sourceB).isEmpty())
        assertTrue(FontHistoryRules.findSingleFaceSources(entries, "").isEmpty())
        assertTrue(FontHistoryRules.findSingleFaceSources(entries, "not-a-sha").isEmpty())
    }

    @Test
    fun promoteMovesEntryToFrontAndRespectsLimit() {
        val entries = listOf(entry("a", "1"), entry("b", "2"), entry("c", "3"))

        val result = FontHistoryRules.promote(entries, "c", limit = 2)

        assertEquals(listOf("c", "a"), result.map { it.id })
    }

    @Test
    fun resolveAppliedIdUsesStoredActiveThenNamePriority() {
        val entries =
            listOf(
                entry("stored", "1", name = "Current"),
                entry("active", "2", name = "Current"),
                entry("first", "3", name = "Current"),
            )

        assertEquals(
            "stored",
            FontHistoryRules.resolveAppliedId(entries, "stored", "active", "Current"),
        )
        assertEquals(
            "active",
            FontHistoryRules.resolveAppliedId(entries, "missing", "active", "Current"),
        )
        assertEquals(
            "stored",
            FontHistoryRules.resolveAppliedId(entries, "missing", null, "Current"),
        )
    }

    @Test
    fun resolveAppliedIdFallsBackToStoredOnlyWhenSystemNameUnavailable() {
        val entries = listOf(entry("stored", "1", name = "Current"))

        assertEquals("stored", FontHistoryRules.resolveAppliedId(entries, "stored", null, null))
        assertNull(FontHistoryRules.resolveAppliedId(entries, "missing", null, null))
        assertNull(FontHistoryRules.resolveAppliedId(entries, "stored", null, "Other"))
    }

    @Test
    fun combinedDisplayNameAvoidsDuplicateFaceName() {
        assertEquals("Source", FontHistoryRules.combinedDisplayName("Source", "source"))
        assertEquals("Source · Bold", FontHistoryRules.combinedDisplayName("Source", "Bold"))
        assertEquals("Source", FontHistoryRules.combinedDisplayName("Source", "  "))
    }

    @Test
    fun codecRoundTripsAndSkipsIncompleteRecords() {
        val sourceSha256 = "A".repeat(64)
        val entries =
            listOf(
                entry(
                    "a",
                    "hash-a",
                    name = "A",
                    sourceSha256 = sourceSha256,
                    sourceFaceCount = 1,
                ),
                entry("b", "hash-b", name = "B"),
            )

        val roundTripped = FontHistoryCodec.decode(FontHistoryCodec.encode(entries))
        assertEquals(listOf("a", "b"), roundTripped.map { it.id })
        assertEquals("hash-a", roundTripped.first().md5)
        assertEquals(sourceSha256.lowercase(), roundTripped.first().sourceSha256)
        assertEquals(1, roundTripped.first().sourceFaceCount)
        val decoded =
            FontHistoryCodec.decode(
                """
                [
                  {"id":"ok","name":"Font","mime":"font/ttf","fileName":"a.ttf","md5":"HASH"},
                  {"id":"","name":"Missing","mime":"font/ttf","fileName":"b.ttf"}
                ]
                """.trimIndent(),
            )
        assertEquals(1, decoded.size)
        assertEquals("hash", decoded.single().md5)
        assertEquals("", decoded.single().sourceSha256)
        assertEquals(0, decoded.single().sourceFaceCount)
    }

    @Test
    fun codecRejectsMalformedJson() {
        val result = runCatching { FontHistoryCodec.decode("not-json") }

        assertTrue(result.exceptionOrNull() is JSONException)
    }

    private fun entry(
        id: String,
        md5: String,
        name: String = id,
        mime: String = "font/ttf",
        sizeBytes: Long = 1024,
        sourceSha256: String = "",
        sourceFaceCount: Int = 0,
    ): FontHistoryEntry =
        FontHistoryEntry(
            id = id,
            name = name,
            mime = mime,
            fileName = "$id.ttf",
            md5 = md5,
            sizeBytes = sizeBytes,
            sourceSha256 = sourceSha256,
            sourceFaceCount = sourceFaceCount,
        )
}
