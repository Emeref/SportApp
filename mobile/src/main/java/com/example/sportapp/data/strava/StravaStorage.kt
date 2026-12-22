package com.example.sportapp.data.strava

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

private val Context.stravaDataStore: DataStore<Preferences> by preferencesDataStore(name = "strava_prefs")

@Singleton
class StravaStorage internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val tokenCipher: TokenCipher
) {
    @Inject
    constructor(
        @ApplicationContext context: Context
    ) : this(
        dataStore = context.stravaDataStore,
        tokenCipher = AndroidKeyStoreTokenCipher()
    )

    private val ACCESS_TOKEN = stringPreferencesKey("access_token")
    private val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
    private val EXPIRES_AT = longPreferencesKey("expires_at")
    private val ATHLETE_NAME = stringPreferencesKey("athlete_name")
    private val PENDING_OAUTH_STATE = stringPreferencesKey("pending_oauth_state")
    private val PENDING_OAUTH_STATE_CREATED_AT = longPreferencesKey("pending_oauth_state_created_at")

    val accessToken: Flow<String?> = dataStore.data.map { prefs ->
        val raw = prefs[ACCESS_TOKEN] ?: return@map null
        val decrypted = tokenCipher.decryptOrNull(raw)
        if (decrypted == null) {
            purgeUnreadableSessionKeys()
        }
        decrypted
    }
    val refreshToken: Flow<String?> = dataStore.data.map { prefs ->
        val raw = prefs[REFRESH_TOKEN] ?: return@map null
        val decrypted = tokenCipher.decryptOrNull(raw)
        if (decrypted == null) {
            purgeUnreadableSessionKeys()
        }
        decrypted
    }
    val expiresAt: Flow<Long?> = dataStore.data.map { prefs ->
        if (ensureValidEncryptedSession(prefs)) prefs[EXPIRES_AT] else null
    }
    val athleteName: Flow<String?> = dataStore.data.map { prefs ->
        if (ensureValidEncryptedSession(prefs)) prefs[ATHLETE_NAME] else null
    }

    val isConnected: Flow<Boolean> = accessToken.map { it != null }

    suspend fun saveTokens(
        accessToken: String,
        refreshToken: String,
        expiresAt: Long,
        athleteName: String? = null
    ) {
        val encryptedAccess = tokenCipher.encrypt(accessToken)
        val encryptedRefresh = tokenCipher.encrypt(refreshToken)
        dataStore.edit { prefs ->
            prefs[ACCESS_TOKEN] = encryptedAccess
            prefs[REFRESH_TOKEN] = encryptedRefresh
            prefs[EXPIRES_AT] = expiresAt
            athleteName?.let { prefs[ATHLETE_NAME] = it }
            prefs.remove(PENDING_OAUTH_STATE)
            prefs.remove(PENDING_OAUTH_STATE_CREATED_AT)
        }
    }

    suspend fun clearTokens() {
        dataStore.edit { it.clear() }
    }

    suspend fun savePendingOAuthState(state: String, nowMillis: Long = System.currentTimeMillis()) {
        require(state.isNotBlank()) { "OAuth state must not be blank" }
        dataStore.edit { prefs ->
            prefs[PENDING_OAUTH_STATE] = state
            prefs[PENDING_OAUTH_STATE_CREATED_AT] = nowMillis
        }
    }

    suspend fun consumePendingOAuthState(
        incomingState: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (incomingState.isNullOrBlank()) {
            clearPendingOAuthState()
            return false
        }

        var isValid = false
        dataStore.edit { prefs ->
            val expected = prefs[PENDING_OAUTH_STATE]
            val createdAt = prefs[PENDING_OAUTH_STATE_CREATED_AT] ?: 0L
            prefs.remove(PENDING_OAUTH_STATE)
            prefs.remove(PENDING_OAUTH_STATE_CREATED_AT)

            val notExpired = nowMillis >= createdAt && (nowMillis - createdAt) <= OAUTH_STATE_TTL_MILLIS
            if (!expected.isNullOrBlank() && notExpired) {
                isValid = MessageDigest.isEqual(
                    expected.toByteArray(StandardCharsets.UTF_8),
                    incomingState.toByteArray(StandardCharsets.UTF_8)
                )
            }
        }
        return isValid
    }

    private suspend fun clearPendingOAuthState() {
        dataStore.edit { prefs ->
            prefs.remove(PENDING_OAUTH_STATE)
            prefs.remove(PENDING_OAUTH_STATE_CREATED_AT)
        }
    }

    private suspend fun ensureValidEncryptedSession(prefs: Preferences): Boolean {
        val rawAccess = prefs[ACCESS_TOKEN]
        val rawRefresh = prefs[REFRESH_TOKEN]
        val accessInvalid = rawAccess != null && tokenCipher.decryptOrNull(rawAccess) == null
        val refreshInvalid = rawRefresh != null && tokenCipher.decryptOrNull(rawRefresh) == null
        if (accessInvalid || refreshInvalid) {
            purgeUnreadableSessionKeys()
            return false
        }
        return rawAccess != null
    }

    private suspend fun purgeUnreadableSessionKeys() {
        dataStore.edit { prefs ->
            prefs.remove(ACCESS_TOKEN)
            prefs.remove(REFRESH_TOKEN)
            prefs.remove(EXPIRES_AT)
            prefs.remove(ATHLETE_NAME)
        }
    }

    companion object {
        internal const val OAUTH_STATE_TTL_MILLIS = 15 * 60 * 1000L
        private val secureRandom = SecureRandom()

        fun generateOAuthState(): String {
            val bytes = ByteArray(32)
            secureRandom.nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}
