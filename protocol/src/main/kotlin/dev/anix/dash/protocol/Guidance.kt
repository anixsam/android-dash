package dev.anix.dash.protocol

/** Where the rider is on the route right now. */
data class GuidanceState(
    val nextStep: RouteStep,
    val distanceToStepM: Double,
    val remainingM: Double,
    val remainingS: Double,
    val offRouteM: Double,
    val arrived: Boolean,
) {
    fun toNavInfo(arrivalClock: String?): NavInfo = NavInfo(
        distance = if (arrived) null else Geo.formatDistance(distanceToStepM),
        instruction = if (arrived) "You have arrived" else nextStep.instruction,
        arrival = arrivalClock,
        remainingTime = Geo.formatDuration(remainingS),
        remainingDistance = Geo.formatDistance(remainingM),
        maneuver = if (arrived) Maneuver.ARRIVE else nextStep.maneuver,
    )
}

/**
 * Follows a rider along a [Route]: snaps each GPS fix to the route line, then
 * works out the next manoeuvre, the distance to it and what's left of the trip.
 */
class Guidance(val route: Route) {
    private val pts = route.points
    /** Distance along the route at each point. */
    private val along = DoubleArray(pts.size).also { a ->
        for (i in 1 until pts.size) a[i] = a[i - 1] + Geo.distance(pts[i - 1], pts[i])
    }
    private val total = along.lastOrNull() ?: 0.0
    /** Distance along the route of each step's manoeuvre point. */
    private val stepAlong: DoubleArray = DoubleArray(route.steps.size).also { out ->
        var from = 0
        route.steps.forEachIndexed { i, s ->
            val (seg, t, _) = nearest(s.location, from, pts.size - 1)
            from = seg
            out[i] = alongAt(seg, t)
        }
    }
    private var lastSeg = 0

    fun update(p: LatLon): GuidanceState? {
        if (pts.size < 2 || route.steps.isEmpty()) return null
        // Look just behind and ahead of the last match first, so a road that doubles back
        // close by doesn't steal the match; fall back to the whole route.
        var hit = nearest(p, (lastSeg - 3).coerceAtLeast(0), (lastSeg + 60).coerceAtMost(pts.size - 2))
        if (hit.third > 40) hit = nearest(p, 0, pts.size - 2).takeIf { it.third < hit.third } ?: hit
        val (seg, t, off) = hit
        lastSeg = seg
        val here = alongAt(seg, t)
        val remaining = (total - here).coerceAtLeast(0.0)
        // Next manoeuvre: the first one still at least 5 m ahead. Skip "depart".
        val idx = stepAlong.indices.firstOrNull { i ->
            route.steps[i].maneuver != Maneuver.DEPART && stepAlong[i] > here + 5
        } ?: route.steps.lastIndex
        val arrived = remaining < 25
        return GuidanceState(
            nextStep = route.steps[idx],
            distanceToStepM = (stepAlong[idx] - here).coerceAtLeast(0.0),
            remainingM = remaining,
            remainingS = if (total > 0) route.durationS * remaining / total else 0.0,
            offRouteM = off,
            arrived = arrived,
        )
    }

    private fun alongAt(seg: Int, t: Double): Double =
        if (seg + 1 >= pts.size) total else along[seg] + (along[seg + 1] - along[seg]) * t

    /** (segment index, fraction along it, distance in metres) of the closest segment in [from]..[to]. */
    private fun nearest(p: LatLon, from: Int, to: Int): Triple<Int, Double, Double> {
        var best = Triple(from, 0.0, Double.MAX_VALUE)
        for (i in from..minOf(to, pts.size - 2)) {
            val (d, t) = Geo.projectOnSegment(p, pts[i], pts[i + 1])
            if (d < best.third) best = Triple(i, t, d)
        }
        return best
    }
}
