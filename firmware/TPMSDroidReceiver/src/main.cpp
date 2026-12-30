#include <Arduino.h>

#include "tpms_decoder_hook.h"
#include "tpms_link.h"

#ifndef TPMS_DEMO_DECODER
#define TPMS_DEMO_DECODER 0
#endif

#if TPMS_DEMO_DECODER
#include "tpms_demo_decoder.h"
#endif

void setup() {
    // Link first: the RX callback and TX characteristic must exist before
    // the app connects and sends the "start" command.
    tpmsLinkBegin();

#if TPMS_DEMO_DECODER
    tpmsDemoDecoderBegin();
#else
    tpmsDecoderBegin();
#endif
}

void loop() {
    tpmsLinkLoop();

#if TPMS_DEMO_DECODER
    tpmsDemoDecoderPoll();
#else
    tpmsDecoderPoll();
#endif

    delay(1);
}
