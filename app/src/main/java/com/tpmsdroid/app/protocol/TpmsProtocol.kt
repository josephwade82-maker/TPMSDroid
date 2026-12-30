package com.tpmsdroid.app.protocol

import com.tpmsdroid.app.model.ReceiverHealth
import com.tpmsdroid.app.model.SensorReading
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

/**
 * Wire format shared with the ESP32 SDR receiver.
 * See docs/ESP32_PROTOCOL.md for the full contract.
 */
object TpmsProtocol {
    const val FREQUENCY_MHZ: Double = 315.0

    fun startScanCommand(): String = "{\"type\":\"cmd\",\"action\":\"start\"}\n"

    fun stopScanCommand(): String = "{\"type\":\"cmd\",\"action\":\"stop\"}\n"

    /**
     * Parses one newline-delimited message from the ESP32.
     * Returns null for unknown, malformed, or invalid sensor messages.
     */
    fun parseSensorLine(line: String): SensorReading? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("{")) return null

        val json = try {
            JSONObject(trimmed)
        } catch (_: JSONException) {
            return null
        }

        if (json.stringOrNull("type") != "sensor") return null
        val id = json.stringOrNull("id")?.let(::normalizeId) ?: return null

        return SensorReading(
            id = id,
            rssi = json.intOrNull("rssi"),
            freqMhz = json.doubleOrNull("freqMhz"),
            protocol = json.stringOrNull("protocol"),
            wheel = json.stringOrNull("wheel"),
            pressureKpa = json.doubleOrNull("pressureKpa"),
            tempC = json.doubleOrNull("tempC"),
            batteryOk = json.opt("batteryOk") as? Boolean,
        )
    }

    /** Parses one receiver status line. Returns null for anything that is not a valid status line. */
    fun parseStatusLine(line: String): ReceiverHealth? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("{")) return null

        val json = try {
            JSONObject(trimmed)
        } catch (_: JSONException) {
            return null
        }

        if (json.stringOrNull("type") != "status") return null
        val cc1101Ready = json.opt("cc1101Ready") as? Boolean ?: return null

        return ReceiverHealth(
            cc1101Ready = cc1101Ready,
            queueDrops = json.uintOrNull("queueDrops") ?: return null,
            bleNotifyFailures = json.uintOrNull("bleNotifyFailures") ?: return null,
            decodeRows = json.uintOrNull("decodeRows") ?: return null,
            decodeFrames = json.uintOrNull("decodeFrames") ?: return null,
        )
    }

    /** Returns a compact uppercase hex ID, or null when the value is not a valid sensor ID. */
    fun normalizeId(raw: String): String? {
        val compact = raw.trim()
            .replace(":", "")
            .replace("-", "")
            .replace(" ", "")
            .uppercase(Locale.US)

        if (compact.length !in 4..16) return null
        if (compact.any { it !in '0'..'9' && it !in 'A'..'F' }) return null
        return compact
    }

    /** Groups the ID in byte pairs so it is easy to read and compare. */
    fun formatId(id: String): String = id.chunked(2).joinToString(" ")

    private fun JSONObject.stringOrNull(key: String): String? {
        val value = opt(key) as? String ?: return null
        return value.trim().takeIf { it.isNotEmpty() }?.take(24)
    }

    private fun JSONObject.doubleOrNull(key: String): Double? {
        val value = (opt(key) as? Number)?.toDouble() ?: return null
        return value.takeIf { it.isFinite() }
    }

    private fun JSONObject.intOrNull(key: String): Int? {
        val value = doubleOrNull(key) ?: return null
        if (value % 1.0 != 0.0) return null
        if (value < Int.MIN_VALUE || value > Int.MAX_VALUE) return null
        return value.toInt()
    }

    private fun JSONObject.uintOrNull(key: String): Long? {
        val value = (opt(key) as? Number)?.toDouble() ?: return null
        if (!value.isFinite() || value < 0.0 || value % 1.0 != 0.0) return null
        if (value > 4_294_967_295.0) return null
        return value.toLong()
    }
}
