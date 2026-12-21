package com.lookie.ofont.systemui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.log.OFontLog

internal object SystemUiFontRequestReceiver {
    private const val MAX_INSTALL_ATTEMPTS = 3
    private const val INSTALL_RETRY_DELAY_MILLIS = 1_000L

    private val lock = Any()

    @Volatile
    private var installed = false

    fun install(context: Context, attempt: Int = 0): Boolean {
        if (installed) {
            OFontLog.d("系统界面字体广播桥已存在")
            return true
        }
        val appContext = context.applicationContext ?: context
        synchronized(lock) {
            if (installed) return true
            OFontLog.d("注册系统界面字体广播桥")
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(receivingContext: Context, intent: Intent) {
                        val action = intent.action
                        if (action == null) {
                            OFontLog.d("忽略无 Action 的广播")
                            return
                        }
                        if (
                            action != FontBridge.ACTION_APPLY_FONT &&
                                action != FontBridge.ACTION_RESTORE_DEFAULT
                        ) {
                            OFontLog.d("忽略无关广播：$action")
                            return
                        }
                        val requestId = intent.getLongExtra(FontBridge.EXTRA_REQUEST_ID, 0L)
                        OFontLog.d("收到字体广播：action=$action, requestId=$requestId")
                        SystemUiFontOperationHandler.submit(
                            context = appContext,
                            action = action,
                            requestId = requestId,
                            token = intent.getStringExtra(FontBridge.EXTRA_TOKEN).orEmpty(),
                        )
                    }
                }
            val filter =
                IntentFilter().apply {
                    addAction(FontBridge.ACTION_APPLY_FONT)
                    addAction(FontBridge.ACTION_RESTORE_DEFAULT)
                }
            return runCatching {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            }.onSuccess {
                installed = true
                OFontLog.i("系统界面字体广播桥已注册")
            }.onFailure {
                OFontLog.e("系统界面字体广播桥注册失败", it)
                if (attempt + 1 < MAX_INSTALL_ATTEMPTS) {
                    val nextAttempt = attempt + 1
                    OFontLog.w(
                        "将在 ${nextAttempt * INSTALL_RETRY_DELAY_MILLIS}ms 后重试注册字体广播桥",
                    )
                    Handler(Looper.getMainLooper()).postDelayed(
                        { install(appContext, nextAttempt) },
                        nextAttempt * INSTALL_RETRY_DELAY_MILLIS,
                    )
                }
            }.isSuccess
        }
    }
}
