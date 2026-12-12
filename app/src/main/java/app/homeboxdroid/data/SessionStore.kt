package app.homeboxdroid.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Session(
    val serverUrl: String = "",
    val token: String = "",
    val flavor: ApiFlavor = ApiFlavor.LEGACY,
    val username: String = "",
) {
    val loggedIn: Boolean get() = token.isNotBlank() && serverUrl.isNotBlank()

    private val itemsSegment get() = if (flavor == ApiFlavor.ENTITIES) "entities" else "items"

    fun attachmentUrl(itemId: String, attachmentId: String): String =
        "$serverUrl/api/v1/$itemsSegment/$itemId/attachments/$attachmentId"
}

/** Persists server address + token in app-private SharedPreferences. */
class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Session> = _state.asStateFlow()
    val current: Session get() = _state.value

    private fun load() = Session(
        serverUrl = prefs.getString("serverUrl", "") ?: "",
        token = prefs.getString("token", "") ?: "",
        flavor = runCatching { ApiFlavor.valueOf(prefs.getString("flavor", "LEGACY") ?: "LEGACY") }
            .getOrDefault(ApiFlavor.LEGACY),
        username = prefs.getString("username", "") ?: "",
    )

    fun update(s: Session) {
        prefs.edit()
            .putString("serverUrl", s.serverUrl)
            .putString("token", s.token)
            .putString("flavor", s.flavor.name)
            .putString("username", s.username)
            .apply()
        _state.value = s
    }
}
