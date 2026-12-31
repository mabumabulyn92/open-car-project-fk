package org.opencarproject.launcher.debug

import org.opencarproject.launcher.core.model.VolumePosition
import org.opencarproject.launcher.core.model.VolumeSize
import java.lang.reflect.ParameterizedType
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DoorState
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.presentation.assist.DriverAssists
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.ClimateState
import org.opencarproject.launcher.core.model.ClimateTemp
import org.opencarproject.launcher.core.model.ClimateToggle
import org.opencarproject.launcher.data.source.ClimateSource
import org.opencarproject.launcher.data.source.DoorSource
import org.opencarproject.launcher.data.source.ObdReading
import org.opencarproject.launcher.data.source.ObdSource
import org.opencarproject.launcher.core.pure.CarSignals
import org.opencarproject.launcher.core.pure.GearLever
import org.opencarproject.launcher.data.source.WeatherStore
import org.opencarproject.launcher.core.pure.WeatherReport
import org.opencarproject.launcher.presentation.widget.VolumeOverlay
import org.opencarproject.launcher.data.source.SettingsDataSource
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import androidx.core.graphics.createBitmap
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import org.opencarproject.launcher.core.model.RadarSensor
import org.opencarproject.launcher.core.model.RadarState
import org.opencarproject.launcher.data.source.ReverseSource

/**
 * Debug only. Publishes a fake MediaSession to test the player and the island:
 *
 * Test wallpaper: ... -a org.opencarproject.launcher.DEBUG_WALLPAPER
 *
 * Fake parking radar (reverse overlay): ... -a org.opencarproject.launcher.DEBUG_RADAR \
 *   --es rear "-1,0,1,5,0,-1" [--es front ...] [--es left "0,0,3,0"] [--ez clear true]
 *
 * Fake climate reading (climate bar): ... -a org.opencarproject.launcher.DEBUG_CLIMATE \
 *   --ei temp 22 --ei fan 3 [--es air face|feet|front] [--ez off true] [--ez everywhere true] [--ez docked true]
 *   (the bar only shows on a change, so send two different readings)
 *   [--ez unavailable true]: a head unit without a climate service
 *   [--es commands all|"Ac,Auto"] [--ei answerMs 300]: what the car accepts; it answers each button after answerMs (-1 = never)
 *
 * Fake doors (door alert): ... -a org.opencarproject.launcher.DEBUG_DOORS \
 *   --es open "fl,fr,rl,rr,trunk,hood" (any subset; "none" closes all) [--ez enable true]
 *
 * Fake reading of the OBD adapter (kept until `--ez clear true`): ... -a org.opencarproject.launcher.DEBUG_OBD \
 *   [--ei kmh 40] [--ei rpm 2100] [--es on "left,right,hazard,brake"] [--es lever P|R|D] [--ez unsupported true]
 *
 * Launcher volume indicator on/off, or a fake change: ... -a org.opencarproject.launcher.DEBUG_VOLUME [--ez enable true] [--ei level 60]
 *
 * Fake forecast (weather pill, card and warnings): ... -a org.opencarproject.launcher.DEBUG_WEATHER --es kind rain|ice|clear [--ei ageMinutes 5]
 *
 * Driver assists on ("all", "none" or names), or a fake alert: ... -a org.opencarproject.launcher.DEBUG_ASSIST \
 *   [--es enable all] [--es show CURVE|BUMP|SPEED|HEADLIGHTS|BREAK] [--ei kmh 60] [--ei minutes 125] [--ez left true]
 *
 * Fake guidance of a navigation app (kept until `--ez end true`; its tap opens the system's location settings): \
 *   ... -a org.opencarproject.launcher.DEBUG_ROUTE --es distance "200 m" --es text "Turn right" [--ei angle 90]
 *
 * Any setting by its field name: ... -a org.opencarproject.launcher.DEBUG_SETTING --es set "navBar=true,themeMode=LIGHT,barViews=CLIMATE+CLOCK"
 *
 * adb shell am broadcast -n org.opencarproject.launcher/.debug.FakeMediaSessionReceiver \
 *   -a org.opencarproject.launcher.DEBUG_MEDIA --es title "Canción" --es artist "Artista" \
 *   --es album "Álbum" --ei color 0xE53935 --es state play|pause|stop --el duration 210000 --el position 30000
 *
 * It also publishes a five-track queue with multicolor covers; picking one from the player
 * plays it (`--ez queue false` publishes none). Previous and next go through the same tracks.
 * The system's sound settings stand in for the app that opens from the cover.
 */
