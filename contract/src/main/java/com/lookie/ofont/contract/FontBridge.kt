package com.lookie.ofont.contract

object FontBridge {
    const val MODULE_PACKAGE = "io.github.lo0kie.ofont"
    const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    const val SYSTEM_UI_APPLICATION_CLASS =
        "com.android.systemui.application.impl.SystemUIApplicationImpl"

    const val PROVIDER_AUTHORITY = "$MODULE_PACKAGE.fonts"
    const val CONFIG_PATH = "config"
    const val FONT_FILE_PATH = "font"
    const val CONFIG_URI = "content://$PROVIDER_AUTHORITY/$CONFIG_PATH"
    const val FONT_FILE_URI = "content://$PROVIDER_AUTHORITY/$FONT_FILE_PATH"

    const val ACTION_APPLY_FONT = "$MODULE_PACKAGE.action.APPLY"
    const val ACTION_RESTORE_DEFAULT = "$MODULE_PACKAGE.action.RESTORE"
    const val EXTRA_REQUEST_ID = "$MODULE_PACKAGE.extra.REQUEST_ID"
    const val EXTRA_TOKEN = "$MODULE_PACKAGE.extra.TOKEN"

    const val COLUMN_ENABLED = "enabled"
    const val COLUMN_FONT_NAME = "font_name"
    const val COLUMN_MIME = "mime"
    const val COLUMN_HAS_FONT = "has_font"
    const val COLUMN_TOKEN = "token"

    const val CUSTOM_FONT_FILE_NAME = "Customized-Regular.ttf"
    const val CURRENT_TYPEFACE_SETTING = "current_typeface"
    const val CURRENT_TYPEFACE_NAME_SETTING = "current_typeface_name"
    const val DEFAULT_FONT_PACKAGE = "com.monotype.android.font.system.default.font"

    const val FONT_OPERATION_STATE_SETTING = "oplus_font_override_state"
    const val FONT_OPERATION_CODE_SETTING = "oplus_font_override_code"
    const val FONT_OPERATION_REQUEST_SETTING = "oplus_font_override_request"
    const val FONT_OPERATION_TIME_SETTING = "oplus_font_override_time"
    const val FONT_OPERATION_MESSAGE_SETTING = "oplus_font_override_message"

    const val FONT_OPERATION_STATE_OK = "ok"
    const val FONT_OPERATION_STATE_ERROR = "error"
}

