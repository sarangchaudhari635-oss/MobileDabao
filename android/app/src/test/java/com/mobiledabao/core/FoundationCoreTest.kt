package com.mobiledabao.core

import com.mobiledabao.core.error.AppError
import com.mobiledabao.core.error.ErrorHandler
import com.mobiledabao.core.logging.LogLevel
import com.mobiledabao.core.logging.StructuredLogger
import com.mobiledabao.core.model.FeatureAvailabilityState
import com.mobiledabao.core.model.LogicalModuleId
import com.mobiledabao.hid.HidRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundationCoreTest {
    @Test
    fun `structured logger retains entries without android logcat`() {
        val logger = StructuredLogger(logcatEnabled = false)
        logger.info(LogicalModuleId.CORE, "boot", "ok")
        logger.warn(LogicalModuleId.USB, "probe", "none")

        val entries = logger.entries.value
        assertEquals(2, entries.size)
        assertEquals(LogLevel.WARN, entries.first().level)
    }

    @Test
    fun `error handler records and clears errors`() {
        val handler = ErrorHandler()
        handler.report(AppError.NotImplemented("Wi-Fi Scan", "Milestone 4"))
        assertEquals(1, handler.recentErrors.value.size)

        handler.clear()
        assertTrue(handler.recentErrors.value.isEmpty())
    }

    @Test
    fun `hid repository starts not verified and not implemented`() {
        val hid = HidRepository()
        assertEquals(FeatureAvailabilityState.NOT_VERIFIED, hid.state.value.verificationStatus)
        assertEquals(FeatureAvailabilityState.NOT_IMPLEMENTED, hid.state.value.implementationStatus)
    }
}
