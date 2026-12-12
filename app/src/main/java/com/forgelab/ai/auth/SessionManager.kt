package com.forgelab.ai.auth

import android.content.Context
import com.forgelab.ai.core.Authorizer
import com.forgelab.ai.core.KeystoreCipher
import com.forgelab.ai.core.Role
import com.forgelab.ai.data.db.UserEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ActiveSession(
    val user: UserEntity,
    val sessionId: String,
    val token: String,
    val deviceName: String
) {
    val role: Role get() = user.role
}

/** In-memory session state plus an encrypted, revocable resume token. */
class SessionManager(private val context: Context, private val cipher: KeystoreCipher) {

    private val prefs = context.getSharedPreferences("forgelab_session", Context.MODE_PRIVATE)
    private val _session = MutableStateFlow<ActiveSession?>(null)
    val session: StateFlow<ActiveSession?> = _session
    val current: ActiveSession? get() = _session.value
    val authorizer = Authorizer { _session.value?.role }

    fun set(session: ActiveSession) {
        _session.value = session
        prefs.edit().putString(KEY_TOKEN, cipher.encrypt(session.token)).apply()
    }

    fun clear() {
        _session.value = null
        prefs.edit().remove(KEY_TOKEN).apply()
    }

    fun storedToken(): String? {
        val enc = prefs.getString(KEY_TOKEN, null) ?: return null
        return runCatching { cipher.decrypt(enc) }.getOrNull()
    }

    fun deviceName(): String = android.os.Build.MODEL ?: "Android device"

    companion object {
        private const val KEY_TOKEN = "resume_token"
    }
}
