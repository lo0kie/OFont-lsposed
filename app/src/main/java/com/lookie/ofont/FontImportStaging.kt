package com.lookie.ofont

sealed interface FontImportStaging {
    data class Ready(val selection: FontSelection) : FontImportStaging

    data class NeedsFaceSelection(val collection: StagedFontCollection) : FontImportStaging
}
