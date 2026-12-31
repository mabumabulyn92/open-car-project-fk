# Architecture

This is the map of the code: layers, packages, how data flows, and where to look when
something breaks. Root package: `org.opencarproject.launcher`.

## Layers

```
┌──────────────────────────────────────────────────────────────┐
│ presentation  — Compose UI + state                            │
│  LauncherActivity · LauncherViewModel · LauncherScreen        │
│  grid/ · widget/ (built-in modules) · common/ (bars, scene)   │
│  drawer/ · settings/ · picker/                                │
└───────────────▲───────────────────────────┬──────────────────┘
                │ observes                   │ calls
┌───────────────┴──────────┐   ┌────────────▼─────────────────┐
│ domain                   │   │ data                         │
│  repository interfaces   │◄──┤  *RepositoryImpl · sources   │
│  use cases (one per class)│  │  AppWidgetHost · listeners   │
└───────────────▲──────────┘   └──────────────────────────────┘
                │ depends on
┌───────────────┴──────────────────────────────────────────────┐
│ core — no business rules                                      │
│  model (DTOs, enums) · pure (testable logic) · ui/theme · util│
└──────────────────────────────────────────────────────────────┘
                         di/AppContainer wires everything (manual DI)
```

**Dependency rule:** arrows point to `core`. `domain` imports no `android.*`; `data`
implements `domain` interfaces; `presentation` consumes `domain` and `core`. `AppContainer`
is the only composition root.

Some system integrations that are inherently UI-bound (media session, speed, weather,
notification listener state) are exposed as small `data/source` singletons or flows read
directly by composables; that is a deliberate simplification over a full repository.

## Packages

