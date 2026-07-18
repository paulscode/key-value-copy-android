package com.paulscode.keyvaluecopy.ui.pair

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.paulscode.keyvaluecopy.pairing.PairPhase
import com.paulscode.keyvaluecopy.pairing.PairResult
import com.paulscode.keyvaluecopy.pairing.PairingCoordinator
import com.paulscode.keyvaluecopy.net.PairingPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class PairUiState(
    val scanning: Boolean = true,
    val payload: PairingPayload? = null,
    val label: String = "",
    val phase: PairPhase? = null,
    val error: String? = null,
    val done: Boolean = false,
)

class PairViewModel(
    private val coordinator: PairingCoordinator,
    defaultLabel: String,
) : ViewModel() {
    private val _state = MutableStateFlow(PairUiState(label = defaultLabel))
    val state: StateFlow<PairUiState> = _state

    /** A scanned/typed code; ignored once we have a payload or are pairing. */
    fun onCodeDetected(text: String) {
        if (_state.value.payload != null || _state.value.phase != null) return
        val payload = coordinator.parsePayload(text) ?: return
        _state.value = _state.value.copy(scanning = false, payload = payload, error = null)
    }

    fun onManualEntry(text: String) {
        val payload = coordinator.parsePayload(text)
        if (payload == null) {
            _state.value = _state.value.copy(error = "That doesn't look like a valid pairing code.")
        } else {
            _state.value = _state.value.copy(scanning = false, payload = payload, error = null)
        }
    }

    fun onLabelChange(v: String) { _state.value = _state.value.copy(label = v) }

    fun rescan() {
        _state.value = _state.value.copy(scanning = true, payload = null, error = null, phase = null)
    }

    fun startPairing() {
        val payload = _state.value.payload ?: return
        val label = _state.value.label.ifBlank { "Android device" }
        _state.value = _state.value.copy(error = null, phase = PairPhase.StartingTor)
        viewModelScope.launch {
            when (val r = coordinator.pair(payload, label) { phase ->
                _state.value = _state.value.copy(phase = phase)
            }) {
                is PairResult.Success -> _state.value = _state.value.copy(done = true, phase = PairPhase.Done)
                is PairResult.Failure -> _state.value = _state.value.copy(error = r.message, phase = null)
                is PairResult.Progress -> Unit
            }
        }
    }
}
