package com.lookie.ofont.contract

object FontFormatDetector {
    const val MIN_FONT_BYTES = 16L
    const val MAX_IMPORT_BYTES = 128L * 1024L * 1024L
    const val MAX_FONT_BYTES = 128L * 1024L * 1024L

    fun detect(header: ByteArray, fileSize: Long): FontFormat? {
        if (fileSize < MIN_FONT_BYTES || fileSize > MAX_FONT_BYTES || header.size < 4) {
            return null
        }
        return when {
            header.matches(0x00, 0x01, 0x00, 0x00) ||
                header.matches('t'.code, 'r'.code, 'u'.code, 'e'.code) -> FontFormat.TTF

            header.matches('O'.code, 'T'.code, 'T'.code, 'O'.code) -> FontFormat.OTF
            header.matches('t'.code, 't'.code, 'c'.code, 'f'.code) -> FontFormat.COLLECTION
            header.matches('w'.code, 'O'.code, 'F'.code, 'F'.code) -> FontFormat.WOFF
            header.matches('w'.code, 'O'.code, 'F'.code, '2'.code) -> FontFormat.WOFF2
            else -> null
        }
    }

    private fun ByteArray.matches(a: Int, b: Int, c: Int, d: Int): Boolean =
        this[0].toInt() and 0xFF == a &&
            this[1].toInt() and 0xFF == b &&
            this[2].toInt() and 0xFF == c &&
            this[3].toInt() and 0xFF == d
}
