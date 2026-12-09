package com.saurav.pixelmusic.data.lastfm

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LastFmWebSessionStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val PREFS_NAME = "lastfm_web_session_secure"
        private const val FALLBACK_PREFS_NAME = "lastfm_web_session_fallback"
        private const val KEY_COOKIES_JSON = "cookies_json"
        private const val KEY_USERNAME = "username"
        private const val KEY_SESSION_EXPIRED = "session_expired"
        private const val KEY_AUTO_RELOGIN_ENABLED = "auto_relogin_enabled"
        private const val KEY_SAVED_LOGIN_ID = "saved_login_id"
        private const val KEY_SAVED_PASSWORD = "saved_password"
    }

    @Suppress("DEPRECATION")
    private val prefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse { error ->
            Timber.e(error, "Failed to open EncryptedSharedPreferences for Last.fm; falling back to private prefs")
            context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    private val _isLoggedInFlow = MutableStateFlow(computeIsLoggedIn())
    val isLoggedInFlow: StateFlow<Boolean> = _isLoggedInFlow.asStateFlow()

    private val _usernameFlow = MutableStateFlow(loadUsername())
    val usernameFlow: StateFlow<String> = _usernameFlow.asStateFlow()

    private val _sessionExpiredFlow = MutableStateFlow(loadSessionExpired())
    val sessionExpiredFlow: StateFlow<Boolean> = _sessionExpiredFlow.asStateFlow()

    private val _autoReloginEnabledFlow = MutableStateFlow(loadAutoReloginEnabled())
    val autoReloginEnabledFlow: StateFlow<Boolean> = _autoReloginEnabledFlow.asStateFlow()

    private fun computeIsLoggedIn(): Boolean {
        if (loadSessionExpired()) return false
        val cookies = getCookies()
        return !cookies["sessionid"].isNullOrBlank() && loadUsername().isNotBlank()
    }

    private fun loadUsername(): String =
        prefs.getString(KEY_USERNAME, "").orEmpty().trim()

    private fun loadSessionExpired(): Boolean =
        prefs.getBoolean(KEY_SESSION_EXPIRED, false)

    private fun loadAutoReloginEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_RELOGIN_ENABLED, false)

    @Synchronized
    fun getCookies(): Map<String, String> {
        val raw = prefs.getString(KEY_COOKIES_JSON, null) ?: return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = json.optString(key)
                    if (key.isNotBlank() && value.isNotBlank()) {
                        put(key, value)
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun getCookieHeader(): String =
        getCookies().entries.joinToString("; ") { "${it.key}=${it.value}" }

    fun getCsrfToken(): String? = getCookies()["csrftoken"]

    fun getUsername(): String = loadUsername()

    fun hasSession(): Boolean = computeIsLoggedIn()

    fun isSessionExpired(): Boolean = loadSessionExpired()

    fun isAutoReloginEnabled(): Boolean = loadAutoReloginEnabled()

    @Synchronized
    fun hasSavedCredentials(): Boolean {
        val loginId = prefs.getString(KEY_SAVED_LOGIN_ID, "").orEmpty().trim()
        val password = prefs.getString(KEY_SAVED_PASSWORD, "").orEmpty()
        return loginId.isNotBlank() && password.isNotBlank()
    }

    fun canAutoRelogin(): Boolean = isAutoReloginEnabled() && hasSavedCredentials()

    @Synchronized
    fun setAutoReloginEnabled(enabled: Boolean) {
        val editor = prefs.edit().putBoolean(KEY_AUTO_RELOGIN_ENABLED, enabled)
        if (!enabled) {
            editor.remove(KEY_SAVED_LOGIN_ID).remove(KEY_SAVED_PASSWORD)
        }
        editor.apply()
        _autoReloginEnabledFlow.value = enabled
    }

    @Synchronized
    fun saveCredentials(loginId: String, password: String) {
        val cleanLogin = loginId.trim()
        if (cleanLogin.isBlank() || password.isBlank()) return
        prefs.edit()
            .putString(KEY_SAVED_LOGIN_ID, cleanLogin)
            .putString(KEY_SAVED_PASSWORD, password)
            .apply()
    }

    @Synchronized
    fun getSavedCredentials(): Pair<String, String>? {
        if (!loadAutoReloginEnabled()) return null
        val loginId = prefs.getString(KEY_SAVED_LOGIN_ID, "").orEmpty().trim()
        val password = prefs.getString(KEY_SAVED_PASSWORD, "").orEmpty()
        if (loginId.isBlank() || password.isBlank()) return null
        return loginId to password
    }

    @Synchronized
    fun clearSavedCredentials() {
        prefs.edit()
            .remove(KEY_SAVED_LOGIN_ID)
            .remove(KEY_SAVED_PASSWORD)
            .apply()
    }

    @Synchronized
    fun saveSession(username: String, cookies: Map<String, String>) {
        val json = JSONObject()
        cookies.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                json.put(k, v)
            }
        }
        val cleanUser = username.trim()
        prefs.edit()
            .putString(KEY_COOKIES_JSON, json.toString())
            .putString(KEY_USERNAME, cleanUser)
            .putBoolean(KEY_SESSION_EXPIRED, false)
            .apply()
        _usernameFlow.value = cleanUser
        _sessionExpiredFlow.value = false
        _isLoggedInFlow.value = !cookies["sessionid"].isNullOrBlank() && cleanUser.isNotBlank()
    }

    @Synchronized
    fun updateCookies(newCookies: Map<String, String>) {
        if (newCookies.isEmpty()) return
        val merged = getCookies().toMutableMap()
        newCookies.forEach { (k, v) ->
            if (k.isNotBlank()) {
                if (v.isBlank()) merged.remove(k) else merged[k] = v
            }
        }
        val json = JSONObject()
        merged.forEach { (k, v) -> json.put(k, v) }
        prefs.edit()
            .putString(KEY_COOKIES_JSON, json.toString())
            .apply()
        _isLoggedInFlow.value = computeIsLoggedIn()
    }

    @Synchronized
    fun markSessionExpired() {
        prefs.edit()
            .remove(KEY_COOKIES_JSON)
            .putBoolean(KEY_SESSION_EXPIRED, true)
            .apply()
        _sessionExpiredFlow.value = true
        _isLoggedInFlow.value = false
    }

    @Synchronized
    fun clear() {
        prefs.edit()
            .remove(KEY_COOKIES_JSON)
            .remove(KEY_USERNAME)
            .remove(KEY_SAVED_LOGIN_ID)
            .remove(KEY_SAVED_PASSWORD)
            .putBoolean(KEY_AUTO_RELOGIN_ENABLED, false)
            .putBoolean(KEY_SESSION_EXPIRED, false)
            .apply()
        _usernameFlow.value = ""
        _sessionExpiredFlow.value = false
        _autoReloginEnabledFlow.value = false
        _isLoggedInFlow.value = false
    }
}
