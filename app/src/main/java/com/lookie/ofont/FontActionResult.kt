package com.lookie.ofont

import com.lookie.ofont.contract.FontOperationCode

sealed interface FontActionResult {
    val message: String
    val code: FontOperationCode

    data class Success(override val message: String) : FontActionResult {
        override val code: FontOperationCode = FontOperationCode.OK
    }

    data class Failure(
        override val message: String,
        override val code: FontOperationCode,
    ) : FontActionResult
}
