package ru.asop.terminal.ui.screen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import ru.asop.terminal.krs.KrsHandoverManager
import javax.inject.Inject

@HiltViewModel
class KrsHandoverViewModel @Inject constructor(
    private val handoverManager: KrsHandoverManager
) : ViewModel() {

    fun start() {
        viewModelScope.launch {
            handoverManager.start()
        }
    }

    fun stop() {
        viewModelScope.launch {
            handoverManager.stop()
        }
    }

    override fun onCleared() {
        super.onCleared()
        handoverManager.stop()
    }
}
