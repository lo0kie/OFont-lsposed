package com.lookie.ofont.systemui

import android.content.Context
import android.util.Log
import com.lookie.ofont.contract.FontBridge

internal enum class SystemUiVersion(
    val majorVersion: Long,
    val applicationClass: String,
) {
    COLOR_OS_16(16L, "com.android.systemui.SystemUIApplication"),
    COLOR_OS_17(17L, FontBridge.SYSTEM_UI_APPLICATION_CLASS),
    ;

    companion object {
        private const val TAG = "OFont"
        private const val VERSION_CODE_BASE = 10_000L

        fun detect(loader: ClassLoader): SystemUiVersion? {
            val versionCode = currentVersionCode(loader)
            if (versionCode != null && versionCode > 0L) {
                return fromVersionCode(versionCode)
            }
            Log.w(TAG, "无法读取系统界面版本代码，回退到类布局检测")
            return when {
                canLoad(loader, COLOR_OS_17.applicationClass) -> COLOR_OS_17
                canLoad(loader, COLOR_OS_16.applicationClass) -> COLOR_OS_16
                else -> null
            }
        }

        fun fromVersionCode(versionCode: Long): SystemUiVersion? =
            entries.firstOrNull { version ->
                version.majorVersion == versionCode / VERSION_CODE_BASE
            }

        private fun currentVersionCode(loader: ClassLoader): Long? =
            runCatching {
                val activityThreadClass =
                    Class.forName("android.app.ActivityThread", false, loader)
                val activityThread =
                    activityThreadClass.getMethod("currentActivityThread").invoke(null)
                val context =
                    activityThreadClass.getMethod("getSystemContext").invoke(activityThread)
                        as Context
                context.packageManager
                    .getPackageInfo(FontBridge.SYSTEM_UI_PACKAGE, 0)
                    .longVersionCode
            }.onFailure {
                Log.d(TAG, "读取系统界面版本代码失败", it)
            }.getOrNull()

        private fun canLoad(loader: ClassLoader, className: String): Boolean =
            runCatching { Class.forName(className, false, loader) }.isSuccess
    }
}
