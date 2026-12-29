package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.RoadPlace
import org.opencarproject.launcher.core.model.RoadPlaceKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.floor

/**
 * Speed bumps and curves of a country from OpenStreetMap, as written by `scripts/road-map/extract.py`
 * (the format is described there). Reads straight from [data], a mapped file, so only what is around
 * the car is ever in memory.
 */
class RoadMap private constructor(private val data: ByteBuffer, private val cells: Int, private val records: Int) {

    /** Day it was made, since 1970. */
    val epochDay: Int get() = data.getInt(8)

    /** Places within some [meters] of this point (a square, up to a cell of about 10 km), in both directions of travel. */
    fun around(latitude: Double, longitude: Double, meters: Float): List<RoadPlace> {
        val north = meters / RoadMemory.METERS_PER_DEGREE
        val east = north / cos(Math.toRadians(latitude))
        val row = floor(latitude * 10).toInt()
        val column = floor(longitude * 10).toInt()
        return buildList { for (r in row - 1..row + 1) for (c in column - 1..column + 1) addCell(r, c, latitude - north..latitude + north, longitude - east..longitude + east) }
    }

    private fun MutableList<RoadPlace>.addCell(row: Int, column: Int, latitudes: ClosedRange<Double>, longitudes: ClosedRange<Double>) {
        val cell = find(row * COLUMNS + column) ?: return
        val end = if (cell + 1 < cells) firstRecord(cell + 1) else records
        for (record in firstRecord(cell) until end) {
            val at = HEADER + cells * CELL + record * RECORD
            val latitude = (row + (data.getShort(at).toInt() and 0xFFFF) / 65536.0) / 10
            val longitude = (column + (data.getShort(at + 2).toInt() and 0xFFFF) / 65536.0) / 10
            // A city has thousands in a cell: only those that are close become objects.
            if (latitude !in latitudes || longitude !in longitudes) continue
            val bearing = (data.get(at + 4).toInt() and 0xFF) * 360f / 256
            val radius = data.get(at + 5) * 5f
            fun add(kind: RoadPlaceKind, bearing: Float) {
                this += RoadPlace(kind, latitude, longitude, bearing, score = RoadMemory.TRUSTED_SCORE, radiusM = radius, mapped = true)
            }
            if (radius != 0f) {
                add(RoadPlaceKind.CURVE, bearing)
            } else {
                add(RoadPlaceKind.BUMP, bearing)
                add(RoadPlaceKind.BUMP, (bearing + 180) % 360)
            }
        }
    }

    private fun firstRecord(cell: Int) = data.getInt(HEADER + cell * CELL + 4)

    private fun find(key: Int): Int? {
        var low = 0
        var high = cells - 1
        while (low <= high) {
            val middle = (low + high) / 2
            val found = data.getInt(HEADER + middle * CELL)
            if (found == key) return middle
            if (found < key) low = middle + 1 else high = middle - 1
        }
        return null
    }

    companion object {
        const val HEADER = 20
        private const val CELL = 8
        private const val RECORD = 6
        private const val COLUMNS = 3600
        private const val VERSION = 1

        /** Ten times the busiest cell of Mexico: a wrong file must not fill the memory every time the car is there. */
        private const val MAX_IN_CELL = 50_000

        /** Whole size of the file that begins with [header]; null if it isn't a map this app understands. */
        fun sizeOf(header: ByteBuffer): Long? {
            header.order(ByteOrder.LITTLE_ENDIAN)
            if (header.limit() < HEADER || header.getInt(0) != 0x5250434F /* "OCPR" */ || header.get(4).toInt() != VERSION) return null
            val cells = header.getInt(12)
            val records = header.getInt(16)
            return if (cells < 0 || records < 0) null else HEADER + cells.toLong() * CELL + records.toLong() * RECORD
        }

        fun epochDayOf(header: ByteBuffer): Int = header.order(ByteOrder.LITTLE_ENDIAN).getInt(8)

        /** Null if [data] isn't a whole road map of a version this app understands. */
        fun open(data: ByteBuffer): RoadMap? {
            if (sizeOf(data) != data.limit().toLong()) return null
            val cells = data.getInt(12)
            val records = data.getInt(16)
            var previous = 0
            for (cell in 0 until cells) {
                val first = data.getInt(HEADER + cell * CELL + 4)
                if (first < previous || first - previous > MAX_IN_CELL) return null
                previous = first
            }
            if (records < previous || records - previous > MAX_IN_CELL) return null
            return RoadMap(data, cells, records)
        }
    }
}
