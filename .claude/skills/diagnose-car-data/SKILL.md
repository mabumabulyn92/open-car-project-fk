---
name: diagnose-car-data
description: Find out why car data in Open Car Project is missing, late, frozen or wrong — adb or Bluetooth connection, ELM327 clone quirks, OBD protocol, unsupported PID, request queue latency, head unit CAN app. Use when speed, rpm, turn signals, gear, doors or climate from the car don't show or don't match the dashboard.
---

# Diagnose car data

Ask first, unless already known: car (make, model, year, engine, transmission, market), adapter, head unit and Android version, what is shown,
what was expected, since when, engine on or off. Never the VIN, plates or location. Safety rules, the probe and how to free
the adapter are in `map-car-signal`: read its Safety section before sending anything.

Go down the layers and stop at the first one that fails. Change one thing at a time.

## 1. adb

`adb devices`: `unauthorized` → accept the prompt on the screen; `offline` or nothing → cable, or over Wi-Fi the stereo must be awake
and on the same network (some only reopen the port after a full restart). Several adb users on one computer: put
`ANDROID_ADB_SERVER_PORT=5057` before every `adb`, `kill-server` included: without it you would stop everyone's.

## 2. Launcher and adapter

```bash
P=org.opencarproject.launcher
adb logcat -d -s OCP.Obd                    # connection and speed of the adapter; without -d it never ends
adb shell dumpsys package $P | grep versionName
adb shell dumpsys package $P | grep -E 'BLUETOOTH_(SCAN|CONNECT)|ACCESS_FINE_LOCATION'
adb shell dumpsys bluetooth_manager | grep -E '^  (enabled|state)'
```

| What you see | Meaning, next step |
|---|---|
| Nothing in the log | Nobody asks for car data: put the RPM or Car status module on screen, or the speed source on OBD. Then permission and Bluetooth. Or the log was overwritten: reopen the launcher |
| Never `adapter ready` | Not Bluetooth LE, no "OBD" in its name, no service `fff0` (check with the probe's `scan`), or another app or phone holds it |
| `not an ELM327` | Once: a lost answer. On every try (each 10 s): another kind of dongle |
| `scan failed`, `can't scan` | Bluetooth restarting or permission revoked. It tries again every 10 s |
| `adapter ready`, no values | The car doesn't answer: ignition, then section 3 |
| Speed but no rpm | The speed may be the GPS's: ask `010C` with the probe |
| It stops after starting the engine | Some stereos restart Bluetooth then. It should come back in under a minute |

**Since an update**: ask for the previous version and read what changed:
`git log -p v<old>..v<new> -- '*ObdSource.kt' '*Elm327.kt' '*KiaSignals.kt'`. Don't uninstall to go back: the layout would be lost.

## 3. The car's answers

Free the adapter, ignition on, and ask with the probe: `ATI ATRV ATDPN 0100 010D 010C 010C0D1`.

| Answer | Meaning |
|---|---|
| `?` | The clone lacks that command |
| `UNABLE TO CONNECT`, `BUS INIT: ERROR` | Ignition off, or no common protocol |
| `NO DATA` once in a while | Normal. Always: unsupported PID, or `ATSH`/`ATCRA` still set for another module |
| `7F…` | A refusal: the list is in `map-car-signal`, section 4 |
| Only the first line of a long answer | Flow control (`ATFCSH`, `ATFCSD300000`, `ATFCSM1`) |
| Two answers mixed | Two clients on the adapter, or a late answer to the previous request |
| `010C` answers but `010C0D1` doesn't | The car takes one PID at a time; `ObdSource` already falls back |
| Turn signals and gear never appear | They are those of one car (`core/pure/KiaSignals.kt`): map yours |

## 4. Late

An ELM327 takes one command at a time, up to its `>`, so everything shares a queue. The age of a value is about one whole round:
exchanges × time of each. Speed and lights are 6 exchanges (two commands to choose the module and one to read, twice): 0.3 s at 50 ms each,
2 s at 330 ms.

- The log's `N ms per speed read` appears every 50 reads. It includes choosing the module, so with
  signals on screen it is about 3 exchanges: compare a third of it with the probe's time for `010D`.
- **Every command slow**: the adapter. One clone switched between 30-150 ms and about 330 ms for no known reason; another adapter is the test.
- **One value slow**: its module (a gear request took 1 s on one car) or its turn in the queue: `Link.poll` and `KiaSignals.gearDue`.
- **Slower with more on screen**: expected. Fix it by asking for less, or less often. Never by sending without waiting for the prompt.

## 5. Wrong or frozen

- **Constant**: a placeholder, or not that signal. It counts only if it follows the control (`map-car-signal`, section 5).
- **Off by a factor, or jumps**: byte order, scale, sign, offset. Decode a captured answer by hand and put it in a JVM test.
- **Speed**: while the adapter is silent the launcher uses GPS, which hides a broken link; read the log, not the number. Dashboards usually read a little high.
- **Doors, climate or radar**: they come from the stereo's CAN app, not OBD. `adb logcat -d -s DoorSource ClimateSource ReverseSource`; doors
  show nothing until the first change.

## 6. Close

Fix the cause with a test that fails without it (`run-tests`), then repeat the original symptom on the car. Undo what you changed (permissions, adb server,
probe). Report the cause with its evidence, what was seen fixed and what wasn't checked. Without evidence, say "not found" and list what was ruled out.
Where each source lives: `docs/ARCHITECTURE.md`, "Where to look when something breaks".
