# CC1101 315 MHz decoder: board bring-up

This guide covers the first board checks and a real sensor capture. The link
protocol and decoder details are in [ESP32_PROTOCOL.md](ESP32_PROTOCOL.md).

## What you need

- An ESP32 board that matches the `esp32dev` build.
- A CC1101 module for 315 MHz, with an antenna for 315 MHz. A wire about 24 cm
  long works as a simple antenna.
- Six jumper wires, a USB cable, and a 315 MHz TPMS sensor.
- The tools on the host: PlatformIO (`pio`) and `g++`.
- Optional tools: a logic analyzer to see the GDO0 signal, and an RTL-SDR radio
  with `rtl_433` to compare the decode.

## Wiring

Connect the CC1101 module to the ESP32 as below. The pins match the defaults in
`firmware/TPMSDroidReceiver/platformio.ini`.

| CC1101 module | ESP32 |
| --- | --- |
| VCC | 3V3 |
| GND | GND |
| SCK | GPIO18 |
| MISO | GPIO19 |
| MOSI | GPIO23 |
| CSN | GPIO5 |
| GDO0 | GPIO4 |
| Antenna | 315 MHz antenna |

Use 3.3 V only for the CC1101. Do not connect VCC to 5 V. Leave the other module
pins, such as GDO2, unconnected. If your wiring is different, change the
`TPMS_RF_*` values in `platformio.ini`.

The firmware assumes a 26 MHz crystal on the CC1101. If your module has a
different crystal, add `-DTPMS_RF_XTAL_KHZ=<value>` to `build_flags`.

## First checks

Run these steps before you look for a sensor signal.

1. Check the wiring with the board powered off. Check again that VCC goes to
   3.3 V and GND goes to GND.
2. On the host, run the decoder host tests:
   ```sh
   cd firmware/TPMSDroidReceiver
   ./test/run_host_test.sh
   ```
   All tests must pass. They check the decoder without a board.
3. Upload the normal build:
   ```sh
   pio run -e esp32dev -t upload
   ```
4. Open the serial monitor at 115200 baud. The firmware does not print a start
   message. It prints one JSON sensor line only after it decodes a frame.
5. Connect the app over BLE, or send `{"type":"cmd","action":"start"}` to the USB
   port at 115200 baud, and enable scanning. This puts the CC1101 in receive
   mode.
6. Optional: connect a logic analyzer to GPIO4 (GDO0) and GND. When the sensor
   transmits, GDO0 should show pulses of about 100 to 300 us.

The firmware has no error message when the CC1101 is missing. If no sensor
event arrives, check the wiring, the 3.3 V supply, and the CC1101 crystal first.

## Capture a sensor burst

Use the debug build to save the raw GDO0 edges. The debug build prints one text
block over USB after each burst, when the signal goes quiet.

1. Upload the debug build:
   ```sh
   pio run -e esp32dev-debug-edges -t upload
   ```
2. Open the serial monitor at 115200 baud and save the text output to a file.
   Many serial monitor programs can log to a file.
3. Connect the app over BLE and press Start. The USB port stays free for the
   edge log. You can also send
   `{"type":"cmd","action":"start"}` to the USB port.
4. Cause one transmission from the 315 MHz sensor. For example, spin the wheel
   or use a sensor test tool.
5. Wait for the block to finish, then stop scanning and save the log file.

One block looks like this:

```text
#EDGE_BEGIN count=202 overflow=0 dropped=0
E 0 0
E 123 1
E 246 0
#EDGE_END
```

`E <timeUs> <level>` is one edge. `level` is 0 for low and 1 for high.
`overflow=1` means the debug capture buffer was too small for the burst.
`dropped` above 0 means the interrupt ring buffer lost edges. If either value
is bad, repeat the capture and move the sensor closer to the antenna.

The USB log can also contain normal JSON sensor lines and status lines. The
replay tool ignores all lines that are not edge lines. Printing a block over USB pauses the main
loop, so use the normal build for app testing.

## Replay and compare with rtl_433

Replay the saved log on the host:

```sh
cd firmware/TPMSDroidReceiver
./tools/replay_edges.sh /path/to/capture.txt
```

The tool prints each row, its bits, and the decoded frame. A valid published
row gives a line like this:

```text
row 1: 120 bits
  ...bits...
  frame: protocol=Schrader-EG53MA4 id=73A29134 pressureKpa=2.75 tempC=23.0
```

To compare with `rtl_433`, use a separate RTL-SDR radio tuned to 315 MHz while
the ESP32 captures the same sensor:

```sh
rtl_433 -f 315M
```

Compare these fields between the replay output and the `rtl_433` output:
protocol (model), ID, pressure, temperature, and battery. The sensor repeats
the same ID. Pressure and temperature can change slowly between bursts.

If the replay output shows `frame: none`, compare the printed row bits with the
`rtl_433` result. The sensor may use a format that this firmware does not decode
yet, or the row may be damaged. Look for `# note:` lines from the tool. They
report a cut-off block, lost edges, or an edge count that does not match the
header.

To keep a real capture as a test fixture, save the log in
`firmware/TPMSDroidReceiver/test/fixtures/` and add the expected row or frame
to `test/run_host_test.sh`. The existing files in `test/fixtures/` show the
format.
