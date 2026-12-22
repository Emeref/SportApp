package com.example.sportapp.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets

object ImportSecurityGuards {
    const val MAX_IMPORT_BYTES: Long = 50L * 1024L * 1024L // 50 MB
    const val MAX_IMPORT_POINTS: Int = 200_000

    fun isValidLatitude(lat: Double): Boolean = lat.isFinite() && lat in -90.0..90.0

    fun isValidLongitude(lon: Double): Boolean = lon.isFinite() && lon in -180.0..180.0

    fun isValidCoordinatePair(lat: Double, lon: Double): Boolean {
        return isValidLatitude(lat) && isValidLongitude(lon)
    }

    fun readBoundedUtf8(inputStream: InputStream, maxBytes: Long = MAX_IMPORT_BYTES): String {
        val bounded = BoundedInputStream(inputStream, maxBytes)
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = bounded.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
        }
        return String(output.toByteArray(), StandardCharsets.UTF_8)
    }
}

class BoundedInputStream(
    private val delegate: InputStream,
    private val maxBytes: Long
) : InputStream() {
    private var totalRead: Long = 0L

    override fun read(): Int {
        val byteVal = delegate.read()
        if (byteVal != -1) {
            incrementAndCheck(1)
        }
        return byteVal
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val count = delegate.read(b, off, len)
        if (count > 0) {
            incrementAndCheck(count.toLong())
        }
        return count
    }

    private fun incrementAndCheck(delta: Long) {
        totalRead += delta
        if (totalRead > maxBytes) {
            throw IllegalArgumentException("Import file exceeds maximum allowed size ($maxBytes bytes)")
        }
    }

    override fun close() {
        delegate.close()
    }
}
