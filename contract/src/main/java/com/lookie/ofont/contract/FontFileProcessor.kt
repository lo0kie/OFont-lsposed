package com.lookie.ofont.contract

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.zip.DataFormatException
import java.util.zip.Inflater

object FontFileProcessor {
    const val MAX_DECODED_BYTES = 128L * 1024L * 1024L

    private const val MAX_FACES = 1024L
    private const val MAX_TABLES = 1024
    private const val ALIGNMENT = 4L
    private const val CHECKSUM_MAGIC = 0xB1B0AFBAL
    private const val SFNT_TRUE_TYPE = 0x00010000L
    private const val SFNT_APPLE_TRUE = 0x74727565L
    private const val SFNT_CFF = 0x4F54544FL
    private const val COLLECTION_MAGIC = 0x74746366L
    private const val WOFF1_MAGIC = 0x774F4646L
    private const val WOFF2_MAGIC = 0x774F4632L

    fun inspect(file: File): FontFileInfo {
        if (!file.isFile) throw FontFormatException(Locals.FontFileError.FILE_MISSING)
        RandomAccessFile(file, "r").use { input ->
            val fileLength = input.length()
            if (fileLength < 12L) throw FontFormatException(Locals.FontFileError.FILE_INCOMPLETE)
            return when (readUInt32(input, 0L)) {
                COLLECTION_MAGIC -> inspectCollection(input, fileLength)
                WOFF1_MAGIC, WOFF2_MAGIC ->
                    throw FontFormatException(Locals.FontFileError.DECODE_REQUIRED)
                else -> FontFileInfo.Single(readFace(input, 0L, fileLength, 0))
            }
        }
    }

    fun weightAxis(file: File): FontWeightAxis? {
        if (!file.isFile) return null
        return runCatching {
            RandomAccessFile(file, "r").use { input ->
                val fileLength = input.length()
                if (fileLength < 12L) return@use null
                val faceOffset =
                    when (readUInt32(input, 0L)) {
                        COLLECTION_MAGIC -> {
                            val collection = readCollectionHeader(input, fileLength)
                            collection.faceOffsets.firstOrNull() ?: return@use null
                        }
                        else -> 0L
                    }
                val directory = readFaceDirectory(input, faceOffset, fileLength)
                val table = directory.tables.firstOrNull { it.tag == "fvar" } ?: return@use null
                if (table.length < 16L) return@use null
                val header = readBytes(input, table.offset, 16)
                if (uint16(header, 0) != 1) return@use null
                val axesOffset = uint16(header, 4).toLong()
                val axisCount = uint16(header, 8)
                val axisSize = uint16(header, 10)
                if (axisCount !in 1..MAX_TABLES || axisSize < 20) return@use null
                if (axesOffset < 16L || axesOffset > table.length) return@use null
                val axesLength = axisCount.toLong() * axisSize
                if (axesLength > table.length - axesOffset) return@use null
                val axes = readBytes(input, table.offset + axesOffset, axesLength.toInt())
                for (index in 0 until axisCount) {
                    val position = index * axisSize
                    if (!isWeightTag(axes, position)) continue
                    val minimum = fixedToFloat(axes, position + 4)
                    val defaultValue = fixedToFloat(axes, position + 8)
                    val maximum = fixedToFloat(axes, position + 12)
                    if (!minimum.isFinite() || !defaultValue.isFinite() || !maximum.isFinite()) {
                        return@use null
                    }
                    if (minimum > maximum || defaultValue !in minimum..maximum) return@use null
                    return@use FontWeightAxis(minimum, defaultValue, maximum)
                }
                null
            }
        }.getOrNull()
    }

