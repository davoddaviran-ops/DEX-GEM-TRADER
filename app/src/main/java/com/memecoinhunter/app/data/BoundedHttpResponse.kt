package com.memecoinhunter.app.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.CharacterCodingException

internal const val MAX_HTTP_RESPONSE_BYTES = 1_048_576

/**
 * Reads at most the configured response limit plus one detection byte.
 * Oversized or invalid UTF-8 provider responses are rejected before JSON parsing.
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

    return try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(output.toByteArray()))
            .toString()
    } catch (error: CharacterCodingException) {
        throw IllegalStateException("HTTP response body is not valid UTF-8", error)
    }
}
