# TPMSDroid link protocol

This file is the contract between the Android app and the ESP32 SDR receiver.
The ESP32 decodes the 315 MHz TPMS signal. The app sends scan commands and shows
the sensor IDs it receives.

## Links

### Bluetooth LE (Nordic UART Service)

The ESP32 must advertise the Nordic UART Service (NUS). The app also accepts
devices whose name contains `TPMS`, but a receiver without the NUS service
cannot connect.

| Role | UUID | Properties |
| --- | --- | --- |
| Service | `6E400001-B5A3-F393-E0A9-E50E24DCCA9E` | Advertised |
| RX (phone to ESP32) | `6E400002-B5A3-F393-E0A9-E50E24DCCA9E` | Write |
| TX (ESP32 to phone) | `6E400003-B5A3-F393-E0A9-E50E24DCCA9E` | Notify |

### USB serial

The app uses the Android USB host API through `usb-serial-for-android`. Common
USB-UART bridges and the ESP32-S3 native USB CDC port are supported.

Serial format: **115200 baud, 8 data bits, 1 stop bit, no parity (8N1)**.

## Messages

All messages are UTF-8 JSON objects. Each object ends with one line feed (`\n`).
The app buffers incoming bytes until it sees a line feed. A BLE notification can
hold a full line or only part of a line.

### App to ESP32: commands

When a link becomes ready, the app sends `start`. The scan button sends `start`
or `stop` each time the user changes the scan state.

```json
{"type":"cmd","action":"start"}
{"type":"cmd","action":"stop"}
```

The ESP32 must start or stop its 315 MHz decode loop when it receives these
commands. It must not send sensor events while it is stopped.

### ESP32 to app: sensor events

Send one event for each decoded TPMS transmission. Repeated transmissions from
the same sensor update the same card in the app.

| Field | Type | Required | Notes |
| --- | --- | --- | --- |
| `type` | string | Yes | Must be `sensor`. |
| `id` | string | Yes | Sensor ID in hex, 4 to 16 characters. Case is ignored. `:`, `-` and spaces are removed. |
| `rssi` | number | No | Signal strength in dBm. |
| `freqMhz` | number | No | Carrier frequency in MHz. |
| `protocol` | string | No | Decoder or protocol name. Shown as a chip on the card. |
| `wheel` | string | No | Wheel position, for example `FL`, `FR`, `RL`, `RR`. |
| `pressureKpa` | number | No | Pressure in kPa. |
| `tempC` | number | No | Temperature in degrees Celsius. |
| `batteryOk` | boolean | No | `true` or `false`. |

Example with all fields:

```json
{"type":"sensor","id":"A1B2C3D4","protocol":"Schrader","wheel":"FL","rssi":-58,"freqMhz":315.0,"pressureKpa":218,"tempC":24,"batteryOk":true}
```

Example with required fields only:

```json
{"type":"sensor","id":"9C1E0B62","rssi":-67,"freqMhz":315.0}
```

### ESP32 to app: receiver status (optional)

The firmware sends one status line every 2 seconds on USB and BLE while it runs.
Older firmware does not send this line. The app shows the values as receiver
health. All fields are required in a status line.

| Field | Type | Notes |
| --- | --- | --- |
| `type` | string | Must be `status`. |
| `cc1101Ready` | boolean | `true` when the CC1101 setup succeeded. |
| `queueDrops` | integer | Sensor readings lost because the send queue was full. Count since boot. |
| `bleNotifyFailures` | integer | Failed BLE notifications. Count since boot. |
| `decodeRows` | integer | Bit rows with at least 64 bits checked by the frame decoder. Count since boot. |
| `decodeFrames` | integer | Valid sensor frames decoded. Count since boot. |

Example:

```json
{"type":"status","cc1101Ready":true,"queueDrops":0,"bleNotifyFailures":0,"decodeRows":15,"decodeFrames":12}
```

The app ignores these lines without an error message:

- lines that are not valid JSON objects
- objects whose `type` is not `sensor` or `status`
- status objects with a missing field, a wrong type, or a bad count
- objects with a missing, non-string, or invalid `id`
- empty lines

Optional fields with a wrong type are ignored. The rest of the event is kept.

## ESP32 firmware

The reference firmware is in `firmware/TPMSDroidReceiver` (PlatformIO, Arduino
framework, NimBLE-Arduino). Build and upload it with:

```sh
cd firmware/TPMSDroidReceiver
pio run -e esp32dev -t upload
pio device monitor -b 115200
```

For board wiring, first checks, and a real sensor capture, see
[CC1101_BRINGUP.md](CC1101_BRINGUP.md).

To check the frame decoder, the Manchester slicer, the link text code, and the
edge replay tool without a board (needs `g++`):

```sh
cd firmware/TPMSDroidReceiver
./test/run_host_test.sh
```

Shared JSON line fixtures are in `fixtures/link_lines.txt`. The firmware link
text host test and the Android unit tests both read this file, so a protocol
change is checked on both sides.