    fun extractFace(source: File, faceIndex: Int, target: File): SfntFormat {
        if (faceIndex < 0) throw FontFormatException(Locals.FontFileError.FACE_INDEX_INVALID)
        RandomAccessFile(source, "r").use { input ->
            val fileLength = input.length()
            if (fileLength < 12L || readUInt32(input, 0L) != COLLECTION_MAGIC) {
                throw FontFormatException(Locals.FontFileError.NOT_FONT_COLLECTION)
            }
            val collection = readCollectionHeader(input, fileLength)
            val faceOffset =
                collection.faceOffsets.getOrNull(faceIndex)
                    ?: throw FontFormatException(Locals.FontFileError.FACE_INDEX_MISSING)
            val directory = readFaceDirectory(input, faceOffset, fileLength)
            val tables =
                directory.tables.map {
                    OutputTable(
                        tag = it.tag,
                        checksum = it.checksum,
                        length = it.length,
                        data = TableData.Raw(it.offset, it.length),
                    )
                }
            writeSfnt(input, directory.sfntVersion, tables, target)
            return directory.format
        }
    }

    fun decodeWoff(source: File, target: File): SfntFormat {
        RandomAccessFile(source, "r").use { input ->
            val fileLength = input.length()
            if (fileLength < 44L) throw FontFormatException(Locals.FontFileError.WOFF_INCOMPLETE)
            if (readUInt32(input, 0L) != WOFF1_MAGIC) {
                throw FontFormatException(Locals.FontFileError.NOT_WOFF_1)
            }
            val flavor = readUInt32(input, 4L)
            val format =
                formatFromSfntVersion(flavor)
                    ?: throw FontFormatException(Locals.FontFileError.WOFF_COLLECTION_UNSUPPORTED)
            val declaredLength = readUInt32(input, 8L)
            if (declaredLength < 44L || declaredLength > fileLength) {
                throw FontFormatException(Locals.FontFileError.WOFF_LENGTH_INVALID)
            }
            val numTables = readUInt16(input, 12L)
            if (numTables !in 1..MAX_TABLES) {
                throw FontFormatException(Locals.FontFileError.WOFF_TABLE_COUNT_INVALID)
            }
            val totalSfntSize = readUInt32(input, 16L)
            if (totalSfntSize < 12L || totalSfntSize > MAX_DECODED_BYTES) {
                throw FontFormatException(Locals.FontFileError.WOFF_UNCOMPRESSED_SIZE_INVALID)
            }
            val directoryEnd = 44L + 20L * numTables
            if (directoryEnd > declaredLength) {
                throw FontFormatException(Locals.FontFileError.WOFF_DIRECTORY_INCOMPLETE)
            }

            val directories = readBytes(input, 44L, 20 * numTables)
            val buffer = ByteBuffer.wrap(directories)
            val tables = ArrayList<OutputTable>(numTables)
            val seenTags = HashSet<String>(numTables)
            repeat(numTables) {
                val tagBytes = ByteArray(4)
                buffer.get(tagBytes)
                val tag = String(tagBytes, StandardCharsets.US_ASCII)
                if (!seenTags.add(tag)) {
                    throw FontFormatException(
                        Locals.format(Locals.FontFileError.WOFF_DUPLICATE_TABLE, "tag" to tag),
                    )
                }
                val offset = buffer.int.toLong() and 0xFFFFFFFFL
                val compressedLength = buffer.int.toLong() and 0xFFFFFFFFL
                val originalLength = buffer.int.toLong() and 0xFFFFFFFFL
                val checksum = buffer.int.toLong() and 0xFFFFFFFFL
                if (offset < directoryEnd ||
                    offset > declaredLength ||
                    compressedLength > declaredLength - offset
                ) {
                    throw FontFormatException(
                        Locals.format(Locals.FontFileError.WOFF_TABLE_BOUNDS, "tag" to tag),
                    )
                }
                if (compressedLength > originalLength || originalLength > MAX_DECODED_BYTES) {
                    throw FontFormatException(
                        Locals.format(Locals.FontFileError.WOFF_TABLE_LENGTH_INVALID, "tag" to tag),
                    )
                }
                tables +=
                    OutputTable(
                        tag = tag,
                        checksum = checksum,
                        length = originalLength,
                        data = TableData.Woff(offset, compressedLength),
                    )
            }

            val expectedSize = calculateSfntSize(tables.map { it.length })
            if (expectedSize > MAX_DECODED_BYTES || totalSfntSize != expectedSize) {
                throw FontFormatException(Locals.FontFileError.WOFF_SIZE_MISMATCH)
            }
            writeSfnt(input, flavor, tables, target)
            return format
        }
    }

