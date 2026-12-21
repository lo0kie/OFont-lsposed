package com.lookie.ofont

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.InternalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.emptyCacheFontFamilyResolver
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import com.lookie.ofont.contract.FontBridge
import com.lookie.ofont.contract.FontOperationCode
import com.lookie.ofont.contract.Locals
import com.lookie.ofont.log.OFontLog
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.MarqueeText
import io.github.suqi8.coui.kmp.basic.RadioButton
import io.github.suqi8.coui.kmp.basic.RadioButtonDefaults
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.TopTips
import io.github.suqi8.coui.kmp.basic.glowScrollOffsetPx
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.blur.couiMaterialBlur
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.basic.Reset
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.TextStyles
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class FontSettingsActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle =
                SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ),
            navigationBarStyle =
                SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ),
        )
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        setContent {
            var fontResolverGeneration by remember { mutableIntStateOf(0) }
            OFontTheme(fontResolverGeneration) {
                FontSettingsScreen(
                    onFontRefreshRequired = { fontResolverGeneration++ },
                )
            }
        }
    }
}

@SuppressLint("RestrictedApi")
@OptIn(InternalTextApi::class)
@Composable
private fun OFontTheme(
    fontResolverGeneration: Int,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val controller = remember { ThemeController(ColorSchemeMode.System) }
    val fontFamilyResolver =
        remember(context, fontResolverGeneration) {
            emptyCacheFontFamilyResolver(context)
        }
    val baseTextStyles = COUITheme.textStyles
    val systemTextStyles =
        remember(baseTextStyles) {
            baseTextStyles.withPlatformDefaultFontFamily()
        }
    CompositionLocalProvider(LocalFontFamilyResolver provides fontFamilyResolver) {
        COUITheme(
            controller = controller,
            textStyles = systemTextStyles,
            content = content,
        )
    }
}

private fun TextStyles.withPlatformDefaultFontFamily(): TextStyles =
    copy(
        displayL = displayL.withPlatformDefaultFontFamily(),
        display = display.withPlatformDefaultFontFamily(),
        displayM = displayM.withPlatformDefaultFontFamily(),
        displayS = displayS.withPlatformDefaultFontFamily(),
        displayXS = displayXS.withPlatformDefaultFontFamily(),
        headlineL = headlineL.withPlatformDefaultFontFamily(),
        headlineM = headlineM.withPlatformDefaultFontFamily(),
        headlineS = headlineS.withPlatformDefaultFontFamily(),
        headlineXS = headlineXS.withPlatformDefaultFontFamily(),
        bodyXL = bodyXL.withPlatformDefaultFontFamily(),
        bodyL = bodyL.withPlatformDefaultFontFamily(),
        bodyM = bodyM.withPlatformDefaultFontFamily(),
        bodyS = bodyS.withPlatformDefaultFontFamily(),
        bodyXS = bodyXS.withPlatformDefaultFontFamily(),
        buttonL = buttonL.withPlatformDefaultFontFamily(),
        buttonM = buttonM.withPlatformDefaultFontFamily(),
        buttonS = buttonS.withPlatformDefaultFontFamily(),
        description = description.withPlatformDefaultFontFamily(),
        caption = caption.withPlatformDefaultFontFamily(),
        tag = tag.withPlatformDefaultFontFamily(),
    )

private fun TextStyle.withPlatformDefaultFontFamily(): TextStyle =
    copy(fontFamily = FontFamily.Default)

