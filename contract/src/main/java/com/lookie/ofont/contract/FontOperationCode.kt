package com.lookie.ofont.contract

enum class FontOperationCode(val value: String) {
    OK("ok"),
    IMPORT_FAILED("import_failed"),
    SEND_FAILED("send_failed"),
    TIMEOUT("timeout"),
    BUSY("busy"),
    UNAUTHORIZED("unauthorized"),
    CONFIG_UNAVAILABLE("config_unavailable"),
    TAKEOVER_DISABLED("takeover_disabled"),
    NO_FONT_SELECTED("no_font_selected"),
    UNKNOWN_OPERATION("unknown_operation"),
    FONT_READ_FAILED("font_read_failed"),
    FONT_WRITE_FAILED("font_write_failed"),
    SYSTEM_CONFIG_FAILED("system_config_failed"),
    INTERNAL_ERROR("internal_error"),
    ;

    companion object {
        fun fromValue(value: String?): FontOperationCode? =
            entries.firstOrNull { code -> code.value == value }
    }
}