    private fun inspectCollection(input: RandomAccessFile, fileLength: Long): FontFileInfo {
        val collection = readCollectionHeader(input, fileLength)
        val faces =
            collection.faceOffsets.mapIndexed { index, offset ->
                readFace(input, offset, fileLength, index)
            }
        return FontFileInfo.Collection(faces)
    }

    private fun readCollectionHeader(input: RandomAccessFile, fileLength: Long): CollectionHeader {
        val version = readUInt32(input, 4L)
        if (version != 0x00010000L && version != 0x00020000L) {
            throw FontFormatException(Locals.FontFileError.COLLECTION_VERSION_UNSUPPORTED)
        }
        val faceCount = readUInt32(input, 8L)
        if (faceCount < 1L || faceCount > MAX_FACES) {
            throw FontFormatException(Locals.FontFileError.COLLECTION_FACE_COUNT_INVALID)
        }
        val headerSize =
            12L + 4L * faceCount + if (version == 0x00020000L) 12L else 0L
        if (headerSize > fileLength) {
            throw FontFormatException(Locals.FontFileError.COLLECTION_HEADER_INCOMPLETE)
        }
        val offsets = ArrayList<Long>(faceCount.toInt())
        for (index in 0 until faceCount.toInt()) {
            val offset = readUInt32(input, 12L + 4L * index)
            if (offset < 12L || offset > fileLength - 12L) {
                throw FontFormatException(Locals.FontFileError.COLLECTION_FACE_OFFSET_INVALID)
            }
            offsets += offset
        }
        return CollectionHeader(offsets)
    }

    private fun readFace(
        input: RandomAccessFile,
        faceOffset: Long,
        fileLength: Long,
        index: Int,
    ): FontFaceInfo {
        val directory = readFaceDirectory(input, faceOffset, fileLength)
        val nameTable = directory.tables.firstOrNull { it.tag == "name" }
        val names = nameTable?.let { readFaceNames(input, it) }
        return FontFaceInfo(
            index = index,
            familyName =
                names?.first
                    ?: Locals.format(
                        Locals.FontFileError.FALLBACK_FACE_NAME,
                        "index" to (index + 1).toString(),
                    ),
            styleName = names?.second.orEmpty(),
            format = directory.format,
        )
    }

    private fun readFaceDirectory(
        input: RandomAccessFile,
        faceOffset: Long,
        fileLength: Long,
    ): FaceDirectory {
        if (faceOffset < 0L || faceOffset > fileLength - 12L) {
            throw FontFormatException(Locals.FontFileError.FONT_DIRECTORY_BOUNDS)
        }
        val sfntVersion = readUInt32(input, faceOffset)
        val format =
            formatFromSfntVersion(sfntVersion)
                ?: throw FontFormatException(Locals.FontFileError.NOT_VALID_SFNT)
        val numTables = readUInt16(input, faceOffset + 4L)
        if (numTables !in 1..MAX_TABLES) {
            throw FontFormatException(Locals.FontFileError.FONT_TABLE_COUNT_INVALID)
        }
        val directorySize = 12L + 16L * numTables
        if (directorySize > fileLength - faceOffset) {
            throw FontFormatException(Locals.FontFileError.FONT_DIRECTORY_INCOMPLETE)
        }

        val directoryBytes = readBytes(input, faceOffset + 12L, 16 * numTables)
        val buffer = ByteBuffer.wrap(directoryBytes)
        val tables = ArrayList<TableRecord>(numTables)
        val seenTags = HashSet<String>(numTables)
        repeat(numTables) {
            val tagBytes = ByteArray(4)
            buffer.get(tagBytes)
            val tag = String(tagBytes, StandardCharsets.US_ASCII)
            if (!seenTags.add(tag)) {
                throw FontFormatException(
                    Locals.format(Locals.FontFileError.DUPLICATE_TABLE, "tag" to tag),
                )
            }
            val checksum = buffer.int.toLong() and 0xFFFFFFFFL
            val offset = buffer.int.toLong() and 0xFFFFFFFFL
            val length = buffer.int.toLong() and 0xFFFFFFFFL
            if (offset > fileLength || length > fileLength - offset) {
                throw FontFormatException(
                    Locals.format(Locals.FontFileError.TABLE_BOUNDS, "tag" to tag),
                )
            }
            tables += TableRecord(tag, checksum, offset, length)
        }
        return FaceDirectory(sfntVersion, format, tables)
    }

