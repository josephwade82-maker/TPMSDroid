#pragma once

#include "tpms_link.h"

// 315 MHz decoder hook.
//
// This is the boundary between the RF decoder and the link code.
// The decoder calls tpmsDecoderReport() once for each decoded sensor
// transmission with the ID and the values it has.

// Set up the 315 MHz decoder hardware and driver.
void tpmsDecoderBegin();

// Poll the 315 MHz decoder. Call from loop().
// Use tpmsLinkIsScanning() (from tpms_link.h) to run decode work only while
// the app has scanning enabled.
void tpmsDecoderPoll();

// Pass one decoded reading to the link code.
// Call from a normal task or from loop(), never from an ISR.
// Returns true when the reading entered the send queue.
bool tpmsDecoderReport(const SensorReading& reading);

// True when the CC1101 setup succeeded in tpmsDecoderBegin().
bool tpmsDecoderIsReady();

// Counters since boot: bit rows checked by the frame decoder, and frames decoded.
void tpmsDecoderGetDecodeCounts(uint32_t* rows, uint32_t* frames);
