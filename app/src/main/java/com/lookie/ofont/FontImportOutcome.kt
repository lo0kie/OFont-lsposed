package com.lookie.ofont

sealed interface FontImportOutcome {
    data class Completed(val result: FontActionResult) : FontImportOutcome

    data class NeedsFaceSelection(val collection: StagedFontCollection) : FontImportOutcome

    data class ImportFailed(val message: String) : FontImportOutcome
}
