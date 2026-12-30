#pragma once

#ifndef TPMS_DEMO_DECODER
#define TPMS_DEMO_DECODER 0
#endif

#if TPMS_DEMO_DECODER

// Test decoder for development boards without a 315 MHz receiver.
// It generates example readings through the same decoder hook as the real
// decoder, and only while scanning is enabled.
void tpmsDemoDecoderBegin();
void tpmsDemoDecoderPoll();

#endif
