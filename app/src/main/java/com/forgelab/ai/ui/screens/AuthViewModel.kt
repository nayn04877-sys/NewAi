package com.forgelab.ai.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.forgelab.ai.core.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed class AuthState {
    data object Loading : AuthState()
    data object NeedsSetup : AuthState()
    data object LoggedOut : AuthState()
    data class LoggedIn(val username: String, val role: String) : AuthState()
}

class AuthViewModel(private val graph: AppGraph) : ViewModel() {

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    init { bootstrap() }

    private fun bootstrap() {
        viewModelScope.launch {
            val restored = graph.auth.restoreSession()
            _state.value = when {
                restored -> graph.sessions.current?.let { AuthState.LoggedIn(it.user.username, it.role.label) } ?: AuthState.LoggedOut
                graph.auth.needsOwnerSetup() -> AuthState.NeedsSetup
                else -> AuthState.LoggedOut
            }
        }
    }

    fun createOwner(username: String, displayName: String, password: String, confirm: String) {
        if (password != confirm) { _error.value = "Passwords do not match"; return }
        _busy.value = true
        viewModelScope.launch {
            val result = graph.auth.bootstrapOwner(username, displayName, password)
            result.onSuccess { _state.value = AuthState.LoggedIn(it.user.username, it.role.label) }
                .onFailure { _error.value = it.message }
            _busy.value = false
        }
    }

    fun login(username: String, password: String) {
        if (username.isBlank() || password.isEmpty()) { _error.value = "Username and password are required"; return }
        _busy.value = true
        viewModelScope.launch {
            graph.auth.login(username, password)
                .onSuccess { _state.value = AuthState.LoggedIn(it.user.username, it.role.label) }
                .onFailure { _error.value = it.message ?: "Login failed" }
            _busy.value = false
        }
    }

    fun logout() {
        _busy.value = true
        viewModelScope.launch {
            runCatching { graph.ssh.disconnect() }
            graph.auth.logout()
            _state.value = graph.auth.needsOwnerSetup().let { if (it) AuthState.NeedsSetup else AuthState.LoggedOut }
            _busy.value = false
        }
    }

    fun clearError() { _error.value = null }
}
