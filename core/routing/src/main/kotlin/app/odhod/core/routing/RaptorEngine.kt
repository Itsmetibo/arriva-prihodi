package app.odhod.core.routing

import app.odhod.core.model.GeoDistance
import app.odhod.core.model.IntermediateStop
import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import app.odhod.core.model.RoutingOptions
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Arrays

sealed interface OriginSpec {
    data class Station(val stationId: Int) : OriginSpec
    data class Location(
        val lat: Double,
        val lon: Double,
        val label: String = "My location",
        val maxOriginWalkMeters: Int = 1_000,
    ) : OriginSpec
}

/**
 * Pure-Kotlin Range-RAPTOR (Delling, Pajor, Werneck 2012) route-finding engine over [TimetableGraph].
 *
 * Implements:
 * - Service-day handling across `{D-1, D, D+1}` anchored via `Europe/Ljubljana` "noon minus 12 h"
 *   (handles 23 h spring and 25 h autumn DST transitions with zero hardcoded 24 h offsets).
 * - Round-0 origin footpaths for station origins (Phase 1 S2) and 1 km station seeding without
 *   walk chaining for "My location" origins.
 * - Additive minimum transfer time (`dep >= arr + walkSeconds + minTransferSeconds`) between
 *   distinct trips, zero min transfer on origin/destination walks, and same-trip continuity.
 * - Immutable primitive-array label arena for corruption-free Range-RAPTOR label reuse.
 * - Exact Pareto optimality on `(later departure, earlier arrival, fewer transfers)`.
 */
class RaptorEngine(private val graph: TimetableGraph) {
    private companion object {
        const val INF: Int = Int.MAX_VALUE / 4

        const val KIND_ORIGIN_STATION: Int = 0
        const val KIND_ORIGIN_WALK: Int = 1
        const val KIND_RIDE: Int = 2
        const val KIND_WALK: Int = 3
    }

    private class OriginSeed(
        val stopIdx: Int,
        val fromStopIdx: Int, // -1 if GPS / direct origin
        val fromLabel: String,
        val meters: Int,
        val seconds: Int,
        val sameStation: Boolean,
        val isWalk: Boolean,
    )

    /**
     * Append-only primitive-array arena of immutable journey labels.
     * Reconstructing a journey walks `parent[labelId]` backwards to `-1`.
     */
    private class LabelArena(initialCap: Int = 4096) {
        var size: Int = 0
            private set
        var parent = IntArray(initialCap)
        var kind = IntArray(initialCap)
        var stopIdx = IntArray(initialCap)
        var tripIdx = IntArray(initialCap)
        var dayIdx = IntArray(initialCap)
        var boardSeq = IntArray(initialCap)
        var alightSeq = IntArray(initialCap)
        var fromStopIdx = IntArray(initialCap)
        var walkMeters = IntArray(initialCap)
        var walkSeconds = IntArray(initialCap)
        var walkSameStation = BooleanArray(initialCap)
        var depOffset = IntArray(initialCap)
        var arrOffset = IntArray(initialCap)

        private fun ensureCapacity(needed: Int) {
            if (needed <= parent.size) return
            val newCap = maxOf(needed, parent.size * 2)
            parent = parent.copyOf(newCap)
            kind = kind.copyOf(newCap)
            stopIdx = stopIdx.copyOf(newCap)
            tripIdx = tripIdx.copyOf(newCap)
            dayIdx = dayIdx.copyOf(newCap)
            boardSeq = boardSeq.copyOf(newCap)
            alightSeq = alightSeq.copyOf(newCap)
            fromStopIdx = fromStopIdx.copyOf(newCap)
            walkMeters = walkMeters.copyOf(newCap)
            walkSeconds = walkSeconds.copyOf(newCap)
            walkSameStation = walkSameStation.copyOf(newCap)
            depOffset = depOffset.copyOf(newCap)
            arrOffset = arrOffset.copyOf(newCap)
        }

        fun addOrigin(
            stopIdx: Int,
            isWalk: Boolean,
            fromStopIdx: Int,
            meters: Int,
            seconds: Int,
            sameStation: Boolean,
            tauOffset: Int,
        ): Int {
            val id = size++
            ensureCapacity(size)
            parent[id] = -1
            kind[id] = if (isWalk) KIND_ORIGIN_WALK else KIND_ORIGIN_STATION
            this.stopIdx[id] = stopIdx
            tripIdx[id] = -1
            dayIdx[id] = -1
            boardSeq[id] = -1
            alightSeq[id] = -1
            this.fromStopIdx[id] = fromStopIdx
            walkMeters[id] = meters
            walkSeconds[id] = seconds
            walkSameStation[id] = sameStation
            depOffset[id] = tauOffset
            arrOffset[id] = tauOffset + seconds
            return id
        }

        fun addRide(
            parentId: Int,
            stopIdx: Int,
            tripIdx: Int,
            dayIdx: Int,
            boardSeq: Int,
            alightSeq: Int,
            depOffset: Int,
            arrOffset: Int,
        ): Int {
            val id = size++
            ensureCapacity(size)
            parent[id] = parentId
            kind[id] = KIND_RIDE
            this.stopIdx[id] = stopIdx
            this.tripIdx[id] = tripIdx
            this.dayIdx[id] = dayIdx
            this.boardSeq[id] = boardSeq
            this.alightSeq[id] = alightSeq
            fromStopIdx[id] = -1
            walkMeters[id] = 0
            walkSeconds[id] = 0
            walkSameStation[id] = false
            this.depOffset[id] = depOffset
            this.arrOffset[id] = arrOffset
            return id
        }

        fun addWalk(
            parentId: Int,
            fromStopIdx: Int,
            toStopIdx: Int,
            meters: Int,
            seconds: Int,
            sameStation: Boolean,
            depOffset: Int,
            arrOffset: Int,
        ): Int {
            val id = size++
            ensureCapacity(size)
            parent[id] = parentId
            kind[id] = KIND_WALK
            stopIdx[id] = toStopIdx
            tripIdx[id] = -1
            dayIdx[id] = -1
            boardSeq[id] = -1
            alightSeq[id] = -1
            this.fromStopIdx[id] = fromStopIdx
            walkMeters[id] = meters
            walkSeconds[id] = seconds
            walkSameStation[id] = sameStation
            this.depOffset[id] = depOffset
            this.arrOffset[id] = arrOffset
            return id
        }
    }

