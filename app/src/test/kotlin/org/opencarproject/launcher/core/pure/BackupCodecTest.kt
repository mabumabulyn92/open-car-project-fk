package org.opencarproject.launcher.core.pure

import org.opencarproject.launcher.core.model.LeverPosition
import org.opencarproject.launcher.core.model.TurnSignalsPosition
import org.opencarproject.launcher.core.model.GearStyle
import org.opencarproject.launcher.core.model.IslandPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencarproject.launcher.core.model.BarView
import org.opencarproject.launcher.core.model.Cell
import org.opencarproject.launcher.core.model.DockElement
import org.opencarproject.launcher.core.model.GridSpec
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.LayoutDefinition
import org.opencarproject.launcher.core.model.ThemeMode
import org.opencarproject.launcher.core.model.VehicleShape

class BackupCodecTest {

    private val settings = LauncherSettings(
        themeMode = ThemeMode.DARK,
        vehicleShape = VehicleShape.CAT,
        backgroundColor = 0xFF102030.toInt(),
        dockLeftApps = listOf("pkg/B", "pkg/A"),
        hiddenElements = setOf(DockElement.entries.first()),
        uiScale = 1.1f,
        reverseOverlay = true,
        reverseCameraId = "3",
        barViews = setOf(BarView.CLOCK),
        barClimateButtons = true,
        barTurnSignals = true,
        barGearLever = true,
        leverPosition = LeverPosition.TOP_LEFT,
        turnSignalsPosition = TurnSignalsPosition.WITH_LEVER,
        gearStyle = GearStyle.ALL_GEARS,
        islandPosition = IslandPosition.STATUS_BAR,
    )
    private val backup = Backup(LayoutDefinition.DEFAULT.copy(removedWidgetIds = listOf(7)), settings, "1.2.3", "Maker Unit", 1_000L)

    private fun read(text: String) = (BackupCodec.decode(text) as BackupReading.Ok).backup

    @Test
    fun `what is saved comes back, except widgets already taken off`() {
        assertEquals(backup.copy(layout = LayoutDefinition.DEFAULT), read(BackupCodec.encode(backup)))
    }

    @Test
    fun `other files aren't backups`() {
        listOf("", "hello", "[]", "{}", """{"format":"open-car-project-backup"}""", """{"format":"open-car-project-backup","version":1,"settings":{},"layout":[]}""")
            .forEach { assertEquals(it, BackupReading.Unreadable, BackupCodec.decode(it)) }
        assertEquals(BackupReading.Unreadable, BackupCodec.decode(BackupCodec.encode(backup).dropLast(40)))
    }

    @Test
    fun `a newer format is told apart from a damaged file`() {
        assertEquals(BackupReading.Newer, BackupCodec.decode(BackupCodec.encode(backup).replace("\"version\": 1", "\"version\": 2")))
    }

    @Test
    fun `a value from another version only loses that setting`() {
        val text = BackupCodec.encode(backup).replace("\"DARK\"", "\"SEPIA\"").replace("\"uiScale\": 1.1", "\"uiScale\": \"big\", \"futureSetting\": [1]")
            .replace("\"CLOCK\"", "\"LYRICS\"")
        val read = read(text).settings
        assertEquals(ThemeMode.SYSTEM, read.themeMode)
        assertEquals(1f, read.uiScale)
        assertEquals(settings.copy(themeMode = ThemeMode.SYSTEM, uiScale = 1f, barViews = setOf(BarView.CLIMATE)), read)
    }

    @Test
    fun `values out of range are brought back into it`() {
        val read = read(BackupCodec.encode(backup.copy(settings = LauncherSettings(uiScale = 0f, rocketKmh = 9_999)))).settings
        assertEquals(UiScaleRange.start, read.uiScale)
        assertEquals(RocketKmhRange.last, read.rocketKmh)
    }

    @Test
    fun `cards end up inside the grid without overlapping`() {
        val item = LayoutDefinition.DEFAULT.items.first()
        val broken = LayoutDefinition(
            grid = GridSpec(columns = 500, rows = 0),
            items = listOf(
                item.copy(id = "a", cell = Cell(-4, 90), span = Cell(50, 50)),
                item.copy(id = "a"),
                item.copy(id = "b", cell = Cell(0, 0), span = Cell(1, 1)),
            ),
            columnScale = LayoutDefinition.COLUMN_SCALE,
        )
        val layout = read(BackupCodec.encode(backup.copy(layout = broken))).layout
        assertEquals(GridSpec(GridColumnsRange.last * 2, GridRowsRange.first), layout.grid)
        assertEquals(layout.items.map { it.id }.distinct(), layout.items.map { it.id })
        layout.items.forEach { a ->
            assertTrue(GridMath.isWithin(a.cell, a.span, layout.grid))
            layout.items.filter { it.id != a.id }.forEach { assertFalse(GridMath.overlaps(it, a.cell, a.span)) }
        }
    }

    @Test
    fun `another head unit keeps its own camera`() {
        val current = LauncherSettings(reverseCameraId = "1")
        assertEquals(settings, backup.settingsFor("Maker Unit", current))
        assertEquals(settings.copy(reverseOverlay = false, reverseCameraId = "1"), backup.settingsFor("Other Unit", current))
    }
}
