package com.mobiledabao.hardware

import com.mobiledabao.core.model.FeatureAvailabilityState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HardwareSubmoduleStatus(
    val name: String,
    val availability: FeatureAvailabilityState,
    val hardwareNote: String
)

data class HardwareLabState(
    val moduleStatus: FeatureAvailabilityState = FeatureAvailabilityState.NOT_IMPLEMENTED,
    val safetyNotice: String = "Dabao I/O is strictly 3.3V-only (NOT 5V tolerant). Internal pull-downs are unsupported. PC13 is reserved for PROG/USB re-enumeration; PB13/PB14 default to UART2 console.",
    val submodules: List<HardwareSubmoduleStatus> = listOf(
        HardwareSubmoduleStatus("GPIO Laboratory", FeatureAvailabilityState.HARDWARE_REQUIRED, "Exposed PB/PC pins (3.3V only); Milestone 7"),
        HardwareSubmoduleStatus("BIO Co-Processor Lab", FeatureAvailabilityState.HARDWARE_REQUIRED, "4x 700 MHz PicoRV32 cores; Milestone 7"),
        HardwareSubmoduleStatus("SPI / I2C / UART Diagnostics", FeatureAvailabilityState.HARDWARE_REQUIRED, "I2C0 (PB11/12), SPI2 (PC0-3), UART2 (PB13/14); Milestone 7"),
        HardwareSubmoduleStatus("Hardware Crypto Engine", FeatureAvailabilityState.HARDWARE_REQUIRED, "AES / SHA / PKE blocks pending hal inspection; Milestone 7"),
        HardwareSubmoduleStatus("TRNG Health Testing", FeatureAvailabilityState.HARDWARE_REQUIRED, "On-chip ring-oscillator TRNG; Milestone 7")
    )
)

class HardwareLabRepository {
    private val _state = MutableStateFlow(HardwareLabState())
    val state: StateFlow<HardwareLabState> = _state.asStateFlow()
}
