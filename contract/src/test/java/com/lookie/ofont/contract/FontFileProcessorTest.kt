package com.lookie.ofont.contract

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontFileProcessorTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun inspectsAndExtractsTtcFaces() {
        val ttc = temporaryFolder.newFile("sample.ttc")
        ttc.writeBytes(
            buildCollection(
                TestFace(0x00010000, "Alpha", "Regular"),
                TestFace(0x4F54544F, "Beta", "Bold"),
            ),
        )

        val info = FontFileProcessor.inspect(ttc) as FontFileInfo.Collection
        assertEquals(2, info.faces.size)
        assertEquals("Alpha", info.faces[0].familyName)
        assertEquals("Regular", info.faces[0].styleName)
        assertEquals(SfntFormat.TTF, info.faces[0].format)
        assertEquals("Beta", info.faces[1].familyName)
        assertEquals("Bold", info.faces[1].styleName)
        assertEquals(SfntFormat.OTF, info.faces[1].format)

        val extracted = temporaryFolder.newFile("extracted.otf")
        assertEquals(SfntFormat.OTF, FontFileProcessor.extractFace(ttc, 1, extracted))
        val single = FontFileProcessor.inspect(extracted) as FontFileInfo.Single
        assertEquals("Beta", single.face.familyName)
        assertEquals("Bold", single.face.styleName)
        assertEquals(SfntFormat.OTF, single.face.format)
        assertEquals("OTTO", extracted.readBytes().copyOfRange(0, 4).toString(StandardCharsets.US_ASCII))
    }

    @Test
    fun decodesCompressedAndRawWoffTables() {
        val tables = listOf(TestTable("head", headTable()), TestTable("name", nameTable("Alpha", "Regular")))
        val woff = temporaryFolder.newFile("sample.woff")
        woff.writeBytes(buildWoff(0x00010000, tables))

        val decoded = temporaryFolder.newFile("decoded.ttf")
        assertEquals(SfntFormat.TTF, FontFileProcessor.decodeWoff(woff, decoded))
        val single = FontFileProcessor.inspect(decoded) as FontFileInfo.Single
        assertEquals("Alpha", single.face.familyName)
        assertEquals("Regular", single.face.styleName)
        assertEquals(SfntFormat.TTF, single.face.format)
        assertTrue(decoded.length() > 12L)
    }

    @Test
    fun readsVariableFontWeightAxis() {
        val font = temporaryFolder.newFile("variable.ttf")
        font.writeBytes(
            buildSfnt(
                0x00010000,
                listOf(
                    TestTable("head", headTable()),
                    TestTable("name", nameTable("Variable", "Regular")),
                    TestTable(
                        "fvar",
                        fvarTable(
                            TestAxis("wght", 150f, 330f, 700f),
                            TestAxis("wdth", 75f, 100f, 125f),
                        ),
                    ),
                ),
            ),
        )

        val axis = requireNotNull(FontFileProcessor.weightAxis(font))
        assertEquals(150f, axis.minimum)
        assertEquals(330f, axis.defaultValue)
        assertEquals(700f, axis.maximum)
        assertEquals(330, axis.resolve(400))
        assertEquals(500, axis.resolve(500))
        assertEquals(150, axis.clamp(100))
        assertEquals(500, axis.clamp(500))
        assertEquals(700, axis.clamp(900))
    }

    @Test
    fun rejectsTruncatedFontFile() {
        val font = temporaryFolder.newFile("truncated.ttf")
        font.writeBytes(ByteArray(11))

        assertFontFormatError(Locals.FontFileError.FILE_INCOMPLETE) {
            FontFileProcessor.inspect(font)
        }
    }

    @Test
    fun rejectsTruncatedSfntTableDirectory() {
        val font =
            temporaryFolder.newFile("incomplete-directory.ttf").apply {
                writeBytes(
                    ByteArray(12).apply {
                        putU32(0, 0x00010000)
                        putU16(4, 1)
                    },
                )
            }

        assertFontFormatError(Locals.FontFileError.FONT_DIRECTORY_INCOMPLETE) {
            FontFileProcessor.inspect(font)
        }
    }

    @Test
    fun rejectsSfntTableOffsetOutsideFile() {
        val data =
            buildSfnt(
                0x00010000,
                listOf(TestTable("head", headTable())),
            )
        data.putU32(12 + 8, data.size)
        val font = temporaryFolder.newFile("table-outside.ttf")
        font.writeBytes(data)

        assertFontFormatError(
            Locals.format(Locals.FontFileError.TABLE_BOUNDS, "tag" to "head"),
        ) {
            FontFileProcessor.inspect(font)
        }
    }

    @Test
    fun rejectsCorruptWoffCompressedTable() {
        val woff =
            buildWoff(
                0x00010000,
                listOf(
                    TestTable("head", headTable()),
                    TestTable("name", ByteArray(4096) { index -> (index % 7).toByte() }),
                ),
            )
        val nameEntryOffset = 44 + 20
        val tableOffset = woff.readU32(nameEntryOffset + 4)
        val compressedLength = woff.readU32(nameEntryOffset + 8)
        val originalLength = woff.readU32(nameEntryOffset + 12)
        assertTrue(compressedLength < originalLength)
        assertTrue(compressedLength >= 2)
        woff[tableOffset] = 0xFF.toByte()
        woff[tableOffset + 1] = 0xFF.toByte()
        val source = temporaryFolder.newFile("corrupt.woff")
        source.writeBytes(woff)
        val decoded = temporaryFolder.newFile("corrupt-decoded.ttf")

        assertFontFormatError(Locals.FontFileError.WOFF_DECOMPRESS_FAILED) {
            FontFileProcessor.decodeWoff(source, decoded)
        }
    }

    @Test
    fun rejectsSfntTableCountAboveLimit() {
        val font =
            temporaryFolder.newFile("too-many-tables.ttf").apply {
                writeBytes(
                    ByteArray(12).apply {
                        putU32(0, 0x00010000)
                        putU16(4, 1025)
                    },
                )
            }

        assertFontFormatError(Locals.FontFileError.FONT_TABLE_COUNT_INVALID) {
            FontFileProcessor.inspect(font)
        }
    }

    @Test
    fun rejectsWoffTableCountAboveLimit() {
        val woff =
            ByteArray(44).apply {
                putU32(0, 0x774F4646)
                putU32(4, 0x00010000)
                putU32(8, size)
                putU16(12, 1025)
            }
        val source = temporaryFolder.newFile("too-many-tables.woff")
        source.writeBytes(woff)
        val decoded = temporaryFolder.newFile("too-many-tables-decoded.ttf")

        assertFontFormatError(Locals.FontFileError.WOFF_TABLE_COUNT_INVALID) {
            FontFileProcessor.decodeWoff(source, decoded)
        }
    }

    private data class TestTable(val tag: String, val data: ByteArray)

    private data class TestAxis(
        val tag: String,
        val minimum: Float,
        val defaultValue: Float,
        val maximum: Float,
    )

    private data class TestFace(
        val sfntVersion: Int,
        val family: String,
        val style: String,
    )

    private fun headTable(): ByteArray =
        ByteArray(54).apply {
            putU32(0, 0x00010000)
            putU32(8, 0)
            putU32(12, 0x5F0F3CF5)
        }

    private fun nameTable(family: String, style: String): ByteArray {
        val strings = ByteArrayOutputStream()
        val records = ByteArrayOutputStream()
        val entries =
            listOf(
                1 to family,
                2 to style,
            )
        for ((nameId, value) in entries) {
            val encoded = value.toByteArray(StandardCharsets.UTF_16BE)
            val offset = strings.size()
            strings.write(encoded)
            records.write(byteArrayOf(0x00, 0x03, 0x00, 0x01, 0x04, 0x09))
            records.write(byteArrayOf(0x00, nameId.toByte(), 0x00, encoded.size.toByte()))
            records.write(byteArrayOf((offset ushr 8).toByte(), offset.toByte()))
        }
        return byteArrayOf(0x00, 0x00, 0x00, entries.size.toByte()) +
            byteArrayOf(0x00, (6 + 12 * entries.size).toByte()) +
            records.toByteArray() +
            strings.toByteArray()
    }

    private fun fvarTable(vararg axes: TestAxis): ByteArray {
        val output = ByteArray(16 + axes.size * 20)
        output.putU16(0, 1)
        output.putU16(2, 0)
        output.putU16(4, 16)
        output.putU16(8, axes.size)
        output.putU16(10, 20)
        for ((index, axis) in axes.withIndex()) {
            val offset = 16 + index * 20
            axis.tag.toByteArray(StandardCharsets.US_ASCII).copyInto(output, offset)
            output.putFixed(offset + 4, axis.minimum)
            output.putFixed(offset + 8, axis.defaultValue)
            output.putFixed(offset + 12, axis.maximum)
        }
        return output
    }

    private fun buildCollection(vararg faces: TestFace): ByteArray {
        val head = TestTable("head", headTable())
        val faceTables =
            faces.map { face ->
                listOf(head, TestTable("name", nameTable(face.family, face.style)))
            }
        val directorySize = 12 + 16 * 2
        val headerSize = 12 + 4 * faces.size
        val directoriesEnd = headerSize + directorySize * faces.size
        var cursor = align4(directoriesEnd)
        val headOffset = cursor
        cursor = align4(cursor + head.data.size)
        val nameOffsets = ArrayList<Int>()
        for (tables in faceTables) {
            nameOffsets += cursor
            cursor = align4(cursor + tables[1].data.size)
        }
        val output = ByteArray(cursor)
        output.putU32(0, 0x74746366)
        output.putU32(4, 0x00010000)
        output.putU32(8, faces.size)
        for (index in faces.indices) {
            output.putU32(12 + index * 4, headerSize + index * directorySize)
        }
        head.data.copyInto(output, headOffset)
        for (index in faces.indices) {
            val name = faceTables[index][1]
            name.data.copyInto(output, nameOffsets[index])
            val directoryOffset = headerSize + index * directorySize
            output.putU32(directoryOffset, faces[index].sfntVersion)
            output.putU16(directoryOffset + 4, 2)
            output.putU16(directoryOffset + 6, 32)
            output.putU16(directoryOffset + 8, 1)
            output.putU16(directoryOffset + 10, 0)
            writeTableRecord(output, directoryOffset + 12, head, headOffset)
            writeTableRecord(output, directoryOffset + 28, name, nameOffsets[index])
        }
        return output
    }

    private fun buildWoff(flavor: Int, tables: List<TestTable>): ByteArray {
        val sorted = tables.sortedBy { it.tag }
        val directorySize = 44 + 20 * sorted.size
        var cursor = directorySize
        val encodedTables =
            sorted.map { table ->
                val compressed =
                    if (table.tag == "name") deflate(table.data) else table.data
                val stored =
                    if (compressed.size < table.data.size) compressed else table.data
                val offset = align4(cursor)
                cursor = align4(offset + stored.size)
                EncodedWoffTable(table, offset, stored)
            }
        val output = ByteArray(cursor)
        output.putU32(0, 0x774F4646)
        output.putU32(4, flavor)
        output.putU32(8, output.size)
        output.putU16(12, sorted.size)
        output.putU16(14, 0)
        output.putU32(16, buildSfnt(flavor, sorted).size)
        output.putU16(20, 1)
        output.putU16(22, 0)
        for (index in encodedTables.indices) {
            val encoded = encodedTables[index]
            val entry = 44 + index * 20
            encoded.table.tag.toByteArray(StandardCharsets.US_ASCII).copyInto(output, entry)
            output.putU32(entry + 4, encoded.offset)
            output.putU32(entry + 8, encoded.stored.size)
            output.putU32(entry + 12, encoded.table.data.size)
            output.putU32(entry + 16, tableChecksum(encoded.table.data).toInt())
            encoded.stored.copyInto(output, encoded.offset)
        }
        return output
    }

    private data class EncodedWoffTable(
        val table: TestTable,
        val offset: Int,
        val stored: ByteArray,
    )

    private fun buildSfnt(version: Int, tables: List<TestTable>): ByteArray {
        val sorted = tables.sortedBy { it.tag }
        var cursor = 12 + 16 * sorted.size
        val offsets = ArrayList<Int>()
        for (table in sorted) {
            val offset = align4(cursor)
            offsets += offset
            cursor = align4(offset + table.data.size)
        }
        val output = ByteArray(cursor)
        output.putU32(0, version)
        output.putU16(4, sorted.size)
        output.putU16(6, 32)
        output.putU16(8, 1)
        output.putU16(10, 0)
        for (index in sorted.indices) {
            val entry = 12 + index * 16
            val table = sorted[index]
            table.tag.toByteArray(StandardCharsets.US_ASCII).copyInto(output, entry)
            output.putU32(entry + 4, tableChecksum(table.data).toInt())
            output.putU32(entry + 8, offsets[index])
            output.putU32(entry + 12, table.data.size)
            table.data.copyInto(output, offsets[index])
        }
        return output
    }

    private fun writeTableRecord(
        output: ByteArray,
        offset: Int,
        table: TestTable,
        tableOffset: Int,
    ) {
        table.tag.toByteArray(StandardCharsets.US_ASCII).copyInto(output, offset)
        output.putU32(offset + 4, tableChecksum(table.data).toInt())
        output.putU32(offset + 8, tableOffset)
        output.putU32(offset + 12, table.data.size)
    }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater()
        val output = ByteArrayOutputStream()
        try {
            deflater.setInput(data)
            deflater.finish()
            val buffer = ByteArray(4096)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                output.write(buffer, 0, count)
            }
        } finally {
            deflater.end()
        }
        return output.toByteArray()
    }

    private fun tableChecksum(bytes: ByteArray): Long {
        var sum = 0L
        var offset = 0
        while (offset < bytes.size) {
            var word = 0L
            for (index in 0 until 4) {
                val value = if (offset + index < bytes.size) bytes[offset + index].toLong() and 0xFFL else 0L
                word = (word shl 8) or value
            }
            sum = (sum + word) and 0xFFFFFFFFL
            offset += 4
        }
        return sum
    }

    private fun align4(value: Int): Int = (value + 3) and 3.inv()

    private fun assertFontFormatError(expected: String, block: () -> Unit) {
        val error = assertThrows(FontFormatException::class.java, block)
        assertEquals(expected, error.message)
    }

    private fun ByteArray.readU32(offset: Int): Int =
        ((this[offset].toInt() and 0xFF) shl 24) or
            ((this[offset + 1].toInt() and 0xFF) shl 16) or
            ((this[offset + 2].toInt() and 0xFF) shl 8) or
            (this[offset + 3].toInt() and 0xFF)

    private fun ByteArray.putU16(offset: Int, value: Int) {
        this[offset] = (value ushr 8).toByte()
        this[offset + 1] = value.toByte()
    }

    private fun ByteArray.putU32(offset: Int, value: Int) {
        this[offset] = (value ushr 24).toByte()
        this[offset + 1] = (value ushr 16).toByte()
        this[offset + 2] = (value ushr 8).toByte()
        this[offset + 3] = value.toByte()
    }

    private fun ByteArray.putFixed(offset: Int, value: Float) {
        putU32(offset, (value * 65536f).toInt())
    }
}
