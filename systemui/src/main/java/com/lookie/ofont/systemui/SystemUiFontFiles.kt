package com.lookie.ofont.systemui

import android.os.Process
import com.lookie.ofont.contract.FontBridge
import java.io.File

internal object SystemUiFontFiles {
    private const val FONT_DIRECTORY = "/data/format_unclear/font"
    private const val MEDIUM_FONT_FILE_NAME = "ColorOS-Medium.ttf"

    fun customizedRegular(): File = resolve(FontBridge.CUSTOM_FONT_FILE_NAME)

    fun colorOsMedium(): File = resolve(MEDIUM_FONT_FILE_NAME)

    private fun resolve(fileName: String): File {
        val userId = Process.myUserHandle().hashCode()
        val directory =
            if (userId > 0) {
                File("$FONT_DIRECTORY/$userId")
            } else {
                File(FONT_DIRECTORY)
            }
        return File(directory, fileName)
    }
}
