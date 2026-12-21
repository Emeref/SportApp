package com.example.sportapp.data.export

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileProviderExportTest {

    @Test
    fun `FileProvider manifest meta-data and file_paths xml expose only cache exports directory`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val providerInfo = pm.resolveContentProvider(
            "com.example.sportapp.fileprovider",
            PackageManager.GET_META_DATA
        )

        assertNotNull("FileProvider must be registered in AndroidManifest.xml", providerInfo)
        assertEquals(FileProvider::class.java.name, providerInfo!!.name)
        assertFalse("FileProvider must not be exported", providerInfo.exported)
        assertTrue("FileProvider must grant temporary URI permissions", providerInfo.grantUriPermissions)

        // Triggers AndroidX FileProvider's built-in security assertions.
        FileProvider().attachInfo(context, providerInfo)

        val parser = providerInfo.loadXmlMetaData(pm, "android.support.FILE_PROVIDER_PATHS")
        assertNotNull(
            "Missing android.support.FILE_PROVIDER_PATHS meta-data on FileProvider",
            parser
        )

        val entries = mutableListOf<Triple<String, String?, String?>>()
        try {
            var event = parser!!.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name != "paths") {
                    entries.add(
                        Triple(
                            parser.name,
                            parser.getAttributeValue(null, "name"),
                            parser.getAttributeValue(null, "path")
                        )
                    )
                }
                event = parser.next()
            }
        } finally {
            parser?.close()
        }

        assertEquals(
            listOf(Triple("cache-path", "export_cache", "exports/")),
            entries
        )
    }

    @Test
    fun `FileProvider loads path strategy without missing meta-data error and rejects files outside exports`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }

        // androidx.core:core:1.15.0 SimplePathStrategy.belongsToRoot hardcodes Unix '/'
        // (filePath.startsWith(rootPath + '/')), so child paths with Windows '\' fail under
        // Windows JVM Robolectric. Run full child-file URI checks on POSIX hosts/CI/Android.
        if (File.separatorChar == '/') {
            listOf(
                "Spacer_20261121_1333.gpx",
                "Spacer_20261121_1333.sae",
                "SportApp_Export_20261121.zip"
            ).forEach { fileName ->
                val file = File(exportDir, fileName).apply { writeText("test") }
                try {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "com.example.sportapp.fileprovider",
                        file
                    )
                    assertEquals("content", uri.scheme)
                    assertEquals("com.example.sportapp.fileprovider", uri.authority)
                    assertEquals("/export_cache/$fileName", uri.path)
                } finally {
                    file.delete()
                }
            }
        }

        val outsideFile = File(context.filesDir, "secret.txt").apply { writeText("nope") }
        try {
            var caught: IllegalArgumentException? = null
            try {
                FileProvider.getUriForFile(
                    context,
                    "com.example.sportapp.fileprovider",
                    outsideFile
                )
            } catch (e: IllegalArgumentException) {
                caught = e
            }

            assertNotNull("Expected FileProvider to reject files outside exports/", caught)
            val message = caught?.message.orEmpty()
            assertFalse(
                "FileProvider failed to read FILE_PROVIDER_PATHS meta-data: $message",
                message.contains("Missing android.support.FILE_PROVIDER_PATHS")
            )
            assertTrue(
                "Expected rejection because file is outside configured root, got: $message",
                message.contains("Failed to find configured root")
            )
        } finally {
            outsideFile.delete()
        }
    }
}