Files:

| File | Purpose |
| --- | --- |
| `src/tpms_link.cpp` | NUS BLE link, USB serial link, send queue, scan state, `SensorReading` setters. |
| `src/tpms_link.h` | `SensorReading` struct and link functions. |
| `src/tpms_link_text.cpp` | Command framer, JSON command parser, sensor and status JSON output (pure C++). |
| `src/tpms_link_text.h` | Link text declarations. |
| `src/tpms_decoder_hook.cpp` | 315 MHz decoder: CC1101 setup, GDO0 capture, report frames. |
| `src/tpms_decoder_hook.h` | Decoder begin, poll and report function declarations. |
| `src/tpms_manchester_slicer.cpp` | Manchester bit slicer: turns edge times into bit rows. |
| `src/tpms_manchester_slicer.h` | `ManchesterSlicer` class declaration. |
| `src/tpms_frame_decode.cpp` | Frame decoder for Schrader EG53MA4 and GM-Aftermarket sensors. |
| `src/tpms_frame_decode.h` | `TpmsFrame` struct and frame decode function declaration. |
| `src/tpms_demo_decoder.cpp` | Test decoder for boards without RF hardware. |
| `src/tpms_demo_decoder.h` | Demo decoder function declarations. |
| `src/main.cpp` | Calls the link and the selected decoder (real or demo) from `setup()` and `loop()`. |
| `tools/replay_edges.cpp` | Host tool: replays saved GDO0 edges through the slicer and frame decoder. |
| `tools/replay_edges.sh` | Builds and runs `replay_edges` with `g++`. |
| `test/fixtures/*.edges.txt` | Example edge capture files for the replay tool. |
| `fixtures/link_lines.txt` | Shared JSON line fixtures for firmware and Android tests. |

### Links and commands

- BLE: advertises the NUS service with name `TPMS-SDR-ESP32`. RX uses Write and
  Write Without Response. TX uses Notify. TX lines are split into 20-byte
  notifications, which fit the default ATT MTU; the app joins the fragments.
  The firmware checks each notification. If a notification fails after part of
  a line was sent, the firmware drops the rest of that event and sends a line
  feed before the next event. The app discards the broken line and reads the
  next event normally.
- USB serial: UART0 at 115200 8N1, same JSON lines as BLE. For ESP32-S3/C3
  native USB CDC, set `ARDUINO_USB_CDC_ON_BOOT=1` in `build_flags`.
- Both links accept `start` and `stop` commands with optional `\r`, and both send
  the same sensor events. `start` enables scanning and `stop` disables it.
- A BLE disconnect resets the scan state to stopped and drops queued readings.
  When a client connects again, it must send `start`.
- Commands and events go through a FreeRTOS queue with a scan epoch. The link
  drops every reading queued before a `start` or `stop` change, so no sensor
  event is sent while scanning is stopped.

### Decoder hook

The firmware reads a CC1101 315 MHz receiver. The module connects over SPI and
sends the demodulated data on GDO0. Default pins are set in `platformio.ini`:

| CC1101 module | ESP32 |
| --- | --- |
| VCC | 3V3 |
| GND | GND |
| SCK | GPIO18 |
| MISO | GPIO19 |
| MOSI | GPIO23 |
| CSN | GPIO5 |
| GDO0 | GPIO4 |
| Antenna | 315 MHz |

Change the `TPMS_RF_*` values in `build_flags` to use other pins. The receiver
center frequency comes from `TPMS_RF_FREQ_KHZ` (315000 kHz, or 315.0 MHz, by
default). The frequency registers are calculated with `TPMS_RF_XTAL_KHZ`
(26000 kHz crystal by default in `src/tpms_decoder_hook.cpp`). The CC1101 uses
ASK/OOK with an about 5 kbps data rate setting and an RX filter of about
812 kHz. The decoder sends `freqMhz` as `TPMS_RF_FREQ_KHZ / 1000`. It does not
send `rssi`.

The decoder sets the CC1101 to receive when scanning starts, captures the GDO0
edges, and slices the Manchester waveform. A frame has 10 payload bytes:
flags, ID, pressure (`2.75 kPa` per count), temperature (`raw - 60` degrees
Celsius) and an 8-bit sum checksum over bytes 0 to 8. The decoder also
requires:

- a longest zero run of at least 24 bits
- a first flags byte of `0x4c` or `0x4d`
- a nonzero ID
- a temperature from -50 to 125 degrees Celsius

It decodes these frame formats from `rtl_433`:

| Protocol | Sync | ID | Fields |
| --- | --- | --- | --- |
| `Schrader-EG53MA4` | 40 zero bits | 4 bytes (8 hex) | pressure, temperature |
| `GM-Aftermarket` | 48 zero bits | 5 bytes (10 hex) | pressure, temperature, battery |