| Package | Responsibility | Key files |
|---|---|---|
| `core.model` | Persisted/shared DTOs and enums | `Models.kt` (`PlacedItem`, `LayoutDefinition`, `LauncherSettings`), `Enums.kt` |
| `core.pure` | Pure Kotlin logic, fully unit-tested | `GridMath`, `JsonLayoutCodec`, `AccentPalette`, `SpeedMath`, `SpeedUnits`, `Temperature`, `WeatherCodes`, `NetworkLabels`, `VibrantColor`, `TextSearch` |
| `core.pure.assist` | Driver assists: what to warn about and when, one detector each | `AssistEngine` (priority, one alert at a time), `RoadMemory` (learned bumps and curves, plus those of the map), `RoadMap` (reads the downloaded map), `JoltDetector` (bumps, in the bands of the body and the wheels), `CurveLearner`, `RoadAheadDetectors`, `SpeedLimitDetector`, `HeadlightsDetector`, `BreakDetector` |
| `core.ui.theme` | Material 3 theme, accent colors | `Theme.kt`, `Dimens.kt` |
| `domain.repository` | Contracts | `LayoutRepository`, `SettingsRepository`, `CatalogRepository`, `WidgetHostGateway` |
| `domain.usecase` | One operation per class | `AddItem`, `MoveItem`, `ResizeItem`, `ChangeGridSize`, `UpdateSettings`, … |
| `data.source` | System I/O and persistence | `LayoutDataSource`, `SettingsDataSource` (DataStore), `SystemCatalogSource`, `LauncherNotificationListener`, `MediaSessionSource`, `WeatherSource`, `SpeedReader`, `ObdSource` (Bluetooth LE ELM327 adapter: speed, rpm and car signals), `HotspotSource`, `DriveReader` (one sample per GPS fix), `AssistStore` (learned places, outside backups), `RoadMapSource` (downloads the OpenStreetMap road map and keeps the last good one) |
| `data.widget` | Widget host | `LauncherAppWidgetHost` |
| `presentation.launcher` | Activity, ViewModel, root screen, bars | `LauncherActivity`, `LauncherViewModel`, `LauncherScreen` |
| `presentation.grid` | Grid, cards, gestures, haptics | `WidgetGrid`, `PlacedItemCard`, `Haptics` |
| `presentation.widget` | Built-in modules & widget bridge | `NavigationCard`, `MediaPlayerCard`, `NotificationsCard`, `NotificationIsland`, `GlassWidgetHostView` |
| `presentation.common` | Top/bottom bar pieces | `WeatherIndicator`, `SpeedScene`, `SpeedGauges` (speedometer styles), `StatusIndicators`, `VolumeControl`, `DockFavorites`, `GoogleAssistantButton` |
| `presentation.assist` | Driver assists over any app | `DriverAssists` (wiring), `AssistService` (location foreground service, also for the speed in the bottom bar), `AssistOverlay` (the alert) |
| `presentation.navbar` | The launcher's back / home / recents over the system's bar, through an accessibility service | `NavBarService`, `NavBarWindow` (finds and covers the system's bar), `StatusBarButtons` (head units with the buttons in the status bar), `NavBar`, `NavGlyph` |
| `presentation.drawer` / `settings` / `picker` | App menu, settings, add panel | `AppDrawerSheet`, `AppsPage`, `SettingsScreen`, `WidgetPickerPanel` |
| `debug` (debug source set) | Test-only helpers | `FakeMediaSessionReceiver` |

## The grid

- `LayoutDefinition` stores the grid in **half cells horizontally** (`columnScale = 2`): an app
  icon is 1 column wide (two per visible cell); built-in modules and widgets span twice as many
  columns. Old layouts are migrated by `LayoutDefinition.toFineColumns()`.
- All geometry (pixel→cell, clamping, collisions, push-aside, refit when the grid size
  changes, placing new items where they fit) lives in `GridMath`.
- `JsonLayoutCodec` is tolerant: unknown fields are ignored and items of an unknown kind are
  dropped individually, so a downgrade never wipes the whole layout.

## Interaction flow (drag example)

```
PlacedItemCard (gesture) ─► GridMath.targetCell ─► LauncherViewModel.onMovePreview
     WidgetGrid previews the result live with GridMath.placeWithPush
     └─► onMoveEnd ─► MoveItem ─► LayoutRepositoryImpl ─► LayoutDataSource ─► DataStore
```

## Settings flow

```
SettingsScreen ─► LauncherViewModel.onXxxChange ─► UpdateSettings ─► SettingsDataSource (DataStore)
LauncherActivity / LauncherScreen collect viewModel.settings and apply them (theme, bars, scene…)
```

To add a setting: field in `LauncherSettings` → key + read/write in `SettingsDataSource` →
`onXxxChange` in the ViewModel → row in `settingItems` (`SettingsItems.kt`) → wire the callback
in `LauncherScreen`, through `SettingsActions`. The `.claude/skills/add-setting` skill walks through it.

The settings screen is a list of `SettingItem`, in the order they are shown: each one has its
category, optional parent and the texts the search looks in. Only the rows on screen of one category
are composed, so opening stays fast however many settings there are. Keep it that way: no queries
to the system while composing (`SettingsDevice` loads them in the background) and no content built
outside an item's lambda.

| File in `presentation/settings` | What it has |
|---|---|
| `SettingsScreen` | The dialog: search, categories, page and results |
| `SettingsItems` | Every setting, by category; `SettingsActions` |
| `SettingsControls` | Shared controls: switch, choice, catalog, colors, slider, stepper, buttons |
| `SettingsRows`, `NavBarSettings` | Settings with a control of their own |
| `SettingsWork` | What the device has, and work that outlives a row (updates, imports) |

## Where to look when something breaks

| Symptom | Place to inspect |
|---|---|
| Not offered as a home app | `AndroidManifest.xml` (`HOME` + `DEFAULT`) |
| Panel lacks widgets/apps | `data/source/SystemCatalogSource.kt` |
| Layout not persisted / lost | `data/source/LayoutDataSource.kt`, `core/pure/JsonLayoutCodec.kt` |
| Drag/resize misbehaves | `core/pure/GridMath.kt`, `presentation/grid/` |
| Widget blank or not added | `presentation/widget/GlassWidgetHostView.kt`, `LauncherActivity` bind/configure flow |
| Music card empty | `data/source/MediaSessionSource.kt` (needs notification access) |
| Notifications missing | `data/source/LauncherNotificationListener.kt` |
| Weather missing | `data/source/WeatherSource.kt`; in the bottom bar also `WeatherSchedule.isCurrent` (too old) |
| No speed in the bottom bar | Needs location, and Home shown once after the launcher starts; `DriverAssists.gpsReady`, `core/pure/FreshSpeed.kt` |
| Speed always 0 | `data/source/SpeedReader.kt` |
| Nothing from the OBD adapter | `data/source/ObdSource.kt` (log tag `OCP.Obd`); the signals of the car status module are those of one car, `core/pure/KiaSignals.kt` (other cars: [CAR_SIGNALS.md](CAR_SIGNALS.md)) |
| Motion glow ignores turns | `core/pure/turn/TurnDetector.kt` (gyroscope once alive, else GPS bearing), fed by `data/source/MotionReader.kt` |
| Assistant slow or doesn't open | `LauncherScreen` calls `Activity.showAssist` (system overlay, needs a default digital assistant); fallback intent in `WidgetHostGatewayImpl.launchAssistant` |
| Driver assists silent | **Status** in Settings → Car says what they receive (GPS, sensor rate, learned places) and why the last place was silent. They need location and "display over other apps", and Home shown once after boot. `logcat -s OCP.Assist`; `presentation/assist/DriverAssists.kt`, then `core/pure/assist/` (the simulated drives are in `AssistSimulationTest`) |
| Road map wrong or missing | Its state is under **Map of Mexico** in Settings → Car. Made by `.github/workflows/road-map.yml` with `scripts/road-map/extract.py` (format in its header) and published in the `road-map` release, which must stay a **prerelease**: the app updates itself from the latest release. Read by `core/pure/assist/RoadMap.kt`, downloaded by `data/source/RoadMapSource.kt` |
| Bottom bar shows the wrong thing | `core/pure/BarViewPicker.kt` (what goes first, see `docs/BOTTOM_BAR.md`), `presentation/widget/bar/BottomBar.kt` (what is available), `core/pure/PhoneAudio.kt` (whose music it is); its window is `ClimateOverlay` |
| Navigation bar missing or misplaced | `presentation/navbar/NavBarWindow.kt` (`measure`), `core/pure/NavBarMath.kt`; needs the accessibility service. Buttons in the status bar (QF firmware): `presentation/navbar/StatusBarButtons.kt` |
| Theme/colors | `core/ui/theme/Theme.kt`, `core/pure/AccentPalette.kt` |
