package com.lookie.ofont.systemui

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.FontVariationAxis
import android.os.Build
import com.lookie.ofont.contract.FontFileProcessor
import com.lookie.ofont.contract.FontWeightAxis
import com.lookie.ofont.log.OFontLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

internal object SystemUiTypefaceHooksColorOs16 {
    private const val OPLUS_FONT_UTILS = "com.oplus.util.OplusFontUtils"
    private const val OPLUS_TYPEFACE_INJECTOR = "android.graphics.OplusTypefaceInjector"
    private const val SYSTEM_TYPEFACE_HELPER =
        "com.oplus.systemui.common.helper.SystemTypefaceHelper"
    private const val CLOCK_FONT_WEIGHT = 500
    private const val STATUS_BAR_FONT_WEIGHT = 600
    private const val SANS_FONT_WEIGHT = 700
    private const val SANS_SYS_EN_FONT_WEIGHT = 900
    private const val DEFAULT_FONT_WEIGHT = 400
    private const val FONT_WEIGHT_MIN = 1
    private const val FONT_WEIGHT_MAX = 1000
    private const val FVA_ENABLED_FLAG_INDEX = 0
    private const val FVA_WEIGHT_VALUE_INDEX = 1

    private val installed = AtomicBoolean(false)
    private val flipHooksInstalled = AtomicBoolean(false)
    private val failureLogged = AtomicBoolean(false)
    private val lock = Any()
    private val cache = ConcurrentHashMap<TypefaceKey, Typeface>()
    private val typefaceAccessorsCache = ConcurrentHashMap<Class<*>, TypefaceAccessors>()

    @Volatile
    private var stateReady = false

    @Volatile
    private var fontState: FontState? = null

    @Volatile
    private var systemTypefaceChecker: Method? = null

    fun install(module: XposedModule, loader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return
        systemTypefaceChecker =
            runCatching {
                Class.forName(OPLUS_TYPEFACE_INJECTOR, false, loader)
                    .getMethod("isSystemTypeface", Typeface::class.java)
            }.getOrNull()

        val flipHooked = installFlipTypefaceHooks(module, loader)
        flipHooksInstalled.set(flipHooked > 0)
        if (flipHooked > 0) {
            OFontLog.i("ColorOS 15/16 字重 Hook 安装完成：$flipHooked 个落点")
        } else {
            OFontLog.w("ColorOS 15/16 字重 Hook 安装完成：0 个落点")
        }
        installTypefaceFactoryHooks(module)
        installSystemTypefaceHelperHooks(module, loader)
    }

