package com.lookie.ofont

import android.content.Context
import android.net.Uri
import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.contract.FontOperationCode
import com.lookie.ofont.contract.Locals
import com.lookie.ofont.log.OFontLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class FontSettingsController(private val context: Context) {
    private val repository = FontSelectionRepository(context)

    suspend fun importAndApply(uri: Uri): FontImportOutcome {
        OFontLog.i("开始导入字体文件")
        OFontLog.d("字体文件 URI：$uri")
        val staging =
            try {
                withContext(Dispatchers.IO) { repository.importFont(uri) }
            } catch (throwable: Throwable) {
                OFontLog.w("导入字体失败", throwable)
                return FontImportOutcome.ImportFailed(
                    Locals.format(
                        Locals.AppError.IMPORT_FAILED,
                        "detail" to (throwable.message ?: throwable.javaClass.simpleName),
                    ),
                )
            }
        return when (staging) {
            is FontImportStaging.Ready -> {
                OFontLog.d("字体导入完成：${staging.selection.fontName}")
                FontImportOutcome.Completed(applyFont())
            }

            is FontImportStaging.NeedsFaceSelection -> {
                OFontLog.i("字体包含 ${staging.collection.faces.size} 个字体面，等待选择")
                FontImportOutcome.NeedsFaceSelection(staging.collection)
            }
        }
    }

    suspend fun importSelectedFace(
        collection: StagedFontCollection,
        faceIndex: Int,
    ): FontActionResult {
        OFontLog.d("导入字体面：name=${collection.displayName}, index=$faceIndex")
        try {
            withContext(Dispatchers.IO) { repository.commitStagedFace(collection, faceIndex) }
        } catch (throwable: Throwable) {
            OFontLog.w("导入字体面失败", throwable)
            return FontActionResult.Failure(
                Locals.format(
                    Locals.AppError.IMPORT_FAILED,
                    "detail" to (throwable.message ?: throwable.javaClass.simpleName),
                ),
                FontOperationCode.IMPORT_FAILED,
            )
        }
        return applyFont()
    }

    suspend fun discardStagedImport() {
        OFontLog.d("丢弃待选择字体")
        withContext(Dispatchers.IO) { repository.discardStagedImport() }
    }

    suspend fun applyFont(): FontActionResult {
        withContext(Dispatchers.IO) { repository.setSelectionEnabled(true) }
        return trigger(FontBridge.ACTION_APPLY_FONT)
    }

    private suspend fun restoreDefaultFont(): FontActionResult =
        trigger(FontBridge.ACTION_RESTORE_DEFAULT)

    suspend fun reset(): FontActionResult {
        OFontLog.i("开始恢复系统默认字体")
        val result = restoreDefaultFont()
        if (result is FontActionResult.Success) {
            withContext(Dispatchers.IO) { repository.clearSelection() }
            OFontLog.d("已清除本地字体选择和状态")
        }
        return result
    }

    private suspend fun readOperationStatus(): FontOperationStatus? =
        withContext(Dispatchers.IO) { FontOperationStatusReader.read(context) }

    private suspend fun readOperationTimestampMillis(): Long =
        withContext(Dispatchers.IO) { FontOperationStatusReader.readTimestampMillis(context) }

    private suspend fun trigger(action: String): FontActionResult {
        val before = readOperationTimestampMillis()
        val requestId = System.nanoTime()
        val token = withContext(Dispatchers.IO) { repository.snapshot().token }
        OFontLog.i("发送系统界面请求：action=$action, requestId=$requestId")
        OFontLog.d("请求前状态时间：$before")
        runCatching {
            SystemUiFontRequestSender.sendRequest(context, action, requestId, token)
        }.onFailure {
            OFontLog.e("发送字体请求失败", it)
            return FontActionResult.Failure(
                Locals.format(
                    Locals.AppError.SEND_FONT_REQUEST_FAILED,
                    "detail" to (it.message ?: it.javaClass.simpleName),
                ),
                FontOperationCode.SEND_FAILED,
            )
        }
        repeat(24) {
            delay(250)
            if (readOperationTimestampMillis() > before) {
                val status = readOperationStatus() ?: return@repeat
                if (status.requestId != 0L && status.requestId != requestId) return@repeat
                val code =
                    status.code
                        ?: if (status.state == FontBridge.FONT_OPERATION_STATE_OK) {
                            FontOperationCode.OK
                        } else {
                            FontOperationCode.INTERNAL_ERROR
                        }
                return if (status.state == FontBridge.FONT_OPERATION_STATE_OK) {
                    OFontLog.i(
                        "系统界面已执行请求：requestId=$requestId, code=${code.value}, " +
                            "message=${status.message}",
                    )
                    FontActionResult.Success(
                        status.message.ifBlank { Locals.Message.APPLIED_TO_SYSTEM_FONT },
                    )
                } else {
                    OFontLog.w(
                        "系统界面返回失败：requestId=$requestId, code=${code.value}, " +
                            "message=${status.message}",
                    )
                    FontActionResult.Failure(
                        Locals.format(
                            Locals.AppError.FONT_BRIDGE_FAILED,
                            "detail" to status.message,
                        ),
                        code,
                    )
                }
            }
        }

        OFontLog.w("系统界面在 6 秒内未响应：action=$action, requestId=$requestId")
        return FontActionResult.Failure(
            Locals.Message.SYSTEM_UI_UNAVAILABLE,
            FontOperationCode.TIMEOUT,
        )
    }
}

