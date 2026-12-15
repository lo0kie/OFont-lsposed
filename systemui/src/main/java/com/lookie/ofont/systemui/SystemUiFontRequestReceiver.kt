package com.lookie.ofont.systemui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import com.lookie.ofont.contract.FontBridge

internal object SystemUiFontRequestReceiver {
    private const val TAG = "OFont"
    private val lock = Any()

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) {
            Log.d(TAG, "系统界面字体广播桥已存在")
            return
        }
        val appContext = context.applicationContext ?: context
        synchronized(lock) {
            if (installed) return
            Log.d(TAG, "注册系统界面字体广播桥")
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(receivingContext: Context, intent: Intent) {
                        val action = intent.action
                        if (action == null) {
                            Log.d(TAG, "忽略无 Action 的广播")
                            return
                        }
                        if (
                            action != FontBridge.ACTION_APPLY_FONT &&
                                action != FontBridge.ACTION_RESTORE_DEFAULT
                        ) {
                            Log.d(TAG, "忽略无关广播：$action")
                            return
                        }
                        val requestId = intent.getLongExtra(FontBridge.EXTRA_REQUEST_ID, 0L)
                        Log.d(TAG, "收到字体广播：action=$action, requestId=$requestId")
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
            runCatching {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            }.onSuccess {
                installed = true
                Log.i(TAG, "系统界面字体广播桥已注册")
            }.onFailure {
                Log.e(TAG, "系统界面字体广播桥注册失败", it)
            }
        }
    }
}
