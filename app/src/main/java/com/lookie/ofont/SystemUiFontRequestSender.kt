package com.lookie.ofont

import android.content.Context
import android.content.Intent
import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.log.OFontLog

object SystemUiFontRequestSender {
    fun sendRequest(context: Context, action: String, requestId: Long, token: String) {
        OFontLog.d("发送广播：action=$action, requestId=$requestId")
        val intent =
            Intent(action)
                .setPackage(FontBridge.SYSTEM_UI_PACKAGE)
                .putExtra(FontBridge.EXTRA_REQUEST_ID, requestId)
                .putExtra(FontBridge.EXTRA_TOKEN, token)
        context.sendBroadcast(intent)
        OFontLog.d("广播已交给系统")
    }
}
