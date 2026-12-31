---
name: debug-tools
description: Feed fake input to Open Car Project for debugging — fake media session, notifications, GPS location/speed, OBD adapter (rpm, turn signals, gear), navigation guidance, wallpaper — and read logs or saved state. Use when testing the media card, notification island, speed scene, weather or navigation module without real apps or a car.
---

# Debug tools

All commands assume `P=org.opencarproject.launcher` and a debug build installed.

## Media session (debug builds only)

```bash
R="-n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_MEDIA"
adb shell am broadcast $R --es title "Song" --es artist "Artist" --es album "Album" \
  --ei color 15022389 --el duration 210000 --el position 30000
adb shell am broadcast $R --es state pause   # or: stop
```

Previous / next change the track. The cover opens the system's sound settings, in place of a player app.

Escape spaces in values for the device shell: `--es title "Midnight\ Drive"`.

## Wallpaper

`adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_WALLPAPER`

## Parking radar (debug builds only)

Feeds the reverse overlay without a car. Zones per sensor, left to right: -1 none, 0 clear,
1 closest … 10 farthest. Bumpers have 6 slots (default: corners absent), sides 4.

```bash
adb shell am broadcast -a com.qf.action.BACKCAR_START -p $P      # show the overlay
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_RADAR \
  --es rear "-1,0,1,5,0,-1" --es front "-1,0,0,10,0,-1"
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_RADAR --ez clear true
```

## Climate bar (debug builds only)

The emulator has no CAN service, so the climate settings are hidden. `everywhere` switches the
bar on (and over every app or not); the bar shows only on a change, so send two readings.
Docked, starting the bar forgets a reading sent before: it shows the clock until the next one.

```bash
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_CLIMATE --ez everywhere true --ei temp 21
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_CLIMATE --ez everywhere true --ez docked true   # docked bar, apps resized
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_CLIMATE --ei temp 23 --es air front   # face|feet|front, --ez off true
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_CLIMATE --ez unavailable true   # again a unit without CAN
# the climate buttons: what the car accepts (all, or SettingType names such as "Ac,Auto"); the fake car answers each press
# after 300 ms (--ei answerMs N; -1 = never) and logs it (logcat -s FakeCar). Send it with the bar already up
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_SETTING --es set "barClimateButtons=true"
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_CLIMATE --ei temp 21 --es commands all
# what the docked bar can show, by BarView name (default CLIMATE); a tap on its centre goes to the next
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_SETTING --es set "barViews=CLIMATE+CLOCK+PLAYER+ROUTE+SPEED+WEATHER+VOLUME"
# a phone connected by CarPlay / Android Auto, as ZLink announces it (DISCONNECT ends it); the phone's screen in Home also needs root adb
adb shell am broadcast -p $P -a com.zjinnova.zlink --es status CONNECTED
```

The bar's player shows `DEBUG_MEDIA` (above). To test what the connected phone plays, install a second debug build
with `applicationId = "com.zjinnova.zlink"` and send `DEBUG_MEDIA` to it: its session must not reach the bar.

Door alert (`--ez enable true` turns the launcher's alert on; needs "display over other apps"):

```bash
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_DOORS --ez enable true --es open "fl,trunk"
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_DOORS --es open none   # all closed
```

OBD adapter: speed, rpm, turn signals, brake and lever, for the RPM and Car status modules and the bars. Each command replaces
the whole reading, which stays until `clear`; the real adapter isn't searched for meanwhile:

```bash
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_OBD --ei kmh 40 --ei rpm 2100 --es on "left,brake" --es lever D
# on: left, right, hazard, brake; lever: P|R|D; --ez unsupported true: a car whose signals can't be read
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_OBD --ez clear true
# in the bars, and as the speed source:
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_SETTING --es set "barTurnSignals=true,barGearLever=true,speedSource=OBD"
```

Launcher volume indicator (recent Android no longer broadcasts volume changes, so fake one with `level`):

```bash
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_VOLUME --ez enable true
# optional with enable: --es position TOP|CENTER|BOTTOM --es size SMALL|MEDIUM|LARGE
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_VOLUME --ei level 60
```

Driver assists (the overlay permission is needed; without `enable` nothing changes in the settings):

```bash
adb shell appops set $P SYSTEM_ALERT_WINDOW allow
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_ASSIST --es enable all   # none, or "SPEED,BUMP"
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_ASSIST --es show CURVE --ei kmh 50 --ez left true
# show: CURVE|BUMP|SPEED|HEADLIGHTS|BREAK, with --ei kmh / --ei minutes
adb shell run-as $P cat no_backup/driver_assists.json   # what they have learned (saved every minute)
```

On an emulator without hardware acceleration, Home's animations keep the main thread busy: put another
app in front before feeding GPS and `sensor set acceleration`, or fixes and jolts arrive too late to match.

Any setting, by its `LauncherSettings` field name (no need to open the settings; sets of enums as `A+B`):

```bash
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_SETTING --es set "navBar=true,themeMode=LIGHT"
# the navigation bar also needs its accessibility service:
adb shell settings put secure enabled_accessibility_services $P/$P.presentation.navbar.NavBarService
```

Weather pill, card and warnings, without internet (`rain`, `ice` or `clear`; a real fetch replaces it):

```bash
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_WEATHER --es kind rain --ei ageMinutes 5
```

The docked bar leaves the weather out from 45 minutes of age on, and announces each warning once, also across restarts;
to see it again: `adb shell run-as $P rm shared_prefs/bar_weather.xml` and restart the launcher.
Volume from outside the launcher: `adb shell media volume --stream 3 --set 7` (or `input keyevent VOLUME_UP`).

## Notifications

```bash
adb shell cmd notification post -t "Title" tag1 "Body"
adb shell cmd notification post -S messaging --conversation "Team" --message "Ana:Hi" -t "Team" tag2 "Ana: Hi"
adb shell cmd notification cancel tag1
```

## GPS location and speed

```bash
adb shell appops set com.android.shell android:mock_location allow
adb shell cmd location providers add-test-provider gps
adb shell cmd location providers set-test-provider-enabled gps true
adb shell cmd location providers set-test-provider-location gps --location 19.4326,-99.1332
```

Speed is derived from consecutive fixes: send one fix per second, moving
`speed_m_s / 111320` degrees of latitude each time (script in `docs/DEVELOPMENT.md` §6).

On an emulator (also with Android 10, whose shell has no `cmd location`): `adb emu geo fix -99.1332 19.4326 2240 8 20`
(longitude, latitude, altitude, satellites, speed: 20 reads as 72 km/h). It then repeats that fix by itself; to lose the
signal, `adb shell settings put secure location_mode 0` (3 brings it back).

## Navigation guidance

Fake guidance (debug builds): the same `text` with another `distance` is the same turn. Tapped, it opens the
system's location settings in place of a navigation app. `angle` turns the arrow clockwise.

```bash
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_ROUTE --es distance "200\ m" --es text "Turn\ right" --ei angle 90
adb shell am broadcast -n $P/.debug.FakeMediaSessionReceiver -a $P.DEBUG_ROUTE --ez end true
```

With Google Maps:

```bash
adb shell am start -a android.intent.action.VIEW -d "google.navigation:q=19.4270,-99.1677" -p com.google.android.apps.maps
```

## Logs and state

```bash
adb logcat --pid=$(adb shell pidof $P)        # app logs
adb logcat -b crash                           # crashes
adb logcat -s OCP.Notif OCP.Media             # listener bind/rebind and media session errors
adb shell run-as $P ls files/datastore/       # saved layout / settings
adb shell pm clear $P                         # reset everything
```