    private fun installFlipTypefaceHooks(module: XposedModule, loader: ClassLoader): Int {
        val fontUtilsClass =
            runCatching { Class.forName(OPLUS_FONT_UTILS, false, loader) }.getOrElse {
                OFontLog.w("未找到 ColorOS 字体工具：$OPLUS_FONT_UTILS", it)
                return 0
            }
        val methods =
            fontUtilsClass.declaredMethods.filter { method ->
                val firstParameter = method.parameterTypes.firstOrNull() ?: return@filter false
                Modifier.isStatic(method.modifiers) &&
                    method.name == "flipTypeface" &&
                    method.returnType == Typeface::class.java &&
                    (firstParameter.name == "android.graphics.ITypefaceExt" ||
                        firstParameter == Typeface::class.java)
            }
        var hooked = 0
        for (method in methods) {
            val handle =
                runCatching {
                    module
                        .hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val typefaceExt = chain.args.firstOrNull()
                            val paint = chain.args.getOrNull(1) as? Paint
                            resolve(typefaceExt, paint) ?: chain.proceed()
                        }
                }.onFailure {
                    OFontLog.e("ColorOS 15/16 字重 Hook 安装失败：${method.name}", it)
                }.getOrNull()
            if (handle != null) hooked++
        }
        return hooked
    }

    private fun installTypefaceFactoryHooks(module: XposedModule) {
        var hooked = 0
        val exactCreate =
            runCatching {
                Typeface::class.java.getDeclaredMethod(
                    "create",
                    Typeface::class.java,
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                )
            }.getOrNull()
        if (exactCreate != null) {
            val handle =
                runCatching {
                    module
                        .hook(exactCreate)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val source = chain.args.getOrNull(0) as? Typeface
                            val weight = chain.args.getOrNull(1) as? Int
                            val italic = chain.args.getOrNull(2) as? Boolean ?: false
                            val state =
                                if (weight != null && isSystemTypeface(source)) {
                                    currentState()
                                } else {
                                    null
                                }
                            if (weight != null && state != null) {
                                build(state, weight, italic) ?: chain.proceed()
                            } else {
                                chain.proceed()
                            }
                        }
                }.onFailure {
                    OFontLog.w("ColorOS 15/16 精确字重 Hook 安装失败", it)
                }.getOrNull()
            if (handle != null) hooked++
        }

        val legacyCreate =
            runCatching {
                Typeface::class.java.getDeclaredMethod(
                    "create",
                    Typeface::class.java,
                    Int::class.javaPrimitiveType,
                )
            }.getOrNull()
        if (legacyCreate != null) {
            val handle =
                runCatching {
                    module
                        .hook(legacyCreate)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val source = chain.args.getOrNull(0) as? Typeface
                            val style = chain.args.getOrNull(1) as? Int
                            val state = if (isSystemTypeface(source)) currentState() else null
                            if (style != null && state != null) {
                                val requestedWeight =
                                    requestedWeight(source, null, style)
                                val italic = (style and Typeface.ITALIC) != 0
                                build(state, requestedWeight, italic) ?: chain.proceed()
                            } else {
                                chain.proceed()
                            }
                        }
                }.onFailure {
                    OFontLog.w("ColorOS 15/16 兼容字重 Hook 安装失败", it)
                }.getOrNull()
            if (handle != null) hooked++
        }

        if (hooked > 0) {
            OFontLog.i("ColorOS 15/16 系统 Typeface 字重 Hook 安装完成：$hooked 个落点")
        }
    }

    private fun installSystemTypefaceHelperHooks(module: XposedModule, loader: ClassLoader) {
        val helperClass =
            runCatching { Class.forName(SYSTEM_TYPEFACE_HELPER, false, loader) }.getOrNull()
        if (helperClass == null) {
            OFontLog.w("未找到 ColorOS 15/16 字体辅助类：$SYSTEM_TYPEFACE_HELPER")
            return
        }
        var hooked = 0
        hooked += hookFixedWeight(module, helperClass, "getClockTypeface", CLOCK_FONT_WEIGHT)
        hooked +=
            hookFixedWeight(module, helperClass, "getSemiBoldTypeface", STATUS_BAR_FONT_WEIGHT)
        hooked +=
            hookFixedWeight(module, helperClass, "getSansSysEnType", SANS_SYS_EN_FONT_WEIGHT)
        hooked +=
            hookFixedWeight(
                module,
                helperClass,
                "getSansTypeface",
                SANS_FONT_WEIGHT,
                String::class.java,
            )
        hooked += hookSansTypefaceByWeight(module, helperClass)
        hooked += hookSansSysEnTypefaceFva(module, helperClass)
        hooked += hookDefaultTypeface(module, helperClass)
        if (hooked > 0) {
            OFontLog.i("ColorOS 15/16 字体辅助 Hook 安装完成：$hooked 个落点")
        } else {
            OFontLog.w("ColorOS 15/16 字体辅助 Hook 安装完成：0 个落点")
        }
    }

    private fun hookFixedWeight(
        module: XposedModule,
        helperClass: Class<*>,
        methodName: String,
        weight: Int,
        vararg parameterTypes: Class<*>,
    ): Int {
        val method =
            runCatching { helperClass.getDeclaredMethod(methodName, *parameterTypes) }
                .getOrNull() ?: return 0
        val handle =
            runCatching {
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val state = currentState()
                        val custom =
                            if (state != null) {
                                build(state, weight, italic = false)
                            } else {
                                null
                            }
                        custom ?: chain.proceed()
                    }
            }.onFailure {
                OFontLog.w("ColorOS 15/16 字体 Hook 安装失败：$methodName", it)
            }.getOrNull()
        return if (handle != null) 1 else 0
    }

    private fun hookSansTypefaceByWeight(module: XposedModule, helperClass: Class<*>): Int {
        val method =
            runCatching {
                helperClass.getDeclaredMethod(
                    "getSansTypeface",
                    String::class.java,
                    Int::class.javaPrimitiveType,
                )
            }.getOrNull() ?: return 0
        val handle =
            runCatching {
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val requestedWeight = chain.args.getOrNull(1) as? Int
                        val state = currentState()
                        val custom =
                            if (requestedWeight != null && state != null) {
                                build(
                                    state,
                                    requestedWeight.coerceIn(FONT_WEIGHT_MIN, FONT_WEIGHT_MAX),
                                    italic = false,
                                )
                            } else {
                                null
                            }
                        custom ?: chain.proceed()
                    }
            }.onFailure {
                OFontLog.w("ColorOS 15/16 字体 Hook 安装失败：getSansTypeface(String, int)", it)
            }.getOrNull()
        return if (handle != null) 1 else 0
    }

    private fun hookSansSysEnTypefaceFva(module: XposedModule, helperClass: Class<*>): Int {
        val method =
            runCatching {
                helperClass.getDeclaredMethod("getSansSysEnTypefaceFva", IntArray::class.java)
            }.getOrNull() ?: return 0
        val handle =
            runCatching {
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val values = chain.args.getOrNull(0) as? IntArray
                        val state = currentState()
                        val requestedWeight =
                            if (values != null && values.size > FVA_WEIGHT_VALUE_INDEX) {
                                if (values[FVA_ENABLED_FLAG_INDEX] != 0) {
                                    values[FVA_WEIGHT_VALUE_INDEX]
                                } else {
                                    DEFAULT_FONT_WEIGHT
                                }
                            } else {
                                null
                            }
                        val custom =
                            if (requestedWeight != null && state != null) {
                                build(
                                    state,
                                    requestedWeight.coerceIn(FONT_WEIGHT_MIN, FONT_WEIGHT_MAX),
                                    italic = false,
                                )
                            } else {
                                null
                            }
                        custom ?: chain.proceed()
                    }
            }.onFailure {
                OFontLog.w("ColorOS 15/16 字体 Hook 安装失败：getSansSysEnTypefaceFva", it)
            }.getOrNull()
        return if (handle != null) 1 else 0
    }

    private fun hookDefaultTypeface(module: XposedModule, helperClass: Class<*>): Int {
        val method =
            runCatching { helperClass.getDeclaredMethod("isDefaultTypeface") }.getOrNull()
                ?: return 0
        val handle =
            runCatching {
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        if (currentState() != null) {
                            true
                        } else {
                            chain.proceed()
                        }
                    }
            }.onFailure {
                OFontLog.w("ColorOS 15/16 字体 Hook 安装失败：isDefaultTypeface", it)
            }.getOrNull()
        return if (handle != null) 1 else 0
    }

    fun invalidate() {
        synchronized(lock) {
            stateReady = false
            fontState = null
            cache.clear()
            failureLogged.set(false)
        }
    }

    fun prewarm() {
        val state = currentState() ?: return
        if (state.weightAxis == null) return
        for (weight in intArrayOf(400, 500, 550, 600, 700, 900)) {
            build(state, weight, italic = false)
        }
    }

    private fun resolve(typefaceExt: Any?, paint: Paint?): Typeface? {
        if (!flipHooksInstalled.get()) return null
        return runCatching {
            val sourceTypeface = typefaceOf(typefaceExt)
            if (!shouldReplace(typefaceExt, sourceTypeface)) return@runCatching null
            val style = sourceTypeface?.style ?: Typeface.NORMAL
            val requestedWeight = requestedWeight(sourceTypeface, paint, style)
            val italic =
                sourceTypeface?.isItalic == true ||
                    (style and Typeface.ITALIC) != 0
            val state = currentState() ?: return@runCatching null
            build(state, requestedWeight, italic)
        }.getOrElse {
            logFailure(it)
            null
        }
    }

    private fun requestedWeight(
        typeface: Typeface?,
        paint: Paint?,
        style: Int,
    ): Int {
        variationWeight(paint?.fontVariationSettings)?.let { return it }
        val baseWeight = typeface?.weight?.takeIf { it in 1..1000 } ?: DEFAULT_FONT_WEIGHT
        val legacyBoldWeight =
            if ((style and Typeface.BOLD) != 0 && baseWeight <= 500) 700 else baseWeight
        return legacyBoldWeight.coerceIn(FONT_WEIGHT_MIN, FONT_WEIGHT_MAX)
    }

    private fun variationWeight(settings: String?): Int? {
        if (settings.isNullOrBlank()) return null
        val axes =
            runCatching { FontVariationAxis.fromFontVariationSettings(settings) }
                .getOrNull()
                ?: return null
        val weightAxis =
            axes.firstOrNull { it.tag.equals("wght", ignoreCase = true) }
                ?: return null
        return weightAxis.styleValue.roundToInt().coerceIn(FONT_WEIGHT_MIN, FONT_WEIGHT_MAX)
    }

    private fun currentState(): FontState? {
        if (stateReady) return fontState
        synchronized(lock) {
            if (!stateReady) {
                val file = SystemUiFontFiles.customizedRegular()
                fontState =
                    if (file.isFile) {
                        FontState(file, FontFileProcessor.weightAxis(file))
                    } else {
                        null
                    }
                stateReady = true
            }
            return fontState
        }
    }

    private fun build(
        state: FontState,
        requestedWeight: Int,
        italic: Boolean,
    ): Typeface? {
        val weight =
            state.weightAxis?.resolve(requestedWeight)
                ?: requestedWeight.coerceIn(FONT_WEIGHT_MIN, FONT_WEIGHT_MAX)
        val key = TypefaceKey(weight, italic)
        cache[key]?.let { return it }
        synchronized(lock) {
            if (!stateReady || fontState !== state) return null
            cache[key]?.let { return it }
            val typeface =
                runCatching {
                    val builder =
                        Typeface.Builder(state.file)
                            .setWeight(weight)
                            .setItalic(italic)
                    if (state.weightAxis != null) {
                        builder.setFontVariationSettings("'wght' $weight")
                    }
                    builder.build()
                }.getOrElse {
                    logFailure(it)
                    return null
                } ?: return null
            cache[key] = typeface
            return typeface
        }
    }

    private fun shouldReplace(typefaceExt: Any?, typeface: Typeface?): Boolean {
        if (typeface == null) return true
        if (hasSystemFontFamilyName(typeface)) return true
        val extSystem =
            typefaceExt?.let { ext ->
                val method = accessorsFor(ext.javaClass).isSystemTypeface ?: return@let null
                runCatching { method.invoke(ext) as? Boolean }.getOrNull()
            }
        if (extSystem == true) return true
        val checker = systemTypefaceChecker ?: return false
        return runCatching { checker.invoke(null, typeface) as? Boolean }.getOrNull() == true
    }

    private fun isSystemTypeface(typeface: Typeface?): Boolean {
        if (typeface == null) return true
        if (hasSystemFontFamilyName(typeface)) return true
        val checker = systemTypefaceChecker ?: return false
        return runCatching { checker.invoke(null, typeface) as? Boolean }.getOrNull() == true
    }

    private fun hasSystemFontFamilyName(typeface: Typeface): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            typeface.systemFontFamilyName != null

    private fun typefaceOf(typefaceExt: Any?): Typeface? {
        if (typefaceExt == null) return null
        if (typefaceExt is Typeface) return typefaceExt
        val getter = accessorsFor(typefaceExt.javaClass).getTypeface ?: return null
        return runCatching { getter.invoke(typefaceExt) as? Typeface }.getOrNull()
    }

    private fun accessorsFor(type: Class<*>): TypefaceAccessors =
        typefaceAccessorsCache.computeIfAbsent(type) { clazz ->
            TypefaceAccessors(
                getTypeface = runCatching { clazz.getMethod("getTypeface") }.getOrNull(),
                isSystemTypeface =
                    runCatching { clazz.getMethod("isSystemTypeface") }.getOrNull(),
            )
        }

    private fun logFailure(throwable: Throwable) {
        if (failureLogged.compareAndSet(false, true)) {
            OFontLog.w("ColorOS 15/16 构建自定义字体字重失败", throwable)
        }
    }

    private data class FontState(
        val file: File,
        val weightAxis: FontWeightAxis?,
    )

    private data class TypefaceKey(
        val weight: Int,
        val italic: Boolean,
    )

    private data class TypefaceAccessors(
        val getTypeface: Method?,
        val isSystemTypeface: Method?,
    )
}
