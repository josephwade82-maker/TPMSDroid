package com.tpmsdroid.app.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class LineFramerTest {
    @Test
    fun joinsFragmentsUntilLineFeed() {
        val framer = LineFramer()
        val line = "{\"type\":\"sensor\",\"id\":\"A1B2C3D4\"}\n"

        assertEquals(emptyList<String>(), framer.append(line.substring(0, 10).toByteArray()))
        assertEquals(emptyList<String>(), framer.append(line.substring(10, 25).toByteArray()))
        assertEquals(listOf(line.trim()), framer.append(line.substring(25).toByteArray()))
    }

    @Test
    fun returnsSeveralLinesFromOneChunkAndSkipsBlankLines() {
        val framer = LineFramer()
        val chunk = "one\r\n\ntwo\nthree\npartial".toByteArray()

        assertEquals(listOf("one", "two", "three"), framer.append(chunk))
        assertEquals(listOf("partial"), framer.append("\n".toByteArray()))
    }

    @Test
    fun decodesUtf8AcrossFragments() {
        val framer = LineFramer()
        val line = "{\"type\":\"sensor\",\"protocol\":\"Temp 24°C\"}\n".toByteArray(Charsets.UTF_8)
        val split = line.size - 5

        assertEquals(emptyList<String>(), framer.append(line, split))
        assertEquals(
            listOf("{\"type\":\"sensor\",\"protocol\":\"Temp 24°C\"}"),
            framer.append(line.copyOfRange(split, line.size)),
        )
    }

    @Test
    fun dropsOverlongLineAndKeepsFollowingLine() {
        val framer = LineFramer(maxLineBytes = 8)

        assertEquals(listOf("OK"), framer.append("1234567890\nOK\n".toByteArray()))
    }

    @Test
    fun respectsChunkLengthArgument() {
        val framer = LineFramer()
        val bytes = "first\nsecond\n".toByteArray()

        assertEquals(listOf("first"), framer.append(bytes, 6))
        assertEquals(listOf("second"), framer.append(bytes.copyOfRange(6, bytes.size)))
    }

    @Test
    fun resetDiscardsPartialLine() {
        val framer = LineFramer()
        framer.append("partial".toByteArray())

        framer.reset()

        assertEquals(listOf("fresh"), framer.append("fresh\n".toByteArray()))
    }
}
