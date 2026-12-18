package dev.zerotap.app.ui.mvi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Marcadores de contrato MVI. */
interface UiState
interface UiIntent
interface UiEffect

/**
 * ViewModel MVI base:
 *  - `state`   : StateFlow inmutable (única fuente de verdad de la UI).
 *  - `effects` : eventos únicos (Channel → Flow) para Snackbars, navegación, diálogos…
 *  - `onIntent`: ÚNICA entrada pública. La UI no llama a nada más.
 *  - `reduce`  : única forma de cambiar el estado (copy de un data class).
 */
abstract class MviViewModel<S : UiState, I : UiIntent, E : UiEffect>(initialState: S) : ViewModel() {

    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<S> = _state.asStateFlow()

    private val _effects = Channel<E>(Channel.BUFFERED)
    val effects: Flow<E> = _effects.receiveAsFlow()

    fun onIntent(intent: I) = handleIntent(intent)

    protected abstract fun handleIntent(intent: I)

    protected fun reduce(reducer: S.() -> S) = _state.update { it.reducer() }

    protected fun emitEffect(effect: E) {
        viewModelScope.launch { _effects.send(effect) }
    }
}
