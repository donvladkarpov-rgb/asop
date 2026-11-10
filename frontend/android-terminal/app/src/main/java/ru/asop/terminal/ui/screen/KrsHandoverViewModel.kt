package ru.asop.terminal.ui.screen

import androidx.lifecycle.ViewModel
import android.util.Log
import dagger.hilt.android.lifecycle.HiltViewModel
import ru.asop.terminal.krs.KrsHandoverManager
import javax.inject.Inject

@HiltViewModel
class KrsHandoverViewModel @Inject constructor(
    private val handoverManager: KrsHandoverManager
) : ViewModel() {

    fun start() {
        Log.d("KrsHandoverVM", "start() called")
        handoverManager.start()
    }

    fun stop() {
        Log.d("KrsHandoverVM", "stop() called")
        handoverManager.stop()
    }

    override fun onCleared() {
        super.onCleared()
        Log.d("KrsHandoverVM", "onCleared()")
        handoverManager.stop()
    }
}
