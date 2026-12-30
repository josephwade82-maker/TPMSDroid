package com.tpmsdroid.app.protocol

import com.tpmsdroid.app.model.ReceiverHealth
import com.tpmsdroid.app.model.SensorReading
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SharedFixturesTest {
    private fun loadBlocks(): List<Map<String, String>> {
        val dir = System.getProperty("tpmsdroid.fixturesDir")
            ?: error("tpmsdroid.fixturesDir is not set")
        val file = File(dir, "link_lines.txt")
        require(file.isFile) { "Missing fixture file: ${file.absolutePath}" }

        val blocks = mutableListOf<Map<String, String>>()
        val current = linkedMapOf<String, String>()
        fun flush() {
            if (current.isNotEmpty()) {
                blocks += current.toMap()
                current.clear()
            }
        }

        file.forEachLine { raw ->
            val line = raw.trimEnd('\r')
            when {
                line.isBlank() -> flush()
                line.startsWith("#") -> Unit
                else -> {
                    val eq = line.indexOf('=')
                    require(eq > 0) { "Bad fixture line: $line" }
                    current[line.substring(0, eq)] = line.substring(eq + 1)
                }
            }
        }
        flush()
        return blocks
    }

    @Test
    fun sharedJsonLineFixturesMatchProtocol() {
        val blocks = loadBlocks()
        assertTrue("No fixture blocks found", blocks.size >= 4)

        for (block in blocks) {
            val name = block["name"] ?: "fixture"
            val line = block.getValue("line")
            when (val kind = block["kind"]) {
                "sensor" -> {
                    val expected = SensorReading(
                        id = block.getValue("id"),
                        rssi = block["rssi"]?.toInt(),
                        freqMhz = block["freqMhz"]?.toDouble(),
                        protocol = block["protocol"],
                        wheel = block["wheel"],
                        pressureKpa = block["pressureKpa"]?.toDouble(),
                        tempC = block["tempC"]?.toDouble(),
                        batteryOk = block["batteryOk"]?.toBooleanStrict(),
                    )
                    assertEquals(name, expected, TpmsProtocol.parseSensorLine(line))
                }

                "status" -> {
                    val expected = ReceiverHealth(
                        cc1101Ready = block.getValue("cc1101Ready").toBooleanStrict(),
                        queueDrops = block.getValue("queueDrops").toLong(),
                        bleNotifyFailures = block.getValue("bleNotifyFailures").toLong(),
                        decodeRows = block.getValue("decodeRows").toLong(),
                        decodeFrames = block.getValue("decodeFrames").toLong(),
                    )
                    assertEquals(name, expected, TpmsProtocol.parseStatusLine(line))
                }

                else -> fail("Unknown fixture kind: $kind")
            }
        }
    }
}
