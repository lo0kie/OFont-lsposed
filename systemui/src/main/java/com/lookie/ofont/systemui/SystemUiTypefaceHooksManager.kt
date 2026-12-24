package com.lookie.ofont.systemui

import io.github.libxposed.api.XposedModule

internal interface SystemUiTypefaceHooksAdapter {
    fun install(module: XposedModule, loader: ClassLoader)

    fun invalidate()

    fun prewarm()
}

internal object SystemUiTypefaceHooksManager {
    @Volatile
    private var active: SystemUiTypefaceHooksAdapter? = null

    fun install(module: XposedModule, loader: ClassLoader, version: SystemUiVersion) {
        val adapter =
            when (version) {
                SystemUiVersion.COLOR_OS_15,
                SystemUiVersion.COLOR_OS_16 -> ColorOs16TypefaceHooksAdapter
                SystemUiVersion.COLOR_OS_17 -> ColorOs17TypefaceHooksAdapter
            }
        active = adapter
        adapter.install(module, loader)
    }

    fun invalidate() {
        active?.invalidate()
    }

    fun prewarm() {
        active?.prewarm()
    }
}

private object ColorOs16TypefaceHooksAdapter : SystemUiTypefaceHooksAdapter {
    override fun install(module: XposedModule, loader: ClassLoader) {
        SystemUiTypefaceHooksColorOs16.install(module, loader)
    }

    override fun invalidate() {
        SystemUiTypefaceHooksColorOs16.invalidate()
    }

    override fun prewarm() {
        SystemUiTypefaceHooksColorOs16.prewarm()
    }
}

private object ColorOs17TypefaceHooksAdapter : SystemUiTypefaceHooksAdapter {
    override fun install(module: XposedModule, loader: ClassLoader) {
        SystemUiTypefaceHooks.install(module, loader)
    }

    override fun invalidate() {
        SystemUiTypefaceHooks.invalidate()
    }

    override fun prewarm() {
        SystemUiTypefaceHooks.prewarm()
    }
}
