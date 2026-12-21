package com.lookie.ofont

import org.json.JSONArray
import org.json.JSONObject

internal data class StoredFontHistoryEntry(
    val id: String,
    val name: String,
    val mime: String,
    val fileName: String,
    val md5: String,
    val sourceSha256: String,
    val sourceFaceCount: Int,
)

internal object FontHistoryCodec {
    fun decode(raw: String): List<StoredFontHistoryEntry> {
        val array = JSONArray(raw)
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").trim()
                val name = item.optString("name").trim()
                val mime = item.optString("mime").trim()
                val fileName = item.optString("fileName").trim()
                if (id.isEmpty() || name.isEmpty() || mime.isEmpty() || fileName.isEmpty()) continue
                add(
                    StoredFontHistoryEntry(
                        id = id,
                        name = name,
                        mime = mime,
                        fileName = fileName,
                        md5 = item.optString("md5").trim().lowercase(),
                        sourceSha256 = item.optString("sourceSha256").trim().lowercase(),
                        sourceFaceCount = item.optInt("sourceFaceCount", 0).coerceAtLeast(0),
                    ),
                )
            }
        }
    }

    fun encode(entries: List<FontHistoryEntry>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("name", entry.name)
                    .put("mime", entry.mime)
                    .put("fileName", entry.fileName)
                    .put("md5", entry.md5)
                    .put("sourceSha256", entry.sourceSha256)
                    .put("sourceFaceCount", entry.sourceFaceCount),
            )
        }
        return array.toString()
    }
}
