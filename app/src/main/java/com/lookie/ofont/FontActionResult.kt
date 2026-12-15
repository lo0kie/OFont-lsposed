package com.lookie.ofont

sealed interface FontActionResult {
    val message: String

    data class Success(override val message: String) : FontActionResult

    data class Failure(override val message: String) : FontActionResult
}