class FakeMediaSessionReceiver : BroadcastReceiver() {

    /** An answer like Open-Meteo's: [kind] starts in about two hours. */
    private fun fakeForecast(kind: String, now: Long): String {
        val hour = now - now % 3600
        val ice = kind == "ice"
        val rain = kind == "rain"
        val offsets = -6..18
        val midnight = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0)
        }.timeInMillis / 1000
        fun series(value: (Int) -> Any) = offsets.joinToString(",", "[", "]") { value(it).toString() }
        return """{"current":{"temperature_2m":${if (ice) 2.1 else 21.3},"weather_code":2,"is_day":1},
            "daily":{"sunrise":[${midnight + 25_800}],"sunset":[${midnight + 65_400}]},
            "hourly":{"time":${series { hour + it * 3600L }},
            "temperature_2m":${series { if (ice) 2.5 - it else 21.0 - kotlin.math.abs(it) * 0.6 }},
            "precipitation_probability":${series { if (rain && it in 3..6) 85 - it * 5 else if (ice && it < 0) 60 else 5 }},
            "precipitation":${series { if (rain && it in 3..6) 1.4 else if (ice && it < 0) 0.4 else 0.0 }},
            "weather_code":${series { if (rain && it in 3..6) (if (it == 4) 95 else 61) else if (ice && it > 2) 0 else 2 }}}}"""
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "org.opencarproject.launcher.DEBUG_RADAR") {
            // Zones per sensor, left to right (-1 none, 0 clear, 1 closest .. 10 farthest);
            // `--ez clear true` removes the radar ("No sensors").
            // Bumpers default to this car's layout (corners absent, inner sensors clear); sides to none.
            fun zones(key: String, default: String) =
                (intent.getStringExtra(key) ?: default).split(",").map { RadarSensor(it.trim().toIntOrNull() ?: -1) }
            ReverseSource.debugRadar(
                if (intent.getBooleanExtra("clear", false)) null
                else RadarState(
                    front = zones("front", "-1,0,0,0,0,-1"),
                    rear = zones("rear", "-1,0,0,0,0,-1"),
                    left = zones("left", "-1,-1,-1,-1"),
                    right = zones("right", "-1,-1,-1,-1"),
                ),
            )
            return
        }
        if (intent.action == "org.opencarproject.launcher.DEBUG_WEATHER") {
            val nowMs = System.currentTimeMillis()
            WeatherStore.debugShow(
                WeatherReport(
                    response = fakeForecast(intent.getStringExtra("kind") ?: "rain", nowMs / 1000),
                    latitude = 19.4,
                    longitude = -99.1,
                    city = "Toluca",
                    fetchedAtMs = nowMs - intent.getIntExtra("ageMinutes", 0) * 60_000L,
                ),
            )
            return
        }
        if (intent.action == "org.opencarproject.launcher.DEBUG_ROUTE") {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (intent.getBooleanExtra("end", false)) return manager.cancel(ROUTE_ID)
            manager.createNotificationChannel(NotificationChannel("debug_route", "Debug route", NotificationManager.IMPORTANCE_LOW))
            val app = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            manager.notify(
                ROUTE_ID,
                Notification.Builder(context, "debug_route")
                    .setSmallIcon(android.R.drawable.ic_menu_directions)
                    .setCategory(Notification.CATEGORY_NAVIGATION)
                    .setOngoing(true)
                    .setLargeIcon(arrow(intent.getIntExtra("angle", 0).toFloat()))
                    .setContentTitle(intent.getStringExtra("distance") ?: "200 m")
                    .setContentText(intent.getStringExtra("text") ?: "Turn right onto Main Street")
                    .setContentIntent(PendingIntent.getActivity(context, 1, app, PendingIntent.FLAG_IMMUTABLE))
                    .build(),
            )
            return
        }
        if (intent.action == "org.opencarproject.launcher.DEBUG_SETTING") {
            val app = context.applicationContext
            val changes = intent.getStringExtra("set").orEmpty().split(",").map { it.substringBefore("=") to it.substringAfter("=") }
            MainScope().launch {
                SettingsDataSource(app).update { current -> current.copy().also { next -> changes.forEach { (name, value) -> next.setField(name, value) } } }
            }
            return
        }
        if (intent.action == "org.opencarproject.launcher.DEBUG_ASSIST") {
            val app = context.applicationContext
            intent.getStringExtra("enable")?.let { names ->
                val assists = if (names == "all") DriverAssist.entries.toSet() else DriverAssist.entries.filter { it.name in names.split(",") }.toSet()
                MainScope().launch { SettingsDataSource(app).update { it.copy(driverAssists = assists) } }
            }
            DriverAssist.entries.firstOrNull { it.name == intent.getStringExtra("show") }?.let {
                DriverAssists.speak(app, AssistAlert(it, intent.getIntExtra("kmh", 60), intent.getIntExtra("minutes", 125), intent.getBooleanExtra("left", true)))
            }
            return
        }
        if (intent.action == "org.opencarproject.launcher.DEBUG_VOLUME") {
            // The setting is hidden without a CAN app: switch the indicator from here.
            if (intent.hasExtra("enable")) {
                val enable = intent.getBooleanExtra("enable", true)
                val app = context.applicationContext
                val position = intent.getStringExtra("position")?.let { runCatching { VolumePosition.valueOf(it) }.getOrNull() }
                val size = intent.getStringExtra("size")?.let { runCatching { VolumeSize.valueOf(it) }.getOrNull() }
                MainScope().launch {
                    SettingsDataSource(app).update {
                        it.copy(
                            launcherVolumeIndicator = enable,
                            volumePosition = position ?: it.volumePosition,
                            volumeSize = size ?: it.volumeSize,
                        )
                    }
                }
            }
            if (intent.hasExtra("level")) VolumeOverlay.debugShow(intent.getIntExtra("level", 0))
            return
        }
        if (intent.action == "org.opencarproject.launcher.DEBUG_DOORS") {
            if (intent.hasExtra("enable")) {
                // The setting is hidden without a CAN app: switch the launcher's alert on from here.
                val enable = intent.getBooleanExtra("enable", false)
                val app = context.applicationContext
                MainScope().launch { SettingsDataSource(app).update { it.copy(launcherDoorAlert = enable) } }
            }
            val open = intent.getStringExtra("open").orEmpty().split(",").map { it.trim() }.toSet()
            DoorSource.debugDoors(DoorState("fl" in open, "fr" in open, "rl" in open, "rr" in open, "trunk" in open, "hood" in open))
            return
        }
        if (intent.action == "org.opencarproject.launcher.DEBUG_OBD") {
            // What isn't given is what a car that doesn't report it leaves out: no rpm, no lever.
            val on = intent.getStringExtra("on").orEmpty().split(",").map { it.trim() }.toSet()
            val hazard = "hazard" in on
            val unsupported = intent.getBooleanExtra("unsupported", false)
            ObdSource.debugReading(
                if (intent.getBooleanExtra("clear", false)) null
                else ObdReading(
                    kmh = intent.getIntExtra("kmh", 0),
                    rpm = if (intent.hasExtra("rpm")) intent.getIntExtra("rpm", 0) else null,
                    signals = if (unsupported) null else CarSignals("left" in on && !hazard, "right" in on && !hazard, hazard, "brake" in on),
                    lever = when (intent.getStringExtra("lever")) {
                        "P", "N" -> GearLever.PARK_OR_NEUTRAL
                        "R" -> GearLever.REVERSE
                        "D" -> GearLever.DRIVE
                        else -> null
                    },
                    signalsUnsupported = unsupported,
                ),
            )
            return
        }
        if (intent.action == "org.opencarproject.launcher.DEBUG_CLIMATE") {
            if (intent.hasExtra("everywhere")) {
                // The climate settings are hidden without a CAN app: switch the bar on from here.
                val everywhere = intent.getBooleanExtra("everywhere", false)
                val docked = intent.getBooleanExtra("docked", false)
                val app = context.applicationContext
                MainScope().launch {
                    SettingsDataSource(app).update { it.copy(climateBar = true, climateBarEverywhere = everywhere, climateBarDocked = docked) }
                }
            }
            if (intent.getBooleanExtra("unavailable", false)) {
                ClimateSource.debugClimate(null)
                return
            }
            val air = intent.getStringExtra("air") ?: "face"
            val temp = ClimateTemp.Value(intent.getIntExtra("temp", 22).toFloat(), fahrenheit = false)
            val names = intent.getStringExtra("commands").orEmpty()
            val commands = if (names == "all") ClimateToggle.entries.map { it.command }.toSet() else names.split(",").filter { it.isNotBlank() }.toSet()
            FakeCar(commands, intent.getIntExtra("answerMs", 300)).report(
                ClimateState(
                    power = !intent.getBooleanExtra("off", false), ac = true, auto = false, recirculation = false, dual = false,
                    frontDefrost = air == "front", rearDefrost = false, airWindshield = air == "front",
                    airFace = air == "face", airFeet = air == "feet", fanSpeed = intent.getIntExtra("fan", 3), maxFanSpeed = 7,
                    leftTemp = temp, rightTemp = temp,
                ),
            )
            return
        }
        if (intent.action == "org.opencarproject.launcher.DEBUG_WALLPAPER") {
            // Test wallpaper: diagonal gradient of vivid colors.
            val bmp = createBitmap(1280, 800)
            val paint = Paint().apply {
                shader = LinearGradient(0f, 0f, 1280f, 800f, intArrayOf(0xFF00897B.toInt(), 0xFF3949AB.toInt(), 0xFFD81B60.toInt()), null, Shader.TileMode.CLAMP)
            }
            Canvas(bmp).drawRect(0f, 0f, 1280f, 800f, paint)
            android.app.WallpaperManager.getInstance(context).setBitmap(bmp)
            return
        }
        val session = session ?: MediaSession(context.applicationContext, "OpenCarProjectDebug").also { session = it }
        when (intent.getStringExtra("state") ?: "play") {
            "stop" -> {
                session.isActive = false
                session.release()
                Companion.session = null
                return
            }
            else -> Unit
        }
        val duration = intent.getLongExtra("duration", 210_000)
        val title = intent.getStringExtra("title") ?: "Canción de prueba"
        val artist = intent.getStringExtra("artist") ?: "Artista"
        val color = intent.getIntExtra("color", 0xE53935)
        session.setMetadata(metadata(title, artist, intent.getStringExtra("album") ?: "Álbum", duration, color))
        val playing = intent.getStringExtra("state") != "pause"
        val withQueue = intent.getBooleanExtra("queue", true)
        session.setQueue(if (withQueue) QUEUE.mapIndexed { i, (t, a, c) -> queueItem(i.toLong(), t, a, c) } else null)
        session.setQueueTitle(if (withQueue) "Road trip" else null)
        val activeId = if (withQueue) 0L else -1L
        val player = Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        session.setSessionActivity(PendingIntent.getActivity(context, 0, player, PendingIntent.FLAG_IMMUTABLE))
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = session.setPlaybackState(state(true, 30_000, activeId))
            override fun onPause() = session.setPlaybackState(state(false, 30_000, activeId))

            private var current = 0L
            override fun onSkipToNext() = onSkipToQueueItem((current + 1).mod(QUEUE.size).toLong())
            override fun onSkipToPrevious() = onSkipToQueueItem((current - 1).mod(QUEUE.size).toLong())

            override fun onSkipToQueueItem(id: Long) {
                current = id
                val (t, a, c) = QUEUE[id.toInt()]
                session.setMetadata(metadata(t, a, "Road trip", duration, c))
                session.setPlaybackState(state(true, 0, id))
            }
        })
        session.setPlaybackState(state(playing, intent.getLongExtra("position", 30_000), activeId))
        session.isActive = true
    }

    private fun metadata(title: String, artist: String, album: String, duration: Long, color: Int) =
        MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover(color))
            .build()

    private fun queueItem(id: Long, title: String, artist: String, color: Int) = MediaSession.QueueItem(
        MediaDescription.Builder().setMediaId("q$id").setTitle(title).setSubtitle(artist).setIconBitmap(cover(color)).build(),
        id,
    )

    private fun state(playing: Boolean, position: Long, activeId: Long) =
        PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM)
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, position, if (playing) 1f else 0f, SystemClock.elapsedRealtime())
            .setActiveQueueItemId(activeId)
            .build()

    /** White arrow turned [degrees] clockwise, as the navigation apps send it. */
    private fun arrow(degrees: Float): Bitmap {
        val bmp = createBitmap(128, 128)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeWidth = 14f; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        Canvas(bmp).apply {
            rotate(degrees, 64f, 64f)
            drawLines(floatArrayOf(64f, 110f, 64f, 20f, 64f, 20f, 32f, 54f, 64f, 20f, 96f, 54f), paint)
        }
        return bmp
    }

    /**
     * Synthetic cover art: the requested color, a second hue (its RGB channels rotated) and a
     * dark corner, so the player's multi-color background has something to pick from.
     */
    private fun cover(rgb: Int): Bitmap {
        val bmp = createBitmap(256, 256)
        val color = 0xFF000000.toInt() or rgb
        val second = 0xFF000000.toInt() or (rgb and 0xFFFF shl 8) or (rgb shr 16 and 0xFF)
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, 256f, 256f, intArrayOf(color, second, 0xFF101010.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        }
        Canvas(bmp).drawRect(0f, 0f, 256f, 256f, paint)
        return bmp
    }

    companion object {
        private const val ROUTE_ID = 7101
        private var session: MediaSession? = null

        private val QUEUE = listOf(
            Triple("Canción de prueba", "Artista", 0xE53935),
            Triple("Highway Lights", "The Drivers", 0x1E88E5),
            Triple("Sunset Boulevard", "Coastline", 0xFB8C00),
            Triple("Night Ride", "Neon Avenue", 0x8E24AA),
            Triple("Open Road", "Mile Markers", 0x43A047),
        )
    }
}

