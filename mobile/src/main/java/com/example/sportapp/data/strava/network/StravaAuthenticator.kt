package com.example.sportapp.data.strava.network

import com.example.sportapp.BuildConfig
import com.example.sportapp.data.strava.StravaStorage
import com.example.sportapp.data.strava.api.StravaAuthApi
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import javax.inject.Inject
import javax.inject.Provider

class StravaAuthenticator internal constructor(
    private val storage: StravaStorage,
    private val authApiProvider: Provider<StravaAuthApi>,
    private val clientIdProvider: () -> String,
    private val clientSecretProvider: () -> String
) : Authenticator {

    @Inject
    constructor(
        storage: StravaStorage,
        authApiProvider: Provider<StravaAuthApi>
    ) : this(
        storage = storage,
        authApiProvider = authApiProvider,
        clientIdProvider = { BuildConfig.STRAVA_CLIENT_ID },
        clientSecretProvider = { BuildConfig.STRAVA_CLIENT_SECRET }
    )

    override fun authenticate(route: Route?, response: Response): Request? {
        // Only try to refresh if it's a 401 and avoid infinite retry loops
        if (response.code != 401 || responseCount(response) >= 2) return null

        val clientId = clientIdProvider().trim()
        val clientSecret = clientSecretProvider().trim()
        if (clientId.isBlank() || clientSecret.isBlank()) return null

        return runBlocking {
            val refreshToken = storage.refreshToken.firstOrNull() ?: return@runBlocking null

            val authResponse = authApiProvider.get().refreshToken(
                clientId = clientId,
                clientSecret = clientSecret,
                refreshToken = refreshToken
            )

            if (authResponse.isSuccessful && authResponse.body() != null) {
                val newTokens = authResponse.body()!!
                storage.saveTokens(
                    accessToken = newTokens.accessToken,
                    refreshToken = newTokens.refreshToken,
                    expiresAt = newTokens.expiresAt
                )

                response.request.newBuilder()
                    .header("Authorization", "Bearer ${newTokens.accessToken}")
                    .build()
            } else {
                null
            }
        }
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
