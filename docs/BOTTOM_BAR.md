# Bottom bar: design and release plan

The bar docked at the bottom of the screen (`ClimateOverlay`, 52 dp, over every app and below
CarPlay / Android Auto) used to show only the air conditioning. It now has a centre that changes.

Three independent reviews (driver safety, daily value, architecture) ranked the candidates. All
three chose next turn, speed and weather; climate buttons and volume completed the five.

## Rules

- **The edges never move:** driver temperature and tell-tales on the left, passenger temperature on
  the right. Only the centre changes. The window's size, flags and reserved area never change.
- **Nothing under the bar:** its height is reserved with `wm overscan` (root, Android 10 or older), and apps end there.
  Android 10 insets some windows by that area once and others (edge to edge) two or three times, so no single value fits
  all: with less than the height the bar covers the first, with all of it the others end too early. The launcher measures
  where the content of the app in front ends (`DockedStrip.timesTaken`), reserves the height divided by those times, and
  remembers it per activity. Home and the keyboard always get the whole height, and so does an app not measured yet. The
  launcher's own windows are laid out in the area (`insetReservedAreaOnce`), so they take it once.
  Measured on a K706: once, Android's settings; twice, YouTube, Apple Music, Waze and the unit's settings; three times,
  Google Maps. The display's own size never changed there (`takesTwice` is for a unit where it would).
- **Default = as before:** `barViews` is `{CLIMATE}`. Each new view is off until chosen.
- **One picker decides** (`core/pure/BarViewPicker`), pure and tested. No carousel, no polling: the
  view changes only on events, by priority:
  1. a timed notice, one at a time and never queued: new turn (8 s), weather warning (8 s, once per warning),
     and climate changed (5 s), this one only at rest;
  2. the latest of: the view the driver chose by tapping, or the player when the music started (it gives
     way 15 s after a pause; a gap under 3 s, as between tracks, is not a start);
  3. at rest: climate, or the clock if it is enabled and the air conditioning is off or unknown;
     otherwise the first enabled view with something to show.
- **A climate change never hides the player,** nor a view chosen by tapping, nor another notice: the climate popup slides
  up above the bar instead (`ClimateOverlay.popUp`), only while the climate is among the chosen views.
- **The player is for the head unit's own music:** while a phone is connected, sessions of its receiver app and of
  Bluetooth are left out (`MediaSessionSource.ownPlaying`, `core/pure/PhoneAudio`).
- **Tap the free part of the centre** for the next enabled view that has something to show.
- **Nothing moves under the finger:** no automatic change within 1 s of a touch; taps, on buttons too, are
  ignored for 400 ms after a change. One short fade, no loops, no scrolling text.
- **Climate buttons** (`barClimateButtons`, off by default) are part of the climate view: only what the car accepts
  (`ClimateToggle`, in order of importance: where not all fit, the first ones stay), lit only by what the car reports,
  and in the same place with the climate on or off. Never a power button: an accidental tap in winter fogs the glass.
  Pressing one keeps the climate for another 5 s, whether or not the car answers.
- **Weather:** at most 45 minutes old (`WeatherSchedule.CURRENT_MAX_AGE_MS`: it is fetched every 15, so two refreshes may
  fail), and only with the location allowed. A warning is announced once (`core/pure/WarningNews`, saved across restarts),
  however many updates repeat it; with Home in front and its own warnings on, its island does it instead
  of the bar. It says "possible ice", never ice: the forecast knows the air, not the road.
- **Volume:** the stereo's own where there is one, else Android's (`MusicVolume`). Presses count from the level shown, not
  from what the stereo last answered (`core/pure/VolumeDial`). Pressing keeps the view for 5 s, and while it is
  up the launcher's floating volume indicator stays hidden.
- **Never stale:** a view whose data is missing or old is not available, and shows nothing invented.
- **Without a climate service** (no CAN) there are no temperatures and no climate view: the clock takes
  its place, also when no chosen view has anything to show.
- Buttons are at least 48 dp; text comes from `strings.xml` in five languages.

## Speed, weather and Android's location rules

Without the background location permission, which the launcher doesn't ask for, Android gives no location to an app that
is only an overlay. So while the speed or the weather is chosen (`LauncherSettings.barUsesLocation`), `AssistService`
(the location foreground service of the driver assists, with its fixed notification) runs, whether or not any assist is
on. It can only start with Home in front: if Android ends the launcher while another app is, there is no speed, and the
weather can't be fetched for where the car is, until Home shows again. The location is used only with the screen on.

## Adding a view

1. A constant in `BarView`; its place there is its place in the tap order.
2. A file in `presentation/widget/bar/`; the compiler asks for it, and for when it is available, in `BottomBar.kt`.
3. Its source started and stopped in `BottomBar`, only while the view is chosen: never inside the view,
   which comes and goes.
4. News worth a timed notice: `onNotice` in `rememberBarSignals`, only while the view is chosen.
5. A name in `BAR_VIEW_LABELS` (settings), left out where the device can't show it.

## Releases

| Version | Content |
|---|---|
| 0.40.0 | Changing centre, tap to change, clock and climate; the bar also without a CAN service |
| 0.41.0 | Player of the head unit's own music; automatic, also under CarPlay |
| 0.42.0 | Climate buttons: defoggers, A/C, AUTO, recirculation (what the car accepts) |
| 0.44.0 | Next turn, and speed in red above the driver's limit |
| 0.45.0 | Outside weather with rain and ice warnings, and volume |

## Left out

Message text, lyrics, seek bar and spectrum (long glances, constant redraws); temperature + / −
(the car's service has no such command); calls (no proof the stereo's phone app reports them);
trip data and doors (already covered or lower value).
