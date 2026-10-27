package ru.asop.terminal.krs

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Bus для связи HCE-сервиса (работает в процессе приложения, но вне ViewModel)
 * с UI-слоем.
 */
object KrsHandoverBus {

    /** Auth-запрос, полученный по NFC от KRS-приложения. */
    val authRequest = MutableSharedFlow<KrsAuthRequest>(extraBufferCapacity = 1)

    /** Состояние handover для UI. */
    val state = MutableStateFlow<HandoverState>(HandoverState.Idle)

    sealed class HandoverState {
        object Idle : HandoverState()
        object WaitingNfc : HandoverState()
        object NfcConnected : HandoverState()
        object BluetoothConnected : HandoverState()
        object Authenticating : HandoverState()
        data class Transferring(val progress: Int, val total: Int) : HandoverState()
        data class Success(val paymentsCount: Int) : HandoverState()
        data class Error(val message: String) : HandoverState()
    }
}
