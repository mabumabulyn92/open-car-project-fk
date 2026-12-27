package org.opencarproject.launcher.core.pure

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.opencarproject.launcher.core.model.GridSpec
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.LayoutDefinition
import org.opencarproject.launcher.core.model.PlacedItem

/**
 * Everything the user arranged: home screen, bar shortcuts and settings. Only what
 * [LayoutDefinition] and [LauncherSettings] hold: no places, trips, keys or accounts.
 */
data class Backup(
    val layout: LayoutDefinition,
    val settings: LauncherSettings,
    val appVersion: String,
    /** Head unit it was made on: another one keeps its own camera and factory-screen settings. */
    val device: String,
    val createdAtMs: Long,
) {
    /**
     * The settings to apply on [thisDevice], which now has [current]. The ones tied to the head
     * unit's hardware aren't taken to another model: a wrong camera would hide the reverse view.
     */
    fun settingsFor(thisDevice: String, current: LauncherSettings): LauncherSettings =
        if (thisDevice == device) {
            settings
        } else {
            settings.copy(
                reverseOverlay = current.reverseOverlay,
                reverseCameraId = current.reverseCameraId,
                hideSystemReverseView = current.hideSystemReverseView,
                hideNativeAcPopup = current.hideNativeAcPopup,
                launcherDoorAlert = current.launcherDoorAlert,
                climateBarDocked = current.climateBarDocked,
            )
        }
}

/** What came out of a file the user picked. */
sealed interface BackupReading {
    data class Ok(val backup: Backup) : BackupReading

    /** Made by a newer version, in a format this one doesn't know. */
    data object Newer : BackupReading

    /** Another kind of file, or a damaged one. */
    data object Unreadable : BackupReading
}

/** Backup file reader and writer. The file may have been edited or damaged: nothing in it is trusted. */
object BackupCodec {

    private const val FORMAT = "open-car-project-backup"
    private const val VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(backup: Backup): String = json.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("appVersion", backup.appVersion)
            put("device", backup.device)
            put("createdAtMs", backup.createdAtMs)
            put("settings", json.encodeToJsonElement(backup.settings))
            // Ids of widgets already taken off mean nothing in a file.
            put("layout", json.encodeToJsonElement(backup.layout.copy(removedWidgetIds = emptyList())))
        },
    )

    fun decode(text: String): BackupReading = runCatching {
        val root = json.parseToJsonElement(text).jsonObject
        if (root.text("format") != FORMAT) return BackupReading.Unreadable
        if ((root["version"] as JsonPrimitive).intOrNull!! > VERSION) return BackupReading.Newer
        BackupReading.Ok(
            Backup(
                layout = layout(root.getValue("layout")) ?: return BackupReading.Unreadable,
                settings = settings(root.getValue("settings").jsonObject),
                appVersion = root.text("appVersion").orEmpty(),
                device = root.text("device").orEmpty(),
                createdAtMs = (root["createdAtMs"] as? JsonPrimitive)?.longOrNull ?: 0,
            ),
        )
    }.getOrDefault(BackupReading.Unreadable)

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    /** Each setting on its own: one this version doesn't understand keeps its default, the rest apply. */
    private fun settings(saved: JsonObject): LauncherSettings {
        val valid = saved.filter { (key, value) ->
            runCatching { json.decodeFromJsonElement<LauncherSettings>(JsonObject(mapOf(key to value))) }.isSuccess
        }
        return json.decodeFromJsonElement<LauncherSettings>(JsonObject(valid)).withinLimits()
    }

    /** The limits the settings screen applies: a zoom of 0 would leave no way to fix it. */
    private fun LauncherSettings.withinLimits() = copy(
        rocketKmh = rocketKmh.coerceIn(RocketKmhRange),
        assistSpeedLimitKmh = assistSpeedLimitKmh.coerceIn(RocketKmhRange),
        ultraTakeoffKmh = ultraTakeoffKmh.coerceIn(RocketKmhRange),
        wakeVolumePercent = wakeVolumePercent.coerceIn(WakeVolumeRange),
        uiScale = uiScale.coerceIn(UiScaleRange),
        menuIconScale = menuIconScale.coerceIn(MenuIconScaleRange),
        motionGlowSensitivity = motionGlowSensitivity.coerceIn(MotionGlowSensitivityRange),
        motionGlowSmoothness = motionGlowSmoothness.coerceIn(MotionGlowSmoothnessRange),
        // The rest of the ranges are applied by SettingsDataSource when reading.
    )

    /** Cards of an unknown type are dropped; the rest go where they were if the grid allows it. */
    private fun layout(saved: JsonElement): LayoutDefinition? {
        val layout = JsonLayoutCodec().decode(saved.toString())?.toFineColumns() ?: return null
        val scale = LayoutDefinition.COLUMN_SCALE
        val grid = GridSpec(
            columns = layout.grid.columns.coerceIn(GridColumnsRange.first * scale, GridColumnsRange.last * scale),
            rows = layout.grid.rows.coerceIn(GridRowsRange),
        )
        val items = layout.items.distinctBy { it.id }.fold(emptyList<PlacedItem>()) { placed, item ->
            GridMath.fit(item, placed, grid)?.let { placed + it } ?: placed
        }
        return LayoutDefinition(grid = grid, items = items, columnScale = scale)
    }
}
