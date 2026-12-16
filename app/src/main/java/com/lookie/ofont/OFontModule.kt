package com.lookie.ofont

import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.log.OFontLog
import com.lookie.ofont.systemui.SystemUiHookInstaller
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.io.File

class OFontModule : XposedModule() {
    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        OFontLog.i("模块已加载：${param.processName}")
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        OFontLog.d("包就绪：${param.packageName}")
        if (param.packageName != FontBridge.SYSTEM_UI_PACKAGE) return
        val processName = currentProcessName()
        OFontLog.d("系统界面进程：$processName")
        runCatching {
            if (processName == FontBridge.SYSTEM_UI_PACKAGE) {
                OFontLog.d("开始安装系统界面 Hook")
                SystemUiHookInstaller.install(this, param.classLoader)
            } else {
                OFontLog.d("跳过系统界面其他进程：$processName")
                Unit
            }
        }.onFailure {
            OFontLog.e("安装系统界面字体 Hook 失败", it)
        }
    }

    companion object {
        private fun currentProcessName(): String? =
            runCatching {
                File("/proc/self/cmdline")
                    .readText()
                    .takeWhile { it != '\u0000' }
                    .trim()
            }.getOrNull()
    }
}

