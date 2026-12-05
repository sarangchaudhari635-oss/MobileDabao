package com.mobiledabao.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.mobiledabao.audit.AuditRepository
import com.mobiledabao.audit.MobileDabaoDatabase
import com.mobiledabao.ble.BleRepository
import com.mobiledabao.core.capabilities.DeviceCapabilityRegistry
import com.mobiledabao.core.config.AppConfig
import com.mobiledabao.core.error.ErrorHandler
import com.mobiledabao.core.logging.LogSink
import com.mobiledabao.core.logging.StructuredLogEntry
import com.mobiledabao.core.logging.StructuredLogger
import com.mobiledabao.core.model.LogicalModuleId
import com.mobiledabao.core.permissions.PermissionManager
import com.mobiledabao.hardware.HardwareLabRepository
import com.mobiledabao.hid.HidRepository
import com.mobiledabao.reports.ReportsRepository
import com.mobiledabao.settings.SettingsRepository
import com.mobiledabao.usb.UsbRepository
import com.mobiledabao.wifi.WifiRepository

/**
 * Manual dependency container keeping module boundaries explicit without reflection overhead.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val appConfig = AppConfig()
    val errorHandler = ErrorHandler()

    private val database: MobileDabaoDatabase = Room.databaseBuilder(
        appContext,
        MobileDabaoDatabase::class.java,
        "mobiledabao.db"
    ).build()

    val auditRepository = AuditRepository(
        auditDao = database.auditDao(),
        logEventDao = database.logEventDao(),
        errorHandler = errorHandler
    )

    val logger = StructuredLogger(
        logcatEnabled = true,
        externalSink = object : LogSink {
            override fun append(entry: StructuredLogEntry) {
                auditRepository.append(entry)
            }
        }
    )

    val settingsRepository = SettingsRepository(appContext)
    val permissionManager = PermissionManager(appContext)
    val capabilityRegistry = DeviceCapabilityRegistry(appContext, permissionManager, logger)
    val usbRepository = UsbRepository(appContext, logger, errorHandler, settingsRepository)
    val wifiRepository = WifiRepository(appContext, permissionManager)
    val bleRepository = BleRepository(appContext, permissionManager)
    val hidRepository = HidRepository()
    val hardwareLabRepository = HardwareLabRepository()
    val reportsRepository = ReportsRepository()
}

class MobileDabaoApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.logger.info(
            LogicalModuleId.CORE,
            "MobileDabao application initialized",
            "version=${container.appConfig.versionName}"
        )
    }
}
