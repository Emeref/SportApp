package com.example.sportapp.security

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.android.billingclient.api.BillingClient
import com.example.sportapp.TextsMobilePL
import com.example.sportapp.data.ExportImportManager
import com.example.sportapp.data.FakeWorkoutRepository
import com.example.sportapp.data.GpxImporter
import com.example.sportapp.data.billing.BillingRepository
import com.example.sportapp.data.db.AppDatabase
import com.example.sportapp.data.export.FileNameSanitizer
import com.example.sportapp.data.model.BaseType
import com.example.sportapp.data.model.WorkoutDefinition
import com.example.sportapp.data.strava.AesGcmTokenCodec
import com.example.sportapp.data.strava.StravaStorage
import com.example.sportapp.data.strava.TokenCipher
import com.example.sportapp.data.strava.api.StravaAuthApi
import com.example.sportapp.data.strava.network.StravaAuthenticator
import com.example.sportapp.presentation.settings.HealthData
import com.example.sportapp.presentation.settings.IconManager
import com.example.sportapp.presentation.settings.MobileSettingsManager
import com.example.sportapp.presentation.settings.MobileSettingsState
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import javax.crypto.KeyGenerator
import javax.inject.Provider

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BillingAndSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `subscription expiry revokes tier and resets active icon to default 0`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val settingsState = MutableStateFlow(MobileSettingsState(activeIconTier = 3))
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns settingsState
        }
        val iconManager = mockk<IconManager>(relaxed = true)
        val repository = BillingRepository(
            context = mockk<Context>(relaxed = true),
            settingsManager = settingsManager,
            iconManager = iconManager,
            autoConnect = false,
            ioDispatcher = dispatcher
        )

        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.INAPP, emptyList())
        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.SUBS, listOf("tier3_monthly"))
        advanceUntilIdle()

        assertEquals(setOf(3), repository.purchasedTiers.value)
        coVerify(exactly = 0) { settingsManager.updateActiveIconTier(0) }

        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.SUBS, emptyList())
        advanceUntilIdle()

        assertEquals(emptySet<Int>(), repository.purchasedTiers.value)
        coVerify(exactly = 1) { settingsManager.updateActiveIconTier(0) }
        verify(exactly = 1) { iconManager.setActiveTier(0) }
    }

    @Test
    fun `expiring subscription keeps lifetime INAPP purchase intact`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val settingsState = MutableStateFlow(MobileSettingsState(activeIconTier = 1))
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns settingsState
        }
        val iconManager = mockk<IconManager>(relaxed = true)
        val repository = BillingRepository(
            context = mockk<Context>(relaxed = true),
            settingsManager = settingsManager,
            iconManager = iconManager,
            autoConnect = false,
            ioDispatcher = dispatcher
        )

        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.INAPP, listOf("tier1_lifetime"))
        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.SUBS, listOf("tier4_monthly"))
        advanceUntilIdle()
        assertEquals(setOf(1, 4), repository.purchasedTiers.value)

        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.SUBS, emptyList())
        advanceUntilIdle()

        assertEquals(setOf(1), repository.purchasedTiers.value)
        coVerify(exactly = 0) { settingsManager.updateActiveIconTier(0) }
    }

    @Test
    fun `debugUnlockAllTiers unlocks all 6 tiers and survives empty Play Billing queries`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val settingsState = MutableStateFlow(MobileSettingsState(activeIconTier = 5))
        val settingsManager = mockk<MobileSettingsManager>(relaxed = true) {
            every { settingsFlow } returns settingsState
        }
        val iconManager = mockk<IconManager>(relaxed = true)
        val repository = BillingRepository(
            context = mockk<Context>(relaxed = true),
            settingsManager = settingsManager,
            iconManager = iconManager,
            autoConnect = false,
            ioDispatcher = dispatcher
        )

        repository.debugUnlockAllTiers()
        assertEquals((1..6).toSet(), repository.purchasedTiers.value)

        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.INAPP, emptyList())
        repository.onProductTypePurchasesLoaded(BillingClient.ProductType.SUBS, emptyList())
        advanceUntilIdle()

        assertEquals((1..6).toSet(), repository.purchasedTiers.value)
        coVerify(exactly = 0) { settingsManager.updateActiveIconTier(0) }
    }

    @Test
    fun `StravaAuthenticator aborts immediately when client credentials are blank or retry limit reached`() {
        val storage = mockk<StravaStorage> {
            every { refreshToken } returns flowOf("refresh-token")
        }
        val authApi = mockk<StravaAuthApi>(relaxed = true)
        val authenticatorWithBlankSecret = StravaAuthenticator(
            storage = storage,
            authApiProvider = Provider { authApi },
            clientIdProvider = { "224679" },
            clientSecretProvider = { "   " }
        )

        val request = Request.Builder().url("https://www.strava.com/api/v3/uploads").build()
        val response401 = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .build()

        assertNull(authenticatorWithBlankSecret.authenticate(null, response401))
        coVerify(exactly = 0) { authApi.refreshToken(any(), any(), any(), any()) }

        val authenticatorWithCreds = StravaAuthenticator(
            storage = storage,
            authApiProvider = Provider { authApi },
            clientIdProvider = { "id" },
            clientSecretProvider = { "secret" }
        )
        val repeated401 = response401.newBuilder().priorResponse(response401).build()
        assertNull(authenticatorWithCreds.authenticate(null, repeated401))
        coVerify(exactly = 0) { authApi.refreshToken(any(), any(), any(), any()) }
    }

    @Test
    fun `FileNameSanitizer strips path traversal and blocks directory escape`() {
        assertEquals("secret", FileNameSanitizer.sanitizeBaseName("../../secret"))
        assertEquals("Bieg_Las_2026", FileNameSanitizer.sanitizeBaseName("Bieg / Las: 2026"))
        assertEquals("workout", FileNameSanitizer.sanitizeBaseName("...///   "))

        val exportDir = File(tempFolder.root, "exports").apply { mkdirs() }
        val safeFile = FileNameSanitizer.resolveSafeExportFile(exportDir, "Bieg_20260501.gpx")
        assertTrue(safeFile.canonicalPath.startsWith(exportDir.canonicalPath))

        assertThrows(IllegalArgumentException::class.java) {
            FileNameSanitizer.resolveSafeExportFile(exportDir, "../outside.gpx")
        }
    }

    @Test
    fun `StravaStorage encrypts tokens with AES-GCM, falls back safely on legacy plaintext, and enforces one-time OAuth CSRF state`() = runTest {
        val secretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val cipher = object : TokenCipher {
            override fun encrypt(plaintext: String): String = AesGcmTokenCodec.encrypt(plaintext, secretKey)
            override fun decryptOrNull(ciphertext: String): String? = AesGcmTokenCodec.decryptOrNull(ciphertext, secretKey)
        }
        val dsFile = tempFolder.newFile("test_strava.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { dsFile }
        val storage = StravaStorage(dataStore = dataStore, tokenCipher = cipher)

        // 1. Encrypted storage round-trip (raw DataStore value must NOT equal plaintext!)
        storage.saveTokens(accessToken = "acc-secret-123", refreshToken = "ref-secret-456", expiresAt = 9999L, athleteName = "Konrad")
        val rawStoredAccess = dataStore.data.first()[stringPreferencesKey("access_token")]
        assertNotEquals("acc-secret-123", rawStoredAccess)
        assertTrue(rawStoredAccess!!.startsWith("enc:v1:"))
        assertEquals("acc-secret-123", storage.accessToken.first())
        assertEquals("ref-secret-456", storage.refreshToken.first())
        assertTrue(storage.isConnected.first())

        // 2. PM4 legacy plaintext / corrupted ciphertext -> safely returns null AND purges plaintext + athleteName from DataStore on disk
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("access_token")] = "legacy_plaintext_token"
        }
        assertNull(storage.accessToken.first())
        assertFalse(storage.isConnected.first())
        assertNull(storage.athleteName.first())
        assertNull(dataStore.data.first()[stringPreferencesKey("access_token")])
        assertNull(dataStore.data.first()[stringPreferencesKey("refresh_token")])
        assertNull(dataStore.data.first()[stringPreferencesKey("athlete_name")])

        // 3. OAuth CSRF state validation: wrong state rejected, expired state rejected, valid state consumed once
        val validState = StravaStorage.generateOAuthState()
        storage.savePendingOAuthState(validState, nowMillis = 1_000L)
        assertFalse(storage.consumePendingOAuthState("forged-state", nowMillis = 1_500L))

        // Consuming forged state also invalidated the pending attempt (anti-brute-force)
        assertFalse(storage.consumePendingOAuthState(validState, nowMillis = 1_600L))

        // Fresh state -> valid once, replay fails
        storage.savePendingOAuthState(validState, nowMillis = 2_000L)
        assertTrue(storage.consumePendingOAuthState(validState, nowMillis = 2_500L))
        assertFalse(storage.consumePendingOAuthState(validState, nowMillis = 2_600L))

        // Expired state (> 15 min) -> rejected
        storage.savePendingOAuthState(validState, nowMillis = 10_000L)
        assertFalse(
            storage.consumePendingOAuthState(
                validState,
                nowMillis = 10_000L + StravaStorage.OAUTH_STATE_TTL_MILLIS + 1L
            )
        )
    }

    @Test
    fun `SAE and GPX importers enforce size limits, coordinate bounds, DOCTYPE blocking, and atomic DB save`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = ExportImportManager(context, FakeWorkoutRepository(), db.workoutDao())

        // 1. Oversized SAE stream rejected before full load
        val validSaeJson = """
            {
              "version": 1,
              "workout": {
                "activityName": "Running",
                "baseType": "RUNNING",
                "startTime": 1700000000000,
                "durationFormatted": "00:10:00",
                "durationSeconds": 600,
                "distanceGps": 2000.0
              },
              "points": [
                {"time": "00:00:01", "latitude": 52.2297, "longitude": 21.0122, "distanceGps": 10}
              ],
              "laps": []
            }
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                manager.importFromSaeStream(ByteArrayInputStream(validSaeJson.toByteArray()), maxBytes = 32L)
            }
        }

        // 2. Out-of-range coordinates in SAE rejected without leaving partial workout row
        val invalidCoordsSae = validSaeJson.replace("52.2297", "195.0")
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                manager.importFromSaeStream(ByteArrayInputStream(invalidCoordsSae.toByteArray()))
            }
        }
        assertTrue(db.workoutDao().getAllWorkouts().first().isEmpty())

        // 3. Valid SAE saved atomically with points
        val importedId = manager.importFromSaeStream(ByteArrayInputStream(validSaeJson.toByteArray()))
        assertEquals(1, db.workoutDao().getAllWorkouts().first().size)
        assertEquals(1, db.workoutDao().getPointsForWorkout(importedId).size)

        // 4. GPX importer rejects DOCTYPE (XXE vector) and out-of-bounds coordinates
        val gpxImporter = GpxImporter()
        val def = WorkoutDefinition(
            id = 1,
            name = "Running",
            baseType = BaseType.RUNNING,
            iconName = "Run",
            sensors = emptyList()
        )
        val xxeGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE gpx [ <!ENTITY xxe "test"> ]>
            <gpx><trk><trkseg>
              <trkpt lat="52.0" lon="21.0"><time>2026-05-01T10:00:00Z</time></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        assertThrows(Exception::class.java) {
            gpxImporter.importGpx(ByteArrayInputStream(xxeGpx.toByteArray()), def, HealthData(), TextsMobilePL)
        }

        val badCoordGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx><trk><trkseg>
              <trkpt lat="-95.0" lon="21.0"><time>2026-05-01T10:00:00Z</time></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        assertThrows(IllegalArgumentException::class.java) {
            gpxImporter.importGpx(ByteArrayInputStream(badCoordGpx.toByteArray()), def, HealthData(), TextsMobilePL)
        }
    }
}
