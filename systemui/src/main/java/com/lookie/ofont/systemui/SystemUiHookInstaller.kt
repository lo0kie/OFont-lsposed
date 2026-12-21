package com.lookie.ofont.systemui

import android.content.Context
import com.lookie.ofont.log.OFontLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method

object SystemUiHookInstaller {
    @Volatile
    private var installed = false

    fun install(module: XposedModule, loader: ClassLoader) {
        val version =
            SystemUiVersion.detect(loader)
                ?: run {
                    OFontLog.w("未适配的系统界面版本")
                    return
                }
        OFontLog.d("系统界面版本：${version.name}")
        SystemUiTypefaceHooksManager.install(module, loader, version)
        if (installed) {
            OFontLog.d("系统界面 Hook 已安装，忽略重复调用")
            return
        }
        OFontLog.d("开始查找系统界面 Application")
        currentApplication(loader)?.let {
            if (SystemUiFontRequestReceiver.install(it)) {
                installed = true
                OFontLog.d("当前 Application 已可用，无需延迟安装")
            } else {
                OFontLog.w("当前 Application 广播桥注册失败，等待后续重试")
            }
            return
        }

        val applicationClass =
            runCatching { loader.loadClass(version.applicationClass) }.getOrNull()
                ?: run {
                    OFontLog.w(
                        "未找到系统界面 Application：${version.applicationClass}",
                    )
                    return
                }
        OFontLog.d("系统界面 Application：${applicationClass.name}")
        val onCreate =
            findPublicMethod(applicationClass, "onCreate")
                ?: run {
                    OFontLog.w("未找到系统界面 Application#onCreate")
                    return
                }
        OFontLog.d("开始 Hook：${applicationClass.name}#onCreate")
        val handle =
            runCatching {
                module
                    .hook(onCreate)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        OFontLog.d("系统界面 Application#onCreate 已进入 Hook")
                        try {
                            chain.proceed()
                        } finally {
                            (chain.thisObject as? Context)?.let {
                                SystemUiFontRequestReceiver.install(it)
                            }
                        }
                    }
            }.getOrElse {
                OFontLog.e("Hook 安装失败：${applicationClass.name}#onCreate", it)
                null
            }
        installed = handle != null
        if (installed) {
            OFontLog.i("系统界面 Hook 安装完成：1 个落点")
        } else {
            OFontLog.w("系统界面 Hook 安装完成：0 个落点")
        }
    }

    private fun currentApplication(loader: ClassLoader): Context? =
        runCatching {
            loader
                .loadClass("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Context
        }.onFailure {
            OFontLog.w("读取当前 Application 失败", it)
        }.getOrNull()

    private fun findPublicMethod(type: Class<*>, name: String): Method? =
        runCatching { type.getMethod(name) }.getOrNull()
}
