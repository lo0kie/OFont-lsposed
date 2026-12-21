package com.lookie.ofont.systemui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings
import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.contract.FontOperationCode
import com.lookie.ofont.contract.Locals
import com.lookie.ofont.log.OFontLog
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Field
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Random
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal object SystemUiFontOperationHandler {
    private const val RECENT_REQUEST_ID_LIMIT = 32
    private const val CURRENT_TYPEFACE_NAME_WRITE_ATTEMPTS = 2

    private val executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "OFontBridge").apply { isDaemon = true }
        }
    private val dispatcherExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "OFontBridgeDispatch").apply { isDaemon = true }
        }
    private val prewarmExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "OFontPrewarm").apply { isDaemon = true }
        }
    private val busy = AtomicBoolean(false)
    private val recentRequestIds = LinkedHashSet<Long>()
    private val statusWriteLock = Any()

    @Volatile
    private var activeRequestId = 0L

    @Volatile
    private var latestPublishedStatusRequestId = 0L

    fun submit(context: Context, action: String, requestId: Long, token: String) {
        try {
            dispatcherExecutor.execute {
                validateAndSubmit(context, action, requestId, token)
            }
        } catch (throwable: Throwable) {
            OFontLog.e("提交字体操作失败：requestId=$requestId", throwable)
        }
    }

    private fun validateAndSubmit(
        context: Context,
        action: String,
        requestId: Long,
        token: String,
    ) {
        val bridgeConfig = readConfig(context)
        if (bridgeConfig == null) {
            OFontLog.w("无法读取模块字体配置：requestId=$requestId")
            return
        }
        if (token.isEmpty() || token != bridgeConfig.token) {
            OFontLog.w("忽略未授权的字体切换广播：requestId=$requestId")
            return
        }
        if (requestId != 0L && requestId in recentRequestIds) {
            OFontLog.d("忽略重复请求：requestId=$requestId")
            return
        }
        if (!busy.compareAndSet(false, true)) {
            OFontLog.w("已有字体操作正在执行，拒绝请求：action=$action, requestId=$requestId")
            writeStatus(
                context,
                requestId,
                FontOperationCode.BUSY,
                Locals.SystemUiError.OPERATION_IN_PROGRESS,
            )
            return
        }
        if (requestId != 0L) {
            activeRequestId = requestId
            rememberRequestId(requestId)
        }
        try {
            executor.execute {
                executeOperation(context, action, bridgeConfig, requestId)
            }
        } catch (throwable: Throwable) {
            if (requestId != 0L && activeRequestId == requestId) {
                activeRequestId = 0L
            }
            busy.set(false)
            OFontLog.e("提交字体操作失败：requestId=$requestId", throwable)
            writeStatus(
                context,
                requestId,
                FontOperationCode.INTERNAL_ERROR,
                Locals.SystemUiError.INTERNAL_ERROR,
            )
        }
    }

    private fun executeOperation(
        context: Context,
        action: String,
        bridgeConfig: FontBridgeConfig,
        requestId: Long,
    ) {
        OFontLog.d("收到字体操作：action=$action, requestId=$requestId")
        try {
            when (action) {
                FontBridge.ACTION_APPLY_FONT ->
                    applyFont(context, bridgeConfig, requestId)

                FontBridge.ACTION_RESTORE_DEFAULT ->
                    restoreDefaultFont(context, requestId)

                else -> {
                    OFontLog.w(
                        "忽略未知字体操作：action=$action, requestId=$requestId",
                    )
                    writeStatus(
                        context,
                        requestId,
                        FontOperationCode.UNKNOWN_OPERATION,
                        Locals.SystemUiError.UNKNOWN_OPERATION,
                    )
                }
            }
        } catch (throwable: Throwable) {
            OFontLog.e("字体操作处理失败：requestId=$requestId", throwable)
            writeStatus(
                context,
                requestId,
                throwable.toErrorCode(),
                throwable.userMessage(),
            )
        } finally {
            if (requestId != 0L && activeRequestId == requestId) {
                activeRequestId = 0L
            }
            busy.set(false)
            OFontLog.d("字体操作处理结束：requestId=$requestId")
        }
    }

    private fun rememberRequestId(requestId: Long) {
        recentRequestIds.add(requestId)
        while (recentRequestIds.size > RECENT_REQUEST_ID_LIMIT) {
            recentRequestIds.remove(recentRequestIds.first())
        }
    }

    @SuppressLint("SetWorldReadable")
    private fun applyFont(
        context: Context,
        bridgeConfig: FontBridgeConfig,
        requestId: Long,
    ) {
        if (!bridgeConfig.enabled) {
            OFontLog.w("字体接管已关闭，拒绝应用：requestId=$requestId")
            writeStatus(
                context,
                requestId,
                FontOperationCode.TAKEOVER_DISABLED,
                Locals.SystemUiError.TAKEOVER_DISABLED,
            )
            return
        }
        if (!bridgeConfig.hasFont) {
            OFontLog.w("尚未选择字体文件，拒绝应用：requestId=$requestId")
            writeStatus(
                context,
                requestId,
                FontOperationCode.NO_FONT_SELECTED,
                Locals.Ui.NO_FONT_SELECTED,
            )
            return
        }
        val target = SystemUiFontFiles.customizedRegular()
        OFontLog.d(
            "开始应用字体：requestId=$requestId, name=${bridgeConfig.fontName}, " +
                "target=${target.absolutePath}",
        )
        runCatching {
            val input =
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(FontBridge.FONT_FILE_URI))
                }.getOrElse {
                    throw SystemUiOperationException(
                        FontOperationCode.FONT_READ_FAILED,
                        Locals.SystemUiError.CANNOT_READ_FONT_FILE,
                        it,
                    )
                } ?: fail(
                    FontOperationCode.FONT_READ_FAILED,
                    Locals.SystemUiError.CANNOT_READ_FONT_FILE,
                )
            val directory =
                target.parentFile
                    ?: fail(
                        FontOperationCode.FONT_WRITE_FAILED,
                        Locals.SystemUiError.FONT_DIRECTORY_UNAVAILABLE,
                    )
            if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                fail(
                    FontOperationCode.FONT_WRITE_FAILED,
                    Locals.SystemUiError.CANNOT_CREATE_FONT_DIRECTORY,
                )
            }
            val temporary = File(directory, "${FontBridge.CUSTOM_FONT_FILE_NAME}.tmp")
            temporary.delete()
            try {
                input.use { source ->
                    FileOutputStream(temporary).use { destination ->
                        source.copyTo(destination)
                        destination.fd.sync()
                    }
                }
            } catch (throwable: Throwable) {
                throw SystemUiOperationException(
                    FontOperationCode.FONT_WRITE_FAILED,
                    Locals.SystemUiError.CANNOT_WRITE_SYSTEM_FONT_DIRECTORY,
                    throwable,
                )
            }
            OFontLog.d("字体临时文件写入完成：requestId=$requestId, ${temporary.length()} bytes")
            if (temporary.length() <= 0L) {
                fail(FontOperationCode.FONT_WRITE_FAILED, Locals.SystemUiError.EMPTY_FONT_FILE)
            }
            temporary.setReadable(true, false)
            replaceFontFile(temporary, target)
            OFontLog.d("字体文件已替换：requestId=$requestId, ${target.absolutePath}")
            if (!target.isFile || target.length() <= 0L) {
                fail(FontOperationCode.FONT_WRITE_FAILED, Locals.SystemUiError.FONT_NOT_WRITTEN)
            }
            SystemUiTypefaceHooksManager.invalidate()
            refreshGlobalConfiguration()
            if (!writeCurrentTypefaceName(context, bridgeConfig.fontName)) {
                OFontLog.w(
                    "系统字体已应用，但当前字体名称回写失败：requestId=$requestId, " +
                        "name=${bridgeConfig.fontName}",
                )
            }
            writeStatus(
                context,
                requestId,
                FontOperationCode.OK,
                Locals.format(Locals.Message.APPLIED_FONT, "name" to bridgeConfig.fontName),
            )
            schedulePrewarm()
            OFontLog.i(
                "系统字体已应用：requestId=$requestId, name=${bridgeConfig.fontName}, " +
                    "path=${target.absolutePath}",
            )
        }.onFailure {
            OFontLog.e("应用系统字体失败：requestId=$requestId", it)
            writeStatus(context, requestId, it.toErrorCode(), it.userMessage())
        }
    }

    private fun restoreDefaultFont(context: Context, requestId: Long) {
        OFontLog.d("开始恢复系统默认字体：requestId=$requestId")
        runCatching {
            val regularDeleted = deleteExistingFontFile(SystemUiFontFiles.customizedRegular())
            val mediumDeleted = deleteExistingFontFile(SystemUiFontFiles.colorOsMedium())
            OFontLog.d(
                "字体文件删除结果：requestId=$requestId, regular=$regularDeleted, " +
                    "medium=$mediumDeleted",
            )
            SystemUiTypefaceHooksManager.invalidate()
            refreshGlobalConfiguration()
            val updated =
                runCatching {
                    Settings.System.putString(
                        context.contentResolver,
                        FontBridge.CURRENT_TYPEFACE_SETTING,
                        FontBridge.DEFAULT_FONT_PACKAGE,
                    )
                }.getOrElse {
                    throw SystemUiOperationException(
                        FontOperationCode.SYSTEM_CONFIG_FAILED,
                        Locals.SystemUiError.SYSTEM_REJECTED_CONFIG_UPDATE,
                        it,
                    )
                }
            val currentTypeface =
                runCatching {
                    Settings.System.getString(
                        context.contentResolver,
                        FontBridge.CURRENT_TYPEFACE_SETTING,
                    )
                }.getOrNull()
            if (!updated && currentTypeface != FontBridge.DEFAULT_FONT_PACKAGE) {
                fail(
                    FontOperationCode.SYSTEM_CONFIG_FAILED,
                    Locals.SystemUiError.SYSTEM_REJECTED_CONFIG_UPDATE,
                )
            }
            if (!writeCurrentTypefaceName(context, Locals.Message.SYSTEM_DEFAULT)) {
                OFontLog.w(
                    "系统默认字体已恢复，但当前字体名称回写失败：requestId=$requestId",
                )
            }
            writeStatus(
                context,
                requestId,
                FontOperationCode.OK,
                Locals.Message.RESTORED_SYSTEM_DEFAULT,
            )
            OFontLog.i("已恢复系统默认字体：requestId=$requestId")
        }.onFailure {
            OFontLog.e("恢复系统默认字体失败：requestId=$requestId", it)
            writeStatus(context, requestId, it.toErrorCode(), it.userMessage())
        }
    }

    private fun deleteExistingFontFile(file: File): Boolean {
        if (!file.exists()) return false
        val deleted =
            runCatching { file.delete() }.getOrElse {
                throw SystemUiOperationException(
                    FontOperationCode.FONT_WRITE_FAILED,
                    Locals.SystemUiError.CANNOT_DELETE_FONT,
                    it,
                )
            }
        if (deleted || !file.exists()) return true
        fail(
            FontOperationCode.FONT_WRITE_FAILED,
            Locals.SystemUiError.CANNOT_DELETE_FONT,
        )
    }

    private fun replaceFontFile(temporary: File, target: File) {
        try {
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (atomicFailure: Throwable) {
            OFontLog.w("原子替换系统字体失败，改为普通替换", atomicFailure)
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (throwable: Throwable) {
                temporary.delete()
                throw SystemUiOperationException(
                    FontOperationCode.FONT_WRITE_FAILED,
                    Locals.SystemUiError.CANNOT_REPLACE_FONT,
                    throwable,
                )
            }
        }
    }

    private fun schedulePrewarm() {
        try {
            prewarmExecutor.execute {
                runCatching {
                    SystemUiTypefaceHooksManager.prewarm()
                }.onFailure {
                    OFontLog.w("预构建字体失败", it)
                }
            }
        } catch (throwable: Throwable) {
            OFontLog.w("提交字体预构建任务失败", throwable)
        }
    }

    private fun refreshGlobalConfiguration() {
        val configuration = currentGlobalConfiguration()
        val oldFlipFont = getFlipFont(configuration)
        OFontLog.d("读取全局字体配置：oldFlipFont=$oldFlipFont")
        var nextFlipFont: Int
        do {
            nextFlipFont = Random().nextInt(10001)
        } while (nextFlipFont == oldFlipFont)
        setFlipFont(configuration, nextFlipFont)
        OFontLog.d("修改全局字体配置：mFlipFont=$oldFlipFont -> $nextFlipFont")

        val updated =
            runCatching { updateWithActivityManager(configuration) }.getOrElse {
                OFontLog.w("IActivityManager 刷新失败，改用 OplusActivityManager", it)
                false
            } ||
                runCatching { updateWithOplusActivityManager(configuration) }.getOrElse {
                    OFontLog.e("OplusActivityManager 刷新失败", it)
                    false
                }
        if (!updated) {
            fail(
                FontOperationCode.SYSTEM_CONFIG_FAILED,
                Locals.SystemUiError.SYSTEM_REJECTED_CONFIG_UPDATE,
            )
        }
        OFontLog.d("全局字体配置刷新完成")
    }

    private fun currentGlobalConfiguration(): Configuration {
        val service = activityManagerService()
        val configuration =
            runCatching {
                service.javaClass.getMethod("getConfiguration").invoke(service) as? Configuration
            }.onFailure {
                OFontLog.w("读取全局字体配置失败", it)
            }.getOrNull()
        return configuration
            ?: fail(
                FontOperationCode.SYSTEM_CONFIG_FAILED,
                Locals.SystemUiError.UNABLE_READ_SYSTEM_CONFIG,
            )
    }

    private fun updateWithOplusActivityManager(configuration: Configuration): Boolean {
        val managerClass = Class.forName("android.app.OplusActivityManager")
        val manager = managerClass.getDeclaredConstructor().newInstance()
        val method = managerClass.getMethod("updateConfiguration", Configuration::class.java)
        return method.invoke(manager, configuration) as? Boolean ?: false
    }

    private fun updateWithActivityManager(configuration: Configuration): Boolean {
        val service = activityManagerService()
        val method = service.javaClass.getMethod("updateConfiguration", Configuration::class.java)
        return method.invoke(service, configuration) as? Boolean ?: false
    }

    private fun activityManagerService(): Any {
        val serviceManager = Class.forName("android.os.ServiceManager")
        val binder =
            runCatching {
                serviceManager
                    .getMethod("getService", String::class.java)
                    .invoke(null, "activity")
            }.getOrNull()
                ?: fail(
                    FontOperationCode.SYSTEM_CONFIG_FAILED,
                    Locals.SystemUiError.ACTIVITY_MANAGER_UNAVAILABLE,
                )
        val stub = Class.forName("android.app.IActivityManager\$Stub")
        return runCatching {
            stub
                .getMethod("asInterface", Class.forName("android.os.IBinder"))
                .invoke(null, binder)
        }.getOrNull()
            ?: fail(
                FontOperationCode.SYSTEM_CONFIG_FAILED,
                Locals.SystemUiError.UNABLE_CONNECT_ACTIVITY_MANAGER,
            )
    }

    private fun getFlipFont(configuration: Configuration): Int? {
        val extra = extraConfiguration(configuration) ?: return null
        return findField(extra.javaClass, "mFlipFont")?.getInt(extra)
    }

    private fun setFlipFont(configuration: Configuration, value: Int) {
        val extra =
            extraConfiguration(configuration)
                ?: fail(
                    FontOperationCode.SYSTEM_CONFIG_FAILED,
                    Locals.SystemUiError.MISSING_FONT_CONFIG_FIELD,
                )
        val field =
            findField(extra.javaClass, "mFlipFont")
                ?: fail(
                    FontOperationCode.SYSTEM_CONFIG_FAILED,
                    Locals.SystemUiError.MISSING_FLIP_FONT_FIELD,
                )
        field.setInt(extra, value)
    }

    private fun extraConfiguration(configuration: Configuration): Any? {
        var type: Class<*>? = configuration.javaClass
        while (type != null && type != Any::class.java) {
            val method = runCatching { type.getDeclaredMethod("getOplusExtraConfiguration") }.getOrNull()
            if (method != null) {
                method.isAccessible = true
                val extra =
                    runCatching { method.invoke(configuration) }.onFailure {
                        OFontLog.w("读取 Oplus 额外配置失败", it)
                    }.getOrNull()
                if (extra != null) return extra
            }
            type = type.superclass
        }
        return runCatching {
            findField(configuration.javaClass, "mOplusExtraConfiguration")?.get(configuration)
        }.onFailure {
            OFontLog.w("读取 Oplus 额外配置字段失败", it)
        }.getOrNull()
    }

    private fun findField(type: Class<*>, name: String): Field? {
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                return field
            }
            current = current.superclass
        }
        return null
    }

    private fun readConfig(context: Context): FontBridgeConfig? =
        runCatching {
            val cursor =
                context.contentResolver.query(
                    Uri.parse(FontBridge.CONFIG_URI),
                    arrayOf(
                        FontBridge.COLUMN_ENABLED,
                        FontBridge.COLUMN_FONT_NAME,
                        FontBridge.COLUMN_HAS_FONT,
                        FontBridge.COLUMN_TOKEN,
                    ),
                    null,
                    null,
                    null,
                ) ?: return null
            cursor.use {
                if (!it.moveToFirst()) return null
                FontBridgeConfig(
                    enabled =
                        it.getInt(it.getColumnIndexOrThrow(FontBridge.COLUMN_ENABLED)) != 0,
                    fontName =
                        it.getString(it.getColumnIndexOrThrow(FontBridge.COLUMN_FONT_NAME))
                            ?: Locals.Message.CUSTOM_FONT,
                    hasFont =
                        it.getInt(it.getColumnIndexOrThrow(FontBridge.COLUMN_HAS_FONT)) != 0,
                    token =
                        it.getString(it.getColumnIndexOrThrow(FontBridge.COLUMN_TOKEN)).orEmpty(),
                )
            }
        }.onFailure {
            OFontLog.w("查询模块字体配置失败", it)
        }.getOrNull()

    private fun writeCurrentTypefaceName(context: Context, fontName: String): Boolean =
        (0 until CURRENT_TYPEFACE_NAME_WRITE_ATTEMPTS).any {
            runCatching {
                Settings.System.putString(
                    context.contentResolver,
                    FontBridge.CURRENT_TYPEFACE_NAME_SETTING,
                    fontName,
                ) == true
            }.getOrElse {
                OFontLog.w("写入当前字体名称失败", it)
                false
            }
        }

    private fun writeStatus(
        context: Context,
        requestId: Long,
        code: FontOperationCode,
        message: String,
    ) {
        val state =
            if (code == FontOperationCode.OK) {
                FontBridge.FONT_OPERATION_STATE_OK
            } else {
                FontBridge.FONT_OPERATION_STATE_ERROR
            }
        synchronized(statusWriteLock) {
            if (
                requestId != 0L &&
                    requestId < latestPublishedStatusRequestId
            ) {
                OFontLog.d(
                    "忽略过期字体状态回执：requestId=$requestId, " +
                        "latest=$latestPublishedStatusRequestId",
                )
                return
            }
            runCatching {
                val resolver = context.contentResolver
                val failedKeys = ArrayList<String>()
                val fields =
                    listOf(
                        FontBridge.FONT_OPERATION_STATE_SETTING to state,
                        FontBridge.FONT_OPERATION_CODE_SETTING to code.value,
                        FontBridge.FONT_OPERATION_REQUEST_SETTING to requestId.toString(),
                        FontBridge.FONT_OPERATION_MESSAGE_SETTING to message,
                    )
                fields.forEach { (key, value) ->
                    if (!Settings.System.putString(resolver, key, value)) {
                        failedKeys += key
                    }
                }
                check(failedKeys.isEmpty()) {
                    "Settings 写入失败：${failedKeys.joinToString()}"
                }
                check(
                    Settings.System.putString(
                        resolver,
                        FontBridge.FONT_OPERATION_TIME_SETTING,
                        System.currentTimeMillis().toString(),
                    ),
                ) {
                    "Settings 写入失败：${FontBridge.FONT_OPERATION_TIME_SETTING}"
                }
                if (requestId != 0L) {
                    latestPublishedStatusRequestId = requestId
                }
            }.onSuccess {
                OFontLog.d(
                    "写入字体状态：requestId=$requestId, code=${code.value}, state=$state, " +
                        "message=$message",
                )
            }.onFailure {
                OFontLog.e(
                    "写入字体状态失败：requestId=$requestId, code=${code.value}, state=$state",
                    it,
                )
            }
        }
    }
}

private data class FontBridgeConfig(
    val enabled: Boolean,
    val fontName: String,
    val hasFont: Boolean,
    val token: String,
)

private fun fail(code: FontOperationCode, message: String): Nothing =
    throw SystemUiOperationException(code, message)

private class SystemUiOperationException(
    val code: FontOperationCode,
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

private fun Throwable.toErrorCode(): FontOperationCode =
    (this as? SystemUiOperationException)?.code ?: FontOperationCode.INTERNAL_ERROR

private fun Throwable.userMessage(): String =
    if (this is SystemUiOperationException) {
        message?.takeIf { it.isNotBlank() } ?: Locals.SystemUiError.INTERNAL_ERROR
    } else {
        Locals.SystemUiError.INTERNAL_ERROR
    }
