package com.mobiledabao.core.config

import com.mobiledabao.BuildConfig

data class AppConfig(
    val appName: String = "MobileDabao",
    val versionName: String = BuildConfig.VERSION_NAME,
    val versionCode: Int = BuildConfig.VERSION_CODE,
    val targetMilestone: String = "Milestone 1 (Foundation & Architecture)",
    val protocolVersion: Int = 1,
    val defaultUsbTimeoutMs: Int = 2000,
    val maxFramePayloadBytes: Int = 1024,
    val dabaoUsbVendorId: Int = 0x1D50,
    val dabaoUsbBootloaderPid: Int = 0x6196,
    val dabaoUsbRuntimePid: Int = 0x6197
)