/** Reports a climate and, [answerMs] after each command it accepts, what that command changed. */
private class FakeCar(private val commands: Set<String>, private val answerMs: Int) {
    private val handler = Handler(Looper.getMainLooper())

    fun report(state: ClimateState): Unit = ClimateSource.debugClimate(state, commands) { command ->
        Log.i("FakeCar", command)
        if (answerMs >= 0) handler.postDelayed({ report(state.after(command)) }, answerMs.toLong())
    }

    private fun ClimateState.after(command: String): ClimateState = when (ClimateToggle.entries.firstOrNull { it.command == command }) {
        ClimateToggle.FRONT_DEFROST -> copy(power = true, frontDefrost = !frontDefrost, airWindshield = !frontDefrost, airFace = frontDefrost, airFeet = false)
        ClimateToggle.REAR_DEFROST -> copy(rearDefrost = !rearDefrost)
        ClimateToggle.AC -> copy(ac = !ac)
        ClimateToggle.AUTO -> copy(power = true, auto = !auto)
        ClimateToggle.RECIRCULATION -> copy(recirculation = !recirculation)
        null -> this
    }
}

private fun LauncherSettings.setField(name: String, value: String) {
    val field = LauncherSettings::class.java.getDeclaredField(name).apply { isAccessible = true }
    val type = field.type
    field.set(
        this,
        when {
            type.isEnum -> type.enumConstants!!.first { (it as Enum<*>).name == value }
            type == Boolean::class.javaPrimitiveType -> value.toBoolean()
            type == Float::class.javaPrimitiveType -> value.toFloat()
            type == String::class.java -> value
            // A set of enums: names joined by "+", or nothing for an empty one.
            type == Set::class.java -> {
                val options = ((field.genericType as ParameterizedType).actualTypeArguments.single() as Class<*>).enumConstants!!
                value.split("+").filter { it.isNotEmpty() }.map { option -> options.first { (it as Enum<*>).name == option } }.toSet()
            }
            else -> value.toLong().toInt()
        },
    )
}
