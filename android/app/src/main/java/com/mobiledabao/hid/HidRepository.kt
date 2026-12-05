package com.mobiledabao.hid

import com.mobiledabao.core.model.FeatureAvailabilityState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HidModuleState(
    val verificationStatus: FeatureAvailabilityState = FeatureAvailabilityState.NOT_VERIFIED,
    val implementationStatus: FeatureAvailabilityState = FeatureAvailabilityState.NOT_IMPLEMENTED,
    val summary: String = "USB HID capability on Baochip-1x Dabao is NOT_VERIFIED. Stock Dabao firmware exposes UF2 Mass Storage and CDC-ACM serial only; HID descriptor feasibility will be investigated in Milestone 6."
)

class HidRepository {
    private val _state = MutableStateFlow(HidModuleState())
    val state: StateFlow<HidModuleState> = _state.asStateFlow()
}
