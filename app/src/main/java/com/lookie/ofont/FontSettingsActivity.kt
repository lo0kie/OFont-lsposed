package com.lookie.ofont

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lookie.ofont.contract.Locals
import com.lookie.ofont.contract.SfntFormat
import com.lookie.ofont.log.OFontLog
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.ButtonPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.RadioButtonPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import io.github.suqi8.coui.kmp.window.WindowDialog
import kotlinx.coroutines.launch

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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            OFontTheme {
                FontSettingsScreen()
            }
        }
    }
}

@Composable
private fun OFontTheme(content: @Composable () -> Unit) {
    val controller = remember { ThemeController(ColorSchemeMode.System) }
    COUITheme(
        controller = controller,
        content = content,
    )
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
private fun FontSettingsScreen() {
    val context = LocalContext.current
    val repository = remember { FontSelectionRepository(context.applicationContext) }
    val controller = remember { FontSettingsController(context.applicationContext) }
    val appVersion =
        remember(context) {
            runCatching {
                context.packageManager
                    .getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(0),
                    ).versionName
            }.onFailure {
                OFontLog.d("读取应用版本失败", it)
            }.getOrNull().orEmpty().ifBlank { Locals.Ui.UNKNOWN_VERSION }
        }
    val scope = rememberCoroutineScope()
    var selection by remember { mutableStateOf(repository.snapshot()) }
    var busy by remember { mutableStateOf(false) }
    var promptMessage by remember { mutableStateOf<String?>(null) }
    var facePickerVisible by remember { mutableStateOf(false) }
    var discardStagedOnDismiss by remember { mutableStateOf(false) }
    var stagedCollection by remember { mutableStateOf<StagedFontCollection?>(null) }
    var selectedFaceIndex by remember { mutableStateOf(0) }
    var hideDesktopIcon by remember(context) { mutableStateOf(isDesktopIconHidden(context)) }
    val scrollState = rememberScrollState()
    val scrollBarAdapter = rememberScrollBarAdapter(scrollState)

    fun execute(block: suspend () -> FontActionResult) {
        scope.launch {
            busy = true
            val result = block()
            selection = repository.snapshot()
            busy = false
            if (result !is FontActionResult.Success) {
                promptMessage = result.message
            }
        }
    }

    val fontPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    busy = true
                    when (val outcome = controller.importAndApply(uri)) {
                        is FontImportOutcome.Completed -> {
                            val result = outcome.result
                            if (result !is FontActionResult.Success) {
                                promptMessage = result.message
                            }
                        }

                        is FontImportOutcome.NeedsFaceSelection -> {
                            stagedCollection = outcome.collection
                            facePickerVisible = true
                            discardStagedOnDismiss = true
                            selectedFaceIndex = outcome.collection.faces.first().index
                        }

                        is FontImportOutcome.ImportFailed -> {
                            promptMessage = outcome.message
                        }
                    }
                    selection = repository.snapshot()
                    busy = false
                }
            }
        }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = Locals.App.NAME,
                largeTitle = Locals.App.NAME,
                actions = {
                    TextButton(
                        text = Locals.Ui.RESET,
                        onClick = {
                            execute { controller.reset() }
                        },
                        enabled = selection.hasFont && !busy,
                        minWidth = ButtonDefaults.MinWidthSmall,
                        minHeight = ButtonDefaults.MinHeightSmall,
                        colors = ButtonDefaults.textButtonColorsBorderless(),
                        insideMargin = ButtonDefaults.InsideMarginSmall,
                        textStyle = ButtonDefaults.textStyleSmall(),
                    )
                },
            )
        },
    ) { paddingValues ->
        CompositionLocalProvider(LocalOverscrollFactory provides null) {
            Box(
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .scrollEndHaptic()
                            .overScrollVertical()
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
                        PreferenceCategory(title = Locals.Ui.CURRENT_FONT)
                        Card(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = COUILayoutGrid.CardMarginHorizontal)
                                    .padding(bottom = COUILayoutGrid.CardMarginHorizontal),
                        ) {
                            CardListGroup {
                                item(key = "font") {
                                    ButtonPreference(
                                        title = selection.fontName ?: Locals.Ui.NO_FONT_SELECTED,
                                        summary =
                                            if (selection.hasFont) {
                                                selection.mime ?: SfntFormat.TTF.mimeType
                                            } else {
                                                null
                                            },
                                        buttonText =
                                            if (selection.hasFont) {
                                                Locals.Ui.CHANGE
                                            } else {
                                                Locals.Ui.SELECT
                                            },
                                        onButtonClick = {
                                            fontPicker.launch(FONT_PICKER_MIME_TYPES)
                                        },
                                        enabled = !busy,
                                    )
                                }
                            }
                        }

                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = COUILayoutGrid.CardMarginHorizontal,
                                        top = COUILayoutGrid.GutterExpanded,
                                        end = COUILayoutGrid.CardMarginHorizontal,
                                    ),
                            contentAlignment = Alignment.Center,
                        ) {
                            TextButton(
                                text = if (busy) Locals.Ui.PROCESSING else Locals.Ui.APPLY_FONT,
                                onClick = {
                                    execute { controller.applyFont() }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = selection.hasFont && !busy,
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
                                            setDesktopIconHidden(context, hidden)
                                                .onSuccess { hideDesktopIcon = hidden }
                                                .onFailure {
                                                    OFontLog.w(
                                                        "切换桌面图标显示状态失败：hidden=$hidden",
                                                        it,
                                                    )
                                                    promptMessage =
                                                        Locals.format(
                                                            Locals.AppError.DESKTOP_ICON_TOGGLE_FAILED,
                                                            "detail" to
                                                                (it.message
                                                                    ?: it.javaClass.simpleName),
                                                        )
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
                                                        Uri.parse(REPOSITORY_URL),
                                                    ),
                                                )
                                            }.onFailure {
                                                OFontLog.w("打开仓库地址失败", it)
                                            }
                                        },
                                    )
                                }
                                item(key = "uninstall-note") {
                                    BasicComponent(
                                        title = Locals.Ui.UNINSTALL_NOTE_TITLE,
                                        summary = Locals.Ui.UNINSTALL_NOTE_SUMMARY,
                                    )
                                }
                            }
                        }
                    }
                }
                VerticalScrollBar(
                    adapter = scrollBarAdapter,
                    modifier =
                        Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight(),
                )
            }
        }

        WindowDialog(
            show = facePickerVisible,
            title = Locals.Dialog.SELECT_FACE_TITLE,
            onDismissRequest = {
                if (!busy) {
                    facePickerVisible = false
                }
            },
            onDismissFinished = {
                if (stagedCollection != null) {
                    val shouldDiscard = discardStagedOnDismiss
                    stagedCollection = null
                    discardStagedOnDismiss = false
                    if (shouldDiscard) {
                        scope.launch { controller.discardStagedImport() }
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
                                    RadioButtonPreference(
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
                            text = Locals.Dialog.IMPORT_AND_APPLY,
                            onClick = {
                                val selected = stagedCollection
                                if (selected != null) {
                                    val faceIndex = selectedFaceIndex
                                    discardStagedOnDismiss = false
                                    facePickerVisible = false
                                    execute {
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
            promptMessage == Locals.Message.SYSTEM_UI_UNAVAILABLE
        WindowDialog(
            show = promptMessage != null,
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
                    promptMessage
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
    }
}

private val FONT_PICKER_MIME_TYPES =
    arrayOf(
        "font/ttf",
        "font/otf",
        "font/collection",
        "font/woff",
        "font/woff2",
    )

private const val REPOSITORY_URL =
    "https://github.com/lo0kie/OFont-lsposed"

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

