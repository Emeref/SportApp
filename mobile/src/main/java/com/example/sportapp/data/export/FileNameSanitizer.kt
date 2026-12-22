package com.example.sportapp.data.export

import java.io.File

object FileNameSanitizer {
    private const val MAX_BASE_NAME_LENGTH = 80
    private val UNSAFE_CHARS_REGEX = Regex("[^\\p{L}\\p{N}_-]+")

    fun sanitizeBaseName(raw: String, fallback: String = "workout"): String {
        val cleaned = raw
            .trim()
            .replace(UNSAFE_CHARS_REGEX, "_")
            .trim('_', '-')
            .take(MAX_BASE_NAME_LENGTH)
            .trim('_', '-')

        return cleaned.ifEmpty { fallback }
    }

    fun sanitizeExtension(extension: String): String {
        val cleaned = extension
            .trim()
            .trimStart('.')
            .lowercase()
            .filter { it in 'a'..'z' || it in '0'..'9' }
        require(cleaned.isNotEmpty()) { "Invalid file extension" }
        return cleaned
    }

    fun resolveSafeExportFile(exportDir: File, fileName: String): File {
        val canonicalDir = exportDir.canonicalFile
        val candidate = File(canonicalDir, fileName).canonicalFile
        val expectedPrefix = canonicalDir.path + File.separator
        require(candidate.path.startsWith(expectedPrefix)) {
            "Export file path escapes export directory"
        }
        return candidate
    }
}
