package com.lookie.ofont.systemui

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings
import android.util.Log
import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.contract.Locals
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Field
import java.util.Random
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal object SystemUiFontOperationHandler {
    private const val TAG = "OFont"

    private val executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "OFontBridge").apply { isDaemon = true }
        }
    private val busy = AtomicBoolean(false)

    @Volatile
    private var lastRequestId = 0L

    fun submit(context: Context, action: String, requestId: Long, token: String) {
        executor.execute {
            Log.d(TAG, "收到字体操作：action=$action, requestId=$requestId")
            if (!busy.compareAndSet(false, true)) {
                Log.w(TAG, "已有字体操作正在执行，忽略请求：action=$action")
                return@execute
            }
            try {
                val bridgeConfig = readConfig(context)
                if (bridgeConfig == null) {
                    Log.w(TAG, "无法读取模块字体配置")
                    writeStatus(
                        context,
                        FontBridge.FONT_OPERATION_STATE_ERROR,
                        Locals.SystemUiError.UNABLE_READ_CONFIG,
                    )
                    return@execute
                }
                if (token.isEmpty() || token != bridgeConfig.token) {
                    Log.w(TAG, "忽略未授权的字体切换广播")
                    return@execute
                }
                if (requestId != 0L && requestId == lastRequestId) {
                    Log.d(TAG, "忽略重复请求：requestId=$requestId")
                    return@execute
                }
                lastRequestId = requestId

                when (action) {
                    FontBridge.ACTION_APPLY_FONT -> applyFont(context, bridgeConfig)
                    FontBridge.ACTION_RESTORE_DEFAULT -> restoreDefaultFont(context)
                    else -> {
                        Log.w(TAG, "忽略未知字体操作：$action")
                        writeStatus(
                            context,
                            FontBridge.FONT_OPERATION_STATE_ERROR,
                            Locals.SystemUiError.UNKNOWN_OPERATION,
                        )
                    }
                }
            } finally {
                busy.set(false)
                Log.d(TAG, "字体操作处理结束：requestId=$requestId")
            }
        }
    }

    private fun applyFont(context: Context, bridgeConfig: FontBridgeConfig) {
        if (!bridgeConfig.enabled) {
            Log.w(TAG, "字体接管已关闭，拒绝应用")
            writeStatus(
                context,
                FontBridge.FONT_OPERATION_STATE_ERROR,
                Locals.SystemUiError.TAKEOVER_DISABLED,
            )
            return
        }
        if (!bridgeConfig.hasFont) {
            Log.w(TAG, "尚未选择字体文件，拒绝应用")
            writeStatus(
                context,
                FontBridge.FONT_OPERATION_STATE_ERROR,
                Locals.Ui.NO_FONT_SELECTED,
            )
            return
        }
        val target = SystemUiFontFiles.customizedRegular()
        Log.d(TAG, "开始应用字体：name=${bridgeConfig.fontName}, target=${target.absolutePath}")
        runCatching {
            val input =
                context.contentResolver.openInputStream(Uri.parse(FontBridge.FONT_FILE_URI))
                    ?: error(Locals.SystemUiError.CANNOT_READ_FONT_FILE)
            val directory =
                target.parentFile ?: error(Locals.SystemUiError.FONT_DIRECTORY_UNAVAILABLE)
            if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                error(Locals.SystemUiError.CANNOT_CREATE_FONT_DIRECTORY)
            }
            val temporary = File(directory, "${FontBridge.CUSTOM_FONT_FILE_NAME}.tmp")
            temporary.delete()
            input.use { source ->
                FileOutputStream(temporary).use { destination ->
                    source.copyTo(destination)
                    destination.fd.sync()
                }
            }
            Log.d(TAG, "字体临时文件写入完成：${temporary.length()} bytes")
            if (temporary.length() <= 0L) error(Locals.SystemUiError.EMPTY_FONT_FILE)
            temporary.setReadable(true, false)
            if (target.exists() && !target.delete()) {
                error(Locals.SystemUiError.CANNOT_REPLACE_FONT)
            }
            if (!temporary.renameTo(target)) {
                error(Locals.SystemUiError.CANNOT_WRITE_SYSTEM_FONT_DIRECTORY)
            }
            Log.d(TAG, "字体文件已替换：${target.absolutePath}")
            if (!target.isFile || target.length() <= 0L) {
                error(Locals.SystemUiError.FONT_NOT_WRITTEN)
            }
            SystemUiTypefaceHooksManager.invalidate()
            SystemUiTypefaceHooksManager.prewarm()
            refreshGlobalConfiguration()
            writeCurrentTypefaceName(context, bridgeConfig.fontName)
            writeStatus(
                context,
                FontBridge.FONT_OPERATION_STATE_OK,
                Locals.format(Locals.Message.APPLIED_FONT, "name" to bridgeConfig.fontName),
            )
            Log.i(TAG, "系统字体已应用：${bridgeConfig.fontName}，${target.absolutePath}")
        }.onFailure {
            Log.e(TAG, "应用系统字体失败", it)
            writeStatus(
                context,
                FontBridge.FONT_OPERATION_STATE_ERROR,
                it.message ?: it.javaClass.simpleName,
            )
        }
    }

    private fun restoreDefaultFont(context: Context) {
        Log.d(TAG, "开始恢复系统默认字体")
        runCatching {
            val regularDeleted = SystemUiFontFiles.customizedRegular().delete()
            val mediumDeleted = SystemUiFontFiles.colorOsMedium().delete()
            Log.d(TAG, "字体文件删除结果：regular=$regularDeleted, medium=$mediumDeleted")
            SystemUiTypefaceHooksManager.invalidate()
            refreshGlobalConfiguration()
            Settings.System.putString(
                context.contentResolver,
                FontBridge.CURRENT_TYPEFACE_SETTING,
                FontBridge.DEFAULT_FONT_PACKAGE,
            )
            writeCurrentTypefaceName(context, Locals.Message.SYSTEM_DEFAULT)
            writeStatus(
                context,
                FontBridge.FONT_OPERATION_STATE_OK,
                Locals.Message.RESTORED_SYSTEM_DEFAULT,
            )
            Log.i(TAG, "已恢复系统默认字体")
        }.onFailure {
            Log.e(TAG, "恢复系统默认字体失败", it)
            writeStatus(
                context,
                FontBridge.FONT_OPERATION_STATE_ERROR,
                it.message ?: it.javaClass.simpleName,
            )
        }
    }

    private fun refreshGlobalConfiguration() {
        val configuration = currentGlobalConfiguration()
        val oldFlipFont = getFlipFont(configuration)
        Log.d(TAG, "读取全局字体配置：oldFlipFont=$oldFlipFont")
        var nextFlipFont: Int
        do {
            nextFlipFont = Random().nextInt(10001)
        } while (nextFlipFont == oldFlipFont)
        setFlipFont(configuration, nextFlipFont)
        Log.d(TAG, "修改全局字体配置：mFlipFont=$oldFlipFont -> $nextFlipFont")

        val updated =
            runCatching { updateWithActivityManager(configuration) }.getOrElse {
                Log.w(TAG, "IActivityManager 刷新失败，改用 OplusActivityManager", it)
                false
            } ||
                runCatching { updateWithOplusActivityManager(configuration) }.getOrElse {
                    Log.e(TAG, "OplusActivityManager 刷新失败", it)
                    false
                }
        if (!updated) error(Locals.SystemUiError.SYSTEM_REJECTED_CONFIG_UPDATE)
        Log.d(TAG, "全局字体配置刷新完成")
    }

    private fun currentGlobalConfiguration(): Configuration {
        val service = activityManagerService()
        val method = service.javaClass.getMethod("getConfiguration")
        return method.invoke(service) as? Configuration
            ?: error(Locals.SystemUiError.UNABLE_READ_SYSTEM_CONFIG)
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
            serviceManager
                .getMethod("getService", String::class.java)
                .invoke(null, "activity")
                ?: error(Locals.SystemUiError.ACTIVITY_MANAGER_UNAVAILABLE)
        val stub = Class.forName("android.app.IActivityManager\$Stub")
        return stub
            .getMethod("asInterface", Class.forName("android.os.IBinder"))
            .invoke(null, binder)
            ?: error(Locals.SystemUiError.UNABLE_CONNECT_ACTIVITY_MANAGER)
    }

    private fun getFlipFont(configuration: Configuration): Int? {
        val extra = extraConfiguration(configuration) ?: return null
        return findField(extra.javaClass, "mFlipFont")?.getInt(extra)
    }

    private fun setFlipFont(configuration: Configuration, value: Int) {
        val extra =
            extraConfiguration(configuration)
                ?: error(Locals.SystemUiError.MISSING_FONT_CONFIG_FIELD)
        val field =
            findField(extra.javaClass, "mFlipFont")
                ?: error(Locals.SystemUiError.MISSING_FLIP_FONT_FIELD)
        field.setInt(extra, value)
    }

    private fun extraConfiguration(configuration: Configuration): Any? {
        var type: Class<*>? = configuration.javaClass
        while (type != null && type != Any::class.java) {
            val method = runCatching { type.getDeclaredMethod("getOplusExtraConfiguration") }.getOrNull()
            if (method != null) {
                method.isAccessible = true
                return method.invoke(configuration)
            }
            type = type.superclass
        }
        return findField(configuration.javaClass, "mOplusExtraConfiguration")
            ?.get(configuration)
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
            Log.w(TAG, "查询模块字体配置失败", it)
        }.getOrNull()

    private fun writeCurrentTypefaceName(context: Context, fontName: String) {
        runCatching {
            Settings.System.putString(
                context.contentResolver,
                FontBridge.CURRENT_TYPEFACE_NAME_SETTING,
                fontName,
            )
        }.onFailure {
            Log.w(TAG, "写入当前字体名称失败", it)
        }
    }

    private fun writeStatus(context: Context, state: String, message: String) {
        runCatching {
            val resolver = context.contentResolver
            Settings.System.putString(resolver, FontBridge.FONT_OPERATION_STATE_SETTING, state)
            Settings.System.putString(resolver, FontBridge.FONT_OPERATION_MESSAGE_SETTING, message)
            Settings.System.putString(
                resolver,
                FontBridge.FONT_OPERATION_TIME_SETTING,
                System.currentTimeMillis().toString(),
            )
        }.onSuccess {
            Log.d(TAG, "写入字体状态：state=$state, message=$message")
        }.onFailure {
            Log.e(TAG, "写入字体状态失败：state=$state", it)
        }
    }
}

private data class FontBridgeConfig(
    val enabled: Boolean,
    val fontName: String,
    val hasFont: Boolean,
    val token: String,
)
