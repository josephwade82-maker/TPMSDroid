package com.tpmsdroid.app.protocol

import com.tpmsdroid.app.model.ReceiverHealth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TpmsProtocolTest {
    @Test
    fun parsesFullSensorEvent() {
        val reading = TpmsProtocol.parseSensorLine(
            """{"type":"sensor","id":"a1:b2:c3:d4","protocol":"Schrader","wheel":"FL","rssi":-63,"freqMhz":315.0,"pressureKpa":220.5,"tempC":24.2,"batteryOk":true}"""
        )

        assertEquals("A1B2C3D4", reading?.id)
        assertEquals("Schrader", reading?.protocol)
        assertEquals("FL", reading?.wheel)
        assertEquals(-63, reading?.rssi)
        assertEquals(315.0, reading?.freqMhz!!, 0.0)
        assertEquals(220.5, reading?.pressureKpa!!, 0.0)
        assertEquals(24.2, reading?.tempC!!, 0.0)
        assertEquals(true, reading?.batteryOk)
    }

    @Test
    fun parsesRequiredFieldsOnly() {
        val reading = TpmsProtocol.parseSensorLine(
            """{"type":"sensor","id":"9C1E0B62","rssi":-67,"freqMhz":315.0}"""
        )

        assertEquals("9C1E0B62", reading?.id)
        assertEquals(-67, reading?.rssi)
        assertNull(reading?.protocol)
        assertNull(reading?.wheel)
        assertNull(reading?.pressureKpa)
        assertNull(reading?.tempC)
        assertNull(reading?.batteryOk)
    }

    @Test
    fun ignoresOptionalFieldsWithWrongTypes() {
        val reading = TpmsProtocol.parseSensorLine(
            """{"type":"sensor","id":"1A2B3C","rssi":"strong","freqMhz":true,"protocol":42,"wheel":null,"pressureKpa":[],"tempC":"hot","batteryOk":"yes"}"""
        )

        assertEquals("1A2B3C", reading?.id)
        assertNull(reading?.rssi)
        assertNull(reading?.freqMhz)
        assertNull(reading?.protocol)
        assertNull(reading?.wheel)
        assertNull(reading?.pressureKpa)
        assertNull(reading?.tempC)
        assertNull(reading?.batteryOk)
    }

    @Test
    fun ignoresFractionalRssi() {
        val reading = TpmsProtocol.parseSensorLine(
            """{"type":"sensor","id":"A1B2C3D4","rssi":-63.5}"""
        )

        assertEquals("A1B2C3D4", reading?.id)
        assertNull(reading?.rssi)
    }

    @Test
    fun rejectsMalformedOrUnknownLines() {
        assertNull(TpmsProtocol.parseSensorLine(""))
        assertNull(TpmsProtocol.parseSensorLine("not json"))
        assertNull(TpmsProtocol.parseSensorLine("[1,2,3]"))
        assertNull(TpmsProtocol.parseSensorLine("""{"type":"sensor" """))
        assertNull(TpmsProtocol.parseSensorLine("""{"type":"status","id":"A1B2C3D4"}"""))
        assertNull(TpmsProtocol.parseSensorLine("""{"type":"sensor","protocol":"Schrader"}"""))
        assertNull(TpmsProtocol.parseSensorLine("""{"type":"sensor","id":"XYZ12345"}"""))
        assertNull(TpmsProtocol.parseSensorLine("""{"type":"sensor","id":"123"}"""))
        assertNull(TpmsProtocol.parseSensorLine("""{"type":"sensor","id":"00112233445566778899"}"""))
        assertNull(TpmsProtocol.parseSensorLine("""{"type":"sensor","id":12345678}"""))
    }

    @Test
    fun parsesMaxUnsignedStatusCounters() {
        val status = TpmsProtocol.parseStatusLine(
            """{"type":"status","cc1101Ready":false,"queueDrops":4294967295,"bleNotifyFailures":4294967295,"decodeRows":4294967295,"decodeFrames":4294967295}"""
        )

        assertEquals(ReceiverHealth(false, 4294967295L, 4294967295L, 4294967295L, 4294967295L), status)
    }

    @Test
    fun rejectsInvalidStatusLines() {
        assertNull(TpmsProtocol.parseStatusLine(""))
        assertNull(TpmsProtocol.parseStatusLine("not json"))
        assertNull(TpmsProtocol.parseStatusLine("""{"type":"status"}"""))
        assertNull(
            TpmsProtocol.parseStatusLine(
                """{"type":"status","cc1101Ready":true,"queueDrops":0,"bleNotifyFailures":0,"decodeRows":0}"""
            )
        )
        assertNull(
            TpmsProtocol.parseStatusLine(
                """{"type":"status","cc1101Ready":"yes","queueDrops":0,"bleNotifyFailures":0,"decodeRows":0,"decodeFrames":0}"""
            )
        )
        assertNull(
            TpmsProtocol.parseStatusLine(
                """{"type":"status","cc1101Ready":true,"queueDrops":-1,"bleNotifyFailures":0,"decodeRows":0,"decodeFrames":0}"""
            )
        )
        assertNull(
            TpmsProtocol.parseStatusLine(
                """{"type":"status","cc1101Ready":true,"queueDrops":1.5,"bleNotifyFailures":0,"decodeRows":0,"decodeFrames":0}"""
            )
        )
        assertNull(
            TpmsProtocol.parseStatusLine(
                """{"type":"status","cc1101Ready":true,"queueDrops":4294967296,"bleNotifyFailures":0,"decodeRows":0,"decodeFrames":0}"""
            )
        )
        assertNull(
            TpmsProtocol.parseStatusLine(
                """{"type":"status","cc1101Ready":true,"queueDrops":"0","bleNotifyFailures":0,"decodeRows":0,"decodeFrames":0}"""
            )
        )
        assertNull(TpmsProtocol.parseStatusLine("""{"type":"sensor","id":"A1B2C3D4"}"""))
        assertNull(TpmsProtocol.parseStatusLine("""{"type":"cmd","action":"start"}"""))
    }

    @Test
    fun normalizesIds() {
        assertEquals("A1B2C3D4", TpmsProtocol.normalizeId(" a1:b2-c3 d4 "))
        assertEquals("1A2B3C", TpmsProtocol.normalizeId("1A2B3C"))
        assertEquals("0011223344556677", TpmsProtocol.normalizeId("0011223344556677"))
        assertNull(TpmsProtocol.normalizeId("A1B2G3D4"))
        assertNull(TpmsProtocol.normalizeId("ABC"))
        assertNull(TpmsProtocol.normalizeId("00112233445566778"))
    }

    @Test
    fun formatsIdsInBytePairs() {
        assertEquals("A1 B2 C3 D4", TpmsProtocol.formatId("A1B2C3D4"))
        assertEquals("1A 2B 3C", TpmsProtocol.formatId("1A2B3C"))
    }

    @Test
    fun commandsAreNewlineTerminatedJson() {
        assertEquals("{\"type\":\"cmd\",\"action\":\"start\"}\n", TpmsProtocol.startScanCommand())
        assertEquals("{\"type\":\"cmd\",\"action\":\"stop\"}\n", TpmsProtocol.stopScanCommand())
    }
}
