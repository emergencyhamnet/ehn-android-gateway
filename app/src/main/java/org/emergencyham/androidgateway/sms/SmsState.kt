package org.emergencyham.androidgateway.sms

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SmsState(
    val receiveEnabled: Boolean = false,
    val sendEnabled: Boolean = false,
    val lastEvent: String = "SMS not initialized",
    val sentCount: Int = 0,
    val receivedCount: Int = 0,
)

internal fun SmsState.withRelayStatus(detail: String, blockedReason: String?): SmsState =
    if (blockedReason == EXISTING_NOTIFICATION_REASON) this else copy(lastEvent = detail)

object SmsRuntime {
    private val _state = MutableStateFlow(SmsState())
    val state: StateFlow<SmsState> = _state

    fun update(block: (SmsState) -> SmsState) {
        _state.value = block(_state.value)
    }
}

