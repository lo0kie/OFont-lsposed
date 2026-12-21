package com.lookie.ofont

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.contract.Locals
import com.lookie.ofont.contract.SfntFormat
import com.lookie.ofont.log.OFontLog
import java.io.FileNotFoundException

class FontBridgeProvider : ContentProvider() {
    private lateinit var repository: FontSelectionRepository

    override fun onCreate(): Boolean {
        OFontLog.i("字体配置 Provider 已启动")
        repository = FontSelectionRepository(requireNotNull(context))
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        enforceTrustedCaller()
        if (uri.lastPathSegment != FontBridge.CONFIG_PATH) {
            throw IllegalArgumentException(
                Locals.format(Locals.FontBridgeError.UNKNOWN_CONFIG_URI, "uri" to uri.toString()),
            )
        }
        val selectionSnapshot = repository.snapshot()
        val columns = projection?.map { it } ?: DEFAULT_COLUMNS
        OFontLog.d(
            "读取字体配置：columns=$columns, enabled=${selectionSnapshot.enabled}, " +
                "hasFont=${selectionSnapshot.hasFont}, name=${selectionSnapshot.fontName}",
        )
        val cursor = MatrixCursor(columns.toTypedArray())
        val row = ArrayList<Any?>(columns.size)
        for (column in columns) {
            row.add(
                when (column) {
                    FontBridge.COLUMN_ENABLED -> if (selectionSnapshot.enabled) 1 else 0
                    FontBridge.COLUMN_FONT_NAME -> selectionSnapshot.fontName ?: ""
                    FontBridge.COLUMN_MIME -> selectionSnapshot.mime ?: SfntFormat.TTF.mimeType
                    FontBridge.COLUMN_HAS_FONT -> if (selectionSnapshot.hasFont) 1 else 0
                    FontBridge.COLUMN_TOKEN -> selectionSnapshot.token
                    else -> null
                },
            )
        }
        cursor.addRow(row.toTypedArray())
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        enforceTrustedCaller()
        if (uri.lastPathSegment != FontBridge.FONT_FILE_PATH) {
            throw FileNotFoundException(
                Locals.format(Locals.FontBridgeError.UNKNOWN_FONT_URI, "uri" to uri.toString()),
            )
        }
        if (!repository.snapshot().hasFont) {
            throw FileNotFoundException(Locals.FontBridgeError.NO_FONT_SELECTED)
        }
        val file = repository.storedFontFile()
        OFontLog.d("打开字体文件：path=${file.absolutePath}, size=${file.length()}")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String {
        enforceTrustedCaller()
        if (
            uri.lastPathSegment != FontBridge.CONFIG_PATH &&
                uri.lastPathSegment != FontBridge.FONT_FILE_PATH
        ) {
            throw IllegalArgumentException(
                Locals.format(Locals.FontBridgeError.UNKNOWN_CONFIG_URI, "uri" to uri.toString()),
            )
        }
        return repository.snapshot().mime ?: SfntFormat.TTF.mimeType
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException(Locals.FontBridgeError.READ_ONLY)

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException(Locals.FontBridgeError.READ_ONLY)

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException(Locals.FontBridgeError.READ_ONLY)

    private fun enforceTrustedCaller() {
        val caller = Binder.getCallingUid()
        if (caller == Process.myUid()) {
            OFontLog.d("允许 Provider 内部访问")
            return
        }
        val expected =
            runCatching {
                requireNotNull(context)
                    .packageManager
                    .getPackageInfo(
                        FontBridge.SYSTEM_UI_PACKAGE,
                        PackageManager.PackageInfoFlags.of(0),
                    ).applicationInfo
                    ?.uid
            }.getOrNull()
        if (expected == null) {
            OFontLog.e("无法获取系统界面 UID")
            throw SecurityException(Locals.FontBridgeError.SYSTEM_UI_UNAVAILABLE)
        }
        if (caller != expected) {
            OFontLog.w("拒绝字体配置访问：callerUid=$caller")
            throw SecurityException(Locals.FontBridgeError.CALLER_NOT_SYSTEM_UI)
        }
        OFontLog.d("允许系统界面访问字体配置：callerUid=$caller")
    }

    companion object {
        private val DEFAULT_COLUMNS =
            listOf(
                FontBridge.COLUMN_ENABLED,
                FontBridge.COLUMN_FONT_NAME,
                FontBridge.COLUMN_MIME,
                FontBridge.COLUMN_HAS_FONT,
                FontBridge.COLUMN_TOKEN,
            )
    }
}