    private fun readFaceNames(
        input: RandomAccessFile,
        table: TableRecord,
    ): Pair<String?, String?>? {
        if (table.length < 6L) return null
        val header = readBytes(input, table.offset, 6)
        val format = uint16(header, 0)
        val recordCount = uint16(header, 2)
        val stringOffset = uint16(header, 4)
        if (format !in 0..1) return null
        val recordsLength = 6L + 12L * recordCount
        if (recordsLength > table.length || stringOffset.toLong() > table.length) {
            return null
        }
        val records = readBytes(input, table.offset, recordsLength.toInt())
        var bestFamily: String? = null
        var bestFamilyScore = Int.MIN_VALUE
        var bestStyle: String? = null
        var bestStyleScore = Int.MIN_VALUE

        for (index in 0 until recordCount) {
            val position = 6 + index * 12
            val platform = uint16(records, position)
            val encoding = uint16(records, position + 2)
            val language = uint16(records, position + 4)
            val nameId = uint16(records, position + 6)
            if (nameId !in intArrayOf(1, 2, 16, 17)) continue
            val length = uint16(records, position + 8)
            val offset = uint16(records, position + 10)
            val relativeStart = stringOffset.toLong() + offset.toLong()
            if (relativeStart > table.length || length.toLong() > table.length - relativeStart) {
                continue
            }
            val baseScore = nameScore(platform, language)
            if (baseScore < 0) continue
            val raw = readBytes(input, table.offset + relativeStart, length)
            val text = decodeName(platform, raw) ?: continue
            val score = baseScore + if (nameId == 16 || nameId == 17) 5 else 0
            if (nameId == 1 || nameId == 16) {
                if (score > bestFamilyScore) {
                    bestFamily = text
                    bestFamilyScore = score
                }
            } else if (score > bestStyleScore) {
                bestStyle = text
                bestStyleScore = score
            }
        }
        return bestFamily to bestStyle
    }

    private fun decodeName(platform: Int, bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        val decoded =
            when (platform) {
                0, 3 -> {
                    if (bytes.size % 2 != 0) return null
                    String(bytes, StandardCharsets.UTF_16BE)
                }

                1 -> {
                    runCatching { String(bytes, Charset.forName("x-MacRoman")) }
                        .getOrElse { String(bytes, StandardCharsets.ISO_8859_1) }
                }

                else -> return null
            }
        val cleaned = decoded.replace("\u0000", "").trim()
        if (cleaned.isEmpty() || cleaned.any { it.isISOControl() }) return null
        return cleaned
    }

    private fun nameScore(platform: Int, language: Int): Int =
        when (platform) {
            3 -> if (language == 0x0409) 100 else 80
            0 -> 70
            1 -> if (language == 0) 50 else 40
            else -> -1
        }

    private fun writeSfnt(
        input: RandomAccessFile,
        sfntVersion: Long,
        tables: List<OutputTable>,
        target: File,
    ) {
        val sortedTables = tables.sortedBy { it.tag }
        val layout = calculateLayout(sortedTables.map { it.length })
        target.parentFile?.mkdirs()

        RandomAccessFile(target, "rw").use { output ->
            output.setLength(0)
            output.setLength(layout.finalSize)
            val search = searchParameters(sortedTables.size)
            output.seek(0L)
            output.writeInt(sfntVersion.toInt())
            output.writeShort(sortedTables.size)
            output.writeShort(search.searchRange)
            output.writeShort(search.entrySelector)
            output.writeShort(search.rangeShift)

            for (index in sortedTables.indices) {
                val table = sortedTables[index]
                output.write(table.tag.toByteArray(StandardCharsets.US_ASCII), 0, 4)
                output.writeInt(table.checksum.toInt())
                output.writeInt(layout.offsets[index].toInt())
                output.writeInt(table.length.toInt())
            }

            for (index in sortedTables.indices) {
                val table = sortedTables[index]
                output.seek(layout.offsets[index])
                when (val data = table.data) {
                    is TableData.Raw -> copyRange(input, data.offset, data.length, output)
                    is TableData.Woff -> {
                        if (data.compressedLength == table.length) {
                            copyRange(input, data.offset, table.length, output)
                        } else {
                            inflateTo(
                                input = input,
                                sourceOffset = data.offset,
                                compressedLength = data.compressedLength,
                                output = output,
                                expectedLength = table.length,
                            )
                        }
                    }
                }
            }

            val headIndex = sortedTables.indexOfFirst { it.tag == "head" }
            if (headIndex >= 0) {
                fixHeadChecksum(output, layout.offsets[headIndex])
            }
        }
    }

