package com.tpmsdroid.app.protocol

import java.io.ByteArrayOutputStream

/**
 * Collects streamed bytes and returns complete newline-terminated UTF-8 lines.
 * A line longer than [maxLineBytes] is dropped up to the next line feed.
 */
class LineFramer(private val maxLineBytes: Int = DEFAULT_MAX_LINE_BYTES) {
    init {
        require(maxLineBytes > 0) { "maxLineBytes must be positive" }
    }

    private val buffer = ByteArrayOutputStream()
    private var discarding = false

    fun append(chunk: ByteArray, length: Int = chunk.size): List<String> {
        val lines = ArrayList<String>()
        val limit = length.coerceIn(0, chunk.size)

        for (index in 0 until limit) {
            val value = chunk[index].toInt() and 0xFF
            when {
                value == LINE_FEED -> {
                    if (!discarding) {
                        val line = String(buffer.toByteArray(), Charsets.UTF_8).trimEnd('\r')
                        if (line.isNotBlank()) lines.add(line)
                    }
                    buffer.reset()
                    discarding = false
                }

                discarding -> Unit

                buffer.size() + 1 > maxLineBytes -> {
                    buffer.reset()
                    discarding = true
                }

                else -> buffer.write(value)
            }
        }
        return lines
    }

    fun reset() {
        buffer.reset()
        discarding = false
    }

    companion object {
        const val DEFAULT_MAX_LINE_BYTES = 16 * 1024
        private const val LINE_FEED = 10
    }
}