    fun search(
        origin: OriginSpec,
        destinationStationId: Int,
        date: LocalDate,
        earliestDeparture: LocalTime,
        options: RoutingOptions = RoutingOptions(),
    ): List<Journey> {
        val windowStart = ZonedDateTime.of(date, earliestDeparture, LjubljanaTime.ZONE).toInstant()
        return searchFromInstant(
            origin = origin,
            destinationStationId = destinationStationId,
            windowStart = windowStart,
            options = options,
        )
    }

    fun searchFromInstant(
        origin: OriginSpec,
        destinationStationId: Int,
        windowStart: Instant,
        options: RoutingOptions = RoutingOptions(),
    ): List<Journey> {
        val destStationIdx = graph.stationIdToIdx[destinationStationId] ?: return emptyList()
        if (origin is OriginSpec.Station && origin.stationId == destinationStationId) {
            return emptyList()
        }

        val targetStart = graph.stationStopOffsets[destStationIdx]
        val targetEnd = graph.stationStopOffsets[destStationIdx + 1]
        if (targetStart == targetEnd) return emptyList()

        val isTargetStop = BooleanArray(graph.stopCount)
        val targetStops = IntArray(targetEnd - targetStart)
        for (i in targetStart until targetEnd) {
            val stopIdx = graph.stationStops[i]
            isTargetStop[stopIdx] = true
            targetStops[i - targetStart] = stopIdx
        }

        // Build origin seeds (including round-0 origin footpaths for Station origins per Phase 1 S2)
        val originSeeds = buildOriginSeeds(origin, options.maxWalkMeters, isTargetStop)
        if (originSeeds.isEmpty()) return emptyList()

        val windowEnd = windowStart.plusSeconds(options.windowMinutes.toLong() * 60L)
        val anchorDate = LjubljanaTime.localDateOf(windowStart)
        val endDate = LjubljanaTime.localDateOf(windowEnd)

        // Include service days {D-1, D} (and D+1 only if the query window itself crosses midnight into D+1)
        // per docs/BUILD-PROMPT.md — avoids bogus 24-hour overnight transfers onto the next day.
        val serviceDates = ArrayList<LocalDate>(3)
        var cursorDate = anchorDate.minusDays(1)
        val lastServiceDate = endDate
        while (!cursorDate.isAfter(lastServiceDate)) {
            serviceDates.add(cursorDate)
            cursorDate = cursorDate.plusDays(1)
        }

        val baseEpochSec = LjubljanaTime.serviceDayStart(anchorDate).epochSecond
        val windowStartOffset = (windowStart.epochSecond - baseEpochSec).toInt()
        val windowEndOffset = (windowEnd.epochSecond - baseEpochSec).toInt()

        val dayCount = serviceDates.size
        val dayOffsets = IntArray(dayCount) { d ->
            (LjubljanaTime.serviceDayStart(serviceDates[d]).epochSecond - baseEpochSec).toInt()
        }
        val activeServicesByDay = Array(dayCount) { d -> graph.activeServicesOn(serviceDates[d]) }

        // Collect all distinct effective origin departure instants in [windowStartOffset, windowEndOffset]
        val departureSet = HashSet<Int>(128)
        for (seed in originSeeds) {
            val stopIdx = seed.stopIdx
            val pStart = graph.stopPatternOffsets[stopIdx]
            val pEnd = graph.stopPatternOffsets[stopIdx + 1]
            for (pi in pStart until pEnd) {
                val patIdx = graph.stopPatterns[pi]
                val seq = graph.stopPatternSeqs[pi]
                val patStopCount = graph.patternStopOffsets[patIdx + 1] - graph.patternStopOffsets[patIdx]
                if (seq >= patStopCount - 1) continue

                val tStart = graph.patternTripOffsets[patIdx]
                val tEnd = graph.patternTripOffsets[patIdx + 1]
                for (d in 0 until dayCount) {
                    val dOff = dayOffsets[d]
                    val minRaw = windowStartOffset + seed.seconds - dOff
                    val maxRaw = windowEndOffset + seed.seconds - dOff
                    if (graph.patternMaxArr[patIdx] < minRaw || graph.patternMinDep[patIdx] > maxRaw) continue

                    val activeSvc = activeServicesByDay[d]
                    var lo = binarySearchFirstDepGe(tStart, tEnd, seq, minRaw)
                    while (lo < tEnd) {
                        val depRaw = graph.depSeconds[graph.tripTimeOffsets[lo] + seq]
                        if (depRaw > maxRaw) break
                        if (activeSvc[graph.tripServiceIdx[lo]]) {
                            val effectiveDep = depRaw + dOff - seed.seconds
                            if (effectiveDep in windowStartOffset..windowEndOffset) {
                                departureSet.add(effectiveDep)
                            }
                        }
                        lo++
                    }
                }
            }
        }
        if (departureSet.isEmpty()) return emptyList()

        val sortedDeparturesDesc = departureSet.toIntArray()
        Arrays.sort(sortedDeparturesDesc)
        // Reverse in place: Range-RAPTOR iterates departures LATEST -> EARLIEST
        run {
            var l = 0
            var r = sortedDeparturesDesc.size - 1
            while (l < r) {
                val tmp = sortedDeparturesDesc[l]
                sortedDeparturesDesc[l] = sortedDeparturesDesc[r]
                sortedDeparturesDesc[r] = tmp
                l++
                r--
            }
        }

        val maxRounds = options.maxTransfers + 1
        val minTransferSec = options.minTransferSeconds
        val maxWalkMeters = options.maxWalkMeters
        val stopCount = graph.stopCount
        val patternCount = graph.patternCount

        // Persistent Range-RAPTOR upper-bound tables across decreasing departure times tau:
        // bestRide[k][s] = earliest arrival at stop s in <= k rides ending with a RIDE
        // bestAny[k][s]  = earliest arrival at stop s in <= k rides ending with a RIDE or WALK
        val bestRide = Array(maxRounds + 1) { IntArray(stopCount) { INF } }
        val bestRideLabel = Array(maxRounds + 1) { IntArray(stopCount) { -1 } }
        val bestAny = Array(maxRounds + 1) { IntArray(stopCount) { INF } }
        val bestAnyLabel = Array(maxRounds + 1) { IntArray(stopCount) { -1 } }
        val bestTarget = IntArray(maxRounds + 1) { INF }

        val arena = LabelArena()
        val candidateTargetLabels = ArrayList<Int>(64)

        // Reusable per-round scratch buffers (zero allocations inside inner loops)
        val markedStops = IntArray(stopCount)
        val isStopMarked = BooleanArray(stopCount)
        val rideImprovedStops = IntArray(stopCount)
        val isRideImproved = BooleanArray(stopCount)
        val nextMarkedStops = IntArray(stopCount)
        val isNextMarked = BooleanArray(stopCount)
        val patternEarliestMarkedSeq = IntArray(patternCount) { INF }
        val markedPatterns = IntArray(patternCount)

        // Per-tau round-0 origin buffers (reset each tau without touching rounds 1..maxRounds)
        val round0Arr = IntArray(stopCount) { INF }
        val round0Label = IntArray(stopCount) { -1 }

        for (tau in sortedDeparturesDesc) {
            // Reset round-0 marked stops for this departure time tau
            var markedCount = 0
            for (seed in originSeeds) {
                val s = seed.stopIdx
                val readyAtStop = tau + seed.seconds
                round0Arr[s] = readyAtStop
                round0Label[s] = arena.addOrigin(
                    stopIdx = s,
                    isWalk = seed.isWalk,
                    fromStopIdx = seed.fromStopIdx,
                    meters = seed.meters,
                    seconds = seed.seconds,
                    sameStation = seed.sameStation,
                    tauOffset = tau,
                )
                if (!isStopMarked[s]) {
                    isStopMarked[s] = true
                    markedStops[markedCount++] = s
                }
            }

            // Rounds k = 1 .. maxRounds
            for (k in 1..maxRounds) {
                if (markedCount == 0) break

                // 1. Accumulate patterns serving marked stops (keeping earliest seq per pattern)
                var markedPatternCount = 0
                for (mi in 0 until markedCount) {
                    val stopIdx = markedStops[mi]
                    isStopMarked[stopIdx] = false
                    val pStart = graph.stopPatternOffsets[stopIdx]
                    val pEnd = graph.stopPatternOffsets[stopIdx + 1]
                    for (pi in pStart until pEnd) {
                        val patIdx = graph.stopPatterns[pi]
                        val seq = graph.stopPatternSeqs[pi]
                        if (patternEarliestMarkedSeq[patIdx] == INF) {
                            markedPatterns[markedPatternCount++] = patIdx
                            patternEarliestMarkedSeq[patIdx] = seq
                        } else if (seq < patternEarliestMarkedSeq[patIdx]) {
                            patternEarliestMarkedSeq[patIdx] = seq
                        }
                    }
                }

                // Target pruning bound for round k: ONLY rounds j <= k (transfer-safe in rRAPTOR!)
                var targetPruningBound = bestTarget[k]
                for (j in 1 until k) {
                    if (bestTarget[j] < targetPruningBound) targetPruningBound = bestTarget[j]
                }

                val prevArrTable = if (k == 1) round0Arr else bestAny[k - 1]
                val prevLabelTable = if (k == 1) round0Label else bestAnyLabel[k - 1]
                val boardTransferPenalty = if (k == 1) 0 else minTransferSec

                var rideImprovedCount = 0
                var nextMarkedCount = 0

                // 2. Scan each marked pattern across each active service day slice (FIFO-guaranteed!)
                for (mp in 0 until markedPatternCount) {
                    val patIdx = markedPatterns[mp]
                    val startSeq = patternEarliestMarkedSeq[patIdx]
                    patternEarliestMarkedSeq[patIdx] = INF

                    val patStopStart = graph.patternStopOffsets[patIdx]
                    val patStopEnd = graph.patternStopOffsets[patIdx + 1]
                    val patStopCount = patStopEnd - patStopStart
                    val tStart = graph.patternTripOffsets[patIdx]
                    val tEnd = graph.patternTripOffsets[patIdx + 1]
                    if (tStart == tEnd || startSeq >= patStopCount - 1) continue

                    for (d in 0 until dayCount) {
                        val dOff = dayOffsets[d]
                        // Fast day-level prune against target bound and tau
                        if (graph.patternMaxArr[patIdx] + dOff < tau) continue
                        if (graph.patternMinDep[patIdx] + dOff >= targetPruningBound) continue

                        val activeSvc = activeServicesByDay[d]
                        var currentTrip = -1
                        var currentBoardSeq = -1
                        var currentBoardDep = 0
                        var currentBoardParentLabel = -1

                        for (seq in startSeq until patStopCount) {
                            val stopIdx = graph.patternStops[patStopStart + seq]

                            // A. Can we improve stopIdx by alighting from currentTrip?
                            if (currentTrip >= 0 && seq > currentBoardSeq) {
                                val arrOffset = graph.arrSeconds[graph.tripTimeOffsets[currentTrip] + seq] + dOff
                                if (arrOffset < targetPruningBound && arrOffset < bestRide[k][stopIdx]) {
                                    val rideLabelId = arena.addRide(
                                        parentId = currentBoardParentLabel,
                                        stopIdx = stopIdx,
                                        tripIdx = currentTrip,
                                        dayIdx = d,
                                        boardSeq = currentBoardSeq,
                                        alightSeq = seq,
                                        depOffset = currentBoardDep,
                                        arrOffset = arrOffset,
                                    )
                                    // Propagate tighter ride upper bound to rounds k..maxRounds
                                    for (r in k..maxRounds) {
                                        if (arrOffset < bestRide[r][stopIdx]) {
                                            bestRide[r][stopIdx] = arrOffset
                                            bestRideLabel[r][stopIdx] = rideLabelId
                                        }
                                    }
                                    if (!isRideImproved[stopIdx]) {
                                        isRideImproved[stopIdx] = true
                                        rideImprovedStops[rideImprovedCount++] = stopIdx
                                    }
                                    if (arrOffset < bestAny[k][stopIdx]) {
                                        for (r in k..maxRounds) {
                                            if (arrOffset < bestAny[r][stopIdx]) {
                                                bestAny[r][stopIdx] = arrOffset
                                                bestAnyLabel[r][stopIdx] = rideLabelId
                                            }
                                        }
                                        if (!isNextMarked[stopIdx]) {
                                            isNextMarked[stopIdx] = true
                                            nextMarkedStops[nextMarkedCount++] = stopIdx
                                        }
                                    }
                                    // Record candidate journey if stopIdx is a target stop
                                    if (isTargetStop[stopIdx]) {
                                        candidateTargetLabels.add(rideLabelId)
                                        if (arrOffset < bestTarget[k]) {
                                            for (r in k..maxRounds) {
                                                if (arrOffset < bestTarget[r]) bestTarget[r] = arrOffset
                                            }
                                            if (arrOffset < targetPruningBound) {
                                                targetPruningBound = arrOffset
                                            }
                                        }
                                    }
                                }
                            }

                            // B. Can we board a trip (or catch an earlier trip) at stopIdx?
                            if (seq < patStopCount - 1) {
                                val prevArrival = prevArrTable[stopIdx]
                                if (prevArrival < INF) {
                                    val parentLabel = prevLabelTable[stopIdx]
                                    val boardReady = prevArrival + boardTransferPenalty
                                    val minDepRaw = boardReady - dOff
                                    val searchUpper = if (currentTrip >= 0) currentTrip else tEnd

                                    // Avoid re-boarding the exact same (tripIdx, dayIdx) we just rode in round k-1
                                    val forbiddenTrip = if (k > 1 && parentLabel >= 0) {
                                        lastRideTripIdx(arena, parentLabel)
                                    } else {
                                        -1
                                    }
                                    val forbiddenDay = if (forbiddenTrip >= 0) {
                                        lastRideDayIdx(arena, parentLabel)
                                    } else {
                                        -1
                                    }

                                    var candidate = binarySearchFirstDepGe(tStart, searchUpper, seq, minDepRaw)
                                    while (candidate < searchUpper) {
                                        if (activeSvc[graph.tripServiceIdx[candidate]] &&
                                            !(candidate == forbiddenTrip && d == forbiddenDay)
                                        ) {
                                            break
                                        }
                                        candidate++
                                    }
                                    if (candidate < searchUpper) {
                                        val candDepOffset = graph.depSeconds[graph.tripTimeOffsets[candidate] + seq] + dOff
                                        // In round 1, never board a trip whose effective origin departure lies past windowEnd,
                                        // otherwise an out-of-window trip could poison bestRide/bestTarget bounds for in-window trips.
                                        val originWalkOffset = prevArrival - tau
                                        val withinRound1Window = (k > 1) || (candDepOffset - originWalkOffset <= windowEndOffset)
                                        if (withinRound1Window) {
                                            currentTrip = candidate
                                            currentBoardSeq = seq
                                            currentBoardDep = candDepOffset
                                            currentBoardParentLabel = parentLabel
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Relax usable footpaths from stops improved by a RIDE in round k (never chaining walk->walk)
                for (ri in 0 until rideImprovedCount) {
                    val u = rideImprovedStops[ri]
                    isRideImproved[u] = false
                    // Already at destination station — never append a redundant walk inside destination
                    if (isTargetStop[u]) continue

                    val rideArr = bestRide[k][u]
                    val parentRideLabel = bestRideLabel[k][u]
                    if (parentRideLabel < 0) continue

                    val fpStart = graph.footpathOffsets[u]
                    val fpEnd = graph.footpathOffsets[u + 1]
                    for (fi in fpStart until fpEnd) {
                        val sameSt = graph.footpathSameStation[fi]
                        val meters = graph.footpathMeters[fi]
                        if (!sameSt && meters > maxWalkMeters) continue

                        val v = graph.footpathToStop[fi]
                        val walkSec = graph.footpathSeconds[fi]
                        val walkArr = rideArr + walkSec
                        if (walkArr < targetPruningBound && walkArr < bestAny[k][v]) {
                            val walkLabelId = arena.addWalk(
                                parentId = parentRideLabel,
                                fromStopIdx = u,
                                toStopIdx = v,
                                meters = meters,
                                seconds = walkSec,
                                sameStation = sameSt,
                                depOffset = rideArr,
                                arrOffset = walkArr,
                            )
                            for (r in k..maxRounds) {
                                if (walkArr < bestAny[r][v]) {
                                    bestAny[r][v] = walkArr
                                    bestAnyLabel[r][v] = walkLabelId
                                }
                            }
                            if (!isNextMarked[v]) {
                                isNextMarked[v] = true
                                nextMarkedStops[nextMarkedCount++] = v
                            }
                            if (isTargetStop[v]) {
                                candidateTargetLabels.add(walkLabelId)
                                if (walkArr < bestTarget[k]) {
                                    for (r in k..maxRounds) {
                                        if (walkArr < bestTarget[r]) bestTarget[r] = walkArr
                                    }
                                    if (walkArr < targetPruningBound) {
                                        targetPruningBound = walkArr
                                    }
                                }
                            }
                        }
                    }
                }

                // Move nextMarkedStops into markedStops for round k + 1
                for (ni in 0 until nextMarkedCount) {
                    val s = nextMarkedStops[ni]
                    isNextMarked[s] = false
                    markedStops[ni] = s
                    isStopMarked[s] = true
                }
                markedCount = nextMarkedCount
            }

            // Clear round0Arr entries we touched before the next tau iteration
            for (seed in originSeeds) {
                round0Arr[seed.stopIdx] = INF
                round0Label[seed.stopIdx] = -1
            }
            for (mi in 0 until markedCount) {
                isStopMarked[markedStops[mi]] = false
            }
        }

        // Reconstruct candidate journeys, filter to [windowStart, windowEnd], and apply exact Pareto pruning
        val reconstructed = ArrayList<Journey>(candidateTargetLabels.size)
        for (labelId in candidateTargetLabels) {
            val journey = reconstructJourney(
                arena = arena,
                targetLabelId = labelId,
                baseEpochSec = baseEpochSec,
                serviceDates = serviceDates,
                dayOffsets = dayOffsets,
                origin = origin,
            ) ?: continue
            if (!journey.departure.isBefore(windowStart) && !journey.departure.isAfter(windowEnd)) {
                reconstructed.add(journey)
            }
        }

        val pruned = paretoPruneAndSort(reconstructed)
        if (pruned.isEmpty()) return emptyList()

        // Phase 5 S1: drop in-window journeys that are dominated by a later departure outside
        // [windowStart, windowEnd] (e.g., an overnight transfer at 00:07 arriving 05:04 when a
        // direct 04:26 departure also arrives 05:04). Any journey arriving <= windowEnd cannot
        // be dominated by a departure > windowEnd, so this single bounded pass runs only when
        // at least one journey arrives past windowEnd.
        val maxLateArrival = pruned.maxOfOrNull { it.arrival } ?: return pruned
        if (!maxLateArrival.isAfter(windowEnd)) return pruned

        val postWindowBestTarget = earliestArrivalsAfterWindow(
            originSeeds = originSeeds,
            isTargetStop = isTargetStop,
            baseEpochSec = baseEpochSec,
            postWindowStart = windowEnd.plusSeconds(1),
            maxArrival = maxLateArrival,
            options = options,
        )
        return pruned.filter { journey ->
            if (!journey.arrival.isAfter(windowEnd)) {
                true
            } else {
                val rideCount = journey.transfers + 1
                val journeyArrOffset = (journey.arrival.epochSecond - baseEpochSec).toInt()
                postWindowBestTarget[rideCount] > journeyArrOffset
            }
        }
    }

    /**
     * Single earliest-arrival RAPTOR pass starting at [postWindowStart] and strictly pruned
     * at [maxArrival] (zero label allocations). Returns `bestTarget[k]` = earliest arrival offset
     * (relative to [baseEpochSec]) reachable at the destination in `<= k` rides by any valid
     * journey departing at or after [postWindowStart], or `maxArrOffset + 1` if none exists.
     */
    private fun earliestArrivalsAfterWindow(
        originSeeds: List<OriginSeed>,
        isTargetStop: BooleanArray,
        baseEpochSec: Long,
        postWindowStart: Instant,
        maxArrival: Instant,
        options: RoutingOptions,
    ): IntArray {
        val maxRounds = options.maxTransfers + 1
        val maxArrOffset = (maxArrival.epochSecond - baseEpochSec).toInt()
        val sentinel = maxArrOffset + 1
        val bestTarget = IntArray(maxRounds + 1) { sentinel }

        val postWindowStartOffset = (postWindowStart.epochSecond - baseEpochSec).toInt()
        if (postWindowStartOffset > maxArrOffset) return bestTarget

        val startServiceDate = LjubljanaTime.localDateOf(postWindowStart).minusDays(1)
        val endServiceDate = LjubljanaTime.localDateOf(maxArrival)
        val serviceDates = ArrayList<LocalDate>(4)
        var cursorDate = startServiceDate
        while (!cursorDate.isAfter(endServiceDate)) {
            serviceDates.add(cursorDate)
            cursorDate = cursorDate.plusDays(1)
        }
        val dayCount = serviceDates.size
        val dayOffsets = IntArray(dayCount) { d ->
            (LjubljanaTime.serviceDayStart(serviceDates[d]).epochSecond - baseEpochSec).toInt()
        }
        val activeServicesByDay = Array(dayCount) { d -> graph.activeServicesOn(serviceDates[d]) }

        val minTransferSec = options.minTransferSeconds
        val maxWalkMeters = options.maxWalkMeters
        val stopCount = graph.stopCount
        val patternCount = graph.patternCount

        val bestRide = Array(maxRounds + 1) { IntArray(stopCount) { INF } }
        val bestRideLastTrip = Array(maxRounds + 1) { IntArray(stopCount) { -1 } }
        val bestRideLastDay = Array(maxRounds + 1) { IntArray(stopCount) { -1 } }
        val bestAny = Array(maxRounds + 1) { IntArray(stopCount) { INF } }
        val bestAnyLastTrip = Array(maxRounds + 1) { IntArray(stopCount) { -1 } }
        val bestAnyLastDay = Array(maxRounds + 1) { IntArray(stopCount) { -1 } }

        val markedStops = IntArray(stopCount)
        val isStopMarked = BooleanArray(stopCount)
        val rideImprovedStops = IntArray(stopCount)
        val isRideImproved = BooleanArray(stopCount)
        val nextMarkedStops = IntArray(stopCount)
        val isNextMarked = BooleanArray(stopCount)
        val patternEarliestMarkedSeq = IntArray(patternCount) { INF }
        val markedPatterns = IntArray(patternCount)

        var markedCount = 0
        for (seed in originSeeds) {
            val s = seed.stopIdx
            val readyAtStop = postWindowStartOffset + seed.seconds
            if (readyAtStop <= maxArrOffset) {
                bestAny[0][s] = readyAtStop
                if (!isStopMarked[s]) {
                    isStopMarked[s] = true
                    markedStops[markedCount++] = s
                }
            }
        }

        for (k in 1..maxRounds) {
            if (markedCount == 0) break

            var markedPatternCount = 0
            for (mi in 0 until markedCount) {
                val stopIdx = markedStops[mi]
                isStopMarked[stopIdx] = false
                val pStart = graph.stopPatternOffsets[stopIdx]
                val pEnd = graph.stopPatternOffsets[stopIdx + 1]
                for (pi in pStart until pEnd) {
                    val patIdx = graph.stopPatterns[pi]
                    val seq = graph.stopPatternSeqs[pi]
                    if (patternEarliestMarkedSeq[patIdx] == INF) {
                        markedPatterns[markedPatternCount++] = patIdx
                        patternEarliestMarkedSeq[patIdx] = seq
                    } else if (seq < patternEarliestMarkedSeq[patIdx]) {
                        patternEarliestMarkedSeq[patIdx] = seq
                    }
                }
            }

            var targetPruningBound = bestTarget[k]
            for (j in 1 until k) {
                if (bestTarget[j] < targetPruningBound) targetPruningBound = bestTarget[j]
            }

            val prevArrTable = bestAny[k - 1]
            val prevLastTripTable = bestAnyLastTrip[k - 1]
            val prevLastDayTable = bestAnyLastDay[k - 1]
            val boardTransferPenalty = if (k == 1) 0 else minTransferSec

            var rideImprovedCount = 0
            var nextMarkedCount = 0

            for (mp in 0 until markedPatternCount) {
                val patIdx = markedPatterns[mp]
                val startSeq = patternEarliestMarkedSeq[patIdx]
                patternEarliestMarkedSeq[patIdx] = INF

                val patStopStart = graph.patternStopOffsets[patIdx]
                val patStopEnd = graph.patternStopOffsets[patIdx + 1]
                val patStopCount = patStopEnd - patStopStart
                val tStart = graph.patternTripOffsets[patIdx]
                val tEnd = graph.patternTripOffsets[patIdx + 1]
                if (tStart == tEnd || startSeq >= patStopCount - 1) continue

                for (d in 0 until dayCount) {
                    val dOff = dayOffsets[d]
                    if (graph.patternMaxArr[patIdx] + dOff < postWindowStartOffset) continue
                    if (graph.patternMinDep[patIdx] + dOff >= targetPruningBound) continue

                    val activeSvc = activeServicesByDay[d]
                    var currentTrip = -1
                    var currentBoardSeq = -1

                    for (seq in startSeq until patStopCount) {
                        val stopIdx = graph.patternStops[patStopStart + seq]

                        if (currentTrip >= 0 && seq > currentBoardSeq) {
                            val arrOffset = graph.arrSeconds[graph.tripTimeOffsets[currentTrip] + seq] + dOff
                            if (arrOffset < targetPruningBound && arrOffset < bestRide[k][stopIdx]) {
                                for (r in k..maxRounds) {
                                    if (arrOffset < bestRide[r][stopIdx]) {
                                        bestRide[r][stopIdx] = arrOffset
                                        bestRideLastTrip[r][stopIdx] = currentTrip
                                        bestRideLastDay[r][stopIdx] = d
                                    }
                                }
                                if (!isRideImproved[stopIdx]) {
                                    isRideImproved[stopIdx] = true
                                    rideImprovedStops[rideImprovedCount++] = stopIdx
                                }
                                if (arrOffset < bestAny[k][stopIdx]) {
                                    for (r in k..maxRounds) {
                                        if (arrOffset < bestAny[r][stopIdx]) {
                                            bestAny[r][stopIdx] = arrOffset
                                            bestAnyLastTrip[r][stopIdx] = currentTrip
                                            bestAnyLastDay[r][stopIdx] = d
                                        }
                                    }
                                    if (!isNextMarked[stopIdx]) {
                                        isNextMarked[stopIdx] = true
                                        nextMarkedStops[nextMarkedCount++] = stopIdx
                                    }
                                }
                                if (isTargetStop[stopIdx] && arrOffset < bestTarget[k]) {
                                    for (r in k..maxRounds) {
                                        if (arrOffset < bestTarget[r]) bestTarget[r] = arrOffset
                                    }
                                    if (arrOffset < targetPruningBound) {
                                        targetPruningBound = arrOffset
                                    }
                                }
                            }
                        }

                        if (seq < patStopCount - 1) {
                            val prevArrival = prevArrTable[stopIdx]
                            if (prevArrival < targetPruningBound) {
                                val minDepRaw = prevArrival + boardTransferPenalty - dOff
                                val searchUpper = if (currentTrip >= 0) currentTrip else tEnd
                                val forbiddenTrip = if (k > 1) prevLastTripTable[stopIdx] else -1
                                val forbiddenDay = if (k > 1) prevLastDayTable[stopIdx] else -1

                                var candidate = binarySearchFirstDepGe(tStart, searchUpper, seq, minDepRaw)
                                while (candidate < searchUpper) {
                                    if (activeSvc[graph.tripServiceIdx[candidate]] &&
                                        !(candidate == forbiddenTrip && d == forbiddenDay)
                                    ) {
                                        break
                                    }
                                    candidate++
                                }
                                if (candidate < searchUpper) {
                                    currentTrip = candidate
                                    currentBoardSeq = seq
                                }
                            }
                        }
                    }
                }
            }

            for (ri in 0 until rideImprovedCount) {
                val u = rideImprovedStops[ri]
                isRideImproved[u] = false
                if (isTargetStop[u]) continue

                val rideArr = bestRide[k][u]
                val rideLastTrip = bestRideLastTrip[k][u]
                val rideLastDay = bestRideLastDay[k][u]

                val fpStart = graph.footpathOffsets[u]
                val fpEnd = graph.footpathOffsets[u + 1]
                for (fi in fpStart until fpEnd) {
                    val sameSt = graph.footpathSameStation[fi]
                    val meters = graph.footpathMeters[fi]
                    if (!sameSt && meters > maxWalkMeters) continue

                    val v = graph.footpathToStop[fi]
                    val walkArr = rideArr + graph.footpathSeconds[fi]
                    if (walkArr < targetPruningBound && walkArr < bestAny[k][v]) {
                        for (r in k..maxRounds) {
                            if (walkArr < bestAny[r][v]) {
                                bestAny[r][v] = walkArr
                                bestAnyLastTrip[r][v] = rideLastTrip
                                bestAnyLastDay[r][v] = rideLastDay
                            }
                        }
                        if (!isNextMarked[v]) {
                            isNextMarked[v] = true
                            nextMarkedStops[nextMarkedCount++] = v
                        }
                        if (isTargetStop[v] && walkArr < bestTarget[k]) {
                            for (r in k..maxRounds) {
                                if (walkArr < bestTarget[r]) bestTarget[r] = walkArr
                            }
                            if (walkArr < targetPruningBound) {
                                targetPruningBound = walkArr
                            }
                        }
                    }
                }
            }

            for (ni in 0 until nextMarkedCount) {
                val s = nextMarkedStops[ni]
                isNextMarked[s] = false
                markedStops[ni] = s
                isStopMarked[s] = true
            }
            markedCount = nextMarkedCount
        }

        return bestTarget
    }

    private fun buildOriginSeeds(
        origin: OriginSpec,
        maxWalkMeters: Int,
        isTargetStop: BooleanArray,
    ): List<OriginSeed> {
        return when (origin) {
            is OriginSpec.Station -> {
                val originStIdx = graph.stationIdToIdx[origin.stationId] ?: return emptyList()
                val directStart = graph.stationStopOffsets[originStIdx]
                val directEnd = graph.stationStopOffsets[originStIdx + 1]
                if (directStart == directEnd) return emptyList()

                val isDirectOrigin = BooleanArray(graph.stopCount)
                val bestSeedByStop = LinkedHashMap<Int, OriginSeed>((directEnd - directStart) * 4)

                for (i in directStart until directEnd) {
                    val u = graph.stationStops[i]
                    isDirectOrigin[u] = true
                    bestSeedByStop[u] = OriginSeed(
                        stopIdx = u,
                        fromStopIdx = -1,
                        fromLabel = graph.stationNames[originStIdx],
                        meters = 0,
                        seconds = 0,
                        sameStation = true,
                        isWalk = false,
                    )
                }

                // Phase 1 S2: relax usable footpaths from origin stops in round 0 (no walk->walk chaining)
                for (i in directStart until directEnd) {
                    val u = graph.stationStops[i]
                    val fpStart = graph.footpathOffsets[u]
                    val fpEnd = graph.footpathOffsets[u + 1]
                    for (fi in fpStart until fpEnd) {
                        val sameSt = graph.footpathSameStation[fi]
                        val meters = graph.footpathMeters[fi]
                        if (!sameSt && meters > maxWalkMeters) continue
                        val v = graph.footpathToStop[fi]
                        if (isDirectOrigin[v] || isTargetStop[v]) continue
                        val walkSec = graph.footpathSeconds[fi]
                        val existing = bestSeedByStop[v]
                        if (existing == null ||
                            walkSec < existing.seconds ||
                            (walkSec == existing.seconds && meters < existing.meters)
                        ) {
                            bestSeedByStop[v] = OriginSeed(
                                stopIdx = v,
                                fromStopIdx = u,
                                fromLabel = graph.stationNames[graph.stopStationIdx[u]],
                                meters = meters,
                                seconds = walkSec,
                                sameStation = sameSt,
                                isWalk = true,
                            )
                        }
                    }
                }
                bestSeedByStop.values.toList()
            }

            is OriginSpec.Location -> {
                val seeds = ArrayList<OriginSeed>()
                for (stIdx in 0 until graph.stationCount) {
                    val meters = GeoDistance.walkingMeters(
                        origin.lat,
                        origin.lon,
                        graph.stationLats[stIdx],
                        graph.stationLons[stIdx],
                    )
                    if (meters > origin.maxOriginWalkMeters) continue
                    val walkSec = GeoDistance.walkingSeconds(meters)
                    val sStart = graph.stationStopOffsets[stIdx]
                    val sEnd = graph.stationStopOffsets[stIdx + 1]
                    for (i in sStart until sEnd) {
                        val stopIdx = graph.stationStops[i]
                        if (isTargetStop[stopIdx]) continue
                        seeds.add(
                            OriginSeed(
                                stopIdx = stopIdx,
                                fromStopIdx = -1,
                                fromLabel = origin.label,
                                meters = meters,
                                seconds = walkSec,
                                sameStation = false,
                                isWalk = true,
                            )
                        )
                    }
                }
                seeds
            }
        }
    }

    private fun binarySearchFirstDepGe(tStart: Int, tEnd: Int, seq: Int, minDepRaw: Int): Int {
        var lo = tStart
        var hi = tEnd
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (graph.depSeconds[graph.tripTimeOffsets[mid] + seq] < minDepRaw) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        return lo
    }

    private fun lastRideTripIdx(arena: LabelArena, labelId: Int): Int {
        var cur = labelId
        while (cur >= 0) {
            if (arena.kind[cur] == KIND_RIDE) return arena.tripIdx[cur]
            cur = arena.parent[cur]
        }
        return -1
    }

    private fun lastRideDayIdx(arena: LabelArena, labelId: Int): Int {
        var cur = labelId
        while (cur >= 0) {
            if (arena.kind[cur] == KIND_RIDE) return arena.dayIdx[cur]
            cur = arena.parent[cur]
        }
        return -1
    }

    private fun reconstructJourney(
        arena: LabelArena,
        targetLabelId: Int,
        baseEpochSec: Long,
        serviceDates: List<LocalDate>,
        dayOffsets: IntArray,
        origin: OriginSpec,
    ): Journey? {
        // Walk backpointers to collect label chain in reverse
        val chain = ArrayList<Int>(8)
        var cur = targetLabelId
        while (cur >= 0) {
            chain.add(cur)
            cur = arena.parent[cur]
        }
        chain.reverse()
        if (chain.size < 2) return null

        val legs = ArrayList<JourneyLeg>(chain.size)
        var firstRideDepOffset: Int? = null
        for (id in chain) {
            if (arena.kind[id] == KIND_RIDE) {
                firstRideDepOffset = arena.depOffset[id]
                break
            }
        }
        val actualFirstRideDep = firstRideDepOffset ?: return null

        for (id in chain) {
            when (arena.kind[id]) {
                KIND_ORIGIN_STATION -> {
                    // Direct start at station A; no walk leg emitted.
                }
                KIND_ORIGIN_WALK -> {
                    // Anchor initial walk immediately prior to actual first bus departure (zero wasted wait).
                    val walkSec = arena.walkSeconds[id]
                    val walkDep = actualFirstRideDep - walkSec
                    val walkArr = actualFirstRideDep
                    val toStopIdx = arena.stopIdx[id]
                    val toStIdx = graph.stopStationIdx[toStopIdx]
                    val fromIdx = arena.fromStopIdx[id]
                    val fromStopId = if (fromIdx >= 0) graph.stopIds[fromIdx] else null
                    val fromLabel = when {
                        fromIdx >= 0 -> graph.stationNames[graph.stopStationIdx[fromIdx]]
                        origin is OriginSpec.Location -> origin.label
                        else -> ""
                    }
                    legs.add(
                        JourneyLeg.Walk(
                            fromStopId = fromStopId,
                            fromLabel = fromLabel,
                            toStopId = graph.stopIds[toStopIdx],
                            toStationId = graph.stationIds[toStIdx],
                            toStationName = graph.stationNames[toStIdx],
                            meters = arena.walkMeters[id],
                            seconds = walkSec,
                            sameStation = arena.walkSameStation[id],
                            departure = Instant.ofEpochSecond(baseEpochSec + walkDep),
                            arrival = Instant.ofEpochSecond(baseEpochSec + walkArr),
                        )
                    )
                }
                KIND_RIDE -> {
                    val tIdx = arena.tripIdx[id]
                    val dIdx = arena.dayIdx[id]
                    val bSeq = arena.boardSeq[id]
                    val aSeq = arena.alightSeq[id]
                    val patIdx = graph.tripPatternIdx[tIdx]
                    val patStopStart = graph.patternStopOffsets[patIdx]
                    val fromStopIdx = graph.patternStops[patStopStart + bSeq]
                    val toStopIdx = graph.patternStops[patStopStart + aSeq]
                    val fromStIdx = graph.stopStationIdx[fromStopIdx]
                    val toStIdx = graph.stopStationIdx[toStopIdx]
                    val timeBase = graph.tripTimeOffsets[tIdx]
                    val dOff = dayOffsets[dIdx]

                    val intermediates = ArrayList<IntermediateStop>((aSeq - bSeq - 1).coerceAtLeast(0))
                    for (seq in (bSeq + 1) until aSeq) {
                        val midStopIdx = graph.patternStops[patStopStart + seq]
                        val midStIdx = graph.stopStationIdx[midStopIdx]
                        val midArr = graph.arrSeconds[timeBase + seq] + dOff
                        val midDep = graph.depSeconds[timeBase + seq] + dOff
                        intermediates.add(
                            IntermediateStop(
                                stopId = graph.stopIds[midStopIdx],
                                stationId = graph.stationIds[midStIdx],
                                stationName = graph.stationNames[midStIdx],
                                arrival = Instant.ofEpochSecond(baseEpochSec + midArr),
                                departure = Instant.ofEpochSecond(baseEpochSec + midDep),
                            )
                        )
                    }

                    legs.add(
                        JourneyLeg.Ride(
                            route = graph.routeInfoAt(graph.patternRouteIdx[patIdx]),
                            tripId = graph.tripIds[tIdx],
                            serviceDate = serviceDates[dIdx],
                            lastStationName = graph.stationNames[graph.patternLastStationIdx[patIdx]],
                            fromStopId = graph.stopIds[fromStopIdx],
                            fromStationId = graph.stationIds[fromStIdx],
                            fromStationName = graph.stationNames[fromStIdx],
                            toStopId = graph.stopIds[toStopIdx],
                            toStationId = graph.stationIds[toStIdx],
                            toStationName = graph.stationNames[toStIdx],
                            departure = Instant.ofEpochSecond(baseEpochSec + arena.depOffset[id]),
                            arrival = Instant.ofEpochSecond(baseEpochSec + arena.arrOffset[id]),
                            intermediateStops = intermediates,
                        )
                    )
                }
                KIND_WALK -> {
                    val fromIdx = arena.fromStopIdx[id]
                    val toIdx = arena.stopIdx[id]
                    val fromStIdx = graph.stopStationIdx[fromIdx]
                    val toStIdx = graph.stopStationIdx[toIdx]
                    legs.add(
                        JourneyLeg.Walk(
                            fromStopId = graph.stopIds[fromIdx],
                            fromLabel = graph.stationNames[fromStIdx],
                            toStopId = graph.stopIds[toIdx],
                            toStationId = graph.stationIds[toStIdx],
                            toStationName = graph.stationNames[toStIdx],
                            meters = arena.walkMeters[id],
                            seconds = arena.walkSeconds[id],
                            sameStation = arena.walkSameStation[id],
                            departure = Instant.ofEpochSecond(baseEpochSec + arena.depOffset[id]),
                            arrival = Instant.ofEpochSecond(baseEpochSec + arena.arrOffset[id]),
                        )
                    )
                }
            }
        }

        if (legs.none { it is JourneyLeg.Ride }) return null
        return Journey(legs)
    }

    private fun paretoPruneAndSort(journeys: List<Journey>): List<Journey> {
        if (journeys.isEmpty()) return emptyList()

        // First deduplicate exact (departure, arrival, transfers) triples keeping lowest walk meters, then deterministic trip IDs
        data class TripleKey(val dep: Instant, val arr: Instant, val transfers: Int)
        val bestByTriple = LinkedHashMap<TripleKey, Journey>(journeys.size * 2)
        for (j in journeys) {
            val key = TripleKey(j.departure, j.arrival, j.transfers)
            val prev = bestByTriple[key]
            if (prev == null || compareTieBreak(j, prev) < 0) {
                bestByTriple[key] = j
            }
        }

        val unique = bestByTriple.values.toList()
        val kept = ArrayList<Journey>(unique.size)
        for (i in unique.indices) {
            val cand = unique[i]
            var dominated = false
            for (j in unique.indices) {
                if (i == j) continue
                val other = unique[j]
                if (!other.departure.isBefore(cand.departure) &&
                    !other.arrival.isAfter(cand.arrival) &&
                    other.transfers <= cand.transfers &&
                    (other.departure.isAfter(cand.departure) ||
                        other.arrival.isBefore(cand.arrival) ||
                        other.transfers < cand.transfers)
                ) {
                    dominated = true
                    break
                }
            }
            if (!dominated) kept.add(cand)
        }

        kept.sortWith(
            compareBy<Journey>({ it.departure }, { it.arrival }, { it.transfers }, { it.totalWalkMeters })
        )
        return kept
    }

    private fun compareTieBreak(a: Journey, b: Journey): Int {
        val walkCmp = a.totalWalkMeters.compareTo(b.totalWalkMeters)
        if (walkCmp != 0) return walkCmp
        val legCmp = a.legs.size.compareTo(b.legs.size)
        if (legCmp != 0) return legCmp
        val aSig = a.legs.joinToString("|") {
            when (it) {
                is JourneyLeg.Ride -> "R:${it.tripId}:${it.fromStopId}:${it.toStopId}"
                is JourneyLeg.Walk -> "W:${it.fromStopId}:${it.toStopId}"
            }
        }
        val bSig = b.legs.joinToString("|") {
            when (it) {
                is JourneyLeg.Ride -> "R:${it.tripId}:${it.fromStopId}:${it.toStopId}"
                is JourneyLeg.Walk -> "W:${it.fromStopId}:${it.toStopId}"
            }
        }
        return aSig.compareTo(bSig)
    }
}
