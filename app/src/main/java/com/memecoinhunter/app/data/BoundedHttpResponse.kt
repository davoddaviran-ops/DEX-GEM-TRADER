package com.memecoinhunter.app.data

import java.io.ByteArrayOutputStream
import java.io.InputStream

internal const val MAX_HTTP_RESPONSE_BYTES = 1_048_576

/**
 * Reads at most the configured response limit plus one detection byte.
 * Oversized provider responses are rejected before JSON parsing.
 */
internal fun InputStream.readUtf8Limited(
    maxBytes: Int = MAX_HTTP_RESPONSE_BYTES
): String {
    require(maxBytes in 1..MAX_HTTP_RESPONSE_BYTES) {
        "Invalid HTTP response size limit"
    }

    val output = ByteArrayOutputStream(minOf(maxBytes, 8192))
    val buffer = ByteArray(8192)
    var totalBytes = 0

    while (true) {
        val remaining = maxBytes - totalBytes
        val count = read(buffer, 0, minOf(buffer.size, remaining + 1))
        if (count < 0) break
        if (count == 0) continue
        if (count > remaining) {
            throw IllegalStateException("HTTP response body exceeds size limit")
        }
        output.write(buffer, 0, count)
        totalBytes += count
    }

    return String(output.toByteArray(), Charsets.UTF_8)
}