    private fun fixHeadChecksum(output: RandomAccessFile, headOffset: Long) {
        output.seek(headOffset + 8L)
        output.writeInt(0)
        var sum = 0L
        val buffer = ByteArray(64 * 1024)
        output.seek(0L)
        while (true) {
            val count = output.read(buffer)
            if (count <= 0) break
            var index = 0
            while (index + 4 <= count) {
                val word =
                    ((buffer[index].toLong() and 0xFFL) shl 24) or
                        ((buffer[index + 1].toLong() and 0xFFL) shl 16) or
                        ((buffer[index + 2].toLong() and 0xFFL) shl 8) or
                        (buffer[index + 3].toLong() and 0xFFL)
                sum = (sum + word) and 0xFFFFFFFFL
                index += 4
            }
            if (index != count) {
                throw FontFormatException(Locals.FontFileError.OUTPUT_NOT_ALIGNED)
            }
        }
        val adjustment = (CHECKSUM_MAGIC - sum) and 0xFFFFFFFFL
        output.seek(headOffset + 8L)
        output.writeInt(adjustment.toInt())
    }

    private fun inflateTo(
        input: RandomAccessFile,
        sourceOffset: Long,
        compressedLength: Long,
        output: RandomAccessFile,
        expectedLength: Long,
    ) {
        if (compressedLength > Int.MAX_VALUE) {
            throw FontFormatException(Locals.FontFileError.WOFF_TABLE_TOO_LARGE)
        }
        val compressed = readBytes(input, sourceOffset, compressedLength.toInt())
        val inflater = Inflater()
        try {
            inflater.setInput(compressed)
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            while (!inflater.finished()) {
                val count =
                    try {
                        inflater.inflate(buffer)
                    } catch (_: DataFormatException) {
                        throw FontFormatException(Locals.FontFileError.WOFF_DECOMPRESS_FAILED)
                    }
                if (count == 0) {
                    if (inflater.needsDictionary() || inflater.needsInput()) {
                        throw FontFormatException(
                            Locals.FontFileError.WOFF_TABLE_DATA_INCOMPLETE,
                        )
                    }
                    continue
                }
                total += count
                if (total > expectedLength) {
                    throw FontFormatException(Locals.FontFileError.WOFF_UNCOMPRESSED_LENGTH_INVALID)
                }
                output.write(buffer, 0, count)
            }
            if (total != expectedLength) {
                throw FontFormatException(Locals.FontFileError.WOFF_TABLE_LENGTH_MISMATCH)
            }
        } finally {
            inflater.end()
        }
    }

