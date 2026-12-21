package com.lookie.ofont

import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.edit
import com.github.khoben.libwoff2dec.Woff2Decoder
import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.contract.FontFileInfo
import com.lookie.ofont.contract.FontFileProcessor
import com.lookie.ofont.contract.FontFormat
import com.lookie.ofont.contract.FontFormatDetector
import com.lookie.ofont.contract.Locals
import com.lookie.ofont.contract.SfntFormat
import com.lookie.ofont.log.OFontLog
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class FontSelectionRepository(private val context: Context) {
    private val preferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val fontDirectory = File(context.filesDir, "fonts")
    private val fontFile = File(fontDirectory, "override.ttf")
    private val rollbackFile = File(fontDirectory, "override.rollback")
    private val staleRollbackFile = File(fontDirectory, "override.rollback.stale")
    private val workDirectory = File(context.cacheDir, "font-import")

    fun snapshot(): FontSelection {
        val hasFont = isValidStoredFont()
        val token =
            synchronized(tokenLock) {
                preferences.getString(KEY_TOKEN, null)
                    ?: java.util.UUID.randomUUID().toString().also {
                        preferences.edit { putString(KEY_TOKEN, it) }
                    }
            }
        return FontSelection(
            enabled = preferences.getBoolean(KEY_ENABLED, false) && hasFont,
            fontName = preferences.getString(KEY_FONT_NAME, null),
            mime = preferences.getString(KEY_FONT_MIME, null),
            hasFont = hasFont,
            token = token,
        )
    }

    fun storedFontFile(): File = fontFile

    fun history(): List<FontHistoryEntry> = history(migrateLegacy = true)

    private fun history(migrateLegacy: Boolean): List<FontHistoryEntry> =
        synchronized(historyLock) {
            if (migrateLegacy && preferences.getString(KEY_HISTORY, null) == null) {
                migrateLegacySelection()
            }
            val raw =
                preferences.getString(KEY_HISTORY, null)?.takeIf { it.isNotBlank() }
                    ?: return emptyList()
            val activeId = preferences.getString(KEY_ACTIVE_HISTORY_ID, null)
            val entries = mutableListOf<FontHistoryEntry>()
            val seen = HashSet<String>()
            var metadataUpdated = false
            val parseResult = runCatching {
                for (stored in FontHistoryCodec.decode(raw)) {
                    val expectedFormat = mimeToFormat(stored.mime) ?: continue
                    val file = File(fontDirectory, stored.fileName)
                    if (storedFontFormat(file) != expectedFormat) continue
                    val hasStoredMd5 = isMd5(stored.md5)
                    val md5 =
                        if (hasStoredMd5) {
                            stored.md5
                        } else {
                            val computedMd5 = runCatching { md5Hex(file) }.getOrNull() ?: continue
                            metadataUpdated = true
                            computedMd5
                        }
                    val sourceSha256 =
                        stored.sourceSha256
                            .takeIf { hasStoredMd5 && FontHistoryRules.isValidSha256(it) }
                            .orEmpty()
                    val sourceFaceCount =
                        stored.sourceFaceCount
                            .takeIf { sourceSha256.isNotEmpty() && it > 0 }
                            ?: 0
                    if (!seen.add(stored.id)) continue
                    entries +=
                        FontHistoryEntry(
                            id = stored.id,
                            name = stored.name,
                            mime = stored.mime,
                            fileName = stored.fileName,
                            md5 = md5,
                            sizeBytes = file.length(),
                            sourceSha256 = sourceSha256,
                            sourceFaceCount = sourceFaceCount,
                        )
                    if (entries.size == FONT_HISTORY_LIMIT) break
                }
            }
            parseResult.onFailure {
                OFontLog.w("读取字体历史失败", it)
            }
            if (parseResult.isSuccess && metadataUpdated) {
                saveHistory(entries)
            }
            val currentTypefaceName = readCurrentTypefaceName()
            val appliedId =
                if (currentTypefaceName == Locals.Message.SYSTEM_DEFAULT) {
                    null
                } else {
                    FontHistoryRules.resolveAppliedId(
                        entries = entries,
                        storedAppliedId = preferences.getString(KEY_APPLIED_HISTORY_ID, null),
                        activeId = activeId,
                        currentTypefaceName = currentTypefaceName,
                    )
                }
            if (appliedId == null) {
                entries
            } else {
                entries.map { entry ->
                    if (entry.id == appliedId) entry.copy(isCurrent = true) else entry
                }
            }
        }

    internal fun prepareHistoryEntry(id: String): PreparedFontSelection? = synchronized(historyLock) {
        if (rollbackFile.exists()) {
            OFontLog.w("检测到未恢复的字体回滚副本，拒绝覆盖")
            return null
        }
        staleRollbackFile.delete()
        val entry = history().firstOrNull { it.id == id } ?: return null
        val source = File(fontDirectory, entry.fileName)
        if (!source.isFile) return null
        val previous =
            PreparedFontSelection(
                enabled = preferences.getBoolean(KEY_ENABLED, false),
                fontName = preferences.getString(KEY_FONT_NAME, null),
                mime = preferences.getString(KEY_FONT_MIME, null),
                activeHistoryId = preferences.getString(KEY_ACTIVE_HISTORY_ID, null),
                appliedHistoryId = preferences.getString(KEY_APPLIED_HISTORY_ID, null),
                pendingHistoryId = preferences.getString(KEY_PENDING_HISTORY_ID, null),
                hadStoredFont = fontFile.isFile,
            )
        try {
            requireStorageFor(maxOf(entry.sizeBytes, fontFile.length()))
            rollbackFile.delete()
            if (previous.hadStoredFont) {
                copyFontFileAtomically(fontFile, rollbackFile)
            }
            copyFontFileAtomically(source, fontFile)
            preferences.edit {
                putBoolean(KEY_ENABLED, true)
                putString(KEY_FONT_NAME, entry.name)
                putString(KEY_FONT_MIME, entry.mime)
                putString(KEY_ACTIVE_HISTORY_ID, entry.id)
            }
            previous
        } catch (throwable: Throwable) {
            OFontLog.w("切换历史字体失败：id=$id", throwable)
            rollbackFile.delete()
            null
        }
    }

    internal fun commitPreparedSelection() {
        synchronized(historyLock) {
            discardRollbackFile()
        }
    }

    fun restoreAppliedHistoryEntry(id: String?) {
        synchronized(historyLock) {
            preferences.edit {
                if (id.isNullOrBlank()) {
                    remove(KEY_APPLIED_HISTORY_ID)
                } else {
                    putString(KEY_APPLIED_HISTORY_ID, id)
                }
            }
        }
    }

    internal fun rollbackPreparedSelection(previous: PreparedFontSelection): Boolean {
        synchronized(historyLock) {
            var filesRestored = true
            if (previous.hadStoredFont) {
                if (!rollbackFile.isFile) {
                    OFontLog.w("缺少可恢复的原字体文件")
                    return false
                }
                runCatching { copyFontFileAtomically(rollbackFile, fontFile) }.onFailure {
                    OFontLog.w("恢复原字体文件失败", it)
                    return false
                }
            } else {
                val deleted =
                    runCatching { !fontFile.exists() || fontFile.delete() }
                        .onFailure { OFontLog.w("删除未提交的字体文件失败", it) }
                        .getOrDefault(false)
                if (!deleted) {
                    OFontLog.w("删除未提交的字体文件失败：${fontFile.absolutePath}")
                    filesRestored = false
                }
            }
            preferences.edit {
                if (previous.enabled) {
                    putBoolean(KEY_ENABLED, true)
                } else {
                    remove(KEY_ENABLED)
                }
                if (previous.fontName == null) {
                    remove(KEY_FONT_NAME)
                } else {
                    putString(KEY_FONT_NAME, previous.fontName)
                }
                if (previous.mime == null) {
                    remove(KEY_FONT_MIME)
                } else {
                    putString(KEY_FONT_MIME, previous.mime)
                }
                if (previous.activeHistoryId == null) {
                    remove(KEY_ACTIVE_HISTORY_ID)
                } else {
                    putString(KEY_ACTIVE_HISTORY_ID, previous.activeHistoryId)
                }
                if (previous.appliedHistoryId == null) {
                    remove(KEY_APPLIED_HISTORY_ID)
                } else {
                    putString(KEY_APPLIED_HISTORY_ID, previous.appliedHistoryId)
                }
                if (previous.pendingHistoryId == null) {
                    remove(KEY_PENDING_HISTORY_ID)
                } else {
                    putString(KEY_PENDING_HISTORY_ID, previous.pendingHistoryId)
                }
            }
            if (previous.hadStoredFont) {
                discardRollbackFile()
            }
            return filesRestored
        }
    }

    fun promoteHistoryEntry(id: String): List<FontHistoryEntry> = synchronized(historyLock) {
        val entries = history()
        saveHistory(FontHistoryRules.promote(entries, id))
        history()
    }

    fun activeHistoryEntryId(): String? =
        synchronized(historyLock) {
            preferences.getString(KEY_ACTIVE_HISTORY_ID, null)
        }

    fun markSelectionApplied(): Boolean = synchronized(historyLock) {
        val activeId = preferences.getString(KEY_ACTIVE_HISTORY_ID, null) ?: return false
        if (history().none { it.id == activeId }) return false
        preferences.edit {
            putString(KEY_APPLIED_HISTORY_ID, activeId)
            putString(KEY_PENDING_HISTORY_ID, activeId)
        }
        true
    }

    fun clearPendingApply() {
        synchronized(historyLock) {
            preferences.edit { remove(KEY_PENDING_HISTORY_ID) }
        }
    }

    fun hasUnrecoveredRollback(): Boolean =
        synchronized(historyLock) {
            rollbackFile.exists()
        }

    fun needsRestoreBeforeRemoval(id: String): Boolean =
        synchronized(historyLock) {
            history().firstOrNull { it.id == id }?.isCurrent == true ||
                preferences.getString(KEY_PENDING_HISTORY_ID, null) == id
        }

    private fun readCurrentTypefaceName(): String? =
        runCatching {
            Settings.System.getString(
                context.contentResolver,
                FontBridge.CURRENT_TYPEFACE_NAME_SETTING,
            )
        }.getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun removeHistoryEntry(id: String): List<FontHistoryEntry> = synchronized(historyLock) {
        val allEntries = history()
        val removed = allEntries.firstOrNull { it.id == id } ?: return allEntries
        val entries = allEntries.filterNot { it.id == id }.toMutableList()
        val isCurrent = preferences.getString(KEY_ACTIVE_HISTORY_ID, null) == id
        if (isCurrent) {
            clearSelection()
        }
        preferences.edit {
            if (preferences.getString(KEY_APPLIED_HISTORY_ID, null) == id) {
                remove(KEY_APPLIED_HISTORY_ID)
            }
            if (preferences.getString(KEY_PENDING_HISTORY_ID, null) == id) {
                remove(KEY_PENDING_HISTORY_ID)
            }
        }
        runCatching { File(fontDirectory, removed.fileName).delete() }.onFailure {
            OFontLog.w("删除历史字体文件失败：id=$id", it)
        }
        saveHistory(entries)
        entries
    }

    fun clearSelection() {
        OFontLog.d("清除本地字体选择")
        preferences.edit {
            remove(KEY_ENABLED)
            remove(KEY_FONT_NAME)
            remove(KEY_FONT_MIME)
            remove(KEY_ACTIVE_HISTORY_ID)
        }
        fontFile.delete()
        discardRollbackFile()
        clearWorkDirectory()
    }

    fun clearAll() {
        synchronized(historyLock) {
            OFontLog.i("清空全部本地字体内容")
            val workDirectoryCleaned = clearWorkDirectory()
            val fontDirectoryCleaned =
                runCatching {
                    !fontDirectory.exists() || fontDirectory.deleteRecursively()
                }.onFailure {
                    OFontLog.w("清理本地字体目录失败", it)
                }.getOrDefault(false)
            if (!workDirectoryCleaned || !fontDirectoryCleaned) {
                error(Locals.AppError.LOCAL_CLEANUP_FAILED)
            }
            preferences.edit {
                remove(KEY_ENABLED)
                remove(KEY_FONT_NAME)
                remove(KEY_FONT_MIME)
                remove(KEY_ACTIVE_HISTORY_ID)
                remove(KEY_APPLIED_HISTORY_ID)
                remove(KEY_PENDING_HISTORY_ID)
            }
            saveHistory(emptyList())
        }
    }

    fun importFont(uri: Uri): FontImportStaging {
        OFontLog.d("准备导入字体：uri=$uri")
        try {
            clearWorkDirectory()
            workDirectory.mkdirs()
            val sourceFile = File(workDirectory, SOURCE_FILE_NAME)
            val sourceSha256 = copyUriToFile(uri, sourceFile)
            requireStorageFor(sourceFile.length())
            if (tryReuseSingleFaceSource(sourceSha256)) {
                OFontLog.d("源文件命中已导入单字体：sha256=$sourceSha256")
                clearWorkDirectory()
                return FontImportStaging.Ready(snapshot())
            }
            val displayName =
                queryDisplayName(uri)?.trim().orEmpty().ifEmpty { Locals.Message.CUSTOM_FONT }
            val format =
                FontFormatDetector.detect(readHeader(sourceFile), sourceFile.length())
                    ?: error(Locals.AppError.UNSUPPORTED_FONT_FORMAT)
            OFontLog.d(
                "字体文件已复制：name=$displayName, bytes=${sourceFile.length()}, format=$format",
            )

            val preparedFile =
                when (format) {
                    FontFormat.TTF, FontFormat.OTF, FontFormat.COLLECTION -> sourceFile
                    FontFormat.WOFF -> {
                        OFontLog.d("解码 WOFF 字体")
                        val decoded = File(workDirectory, DECODED_FILE_NAME)
                        FontFileProcessor.decodeWoff(sourceFile, decoded)
                        requireStorageFor(decoded.length())
                        decoded
                    }

                    FontFormat.WOFF2 -> {
                        OFontLog.d("解码 WOFF2 字体")
                        val decoded = File(workDirectory, DECODED_FILE_NAME)
                        val success =
                            runCatching {
                                Woff2Decoder.decodeFile(
                                    sourceFile.absolutePath,
                                    decoded.absolutePath,
                                )
                            }.getOrElse {
                                error(
                                    Locals.format(
                                        Locals.AppError.WOFF2_DECODER_UNAVAILABLE,
                                        "detail" to (it.message ?: it.javaClass.simpleName),
                                    ),
                                )
                            }
                        if (!success || !decoded.isFile || decoded.length() <= 0L) {
                            error(Locals.AppError.WOFF2_CORRUPT)
                        }
                        if (decoded.length() > FontFormatDetector.MAX_FONT_BYTES) {
                            error(Locals.AppError.FONT_FILE_TOO_LARGE)
                        }
                        requireStorageFor(decoded.length())
                        decoded
                    }
                }

            return when (val info = FontFileProcessor.inspect(preparedFile)) {
                is FontFileInfo.Single -> {
                    OFontLog.d(
                        "识别为单字体：family=${info.face.familyName}, format=${info.face.format}",
                    )
                    commitSingleFont(
                        preparedFile,
                        displayName,
                        info.face.format,
                        sourceSha256,
                    )
                    clearWorkDirectory()
                    FontImportStaging.Ready(snapshot())
                }

                is FontFileInfo.Collection -> {
                    OFontLog.d("识别为字体集：faces=${info.faces.size}")
                    val collection =
                        StagedFontCollection(
                            displayName = displayName,
                            faces = info.faces,
                            sourceFile = preparedFile,
                            sourceSha256 = sourceSha256,
                        )
                    if (info.faces.size == 1) {
                        commitStagedFace(collection, info.faces.first().index)
                        FontImportStaging.Ready(snapshot())
                    } else {
                        FontImportStaging.NeedsFaceSelection(collection)
                    }
                }
            }
        } catch (throwable: Throwable) {
            clearWorkDirectory()
            throw throwable
        }
    }

    fun commitStagedFace(collection: StagedFontCollection, faceIndex: Int): FontSelection {
        OFontLog.d("提取字体面：name=${collection.displayName}, index=$faceIndex")
        val face =
            collection.faces.firstOrNull { it.index == faceIndex }
                ?: error(Locals.FontFileError.FACE_INDEX_MISSING)
        fontDirectory.mkdirs()
        val temporary = File(fontDirectory, TEMP_FONT_NAME)
        temporary.delete()
        try {
            val format = FontFileProcessor.extractFace(collection.sourceFile, faceIndex, temporary)
            val info = FontFileProcessor.inspect(temporary) as? FontFileInfo.Single
                ?: error(Locals.AppError.EXTRACTED_FACE_INVALID)
            if (info.face.format != format) error(Locals.AppError.FACE_FORMAT_MISMATCH)
            saveSelection(
                preparedFont = temporary,
                fontName =
                    FontHistoryRules.combinedDisplayName(
                        collection.displayName,
                        face.displayName,
                    ),
                format = format,
                sourceSha256 = collection.sourceSha256,
                sourceFaceCount = collection.faces.size,
            )
            clearWorkDirectory()
            return snapshot()
        } catch (throwable: Throwable) {
            temporary.delete()
            throw throwable
        }
    }

    fun discardStagedImport() {
        clearWorkDirectory()
    }

    private fun commitSingleFont(
        source: File,
        displayName: String,
        format: SfntFormat,
        sourceSha256: String,
    ) {
        OFontLog.d("保存单字体：name=$displayName, format=$format")
        fontDirectory.mkdirs()
        val temporary = File(fontDirectory, TEMP_FONT_NAME)
        temporary.delete()
        try {
            moveIntoPlace(source, temporary)
            val info = FontFileProcessor.inspect(temporary) as? FontFileInfo.Single
                ?: error(Locals.AppError.FONT_FILE_INVALID)
            if (info.face.format != format) error(Locals.AppError.FONT_FORMAT_MISMATCH)
            saveSelection(
                preparedFont = temporary,
                fontName = displayName,
                format = format,
                sourceSha256 = sourceSha256,
                sourceFaceCount = 1,
            )
        } catch (throwable: Throwable) {
            temporary.delete()
            throw throwable
        }
    }

    private fun saveSelection(
        preparedFont: File,
        fontName: String,
        format: SfntFormat,
        sourceSha256: String,
        sourceFaceCount: Int,
    ) {
        synchronized(historyLock) {
            requireStorageFor(preparedFont.length())
            val entries = history(migrateLegacy = false)
            val fontMd5 = md5Hex(preparedFont)
            val existing = entries.firstOrNull { it.md5 == fontMd5 }
            val id = existing?.id ?: java.util.UUID.randomUUID().toString()
            val fileName = existing?.fileName ?: "history-$id.ttf"
            val target = File(fontDirectory, fileName)
            copyFontFileAtomically(preparedFont, target)
            val entry =
                FontHistoryEntry(
                    id = id,
                    name = existing?.name ?: fontName,
                    mime = existing?.mime ?: format.mimeType,
                    fileName = fileName,
                    md5 = fontMd5,
                    sizeBytes = target.length(),
                    sourceSha256 = sourceSha256,
                    sourceFaceCount = sourceFaceCount,
                )
            val retained = FontHistoryRules.upsertByMd5(entries, entry)
            val retainedFiles = retained.mapTo(HashSet()) { it.fileName }
            val evicted = entries.filter { it.fileName !in retainedFiles }
            try {
                moveIntoPlace(preparedFont, fontFile)
            } catch (throwable: Throwable) {
                if (existing == null) {
                    target.delete()
                }
                throw throwable
            }
            saveHistory(retained)
            preferences.edit {
                putBoolean(KEY_ENABLED, true)
                putString(KEY_FONT_NAME, entry.name)
                putString(KEY_FONT_MIME, entry.mime)
                putString(KEY_ACTIVE_HISTORY_ID, entry.id)
            }
            evicted.forEach { removed ->
                runCatching { File(fontDirectory, removed.fileName).delete() }.onFailure {
                    OFontLog.w("清理历史字体文件失败：${removed.fileName}", it)
                }
            }
        }
    }

    private fun requireStorageFor(fontBytes: Long) {
        val required = fontBytes * 2 + MIN_FREE_STORAGE_MARGIN_BYTES
        val allocatableBytes =
            runCatching {
                val storageManager = context.getSystemService(StorageManager::class.java)
                val uuid = storageManager.getUuidForPath(context.filesDir)
                storageManager.getAllocatableBytes(uuid)
            }.getOrDefault(0L)
        if (allocatableBytes < required) {
            error(Locals.AppError.INSUFFICIENT_STORAGE)
        }
    }

    private fun tryReuseSingleFaceSource(sourceSha256: String): Boolean =
        synchronized(historyLock) {
            val candidates =
                FontHistoryRules.findSingleFaceSources(history(), sourceSha256)
            val entry = candidates.firstOrNull(::isReusableCachedFont) ?: return false
            val source = File(fontDirectory, entry.fileName)
            requireStorageFor(entry.sizeBytes)
            copyFontFileAtomically(source, fontFile)
            preferences.edit {
                putBoolean(KEY_ENABLED, true)
                putString(KEY_FONT_NAME, entry.name)
                putString(KEY_FONT_MIME, entry.mime)
                putString(KEY_ACTIVE_HISTORY_ID, entry.id)
            }
            true
        }

    private fun isReusableCachedFont(entry: FontHistoryEntry): Boolean {
        val source = File(fontDirectory, entry.fileName)
        if (!source.isFile) return false
        val storedMd5 = runCatching { md5Hex(source) }.getOrNull() ?: return false
        if (storedMd5 != entry.md5) {
            OFontLog.w("历史字体摘要不一致，跳过源文件短路：id=${entry.id}")
            return false
        }
        val info =
            runCatching { FontFileProcessor.inspect(source) }
                .getOrNull() as? FontFileInfo.Single
                ?: return false
        return info.face.format.mimeType == entry.mime
    }

    private fun migrateLegacySelection() {
        val format =
            storedFontFormat(fontFile)
                ?: run {
                    saveHistory(emptyList())
                    return
                }
        val fontName =
            preferences
                .getString(KEY_FONT_NAME, null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: Locals.Message.CUSTOM_FONT
        val id = java.util.UUID.randomUUID().toString()
        val fileName = "history-$id.ttf"
        val target = File(fontDirectory, fileName)
        val md5 =
            runCatching {
                fontDirectory.mkdirs()
                val hash = md5Hex(fontFile)
                copyFontFileAtomically(fontFile, target)
                hash
            }
                .getOrElse {
                    OFontLog.w("迁移旧版当前字体到历史记录失败", it)
                    target.delete()
                    return
                }
        saveHistory(
            listOf(
                FontHistoryEntry(
                    id = id,
                    name = fontName,
                    mime = format.mimeType,
                    fileName = fileName,
                    md5 = md5,
                    sizeBytes = target.length(),
                ),
            ),
        )
        preferences.edit {
            putString(KEY_ACTIVE_HISTORY_ID, id)
            if (preferences.getBoolean(KEY_ENABLED, false)) {
                putString(KEY_APPLIED_HISTORY_ID, id)
            }
        }
        OFontLog.i("已将旧版当前字体迁移到历史记录：name=$fontName, format=$format")
    }

    private fun saveHistory(entries: List<FontHistoryEntry>) {
        preferences.edit {
            putString(KEY_HISTORY, FontHistoryCodec.encode(entries.take(FONT_HISTORY_LIMIT)))
        }
    }

    private fun md5Hex(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String =
        buildString(size * 2) {
            for (byte in this@toHex) {
                val value = byte.toInt() and 0xFF
                append(HEX_DIGITS[value ushr 4])
                append(HEX_DIGITS[value and 0x0F])
            }
        }

    private fun isMd5(value: String): Boolean =
        value.length == 32 &&
            value.all { character ->
                character in '0'..'9' || character in 'a'..'f'
            }

    private fun copyFontFile(source: File, target: File) {
        source.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
    }

    private fun copyFontFileAtomically(source: File, target: File) {
        val temporary = File(target.parentFile, "${target.name}.tmp")
        temporary.delete()
        try {
            copyFontFile(source, temporary)
            moveIntoPlace(temporary, target)
        } catch (throwable: Throwable) {
            temporary.delete()
            throw throwable
        }
    }

    private fun discardRollbackFile() {
        if (!rollbackFile.exists()) return
        if (rollbackFile.delete()) return
        staleRollbackFile.delete()
        runCatching { moveIntoPlace(rollbackFile, staleRollbackFile) }.onFailure {
            OFontLog.w("清理字体回滚副本失败：${rollbackFile.absolutePath}", it)
        }
    }

    private fun mimeToFormat(mime: String): SfntFormat? =
        when (mime) {
            SfntFormat.TTF.mimeType -> SfntFormat.TTF
            SfntFormat.OTF.mimeType -> SfntFormat.OTF
            else -> null
        }

    private fun isValidStoredFont(): Boolean {
        return storedFontFormat(fontFile) != null
    }

    private fun storedFontFormat(file: File): SfntFormat? {
        if (!file.isFile) return null
        if (file.length() !in FontFormatDetector.MIN_FONT_BYTES..FontFormatDetector.MAX_FONT_BYTES) {
            return null
        }
        return when (
            runCatching { FontFormatDetector.detect(readHeader(file), file.length()) }.getOrNull()
        ) {
            FontFormat.TTF -> SfntFormat.TTF
            FontFormat.OTF -> SfntFormat.OTF
            else -> null
        }
    }

    private fun copyUriToFile(uri: Uri, target: File): String {
        val input =
            context.contentResolver.openInputStream(uri)
                ?: error(Locals.AppError.UNABLE_READ_SELECTED_FILE)
        val digest = MessageDigest.getInstance("SHA-256")
        input.use { source ->
            target.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > FontFormatDetector.MAX_IMPORT_BYTES) {
                        error(Locals.AppError.FONT_FILE_TOO_LARGE)
                    }
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
        }
        return digest.digest().toHex()
    }

    private fun readHeader(file: File): ByteArray = file.inputStream().use { it.readNBytes(4) }

    private fun clearWorkDirectory(): Boolean =
        if (!workDirectory.exists()) {
            true
        } else {
            runCatching { workDirectory.deleteRecursively() }
                .onFailure { OFontLog.w("清理字体临时目录失败", it) }
                .getOrDefault(false)
        }

    private fun moveIntoPlace(source: File, target: File) {
        val sourcePath = source.toPath()
        val targetPath = target.toPath()
        runCatching {
            Files.move(
                sourcePath,
                targetPath,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        }.onFailure {
            OFontLog.w("原子替换失败，改为普通替换", it)
            Files.move(sourcePath, targetPath, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun queryDisplayName(uri: Uri): String? =
        runCatching {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index < 0) null else cursor.getString(index)
                }
        }.getOrNull()

    companion object {
        private const val PREFERENCES_NAME = "font_override"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_FONT_NAME = "font_name"
        private const val KEY_FONT_MIME = "font_mime"
        private const val KEY_TOKEN = "bridge_token"
        private const val KEY_HISTORY = "font_history"
        private const val KEY_ACTIVE_HISTORY_ID = "active_history_id"
        private const val KEY_APPLIED_HISTORY_ID = "applied_history_id"
        private const val KEY_PENDING_HISTORY_ID = "pending_history_id"
        private const val SOURCE_FILE_NAME = "source.import"
        private const val DECODED_FILE_NAME = "decoded.sfnt"
        private const val TEMP_FONT_NAME = "override.tmp"
        private const val HEX_DIGITS = "0123456789abcdef"
        private const val MIN_FREE_STORAGE_MARGIN_BYTES = 16L * 1024L * 1024L
        private val tokenLock = Any()
        private val historyLock = Any()
    }
}

