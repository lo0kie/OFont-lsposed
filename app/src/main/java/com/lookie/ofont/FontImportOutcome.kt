package com.lookie.ofont

import com.lookie.ofont.contract.FontOperationCode

sealed interface FontImportOutcome {
    data class Completed(val result: FontActionResult) : FontImportOutcome

    data class NeedsFaceSelection(val collection: StagedFontCollection) : FontImportOutcome

    data class ImportFailed(
        val message: String,
        val code: FontOperationCode = FontOperationCode.IMPORT_FAILED,
    ) : FontImportOutcome
}