    private fun copyRange(
        input: RandomAccessFile,
        sourceOffset: Long,
        length: Long,
        output: RandomAccessFile,
    ) {
        if (length < 0L || sourceOffset < 0L || sourceOffset > input.length() || length > input.length() - sourceOffset) {
            throw FontFormatException(Locals.FontFileError.FONT_DATA_BOUNDS)
        }
        input.seek(sourceOffset)
        var remaining = length
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0L) {
            val requested = minOf(remaining, buffer.size.toLong()).toInt()
            val count = input.read(buffer, 0, requested)
            if (count <= 0) throw FontFormatException(Locals.FontFileError.FONT_FILE_ENDED_EARLY)
            output.write(buffer, 0, count)
            remaining -= count
        }
    }

    private fun calculateLayout(lengths: List<Long>): SfntLayout {
        var cursor = 12L + 16L * lengths.size
        val offsets = ArrayList<Long>(lengths.size)
        for (length in lengths) {
            val offset = align4(cursor)
            offsets += offset
            if (length < 0L || length > MAX_DECODED_BYTES || offset > MAX_DECODED_BYTES - length) {
                throw FontFormatException(Locals.FontFileError.DECODED_SIZE_LIMIT)
            }
            cursor = offset + length
        }
        val finalSize = align4(cursor)
        if (finalSize > MAX_DECODED_BYTES) {
            throw FontFormatException(Locals.FontFileError.DECODED_SIZE_LIMIT)
        }
        return SfntLayout(offsets, finalSize)
    }

    private fun calculateSfntSize(lengths: List<Long>): Long = calculateLayout(lengths).finalSize

    private fun searchParameters(numTables: Int): SearchParameters {
        val maxPower = Integer.highestOneBit(numTables)
        val entrySelector = Integer.numberOfTrailingZeros(maxPower)
        val searchRange = maxPower * 16
        return SearchParameters(searchRange, entrySelector, numTables * 16 - searchRange)
    }

    private fun readUInt32(input: RandomAccessFile, offset: Long): Long {
        ensureRange(input, offset, 4L)
        input.seek(offset)
        return input.readInt().toLong() and 0xFFFFFFFFL
    }

    private fun readUInt16(input: RandomAccessFile, offset: Long): Int {
        ensureRange(input, offset, 2L)
        input.seek(offset)
        return input.readUnsignedShort()
    }

    private fun readBytes(input: RandomAccessFile, offset: Long, length: Int): ByteArray {
        if (length < 0) throw FontFormatException(Locals.FontFileError.FONT_DATA_LENGTH_INVALID)
        ensureRange(input, offset, length.toLong())
        val bytes = ByteArray(length)
        input.seek(offset)
        input.readFully(bytes)
        return bytes
    }

    private fun ensureRange(input: RandomAccessFile, offset: Long, length: Long) {
        if (offset < 0L || length < 0L || offset > input.length() || length > input.length() - offset) {
            throw FontFormatException(Locals.FontFileError.FONT_FILE_BOUNDS)
        }
    }

    private fun formatFromSfntVersion(value: Long): SfntFormat? =
        when (value) {
            SFNT_TRUE_TYPE, SFNT_APPLE_TRUE -> SfntFormat.TTF
            SFNT_CFF -> SfntFormat.OTF
            else -> null
        }

    private fun align4(value: Long): Long = (value + ALIGNMENT - 1L) and (ALIGNMENT - 1L).inv()

    private fun uint16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun fixedToFloat(bytes: ByteArray, offset: Int): Float =
        ByteBuffer.wrap(bytes, offset, 4).int.toFloat() / 65536f

    private fun isWeightTag(bytes: ByteArray, offset: Int): Boolean =
        bytes[offset] == 'w'.code.toByte() &&
            bytes[offset + 1] == 'g'.code.toByte() &&
            bytes[offset + 2] == 'h'.code.toByte() &&
            bytes[offset + 3] == 't'.code.toByte()

    private data class CollectionHeader(val faceOffsets: List<Long>)

    private data class TableRecord(
        val tag: String,
        val checksum: Long,
        val offset: Long,
        val length: Long,
    )

    private data class FaceDirectory(
        val sfntVersion: Long,
        val format: SfntFormat,
        val tables: List<TableRecord>,
    )

    private data class OutputTable(
        val tag: String,
        val checksum: Long,
        val length: Long,
        val data: TableData,
    )

    private sealed interface TableData {
        data class Raw(val offset: Long, val length: Long) : TableData

        data class Woff(val offset: Long, val compressedLength: Long) : TableData
    }

    private data class SfntLayout(val offsets: List<Long>, val finalSize: Long)

    private data class SearchParameters(
        val searchRange: Int,
        val entrySelector: Int,
        val rangeShift: Int,
    )
}
