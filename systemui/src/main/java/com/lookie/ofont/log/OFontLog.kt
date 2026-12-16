package com.lookie.ofont.log

import android.util.Log

object OFontLog {
    const val TAG = "OFont"

    fun d(message: String, throwable: Throwable? = null) {
        if (throwable == null) {
            Log.d(TAG, message)
        } else {
            Log.d(TAG, message, throwable)
        }
    }

    fun i(message: String, throwable: Throwable? = null) {
        if (throwable == null) {
            Log.i(TAG, message)
        } else {
            Log.i(TAG, message, throwable)
        }
    }

    fun w(message: String, throwable: Throwable? = null) {
        if (throwable == null) {
            Log.w(TAG, message)
        } else {
            Log.w(TAG, message, throwable)
        }
    }

    fun e(message: String, throwable: Throwable? = null) {
        if (throwable == null) {
            Log.e(TAG, message)
        } else {
            Log.e(TAG, message, throwable)
        }
    }
}
