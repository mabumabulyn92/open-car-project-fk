---
name: map-car-signal
description: Find where a car keeps a signal (doors, tires, lights, turn signals, brake, gear, rpm, speed, fuel, temperature…) in OBD2/UDS through an ELM327 adapter or in the head unit's own CAN app through adb, then decode it, test it and add it to Open Car Project. Use when someone wants more car functions, or has another car, adapter or head unit.
---

# Map a car signal

Paths are under `app/src/main/kotlin/org/opencarproject/launcher/`. If something that already worked is
missing, late or wrong, use `diagnose-car-data` instead. User guide: `docs/CAR_SIGNALS.md`.

## Safety (say it to the user before the first request, and stop if they can't comply)

- **Only reads go to the car.** `ObdProbe.java` refuses the rest: erasing codes, sessions, security access,
  actuators, writes, resets. Never widen its filter, use another tool to get around it, or send those by hand.
- **Controls are moved parked outdoors, on flat ground, handbrake on, nobody near the car.** For R and D: engine only if
  needed, someone in the driver's seat with the foot on the brake.
- **Nobody looks at or touches a screen while driving.** What needs movement (speed, some tires) is recorded
  unattended and read once parked: started before leaving, only requests already confirmed while parked, with the adapter and cables
  clear of the pedals.
- Unplug the adapter and stop if a new warning light, message or odd behavior appears. Write it down; don't clear codes.
- Reads load the car's network and battery: requests one at a time, engine-off sessions of 15 minutes at most, and stop if
  `ATRV` falls below about 12.2 V (adapters measure it roughly).

## 1. Ask first

Ask in one message; don't guess the answers. Never ask for the VIN, plates or location.

| Needed | Why |
|---|---|
| Which function | One at a time |
| Make, model, year, market (country) | Same name, other electronics |
| Engine, fuel, transmission | Addresses and identifiers differ |
| Adapter: model, Bluetooth name; LE, classic or Wi-Fi | `ObdSource` only takes Bluetooth **LE**, "OBD" in the name, service `fff0` |
| Head unit: brand, model, Android version; does `adb devices` list it? | The probe runs there |
| Does the car's or the stereo's own screen already show it? | It may need no OBD at all |

## 2. Research

Search with make, model, year, engine and market only. Good sources: the adapter's and stereo's manuals, open source
projects (OBD PID lists, opendbc), owners' forums. Keep a table: signal, request, byte/bit, source, and a status of
**published** (someone says so), **answered** (this car replies) or **confirmed** (section 5). Another car's or a
sibling model's data is only *published*. Offset conventions differ between lists: some count from the first data byte, some
from the reply's `62`.

## 3. The head unit first (adb, read-only)

```bash
adb shell getprop | grep -iE 'car|can|mcu|platform'
adb shell pm list packages -f | grep -iE 'can|car|vehicle|mcu'
adb shell dumpsys package <vendor.package>   # its actions and services
adb logcat -v time > /tmp/ocp-logcat.txt     # in the background while one control moves; then stop it
```

- Units with `com.qf.vehicle`: turn on the launcher's door alert and run `adb logcat -s DoorSource` (in the background): it prints the raw frame of
  each change. Climate frames: `adb shell setprop log.tag.ClimateSource DEBUG`, then `adb logcat -s ClimateSource`.
- `assets/climate/qf.json` only renames packages, actions and classes of that same vendor SDK. Another vendor needs a source of its
  own; what can be reused is `DoorState`, `ClimateState`, `RadarState` and their screens.
- Listen only: no `service call` with unknown codes, no replaying vendor broadcasts.
- A value that never changes proves nothing: one CAN box answered rpm 0 with the engine running.

## 4. The car (OBD2)

Build and run the probe (SDK packages of `docs/DEVELOPMENT.md` §1). It runs on the head unit, or on any Android phone with
USB debugging near the car. Write the paths out: shell variables don't always survive between commands, and captures must stay out of the repo.

```bash
export ANDROID_HOME=/path/to/android-sdk      # needed here even if you use local.properties
mkdir -p /tmp/ocp-probe && javac --release 11 -cp "$ANDROID_HOME/platforms/android-37.0/android.jar" \
  -d /tmp/ocp-probe .claude/skills/map-car-signal/ObdProbe.java
java -cp "/tmp/ocp-probe:$ANDROID_HOME/platforms/android-37.0/android.jar" ObdProbe check
"$ANDROID_HOME/build-tools/37.0.0/d8" --min-api 26 --lib "$ANDROID_HOME/platforms/android-37.0/android.jar" \
  --output /tmp/ocp-probe/probe.jar /tmp/ocp-probe/*.class
adb push /tmp/ocp-probe/probe.jar /data/local/tmp/
```

The adapter takes one client. Close other OBD apps, and make the launcher let go by revoking what it scans with (this closes it):
`adb shell pm revoke org.opencarproject.launcher <permission>`, where `<permission>` is `android.permission.BLUETOOTH_SCAN` on Android 12 or
later and `android.permission.ACCESS_FINE_LOCATION` before (GPS stops too; decline if the launcher asks for it).

Adapter plugged in, ignition on, engine off:

```bash
adb shell CLASSPATH=/data/local/tmp/probe.jar app_process / ObdProbe scan
adb shell CLASSPATH=/data/local/tmp/probe.jar app_process / ObdProbe <address> ATRV ATDPN ATH1 0100 010C 010D
```

If `scan` fails or finds nothing, read the address in a BLE scanner app on that same device. The probe stops by itself if the adapter isn't an
ELM327 (some car dongles speak only to their own app), goes silent, or doesn't accept a setting.

