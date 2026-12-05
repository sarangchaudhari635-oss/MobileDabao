package com.mobiledabao.core.error

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Central error hierarchy for MobileDabao.
 */
sealed class AppError(
    open val code: String,
    open val userMessage: String,
    open val technicalDetail: String? = null,
    val timestampEpochMs: Long = System.currentTimeMillis()
) {
    data class PermissionDenied(
        val missingPermissions: List<String>,
        override val userMessage: String = "Required runtime permission(s) not granted."
    ) : AppError(
        code = "ERR_PERMISSION_DENIED",
        userMessage = userMessage,
        technicalDetail = "Missing: ${missingPermissions.joinToString(", ")}"
    )

    data class HardwareUnavailable(
        val subsystem: String,
        override val userMessage: String,
        override val technicalDetail: String? = null
    ) : AppError(
        code = "ERR_HARDWARE_UNAVAILABLE",
        userMessage = userMessage,
        technicalDetail = technicalDetail ?: subsystem
    )

    data class NotImplemented(
        val featureName: String,
        val targetMilestone: String
    ) : AppError(
        code = "ERR_NOT_IMPLEMENTED",
        userMessage = "$featureName is not implemented yet ($targetMilestone).",
        technicalDetail = "Feature intentionally disabled until $targetMilestone."
    )

    data class UsbTransport(
        override val code: String = "ERR_USB_TRANSPORT",
        override val userMessage: String,
        override val technicalDetail: String? = null
    ) : AppError(code, userMessage, technicalDetail)

    data class Database(
        override val userMessage: String,
        override val technicalDetail: String? = null
    ) : AppError("ERR_DATABASE", userMessage, technicalDetail)

    data class Unexpected(
        override val userMessage: String,
        override val technicalDetail: String? = null
    ) : AppError("ERR_UNEXPECTED", userMessage, technicalDetail)
}

class ErrorHandler {
    private val _recentErrors = MutableStateFlow<List<AppError>>(emptyList())
    val recentErrors: StateFlow<List<AppError>> = _recentErrors.asStateFlow()

    fun report(error: AppError) {
        _recentErrors.update { existing ->
            (listOf(error) + existing).take(MAX_RETAINED_ERRORS)
        }
    }

    fun clear() {
        _recentErrors.value = emptyList()
    }

    companion object {
        private const val MAX_RETAINED_ERRORS = 50
    }
}
