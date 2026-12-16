package com.lookie.ofont

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.github.khoben.libwoff2dec.Woff2Decoder
import com.lookie.ofont.contract.Locals
import com.lookie.ofont.contract.FontFileInfo
import com.lookie.ofont.contract.FontFileProcessor
import com.lookie.ofont.contract.FontFormat
import com.lookie.ofont.contract.FontFormatDetector
import com.lookie.ofont.contract.SfntFormat
import com.lookie.ofont.log.OFontLog
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class FontSelectionRepository(private val context: Context) {
    private val preferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val fontDirectory = File(context.filesDir, "fonts")
    private val fontFile = File(fontDirectory, "override.ttf")
    private val workDirectory = File(context.cacheDir, "font-import")

    fun snapshot(): FontSelection {
        val hasFont = isValidStoredFont()
        return FontSelection(
            enabled = preferences.getBoolean(KEY_ENABLED, false) && hasFont,
            fontName = preferences.getString(KEY_FONT_NAME, null),
            mime = preferences.getString(KEY_FONT_MIME, null),
            hasFont = hasFont,
            token =
                preferences.getString(KEY_TOKEN, null)
                    ?: java.util.UUID.randomUUID().toString().also {
                        preferences.edit().putString(KEY_TOKEN, it).apply()
                    },
        )
    }

    fun storedFontFile(): File = fontFile

    fun setSelectionEnabled(enabled: Boolean): FontSelection {
        preferences.edit().putBoolean(KEY_ENABLED, enabled && fontFile.isFile).apply()
        return snapshot()
    }

    fun clearSelection() {
        OFontLog.d("清除本地字体选择")
        preferences
            .edit()
            .remove(KEY_ENABLED)
            .remove(KEY_FONT_NAME)
            .remove(KEY_FONT_MIME)
            .apply()
        fontFile.delete()
        clearWorkDirectory()
    }

    fun importFont(uri: Uri): FontImportStaging {
        OFontLog.d("准备导入字体：uri=$uri")
        try {
            clearWorkDirectory()
            workDirectory.mkdirs()
            val sourceFile = File(workDirectory, SOURCE_FILE_NAME)
            copyUriToFile(uri, sourceFile)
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
                        decoded
                    }
                }

            return when (val info = FontFileProcessor.inspect(preparedFile)) {
                is FontFileInfo.Single -> {
                    OFontLog.d(
                        "识别为单字体：family=${info.face.familyName}, format=${info.face.format}",
                    )
                    commitSingleFont(preparedFile, displayName, info.face.format)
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
            moveIntoPlace(temporary, fontFile)
            saveSelection(
                fontName = combinedDisplayName(collection.displayName, face.displayName),
                format = format,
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

    private fun commitSingleFont(source: File, displayName: String, format: SfntFormat) {
        OFontLog.d("保存单字体：name=$displayName, format=$format")
        fontDirectory.mkdirs()
        val temporary = File(fontDirectory, TEMP_FONT_NAME)
        temporary.delete()
        try {
            moveIntoPlace(source, temporary)
            val info = FontFileProcessor.inspect(temporary) as? FontFileInfo.Single
                ?: error(Locals.AppError.FONT_FILE_INVALID)
            if (info.face.format != format) error(Locals.AppError.FONT_FORMAT_MISMATCH)
            moveIntoPlace(temporary, fontFile)
            saveSelection(displayName, format)
        } catch (throwable: Throwable) {
            temporary.delete()
            throw throwable
        }
    }

    private fun saveSelection(fontName: String, format: SfntFormat) {
        preferences
            .edit()
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_FONT_NAME, fontName)
            .putString(KEY_FONT_MIME, format.mimeType)
            .apply()
    }

    private fun combinedDisplayName(sourceName: String, faceName: String): String {
        val face = faceName.trim()
        if (face.isEmpty() || sourceName.contains(face, ignoreCase = true)) return sourceName
        return "$sourceName · $face"
    }

    private fun isValidStoredFont(): Boolean {
        if (!fontFile.isFile) return false
        if (fontFile.length() !in FontFormatDetector.MIN_FONT_BYTES..FontFormatDetector.MAX_FONT_BYTES) {
            return false
        }
        val format = runCatching { FontFormatDetector.detect(readHeader(fontFile), fontFile.length()) }.getOrNull()
        return format == FontFormat.TTF || format == FontFormat.OTF
    }

    private fun copyUriToFile(uri: Uri, target: File) {
        val input =
            context.contentResolver.openInputStream(uri)
                ?: error(Locals.AppError.UNABLE_READ_SELECTED_FILE)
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
                    output.write(buffer, 0, count)
                }
            }
        }
    }

    private fun readHeader(file: File): ByteArray = file.inputStream().use { it.readNBytes(4) }

    private fun clearWorkDirectory() {
        runCatching { workDirectory.deleteRecursively() }.onFailure {
            OFontLog.w("清理字体临时目录失败", it)
        }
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
        }.getOrElse {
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
        private const val SOURCE_FILE_NAME = "source.import"
        private const val DECODED_FILE_NAME = "decoded.sfnt"
        private const val TEMP_FONT_NAME = "override.tmp"
    }
}

