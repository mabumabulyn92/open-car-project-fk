package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.model.RoadPlace
import org.opencarproject.launcher.core.model.RoadPlaceKind
import org.opencarproject.launcher.core.pure.MotionMath
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** A learned place in front of the car and how far it is. */
class PlaceAhead(val place: RoadPlace, val distanceM: Float, internal val id: Int) {
    val trusted get() = place.score >= RoadMemory.TRUSTED_SCORE
}

/**
 * Bumps and curves learned by driving over them, for each direction of travel. One pass is not
 * enough to warn (a manhole, a GPS jump), and passing without finding the place again wears it out,
 * so a repaired pothole stops warning by itself. A curve is either there or it isn't: driving straight
 * through one means the road forks, and nobody can tell which way the car will go. It stays silent
 * there until the curve has been taken many times in a row.
 */
class RoadMemory(places: List<RoadPlace>) {

    private class Entry(val id: Int, var place: RoadPlace) {
        /** Last time its score changed: one pass counts once. */
        var scoredAt: Long? = null
    }

    /** A place just driven over, waiting to see whether it is still there. */
    private class Crossing(val entry: Entry, val at: Long, val canTell: Boolean) {
        /** Sharpest turn held since then, in the direction of [entry]'s, in 1/m. */
        var curvature = 0f

        val turned get() = entry.place.kind == RoadPlaceKind.CURVE && curvature * abs(entry.place.radiusM) >= CONFIRMED_CURVATURE
    }

    private var nextId = 0
    private val entries = places.takeLast(MAX_PLACES).map { Entry(nextId++, it) }.toMutableList()
    private val crossings = mutableListOf<Crossing>()
    private var previous: DriveSample? = null
    private val curvatures = ArrayDeque<Float>()

    val places: List<RoadPlace> get() = entries.map { it.place }

    fun clear() {
        entries.clear()
        crossings.clear()
    }

    /**
     * Follows the car: call on every fix, before asking what is [ahead]. Without [feelsBumps] (the
     * assist is off, the accelerometer is silent) passing over a bump proves nothing.
     */
    fun update(sample: DriveSample, feelsBumps: Boolean) {
        val from = previous
        previous = sample
        if (from != null) markCrossed(from, sample, feelsBumps)
        // Averaged over a few fixes: a single one is mostly noise.
        curvatures += if (sample.speedMps > 1f) sample.yawRate / sample.speedMps else 0f
        if (curvatures.size > CURVATURE_FIXES) curvatures.removeFirst()
        val curvature = curvatures.average().toFloat()
        val iterator = crossings.iterator()
        while (iterator.hasNext()) {
            val crossing = iterator.next()
            if (curvature * crossing.entry.place.radiusM > 0f) crossing.curvature = maxOf(crossing.curvature, abs(curvature))
            // A queue or a tunnel right there: whether the car followed the curve can't be known.
            val blind = sample.speedMps < CurveLearner.MIN_SPEED_MPS || from == null || sample.elapsedMs - from.elapsedMs > MAX_FIX_GAP_MS
            if (blind && crossing.entry.place.kind == RoadPlaceKind.CURVE && !crossing.turned) {
                iterator.remove()
                continue
            }
            if (sample.elapsedMs - crossing.at < VERIFY_MS) continue
            iterator.remove()
            verify(crossing, sample)
        }
    }

    /** Something was found at this point: a new place, or another confirmation of a known one. */
    fun observe(kind: RoadPlaceKind, at: DriveSample, radiusM: Float = 0f) {
        val bearing = at.bearing ?: return
        val known = entries
            .filter { it.place.kind == kind && aligned(it.place.bearing, bearing) && radiusM * it.place.radiusM >= 0f }
            .map { it to distance(it.place, at) }
            .filter { it.second <= SAME_PLACE_M }
            .minByOrNull { it.second }?.first
        if (known == null) {
            if (entries.size >= MAX_PLACES) evict()
            entries += Entry(nextId++, RoadPlace(kind, at.latitude, at.longitude, bearing, radiusM = radiusM, lastSeenUtcMs = at.utcMs))
                .apply { scoredAt = at.elapsedMs }
            return
        }
        // Bumps come in rows: the next one must not drag the first away from where the row begins.
        if (kind == RoadPlaceKind.BUMP && known.scoredInThisPass(at)) return
        // Averaged: every pass sharpens the position and the radius.
        known.place = known.place.copy(
            latitude = (known.place.latitude + at.latitude) / 2,
            longitude = (known.place.longitude + at.longitude) / 2,
            radiusM = (known.place.radiusM + radiusM) / 2,
        )
        score(known, true, at)
    }

    /** Places of [kind] on the car's path, closest first. Warn only about the [PlaceAhead.trusted] ones. */
    fun ahead(kind: RoadPlaceKind, sample: DriveSample, withinM: Float): List<PlaceAhead> {
        val bearing = sample.bearing ?: return emptyList()
        return entries.mapNotNull { entry ->
            val p = entry.place
            if (p.kind != kind || !aligned(p.bearing, bearing)) return@mapNotNull null
            val (along, side) = relative(sample, bearing, p)
            // Towards a curve the corridor opens with the distance: the road may bend a little on the way.
            val corridor = if (kind == RoadPlaceKind.BUMP) CORRIDOR_M else minOf(CORRIDOR_M + along * 0.15f, passedM(kind))
            if (along <= 0f || along > withinM || abs(side) > corridor) null
            else PlaceAhead(p, along, entry.id)
        }.sortedBy { it.distanceM }
    }

