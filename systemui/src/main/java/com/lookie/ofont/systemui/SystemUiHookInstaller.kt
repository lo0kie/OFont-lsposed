package com.lookie.ofont.systemui

import android.content.Context
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method

object SystemUiHookInstaller {
    private const val TAG = "OFont"

    @Volatile
    private var installed = false

    fun install(module: XposedModule, loader: ClassLoader) {
        val version =
            SystemUiVersion.detect(loader)
                ?: run {
                    Log.w(TAG, "未适配的系统界面版本")
                    return
                }
        Log.d(TAG, "系统界面版本：${version.name}")
        SystemUiTypefaceHooksManager.install(module, loader, version)
        if (installed) {
            Log.d(TAG, "系统界面 Hook 已安装，忽略重复调用")
            return
        }
        Log.d(TAG, "开始查找系统界面 Application")
        currentApplication(loader)?.let {
            SystemUiFontRequestReceiver.install(it)
            installed = true
            Log.d(TAG, "当前 Application 已可用，无需延迟安装")
            return
        }

        val applicationClass =
            runCatching { loader.loadClass(version.applicationClass) }.getOrNull()
                ?: run {
                    Log.w(
                        TAG,
                        "未找到系统界面 Application：${version.applicationClass}",
                    )
                    return
                }
        Log.d(TAG, "系统界面 Application：${applicationClass.name}")
        val onCreate =
            findPublicMethod(applicationClass, "onCreate")
                ?: run {
                    Log.w(TAG, "未找到系统界面 Application#onCreate")
                    return
                }
        Log.d(TAG, "开始 Hook：${applicationClass.name}#onCreate")
        val handle =
            runCatching {
                module
                    .hook(onCreate)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        Log.d(TAG, "系统界面 Application#onCreate 已进入 Hook")
                        try {
                            chain.proceed()
                        } finally {
                            (chain.thisObject as? Context)?.let {
                                SystemUiFontRequestReceiver.install(it)
                            }
                        }
                    }
            }.getOrElse {
                Log.e(TAG, "Hook 安装失败：${applicationClass.name}#onCreate", it)
                null
            }
        installed = handle != null
        if (installed) {
            Log.i(TAG, "系统界面 Hook 安装完成：1 个落点")
        } else {
            Log.w(TAG, "系统界面 Hook 安装完成：0 个落点")
        }
    }

    private fun currentApplication(loader: ClassLoader): Context? =
        runCatching {
            loader
                .loadClass("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Context
        }.onFailure {
            Log.d(TAG, "读取当前 Application 失败", it)
        }.getOrNull()

    private fun findPublicMethod(type: Class<*>, name: String): Method? =
        runCatching { type.getMethod(name) }.getOrNull()
}