The decoder finds the longest run of zero bits in the row. The run includes
the first zero bit of the flags byte. A run of 45 or more zero bits selects
`GM-Aftermarket`: 8-bit flags, a 5-byte ID and a battery field (flags bit 5
is 0 when the battery is OK). A shorter run selects `Schrader-EG53MA4`: 24-bit
flags and a 4-byte ID, with no battery field.

When scanning stops or the app disconnects, the decoder puts the CC1101 in idle
and detaches the GDO0 interrupt. It checks `tpmsLinkIsScanning()` in
`tpmsDecoderPoll()` and does no RF work while scanning is stopped. The link also
drops any reading that arrives or was queued while scanning is stopped.

The 315 MHz decoder passes each decoded sensor transmission to the link code
through one function in `src/tpms_decoder_hook.cpp`:

```cpp
bool tpmsDecoderReport(const SensorReading& reading) {
    return tpmsLinkPublish(reading);
}
```

Fill a `SensorReading` and call `tpmsDecoderReport()` from `loop()` or a normal
FreeRTOS task, never from an ISR. Only the ID is required. Omit optional values
the decoder does not have:

```cpp
SensorReading reading;
reading.setId("a1b2c3d4");         // 4 to 16 hex characters
reading.setRssi(-62);              // optional, dBm
reading.setFreqMhz(315.0f);        // optional, MHz
reading.setProtocol("Schrader");   // optional, up to 24 characters
reading.setWheel("FL");            // optional, up to 8 characters
reading.setPressureKpa(218.0f);    // optional, kPa
reading.setTempC(24.0f);           // optional, degrees Celsius
reading.setBatteryOk(true);        // optional
tpmsDecoderReport(reading);
```

The firmware rejects an ID that is not hex or whose length is not 4 to 16
characters after `:`, `-` and spaces are removed. The ID is sent in uppercase.

`TPMS_DEMO_DECODER=0` in `platformio.ini` (the default) builds the CC1101
decoder. With `TPMS_DEMO_DECODER=1`, the firmware uses a demo decoder instead.
The demo decoder sends one example reading every 2.5 seconds and cycles through
four example sensors. It sends the first reading as soon as scanning starts. It
sends only while scanning is enabled and uses the same `tpmsDecoderReport()`
hook.

### Debug edge capture

The build flag `TPMS_DEBUG_EDGES=1` turns on a debug mode. It saves the GDO0
edge times and levels for each signal burst and prints them over USB serial.
The default build does not include this code. `platformio.ini` has an
environment for it:

```sh
cd firmware/TPMSDroidReceiver
pio run -e esp32dev-debug-edges -t upload
pio device monitor -b 115200
```

The board prints one block when the received signal goes quiet (the same idle
detection the slicer uses). The block format is:

```text
#EDGE_BEGIN count=202 overflow=0 dropped=0
E 0 0
E 123 1
E 246 0
#EDGE_END
```

`E <timeUs> <level>` is one edge. `timeUs` is the edge time in microseconds and
`level` is 0 (low) or 1 (high). `overflow=1` means the burst had more edges than
the capture buffer can hold and the block is truncated. The default capture
buffer holds 4096 edges. Change it with `-DTPMS_EDGE_CAPTURE_MAX=<count>` in
`build_flags`.

`dropped` is the number of GDO0 edges lost because the interrupt ring buffer
was full during this block. The ring buffer holds 1024 edges. A value above 0
means the capture is incomplete. The board clears this count after each block,
so the number applies to the block that follows it. Edges dropped while the
board prints a block belong to the next block.

USB serial is also a link for the JSON sensor lines. A capture log can contain
both edge blocks and normal sensor lines. The replay tool ignores every line
that is not an edge line, so you can save the whole monitor log.

Replay a saved log on the host:

```sh
cd firmware/TPMSDroidReceiver
./tools/replay_edges.sh capture.txt
# or read from standard input:
./tools/replay_edges.sh - < capture.txt
```

The tool sends the edges through `ManchesterSlicer` and `tpmsDecodeFrame`, then
prints each row, its bits, and the decoded frame (if any). It reports a `# note:`
line when a block is truncated, lost edges in the interrupt buffer, or its edge
count does not match the header. Use
these lines to compare the capture with `rtl_433`. Use the tool to keep a real
capture as a test fixture: save the log in `test/fixtures/` and add the expected
rows or frames to `test/run_host_test.sh`. `test/fixtures/` already has synthetic
edge captures for the published Schrader EG53MA4 and GM-Aftermarket rows so you
can see the format.

Printing a block over USB at 115200 baud takes time and pauses the main loop.
Use the normal build for the app. Use the debug build only to capture signals.

### Notes for the BLE side

- Send each JSON line as one notification when it fits in the negotiated ATT
  payload. The app also accepts split lines, as long as the last fragment ends
  with `\n`.
- Keep lines short. Omit fields you do not have.
- The app sends `{"type":"cmd","action":"start"}\n` as soon as notifications are
  enabled. Make sure the RX callback is installed before advertising.