1. **Standard PIDs** (`01xx`): `0100` returns which of 01-20 exist, its last bit whether `0120` does, and so on, for each module
   that answers. If the PID exists, use it and skip to section 5.
2. **Manufacturer data** (`22` + a 4-digit identifier), in a run of its own: choose the module, then ask. `ATDPN` gives the protocol; ignore a leading `A`.
   - 6 or 8, 11-bit CAN: `ATSH<module> ATCRA<reply> ATFCSH<module> ATFCSD300000 ATFCSM1 22<identifier>`. The `ATFC…` let long answers through.
     The gear of a 2016 Kia Sportage: `ATSH7D1 ATCRA7D9 ATFCSH7D1 ATFCSD300000 ATFCSM1 22C101`.
   - 7 or 9, 29-bit CAN: `ATSHDAxxF1 ATCRA18DAF1xx ATFCSH18DAxxF1`, `xx` being the module. 1 to 5 have no CAN addresses.
   - Take the reply address from the source that published the identifier. Request + 8 is common, not universal (many VW group modules use others), and
     with the wrong one `NO DATA` proves nothing.
3. **Refusals**, `7F` + service + reason: `11`/`12` not supported; `13` wrong format, ask one identifier at a time; `21` busy, try again; `22` not
   now (ignition, engine); `31` not available here; `78` wait, the answer is coming; `33`, `7E`, `7F` locked or in another session:
   **stop with that one**. Silence isn't proof that it doesn't exist.
4. **Trying a range** only after the published ones: at most 256 identifiers per module and sitting. Never on airbags, ABS/ESP, steering
   or driver assistance: there, only identifiers already published for that car.

The probe refuses the usual places of the VIN and serials, but each maker may have others: if an answer reads as a 17-character text, discard it and
don't ask for it again. On one clone, about 2% of the answers came garbled, and several identifiers per request gave false refusals.

## 5. Capture and confirm

`seconds=N` (900 at most) repeats the requests and prints an answer only when it changes, with the seconds since the start:

```bash
adb shell CLASSPATH=/data/local/tmp/probe.jar app_process / ObdProbe <address> seconds=300 \
  ATRV ATSH771 ATCRA779 ATFCSH771 ATFCSD300000 ATFCSM1 22BC05 22BC06 > /tmp/ocp-probe/capture.txt
```

Run it in the background, note the clock time when it starts, and guide the user meanwhile.

1. **Baseline**, 60 s without touching anything. Discard every bit that moves: counters, voltages, temperatures.
2. **One control**, on and off 4 times, holding each position for a different time (5 to 15 s). Tell the user each step and
   have them confirm it; note the times. A regular rhythm can match a counter.
3. **Keep** the bits that follow every hold. Garbled and missing answers are gaps, never 0.
4. **Repeat the whole sequence** in another order, after switching the ignition off and on. This is what separates signals from
   coincidences.
5. **Move the neighbors** (the other doors, lights, lock) to see that the bit isn't theirs.
6. For numbers, compare 3 or more points with a gauge or a tool. Check byte order, scale, offset and sign; `FF` or -40 often mean "no data".

Lamps blink: look for "lit at some moment of the hold", and prefer the bit of the switch.

**Stop** when two full sequences over the listed identifiers show nothing. "Not found" is a valid result: report the car, ignition
state, modules, identifiers, refusals and sequence, so nobody repeats it. Don't open a session to look further.

## 6. Add it

- **Standard PID**: decoder in `core/pure/Elm327.kt`, a nullable field in `ObdReading` and its request in `Link.poll`
  (`data/source/ObdSource.kt`).
- **Manufacturer data**: `core/pure/<Make>Signals.kt`, following `KiaSignals.kt`. Reuse `KiaSignals.block` (answers in several
  frames), `select` and `flowControl` (both assume 11-bit; `select`, also + 8).
- `ObdSource` reads `KiaSignals` directly. Choosing the car needs a setting (`add-setting`) whose default stays as today; don't detect
  it by trying, another car can give a believable wrong answer. A first PR with only the decoder and its test is welcome: say it isn't connected.
- Ask only for what is on screen, like `ObdSource.signals` and `lever`: each request delays the others.
- Doors: `DoorOverlay` only reads `DoorSource`, which needs the `com.qf.vehicle` app. Doors from OBD have to be joined there as another
  source of `DoorState`, asked for only while the alert is on. New card: `add-builtin-module`. State the car in the KDoc and the CHANGELOG.

## 7. Test

1. **JVM** (`run-tests`): real captured answers in `app/src/test/kotlin/org/opencarproject/launcher/core/pure/`, as in
   `KiaSignalsTest.kt`: each position, plus a cut answer, two mixed, `NO DATA`, `7F…` and empty.
2. **Fake input** (`debug-tools`): doors, climate, radar, GPS and OBD (`DEBUG_OBD`) have it. Real timing and reconnection still need the adapter.
3. **On the head unit** (`run-on-emulator` for installing): move the control, compare the screen with the dashboard, then ignition
   off and on, and adapter out and in. A debug build doesn't install over the published one (another signature), and uninstalling loses the layout.
4. **Report three lists**: tested on the JVM, seen on the car, not seen. Never write "works" for what wasn't seen.

## Clean up

```bash
adb shell rm /data/local/tmp/probe.jar
adb shell pm grant org.opencarproject.launcher <permission>   # the one you revoked
rm -r /tmp/ocp-probe /tmp/ocp-logcat.txt                      # once the useful answers are in the tests
```

Unplug the adapter if it stays powered with the car off. Captures stay out of git; before pasting one, remove Bluetooth addresses, serials, VIN
(17 characters, also in hex) and location.
