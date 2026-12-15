package com.lookie.ofont

import android.content.Context
import android.content.Intent
import android.util.Log
import com.lookie.ofont.contract.FontBridge

object SystemUiFontRequestSender {
    private const val TAG = "OFont"

    fun sendRequest(context: Context, action: String, requestId: Long, token: String) {
        Log.d(TAG, "发送广播：action=$action, requestId=$requestId")
        val intent =
            Intent(action)
                .setPackage(FontBridge.SYSTEM_UI_PACKAGE)
                .putExtra(FontBridge.EXTRA_REQUEST_ID, requestId)
                .putExtra(FontBridge.EXTRA_TOKEN, token)
        context.sendBroadcast(intent)
        Log.d(TAG, "广播已交给系统")
    }
}