@Composable
private fun FontSettingsScreen(onFontRefreshRequired: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { FontSelectionRepository(context.applicationContext) }
    val controller = remember { FontSettingsController(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val stateGeneration = remember { AtomicInteger(0) }
    val initialRepositoryRevision = remember { FontRepositoryEvents.revision.value }
    var selection by remember {
        mutableStateOf(
            FontSelection(
                enabled = false,
                fontName = null,
                mime = null,
                hasFont = false,
                token = "",
            ),
        )
    }
    var historyEntries by remember { mutableStateOf(emptyList<FontHistoryEntry>()) }
    var selectedHistoryId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var promptMessage by remember { mutableStateOf<PromptMessage?>(null) }
    var facePickerVisible by remember { mutableStateOf(false) }
    var discardStagedOnDismiss by remember { mutableStateOf(false) }
    var stagedCollection by remember { mutableStateOf<StagedFontCollection?>(null) }
    var selectedFaceIndex by remember { mutableIntStateOf(0) }
    var hideDesktopIcon by remember { mutableStateOf(false) }
    var pendingDeleteHistoryId by remember { mutableStateOf<String?>(null) }
    var pendingReset by remember { mutableStateOf(false) }
    var currentSystemFontName by remember { mutableStateOf<String?>(null) }
    var appVersion by remember { mutableStateOf(Locals.Ui.UNKNOWN_VERSION) }
    var lastFontPickerUri by remember { mutableStateOf<String?>(null) }
    val colors = COUITheme.colorScheme
    val backdrop = rememberPageBackdrop()
    val scrollBehavior = COUIScrollBehavior()
    val dialogBlurEnabled = backdrop != null
    val dialogBackgroundModifier =
        remember(backdrop, colors.isDark) {
            backdrop?.let {
                Modifier.couiMaterialBlur(
                    backdrop = it,
                    style = MaterialBlurDefaults.dialog(colors.isDark),
                )
            } ?: Modifier
        }
    val dialogBackgroundColor =
        if (dialogBlurEnabled) {
            Color.Transparent
        } else {
            DialogDefaults.backgroundColor()
        }
    val scrollState = rememberScrollState()

    suspend fun reloadRepositoryState(
        preferredSelectionId: String?,
        selectActive: Boolean = false,
        selectNewest: Boolean = false,
    ) {
        val generation = stateGeneration.incrementAndGet()
        val refreshedState =
            withContext(Dispatchers.IO) {
                RefreshedRepositoryState(
                    history = repository.history(),
                    selection = repository.snapshot(),
                    activeHistoryId = repository.activeHistoryEntryId(),
                    systemFontName = readCurrentSystemFontName(context),
                )
            }
        if (generation != stateGeneration.get()) return
        val liveSelectionId = selectedHistoryId
        selection = refreshedState.selection
        historyEntries = refreshedState.history
        selectedHistoryId =
            if (selectNewest) {
                refreshedState.activeHistoryId
                    ?.takeIf { id -> isSelectableHistoryId(id, refreshedState.history) }
                    ?: SYSTEM_DEFAULT_ENTRY_ID
            } else if (selectActive) {
                refreshedState.history.firstOrNull { it.isCurrent }?.id
                    ?: SYSTEM_DEFAULT_ENTRY_ID
            } else if (isSelectableHistoryId(liveSelectionId, refreshedState.history)) {
                liveSelectionId
            } else if (isSelectableHistoryId(preferredSelectionId, refreshedState.history)) {
                preferredSelectionId
            } else {
                SYSTEM_DEFAULT_ENTRY_ID
            }
        currentSystemFontName = refreshedState.systemFontName
    }

    val latestSelectedHistoryId by rememberUpdatedState(selectedHistoryId)
    LaunchedEffect(Unit) {
        var observedRevision = initialRepositoryRevision
        FontRepositoryEvents.revision.collect { revision ->
            if (revision != observedRevision) {
                observedRevision = revision
                reloadRepositoryState(
                    preferredSelectionId = latestSelectedHistoryId,
                )
            }
        }
    }
    val latestOnFontRefreshRequired by rememberUpdatedState(onFontRefreshRequired)
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    latestOnFontRefreshRequired()
                    scope.launch {
                        reloadRepositoryState(preferredSelectionId = latestSelectedHistoryId)
                    }
                }
            }
        resolver.registerContentObserver(
            Settings.System.getUriFor(FontBridge.CURRENT_TYPEFACE_NAME_SETTING),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }

    LaunchedEffect(Unit) {
        try {
            val initialUiState =
                withContext(Dispatchers.IO) {
                    InitialUiState(
                        appVersion =
                            runCatching {
                                context.packageManager
                                    .getPackageInfo(
                                        context.packageName,
                                        PackageManager.PackageInfoFlags.of(0),
                                    ).versionName
                            }.onFailure {
                                OFontLog.d("读取应用版本失败", it)
                            }.getOrNull().orEmpty().ifBlank {
                                Locals.Ui.UNKNOWN_VERSION
                            },
                        hideDesktopIcon =
                            runCatching { isDesktopIconHidden(context) }
                                .onFailure { OFontLog.w("读取桌面图标状态失败", it) }
                                .getOrDefault(false),
                        lastFontPickerUri =
                            runCatching {
                                context.applicationContext
                                    .getSharedPreferences(
                                        FONT_PICKER_PREFERENCES_NAME,
                                        Context.MODE_PRIVATE,
                                    )
                                    .getString(KEY_LAST_FONT_PICKER_URI, null)
                            }.onFailure {
                                OFontLog.w("读取上次字体目录失败", it)
                            }.getOrNull(),
                    )
                }
            appVersion = initialUiState.appVersion
            hideDesktopIcon = initialUiState.hideDesktopIcon
            lastFontPickerUri = initialUiState.lastFontPickerUri
            reloadRepositoryState(
                preferredSelectionId = null,
                selectActive = true,
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            OFontLog.e("加载字体状态失败", throwable)
            promptMessage =
                PromptMessage(
                    Locals.format(
                        Locals.AppError.FONT_BRIDGE_FAILED,
                        "detail" to (throwable.message ?: throwable.javaClass.simpleName),
                    ),
                )
        } finally {
            busy = false
        }
    }

    fun execute(
        selectNewestAfter: Boolean = false,
        refreshFontAfterSuccess: Boolean = false,
        block: suspend () -> FontActionResult,
    ) {
        val preferredSelectionId = selectedHistoryId
        busy = true
        scope.launch {
            try {
                val result = block()
                reloadRepositoryState(
                    preferredSelectionId = preferredSelectionId,
                    selectNewest = selectNewestAfter && result is FontActionResult.Success,
                )
                if (result is FontActionResult.Success) {
                    if (refreshFontAfterSuccess) onFontRefreshRequired()
                } else {
                    promptMessage = PromptMessage(result.message, result.code)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                OFontLog.e("字体操作失败", throwable)
                promptMessage =
                    PromptMessage(
                        Locals.format(
                            Locals.AppError.FONT_BRIDGE_FAILED,
                            "detail" to (throwable.message ?: throwable.javaClass.simpleName),
                        ),
                    )
                reloadRepositoryState(preferredSelectionId)
            } finally {
                busy = false
            }
        }
    }

    val fontPicker =
        rememberLauncherForActivityResult(OpenFontDocument()) { uri ->
            if (uri != null) {
                val serializedUri = uri.toString()
                lastFontPickerUri = serializedUri
                val preferredSelectionId = selectedHistoryId
                busy = true
                scope.launch {
                    var selectNewestAfter = false
                    var showFacePickerAfterReload = false
                    try {
                        try {
                            withContext(Dispatchers.IO) {
                                val pickerPreferences =
                                    context.applicationContext.getSharedPreferences(
                                        FONT_PICKER_PREFERENCES_NAME,
                                        Context.MODE_PRIVATE,
                                    )
                                rememberFontPickerUri(
                                    uri,
                                    serializedUri,
                                    pickerPreferences,
                                    context,
                                )
                            }
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (throwable: Throwable) {
                            OFontLog.w("保存上次字体目录失败", throwable)
                        }
                        when (val outcome = controller.importFont(uri)) {
                            is FontImportOutcome.Completed -> {
                                val result = outcome.result
                                selectNewestAfter = result is FontActionResult.Success
                                if (!selectNewestAfter) {
                                    promptMessage = PromptMessage(result.message, result.code)
                                }
                            }

                            is FontImportOutcome.NeedsFaceSelection -> {
                                stagedCollection = outcome.collection
                                discardStagedOnDismiss = true
                                selectedFaceIndex = outcome.collection.faces.first().index
                                showFacePickerAfterReload = true
                            }

                            is FontImportOutcome.ImportFailed -> {
                                promptMessage = PromptMessage(outcome.message, outcome.code)
                            }
                        }
                        reloadRepositoryState(
                            preferredSelectionId = preferredSelectionId,
                            selectNewest = selectNewestAfter,
                        )
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (throwable: Throwable) {
                        OFontLog.e("导入字体失败", throwable)
                        promptMessage =
                            PromptMessage(
                                Locals.format(
                                    Locals.AppError.IMPORT_FAILED,
                                    "detail" to
                                        (throwable.message ?: throwable.javaClass.simpleName),
                                ),
                            )
                        reloadRepositoryState(preferredSelectionId)
                    } finally {
                        busy = false
                        if (showFacePickerAfterReload) {
                            facePickerVisible = true
                        }
                    }
                }
            }
        }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = Locals.App.NAME,
                largeTitle = Locals.App.NAME,
                color =
                    if (backdrop != null) {
                        Color.Transparent
                    } else {
                        colors.backgroundWithCard
                    },
                subtitle =
                    currentSystemFontName?.let { fontName ->
                        Locals.format(Locals.Ui.CURRENT_FONT_IN_USE, "name" to fontName)
                    } ?: Locals.Ui.CURRENT_DEFAULT_FONT,
                scrollBehavior = scrollBehavior,
                glow =
                    if (backdrop != null) {
                        {
                            TopAppBarGlow(
                                backdrop = backdrop,
                                scrollOffsetPx = scrollBehavior.glowScrollOffsetPx(),
                                isDark = colors.isDark,
                                baseColor = colors.backgroundWithCard,
                                enabled = true,
                            )
                        }
                    } else {
                        null
                    },
                actions = {
                    val resetEnabled =
                        (currentSystemFontName != null ||
                            selection.hasFont ||
                            historyEntries.isNotEmpty()) && !busy
                    IconButton(
                        onClick = {
                            pendingReset = true
                        },
                        enabled = resetEnabled,
                    ) {
                        Icon(
                            imageVector = COUIIcons.Basic.Reset,
                            contentDescription = Locals.Ui.RESET,
                            tint =
                                if (resetEnabled) {
                                    colors.labelPrimary
                                } else {
                                    colors.disabledNeutral
                                },
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        CompositionLocalProvider(LocalOverscrollFactory provides null) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (backdrop != null) {
                                Modifier.layerBackdrop(backdrop)
                            } else {
                                Modifier
                            },
                        ),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .scrollEndHaptic()
                            .overScrollVertical()
                            .nestedScroll(scrollBehavior.nestedScrollConnection)
                            .verticalScroll(
                                state = scrollState,
                                flingBehavior = rememberCOUIFlingBehavior(),
                            ),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(paddingValues)
                                .padding(
                                    top = COUILayoutGrid.GutterExpanded,
                                    bottom = COUILayoutGrid.MarginLarge,
                                ),
                    ) {
                        TopTips(
                            text = Locals.Ui.UNINSTALL_NOTE_SUMMARY,
                            title = Locals.Ui.UNINSTALL_NOTE_TITLE,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = COUILayoutGrid.CardMarginHorizontal)
                                    .padding(bottom = COUILayoutGrid.GutterExpanded),
                        )
                        PreferenceCategory(title = Locals.Ui.FONTS)
                        Card(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = COUILayoutGrid.CardMarginHorizontal)
                                    .padding(bottom = COUILayoutGrid.CardMarginHorizontal),
                        ) {
                            CardListGroup {
                                item(key = SYSTEM_DEFAULT_ENTRY_ID) {
                                    MarqueeRadioButtonPreference(
                                        title = Locals.Message.SYSTEM_DEFAULT,
                                        selected = selectedHistoryId == SYSTEM_DEFAULT_ENTRY_ID,
                                        emphasized = currentSystemFontName == null,
                                        onClick = {
                                            if (!busy) {
                                                selectedHistoryId = SYSTEM_DEFAULT_ENTRY_ID
                                            }
                                        },
                                        enabled = !busy,
                                    )
                                }
                                historyEntries.forEach { entry ->
                                    item(key = entry.id) {
                                        MarqueeRadioButtonPreference(
                                            title = entry.name,
                                            selected = selectedHistoryId == entry.id,
                                            emphasized = entry.isCurrent,
                                            onClick = {
                                                if (!busy) {
                                                    selectedHistoryId = entry.id
                                                }
                                            },
                                            summary = buildFontSummary(entry),
                                            enabled = !busy,
                                            endActions = {
                                                TextButton(
                                                    text = Locals.Ui.REMOVE,
                                                    onClick = {
                                                        pendingDeleteHistoryId = entry.id
                                                    },
                                                    enabled = !busy,
                                                    minWidth = ButtonDefaults.MinWidthSmall,
                                                    minHeight = ButtonDefaults.MinHeightSmall,
                                                    colors = ButtonDefaults.textButtonColorsBorderless(),
                                                    insideMargin = ButtonDefaults.InsideMarginSmall,
                                                    textStyle = ButtonDefaults.textStyleSmall(),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                                    .padding(
                                        start = COUILayoutGrid.CardMarginHorizontal,
                                        top = COUILayoutGrid.GutterExpanded,
                                        end = COUILayoutGrid.CardMarginHorizontal,
                                    ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val addFontEnabled =
                                historyEntries.size < FONT_HISTORY_LIMIT && !busy
                            Button(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                onClick = {
                                    fontPicker.launch(lastFontPickerUri)
                                },
                                enabled = addFontEnabled,
                            ) {
                                Text(
                                    text = Locals.Ui.ADD_FONT,
                                    style = COUITheme.textStyles.buttonL,
                                    maxLines = 1,
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "${historyEntries.size}/$FONT_HISTORY_LIMIT",
                                    style = ButtonDefaults.textStyleSmall(),
                                    color =
                                        if (addFontEnabled) {
                                            colors.labelSecondary
                                        } else {
                                            colors.disabledOnSecondaryButton
                                        },
                                    maxLines = 1,
                                )
                            }
                            Spacer(modifier = Modifier.width(COUILayoutGrid.GutterExpanded))
                            TextButton(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                text = if (busy) Locals.Ui.PROCESSING else Locals.Ui.APPLY_FONT,
                                onClick = {
                                    val id = selectedHistoryId
                                    if (id == SYSTEM_DEFAULT_ENTRY_ID) {
                                        execute(refreshFontAfterSuccess = true) {
                                            controller.applySystemDefault()
                                        }
                                    } else if (id != null) {
                                        execute(refreshFontAfterSuccess = true) {
                                            controller.applyHistoryFont(id)
                                        }
                                    }
                                },
                                enabled = selectedHistoryId != null && !busy,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                            )
                        }

                        Spacer(modifier = Modifier.height(COUILayoutGrid.GutterExpanded))
                        PreferenceCategory(title = Locals.Ui.ABOUT)
                        Card(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = COUILayoutGrid.CardMarginHorizontal)
                                    .padding(bottom = COUILayoutGrid.CardMarginHorizontal),
                        ) {
                            CardListGroup {
                                item(key = "version") {
                                    BasicComponent(
                                        title = Locals.Ui.VERSION,
                                        endActions = {
                                            Text(
                                                text = appVersion,
                                                style = COUITheme.textStyles.bodyM,
                                                color = COUITheme.colorScheme.labelSecondary,
                                            )
                                        },
                                    )
                                }
                                item(key = "hide-desktop-icon") {
                                    SwitchPreference(
                                        checked = hideDesktopIcon,
                                        onCheckedChange = { hidden ->
                                            scope.launch {
                                                withContext(Dispatchers.IO) {
                                                    setDesktopIconHidden(context, hidden)
                                                }.onSuccess { hideDesktopIcon = hidden }
                                                    .onFailure {
                                                        OFontLog.w(
                                                            "切换桌面图标显示状态失败：hidden=$hidden",
                                                            it,
                                                        )
                                                        promptMessage =
                                                            PromptMessage(
                                                                Locals.format(
                                                                    Locals.AppError.DESKTOP_ICON_TOGGLE_FAILED,
                                                                    "detail" to
                                                                        (it.message
                                                                            ?: it.javaClass.simpleName),
                                                                ),
                                                            )
                                                    }
                                            }
                                        },
                                        title = Locals.Ui.HIDE_DESKTOP_ICON,
                                        summary = Locals.Ui.HIDE_DESKTOP_ICON_SUMMARY,
                                    )
                                }
                                item(key = "repository") {
                                    ArrowPreference(
                                        title = Locals.Ui.REPOSITORY,
                                        summary = REPOSITORY_URL,
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(
                                                        Intent.ACTION_VIEW,
                                                        REPOSITORY_URL.toUri(),
                                                    ),
                                                )
                                            }.onFailure {
                                                OFontLog.w("打开仓库地址失败", it)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        OverlayDialog(
            show = facePickerVisible,
            backgroundModifier = dialogBackgroundModifier,
            backgroundColor = dialogBackgroundColor,
            materialStroke = dialogBlurEnabled,
            title = Locals.Dialog.SELECT_FACE_TITLE,
            onDismissRequest = {
                facePickerVisible = false
            },
            onDismissFinished = {
                if (stagedCollection != null) {
                    val shouldDiscard = discardStagedOnDismiss
                    stagedCollection = null
                    discardStagedOnDismiss = false
                    if (shouldDiscard) {
                        busy = true
                        scope.launch {
                            try {
                                controller.discardStagedImport()
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (throwable: Throwable) {
                                OFontLog.w("清理待选择字体失败", throwable)
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            },
        ) {
            stagedCollection?.let { collection ->
                Column(
                    modifier =
                        Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                ) {
                    Card {
                        CardListGroup {
                            collection.faces.forEach { face ->
                                item(key = face.index) {
                                    MarqueeRadioButtonPreference(
                                        title = face.familyName,
                                        summary =
                                            face.styleName.takeIf {
                                                it.isNotBlank() &&
                                                    !it.equals(face.familyName, ignoreCase = true)
                                            },
                                        selected = selectedFaceIndex == face.index,
                                        onClick = { selectedFaceIndex = face.index },
                                        enabled = !busy,
                                    )
                                }
                            }
                        }
                    }
                }
                DialogButtonBar(
                    negative =
                        DialogButtonBarAction(
                            text = Locals.Dialog.CANCEL,
                            onClick = { facePickerVisible = false },
                            enabled = !busy,
                        ),
                    positive =
                        DialogButtonBarAction(
                            text = Locals.Dialog.IMPORT,
                            onClick = {
                                val selected = stagedCollection
                                if (selected != null) {
                                    val faceIndex = selectedFaceIndex
                                    discardStagedOnDismiss = false
                                    facePickerVisible = false
                                    execute(selectNewestAfter = true) {
                                        controller.importSelectedFace(selected, faceIndex)
                                    }
                                }
                            },
                            enabled = !busy,
                            recommended = true,
                        ),
                )
            }
        }

        val systemUiUnavailable =
            promptMessage?.code == FontOperationCode.TIMEOUT
        OverlayDialog(
            show = promptMessage != null,
            backgroundModifier = dialogBackgroundModifier,
            backgroundColor = dialogBackgroundColor,
            materialStroke = dialogBlurEnabled,
            title =
                if (systemUiUnavailable) {
                    Locals.Dialog.SYSTEM_UI_UNAVAILABLE_TITLE
                } else {
                    Locals.Dialog.OPERATION_INCOMPLETE
                },
            summary =
                if (systemUiUnavailable) {
                    Locals.Dialog.SYSTEM_UI_UNAVAILABLE_SUMMARY
                } else {
                    promptMessage?.message
                },
            onDismissRequest = { promptMessage = null },
            onDismissFinished = { promptMessage = null },
        ) {
            DialogButtonBar(
                negative =
                    DialogButtonBarAction(
                        text = Locals.Dialog.CLOSE,
                        onClick = { promptMessage = null },
                    ),
                positive =
                    DialogButtonBarAction(
                        text = Locals.Dialog.CONFIRM,
                        onClick = { promptMessage = null },
                        recommended = true,
                    ),
            )
        }

        OverlayDialog(
            show = pendingDeleteHistoryId != null,
            backgroundModifier = dialogBackgroundModifier,
            backgroundColor = dialogBackgroundColor,
            materialStroke = dialogBlurEnabled,
            title = Locals.Dialog.DELETE_HISTORY_TITLE,
            summary = Locals.Dialog.DELETE_HISTORY_SUMMARY,
            onDismissRequest = { pendingDeleteHistoryId = null },
            onDismissFinished = { pendingDeleteHistoryId = null },
        ) {
            DialogButtonBar(
                negative =
                    DialogButtonBarAction(
                        text = Locals.Dialog.CANCEL,
                        onClick = { pendingDeleteHistoryId = null },
                    ),
                positive =
                    DialogButtonBarAction(
                        text = Locals.Ui.REMOVE,
                        onClick = {
                            val id = pendingDeleteHistoryId
                            if (id != null) {
                                pendingDeleteHistoryId = null
                                execute(refreshFontAfterSuccess = true) {
                                    controller.removeHistoryFont(id)
                                }
                            }
                        },
                        recommended = true,
                    ),
            )
        }

        OverlayDialog(
            show = pendingReset,
            backgroundModifier = dialogBackgroundModifier,
            backgroundColor = dialogBackgroundColor,
            materialStroke = dialogBlurEnabled,
            title = Locals.Dialog.RESET_TITLE,
            summary = Locals.Dialog.RESET_SUMMARY,
            onDismissRequest = { pendingReset = false },
            onDismissFinished = { pendingReset = false },
        ) {
            DialogButtonBar(
                negative =
                    DialogButtonBarAction(
                        text = Locals.Dialog.CANCEL,
                        onClick = { pendingReset = false },
                    ),
                positive =
                    DialogButtonBarAction(
                        text = Locals.Ui.RESET,
                        onClick = {
                            pendingReset = false
                            execute(refreshFontAfterSuccess = true) {
                                controller.reset()
                            }
                        },
                        recommended = true,
                    ),
            )
        }
    }
}

@Composable
private fun MarqueeRadioButtonPreference(
    title: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
    summary: String? = null,
    emphasized: Boolean = false,
    enabled: Boolean = true,
    endActions: (@Composable RowScope.() -> Unit)? = null,
) {
    BasicComponent(
        startAction = {
            Row {
                RadioButton(
                    modifier = Modifier.padding(end = 5.dp),
                    selected = selected,
                    onClick = null,
                    enabled = enabled,
                    colors = RadioButtonDefaults.radioButtonColors(),
                )
            }
        },
        endActions = {
            endActions?.let {
                Row(
                    modifier =
                        Modifier
                            .padding(end = 8.dp)
                            .align(Alignment.CenterVertically)
                            .weight(1f, fill = false),
                ) {
                    it()
                }
            }
        },
        onClick = onClick?.takeIf { enabled },
        role = Role.RadioButton,
        enabled = enabled,
    ) {
        MarqueeText(
            text = title,
            modifier = Modifier.fillMaxWidth(),
            style = COUITheme.textStyles.headlineXS,
            color =
                if (enabled) {
                    if (emphasized) {
                        COUITheme.colorScheme.primary
                    } else {
                        COUITheme.colorScheme.labelPrimary
                    }
                } else {
                    COUITheme.colorScheme.disabledNeutral
                },
            spacing = 40.dp,
        )
        summary?.let {
            Text(
                text = it,
                style = COUITheme.textStyles.bodyS,
                color =
                    if (enabled) {
                        COUITheme.colorScheme.labelSecondary
                    } else {
                        COUITheme.colorScheme.disabledNeutral
                    },
            )
        }
    }
}

@Composable
private fun rememberPageBackdrop(): LayerBackdrop? {
    if (!isRuntimeShaderSupported()) return null
    val surfaceColor = COUITheme.colorScheme.backgroundWithCard
    return rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }
}

private data class PromptMessage(
    val message: String,
    val code: FontOperationCode? = null,
)

private data class InitialUiState(
    val appVersion: String,
    val hideDesktopIcon: Boolean,
    val lastFontPickerUri: String?,
)

private data class RefreshedRepositoryState(
    val history: List<FontHistoryEntry>,
    val selection: FontSelection,
    val activeHistoryId: String?,
    val systemFontName: String?,
)

private class OpenFontDocument : ActivityResultContract<String?, Uri?>() {
    override fun createIntent(context: Context, input: String?): Intent {
        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, FONT_PICKER_MIME_TYPES)
                if (!input.isNullOrBlank()) {
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, input.toUri())
                }
            }
        return intent
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

private fun rememberFontPickerUri(
    uri: Uri,
    serializedUri: String,
    preferences: SharedPreferences,
    context: Context,
) {
    val previous = preferences.getString(KEY_LAST_FONT_PICKER_URI, null)
    val persisted =
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }.onFailure {
            OFontLog.w("持久化字体选择器位置失败", it)
        }.isSuccess
    if (!persisted) return
    preferences.edit { putString(KEY_LAST_FONT_PICKER_URI, serializedUri) }
    if (!previous.isNullOrBlank() && previous != serializedUri) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                previous.toUri(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }.onFailure {
            OFontLog.d("释放旧的字体选择器位置权限失败", it)
        }
    }
}

private val FONT_PICKER_MIME_TYPES =
    arrayOf(
        "font/ttf",
        "font/otf",
        "font/collection",
        "font/woff",
        "font/woff2",
        "application/font-sfnt",
        "application/font-woff",
        "application/font-woff2",
        "application/vnd.ms-opentype",
        "application/x-font-collection",
        "application/x-font-otf",
        "application/x-font-opentype",
        "application/x-font-sfnt",
        "application/x-font-ttc",
        "application/x-font-ttf",
        "application/x-font-truetype",
        "application/x-font-woff",
        "application/x-font-woff2",
    )
private const val FONT_PICKER_PREFERENCES_NAME = "font_picker"
private const val KEY_LAST_FONT_PICKER_URI = "last_font_uri"
private const val SYSTEM_DEFAULT_ENTRY_ID = "__system_default__"

private fun isSelectableHistoryId(
    id: String?,
    entries: List<FontHistoryEntry>,
): Boolean =
    id == SYSTEM_DEFAULT_ENTRY_ID ||
        (id != null && entries.any { it.id == id })

private const val REPOSITORY_URL =
    "https://github.com/lo0kie/OFont-lsposed"

private fun readCurrentSystemFontName(context: Context): String? =
    runCatching {
        Settings.System.getString(
            context.contentResolver,
            FontBridge.CURRENT_TYPEFACE_NAME_SETTING,
        )
    }.onFailure {
        OFontLog.w("读取当前应用字体失败", it)
    }.getOrNull()
        ?.trim()
        ?.takeUnless { it.isEmpty() || it == Locals.Message.SYSTEM_DEFAULT }

private fun buildFontSummary(
    entry: FontHistoryEntry,
): String = "${entry.mime} · ${formatFileSize(entry.sizeBytes)}"

private fun formatFileSize(bytes: Long): String {
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.coerceAtLeast(0L).toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    val formatted =
        if (unitIndex == 0) {
            value.toLong().toString()
        } else {
            String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
        }
    return "$formatted ${units[unitIndex]}"
}

private fun desktopIconAlias(context: Context): ComponentName =
    ComponentName(
        context.packageName,
        "${FontSettingsActivity::class.java.packageName}.LauncherActivity",
    )

private fun isDesktopIconHidden(context: Context): Boolean =
    context.packageManager.getComponentEnabledSetting(desktopIconAlias(context)) ==
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED

private fun setDesktopIconHidden(context: Context, hidden: Boolean): Result<Unit> =
    runCatching {
        context.packageManager.setComponentEnabledSetting(
            desktopIconAlias(context),
            if (hidden) {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            },
            PackageManager.DONT_KILL_APP,
        )
    }

