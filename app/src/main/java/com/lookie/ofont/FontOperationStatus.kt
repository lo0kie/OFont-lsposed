package com.lookie.ofont

import android.content.Context
import android.provider.Settings
import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.contract.FontOperationCode
import com.lookie.ofont.log.OFontLog

data class FontOperationStatus(
    val state: String,
    val code: FontOperationCode?,
    val requestId: Long,
    val timestampMillis: Long,
    val message: String,
)

object FontOperationStatusReader {
    fun readTimestampMillis(context: Context): Long =
        runCatching {
            Settings.System.getString(
                context.contentResolver,
                FontBridge.FONT_OPERATION_TIME_SETTING,
            )?.toLongOrNull() ?: 0L
        }.onFailure {
            OFontLog.w("读取字体状态时间失败", it)
        }.getOrDefault(0L)

    fun read(context: Context): FontOperationStatus? =
        runCatching {
            val resolver = context.contentResolver
            repeat(READ_ATTEMPTS) {
                val timestampBefore =
                    Settings.System.getString(
                        resolver,
                        FontBridge.FONT_OPERATION_TIME_SETTING,
                    )?.toLongOrNull() ?: 0L
                val state =
                    Settings.System.getString(
                        resolver,
                        FontBridge.FONT_OPERATION_STATE_SETTING,
                    ) ?: return@repeat
                val code =
                    FontOperationCode.fromValue(
                        Settings.System.getString(
                            resolver,
                            FontBridge.FONT_OPERATION_CODE_SETTING,
                        ),
                    )
                val requestId =
                    Settings.System.getString(
                        resolver,
                        FontBridge.FONT_OPERATION_REQUEST_SETTING,
                    )?.toLongOrNull() ?: 0L
                val message =
                    Settings.System.getString(
                        resolver,
                        FontBridge.FONT_OPERATION_MESSAGE_SETTING,
                    ) ?: ""
                val timestampAfter =
                    Settings.System.getString(
                        resolver,
                        FontBridge.FONT_OPERATION_TIME_SETTING,
                    )?.toLongOrNull() ?: 0L
                if (timestampBefore == timestampAfter) {
                    return FontOperationStatus(
                        state,
                        code,
                        requestId,
                        timestampAfter,
                        message,
                    )
                }
            }
            null
        }.onFailure {
            OFontLog.w("读取字体状态失败", it)
        }.getOrNull()

    private const val READ_ATTEMPTS = 3
}