    /** The driver has just approached the curve [id] needing to brake at [neededMps2] at most. */
    fun approached(id: Int, neededMps2: Float) {
        val entry = entries.find { it.id == id } ?: return
        // Believed at once if it is harder than usual, forgotten slowly.
        val usual = maxOf(neededMps2, (entry.place.usualMps2 + neededMps2) / 2)
        entry.place = entry.place.copy(usualMps2 = usual)
    }

    /** The least proven goes first (forks are well proven): one long trip must not wipe out the daily commute. */
    private fun evict() {
        entries.remove(entries.minWithOrNull(compareBy({ abs(it.place.score) }, { it.place.lastSeenUtcMs })))
    }

    private fun markCrossed(from: DriveSample, to: DriveSample, feelsBumps: Boolean) {
        val bearing = from.bearing ?: return
        if (to.elapsedMs - from.elapsedMs > MAX_FIX_GAP_MS) return
        val step = from.speedMps * (to.elapsedMs - from.elapsedMs) / 1000f
        for (entry in entries) {
            if (!aligned(entry.place.bearing, bearing) || crossings.any { it.entry === entry }) continue
            val (along, side) = relative(from, bearing, entry.place)
            if (along > 0f && along <= step && abs(side) <= passedM(entry.place.kind)) {
                val canTell = when (entry.place.kind) {
                    // A driver who slowed down for the bump barely feels it: that proves nothing.
                    RoadPlaceKind.BUMP -> feelsBumps && from.speedMps >= FELT_ABOVE_MPS
                    RoadPlaceKind.CURVE -> from.speedMps >= CurveLearner.MIN_SPEED_MPS
                }
                crossings += Crossing(entry, to.elapsedMs, canTell)
            }
        }
    }

    private fun verify(crossing: Crossing, now: DriveSample) {
        if (!crossing.canTell) return
        // Bumps that were felt have already scored in observe().
        score(crossing.entry, crossing.turned, now)
    }

    private fun score(entry: Entry, found: Boolean, at: DriveSample) {
        if (entry.scoredInThisPass(at)) return
        entry.scoredAt = at.elapsedMs
        val score = entry.place.score
        entry.place = when {
            found -> entry.place.copy(score = (score + 1).coerceAtMost(MAX_SCORE), lastSeenUtcMs = at.utcMs)
            entry.place.kind == RoadPlaceKind.CURVE && score !in 1 until TRUSTED_SCORE -> entry.place.copy(score = FORK_SCORE)
            score > 1 -> entry.place.copy(score = score - 1)
            else -> {
                entries.remove(entry)
                return
            }
        }
    }

    private fun Entry.scoredInThisPass(at: DriveSample) = scoredAt?.let { at.elapsedMs - it < SAME_PASS_MS } == true

    /** As wide as the widest warning: whatever may warn must also be contradicted when passed by. */
    private fun passedM(kind: RoadPlaceKind) = if (kind == RoadPlaceKind.BUMP) PASSED_BUMP_M else PASSED_CURVE_M

    private fun aligned(a: Float, b: Float) = abs(MotionMath.bearingDelta(a, b)) <= ALIGNED_DEGREES

    private fun distance(place: RoadPlace, at: DriveSample): Float {
        val (along, side) = relative(at, 0f, place)
        return hypot(along, side)
    }

    /** Meters to [place] along [bearing] and to its side (flat earth: it is always close by). */
    private fun relative(from: DriveSample, bearing: Float, place: RoadPlace): Pair<Float, Float> {
        val north = (place.latitude - from.latitude) * METERS_PER_DEGREE
        val east = (place.longitude - from.longitude) * METERS_PER_DEGREE * cos(Math.toRadians(from.latitude))
        val heading = Math.toRadians(bearing.toDouble())
        val along = north * cos(heading) + east * sin(heading)
        val side = east * cos(heading) - north * sin(heading)
        return along.toFloat() to side.toFloat()
    }

    companion object {
        const val METERS_PER_DEGREE = 111_320.0
        const val TRUSTED_SCORE = 2
        const val MAX_SCORE = 4

        /** More confirmations in a row than the working days of a week. */
        const val FORK_SCORE = -6

        // ponytail: linear scan of a capped list once a second; a spatial index if it ever grows.
        const val MAX_PLACES = 500
        const val SAME_PLACE_M = 30f
        const val CORRIDOR_M = 15f

        const val PASSED_CURVE_M = 35f

        /** Narrower: a service road with its own bumps may run right next to the main one. */
        const val PASSED_BUMP_M = 20f

        /** Share of the learned curvature that confirms the curve. */
        const val CONFIRMED_CURVATURE = 0.4f
        private const val CURVATURE_FIXES = 3
        const val ALIGNED_DEGREES = 35f
        const val FELT_ABOVE_MPS = 25 / 3.6f
        const val VERIFY_MS = 6_000L
        const val SAME_PASS_MS = 30_000L
        const val MAX_FIX_GAP_MS = 3_000L
    }
}
