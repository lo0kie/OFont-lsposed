package com.lookie.ofont

import android.content.Context
import android.provider.Settings
import android.util.Log
import com.lookie.ofont.contract.FontBridge

private const val TAG = "OFont"

data class FontOperationStatus(
    val state: String,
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
            Log.d(TAG, "读取字体状态时间失败", it)
        }.getOrDefault(0L)

    fun read(context: Context): FontOperationStatus? =
        runCatching {
            val resolver = context.contentResolver
            val timestamp =
                Settings.System.getString(resolver, FontBridge.FONT_OPERATION_TIME_SETTING)
                    ?.toLongOrNull() ?: 0L
            val state =
                Settings.System.getString(resolver, FontBridge.FONT_OPERATION_STATE_SETTING)
                    ?: return null
            val message =
                Settings.System.getString(resolver, FontBridge.FONT_OPERATION_MESSAGE_SETTING) ?: ""
            FontOperationStatus(state, timestamp, message)
        }.onFailure {
            Log.d(TAG, "读取字体状态失败", it)
        }.getOrNull()
}

