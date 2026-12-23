package app.odhod.core.routing

import app.odhod.core.model.GeoDistance
import app.odhod.core.model.LjubljanaTime
import app.odhod.core.model.RouteInfo
import app.odhod.core.model.ServiceCalendarBitset
import app.odhod.core.model.StationDeparture
import app.odhod.core.model.StationInfo
import app.odhod.core.model.StationNameFolding
import java.time.Instant
import java.time.LocalDate

/**
 * Compact primitive-array in-memory representation of `odhod.db` for fast,
 * allocation-free RAPTOR routing, station autocomplete, and nearby departures.
 *
 * Zero per-stop-time objects are allocated: `arrSeconds` and `depSeconds` are flat
 * [IntArray]s indexed by `tripTimeOffsets[tripIdx] + seq`.
 */
class TimetableGraph internal constructor(
    val metadata: TimetableMetadata,
    // Stations (0 until stationCount)
    val stationCount: Int,
    val stationIds: IntArray,
    val stationNames: Array<String>,
    val stationNamesFolded: Array<String>,
    val stationLats: DoubleArray,
    val stationLons: DoubleArray,
    val stationWeeklyDepartures: IntArray,
    val stationIdToIdx: Map<Int, Int>,
    val stationNameToIdx: Map<String, Int>,
    val stationStopOffsets: IntArray,
    val stationStops: IntArray,
    // Stops (0 until stopCount)
    val stopCount: Int,
    val stopIds: Array<String>,
    val stopStationIdx: IntArray,
    val stopLats: DoubleArray,
    val stopLons: DoubleArray,
    val stopIdToIdx: Map<String, Int>,
    // Routes (0 until routeCount)
    val routeCount: Int,
    val routeIds: Array<String>,
    val routeShortNames: Array<String>,
    val routeLongNames: Array<String>,
    val routeColors: Array<String?>,
    val routeTextColors: Array<String?>,
    val routeNetworks: Array<String?>,
    // Patterns (0 until patternCount)
    val patternCount: Int,
    val patternRouteIdx: IntArray,
    val patternLastStationIdx: IntArray,
    val patternStopOffsets: IntArray,
    val patternStops: IntArray,
    val patternTripOffsets: IntArray,
    val patternMinDep: IntArray,
    val patternMaxArr: IntArray,
    // Stop -> Patterns CSR
    val stopPatternOffsets: IntArray,
    val stopPatterns: IntArray,
    val stopPatternSeqs: IntArray,
    // Trips & flat stop times (0 until tripCount)
    val tripCount: Int,
    val tripIds: Array<String>,
    val tripIdToIdx: Map<String, Int>,
    val tripPatternIdx: IntArray,
    val tripServiceIdx: IntArray,
    val tripTimeOffsets: IntArray,
    val arrSeconds: IntArray,
    val depSeconds: IntArray,
    // Services (0 until serviceCount)
    val serviceCount: Int,
    val serviceIds: Array<String>,
    val serviceStartEpochDay: LongArray,
    val serviceNumDays: IntArray,
    val serviceBits: Array<ByteArray>,
    // Footpaths CSR (0 until stopCount)
    val footpathOffsets: IntArray,
    val footpathToStop: IntArray,
    val footpathMeters: IntArray,
    val footpathSeconds: IntArray,
    val footpathSameStation: BooleanArray,
) {
    private val stationsByPopularity: IntArray = (0 until stationCount)
        .sortedWith(compareBy({ -stationWeeklyDepartures[it] }, { stationNames[it] }))
        .toIntArray()

    fun isServiceActive(serviceIdx: Int, date: LocalDate): Boolean =
        ServiceCalendarBitset.isActive(
            startEpochDay = serviceStartEpochDay[serviceIdx],
            numDays = serviceNumDays[serviceIdx],
            bits = serviceBits[serviceIdx],
            date = date,
        )

    fun activeServicesOn(date: LocalDate): BooleanArray {
        val active = BooleanArray(serviceCount)
        for (i in 0 until serviceCount) {
            active[i] = isServiceActive(i, date)
        }
        return active
    }

    fun stationInfoAt(stationIdx: Int): StationInfo = StationInfo(
        id = stationIds[stationIdx],
        name = stationNames[stationIdx],
        nameFolded = stationNamesFolded[stationIdx],
        lat = stationLats[stationIdx],
        lon = stationLons[stationIdx],
        weeklyDepartures = stationWeeklyDepartures[stationIdx],
    )

    fun stationInfoById(stationId: Int): StationInfo? =
        stationIdToIdx[stationId]?.let { stationInfoAt(it) }

    fun stationInfoByName(name: String): StationInfo? =
        stationNameToIdx[name]?.let { stationInfoAt(it) }

    fun routeInfoAt(routeIdx: Int): RouteInfo = RouteInfo(
        id = routeIds[routeIdx],
        shortName = routeShortNames[routeIdx],
        longName = routeLongNames[routeIdx],
        color = routeColors[routeIdx],
        textColor = routeTextColors[routeIdx],
        network = routeNetworks[routeIdx],
    )

    fun hasTripActiveOn(tripId: String, serviceDate: LocalDate): Boolean {
        val t = tripIdToIdx[tripId] ?: return false
        return isServiceActive(tripServiceIdx[t], serviceDate)
    }

    /**
     * Returns the scheduled departure instant of [tripId] on [serviceDate] at [stopId]
     * (or at the trip's first stop when [stopId] is blank), or `null` if the trip does not exist,
     * does not run on [serviceDate], or no longer departs from [stopId].
     */
    fun tripDepartureAtStop(
        tripId: String,
        serviceDate: LocalDate,
        stopId: String = "",
    ): Instant? {
        val t = tripIdToIdx[tripId] ?: return null
        if (!isServiceActive(tripServiceIdx[t], serviceDate)) return null
        val patIdx = tripPatternIdx[t]
        val patStart = patternStopOffsets[patIdx]
        val patEnd = patternStopOffsets[patIdx + 1]
        val patStopCount = patEnd - patStart
        if (patStopCount < 2) return null

        val seq = if (stopId.isBlank()) {
            0
        } else {
            var found = -1
            for (i in 0 until (patStopCount - 1)) {
                if (stopIds[patternStops[patStart + i]] == stopId) {
                    found = i
                    break
                }
            }
            if (found < 0) return null
            found
        }
        val depRaw = depSeconds[tripTimeOffsets[t] + seq]
        return LjubljanaTime.serviceDayStart(serviceDate).plusSeconds(depRaw.toLong())
    }

    /**
     * Offline diacritic-insensitive station autocomplete (< 50 ms).
     *
     * Matches prefixes and words/substrings inside station names; ranks by:
     * 1. Favourite / recent stations first
     * 2. Exact full-name prefix match
     * 3. Word-start match
     * 4. `weeklyDepartures` descending, then name ascending.
     */
    fun searchStations(
        query: String,
        favouriteStationIds: Set<Int> = emptySet(),
        recentStationIds: List<Int> = emptyList(),
        limit: Int = 25,
    ): List<StationInfo> {
        val foldedQuery = StationNameFolding.fold(query)
        val recentRank = HashMap<Int, Int>(recentStationIds.size * 2)
        recentStationIds.forEachIndexed { idx, id -> recentRank.putIfAbsent(id, idx) }

        if (foldedQuery.isEmpty()) {
            val out = ArrayList<StationInfo>(limit)
            val seen = HashSet<Int>(limit * 2)
            // 1. Favourite stations first (ordered by popularity)
            if (favouriteStationIds.isNotEmpty()) {
                for (idx in stationsByPopularity) {
                    val id = stationIds[idx]
                    if (id in favouriteStationIds && seen.add(idx)) {
                        out.add(stationInfoAt(idx))
                        if (out.size >= limit) return out
                    }
                }
            }
            // 2. Recent stations next (in recency order)
            for (id in recentStationIds) {
                val idx = stationIdToIdx[id] ?: continue
                if (seen.add(idx)) {
                    out.add(stationInfoAt(idx))
                    if (out.size >= limit) return out
                }
            }
            // 3. Top popular stations
            for (idx in stationsByPopularity) {
                if (seen.add(idx)) {
                    out.add(stationInfoAt(idx))
                    if (out.size >= limit) return out
                }
            }
            return out
        }

        val tokens = foldedQuery.split(' ').filter { it.isNotEmpty() }
        val scored = ArrayList<Pair<Int, Int>>(64) // stationIdx to matchTier

        for (i in 0 until stationCount) {
            val folded = stationNamesFolded[i]
            var allTokensMatch = true
            for (tok in tokens) {
                if (!folded.contains(tok)) {
                    allTokensMatch = false
                    break
                }
            }
            if (!allTokensMatch) continue

            val matchTier = when {
                folded == foldedQuery -> 0
                folded.startsWith(foldedQuery) -> 1
                folded.contains(" $foldedQuery") -> 2
                else -> 3
            }
            scored.add(i to matchTier)
        }

        scored.sortWith(
            compareBy<Pair<Int, Int>>(
                { if (stationIds[it.first] in favouriteStationIds) 0 else 1 },
                { if (stationIds[it.first] in recentRank) 0 else 1 },
                { recentRank[stationIds[it.first]] ?: Int.MAX_VALUE },
                { it.second },
                { -stationWeeklyDepartures[it.first] },
                { stationNames[it.first] },
            )
        )
        return scored.take(limit).map { stationInfoAt(it.first) }
    }

    /**
     * Returns stations within [maxWalkMeters] walking distance of ([lat], [lon]),
     * sorted by walking distance ascending.
     */
    fun nearbyStations(
        lat: Double,
        lon: Double,
        maxWalkMeters: Int = 2_000,
        limit: Int = 20,
    ): List<Pair<StationInfo, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (i in 0 until stationCount) {
            val walkM = GeoDistance.walkingMeters(lat, lon, stationLats[i], stationLons[i])
            if (walkM <= maxWalkMeters) {
                out.add(i to walkM)
            }
        }
        out.sortWith(compareBy({ it.second }, { -stationWeeklyDepartures[it.first] }))
        return out.take(limit).map { (idx, meters) -> stationInfoAt(idx) to meters }
    }

    /**
     * Computes upcoming Arriva departures from [stationId] starting at [fromInstant]
     * across `{D-1, D, D+1}` in `Europe/Ljubljana` (including after-midnight D-1 trips).
     */
    fun nextDeparturesFromStation(
        stationId: Int,
        fromInstant: Instant,
        windowMinutes: Int = 180,
        limit: Int = 10,
    ): List<StationDeparture> {
        val stIdx = stationIdToIdx[stationId] ?: return emptyList()
        val endInstant = fromInstant.plusSeconds(windowMinutes.toLong() * 60L)
        val anchorDate = LjubljanaTime.localDateOf(fromInstant)
        val dates = listOf(anchorDate.minusDays(1), anchorDate, anchorDate.plusDays(1))
        val dayStarts = dates.map { LjubljanaTime.serviceDayStart(it) }
        val activeByDay = dates.map { activeServicesOn(it) }

        val results = ArrayList<StationDeparture>()
        val seenTrips = HashSet<Pair<Int, Int>>() // (tripIdx, dayIdx)

        val stopStart = stationStopOffsets[stIdx]
        val stopEnd = stationStopOffsets[stIdx + 1]
        for (si in stopStart until stopEnd) {
            val stopIdx = stationStops[si]
            val pStart = stopPatternOffsets[stopIdx]
            val pEnd = stopPatternOffsets[stopIdx + 1]
            for (pi in pStart until pEnd) {
                val patIdx = stopPatterns[pi]
                val seq = stopPatternSeqs[pi]
                val patStopCount = patternStopOffsets[patIdx + 1] - patternStopOffsets[patIdx]
                if (seq >= patStopCount - 1) continue // cannot board at last stop

                val tStart = patternTripOffsets[patIdx]
                val tEnd = patternTripOffsets[patIdx + 1]
                val routeInfo = routeInfoAt(patternRouteIdx[patIdx])
                val lastStationName = stationNames[patternLastStationIdx[patIdx]]

                for (dayIdx in dates.indices) {
                    val dayStart = dayStarts[dayIdx]
                    val activeSvc = activeByDay[dayIdx]
                    val minRawSec = (fromInstant.epochSecond - dayStart.epochSecond).toInt()
                    val maxRawSec = (endInstant.epochSecond - dayStart.epochSecond).toInt()
                    if (patternMaxArr[patIdx] < minRawSec || patternMinDep[patIdx] > maxRawSec) continue

                    // Binary search first trip with depSeconds[t, seq] >= minRawSec
                    var lo = tStart
                    var hi = tEnd
                    while (lo < hi) {
                        val mid = (lo + hi) ushr 1
                        if (depSeconds[tripTimeOffsets[mid] + seq] < minRawSec) {
                            lo = mid + 1
                        } else {
                            hi = mid
                        }
                    }

                    var t = lo
                    while (t < tEnd) {
                        val depRaw = depSeconds[tripTimeOffsets[t] + seq]
                        if (depRaw > maxRawSec) break
                        if (activeSvc[tripServiceIdx[t]] && seenTrips.add(t to dayIdx)) {
                            results.add(
                                StationDeparture(
                                    route = routeInfo,
                                    tripId = tripIds[t],
                                    serviceDate = dates[dayIdx],
                                    stopId = stopIds[stopIdx],
                                    lastStationName = lastStationName,
                                    departure = dayStart.plusSeconds(depRaw.toLong()),
                                )
                            )
                        }
                        t++
                    }
                }
            }
        }

        results.sortWith(compareBy({ it.departure }, { it.route.shortName }, { it.tripId }))
        return results.take(limit)
    }

    companion object {
        fun load(source: TimetableSource): TimetableGraph {
            val metaMap = source.readMeta()
            val feedStart = LocalDate.parse(metaMap.getValue("feed_start"))
            val feedEnd = LocalDate.parse(metaMap.getValue("feed_end"))
            val metadata = TimetableMetadata(
                schemaVersion = metaMap.getValue("schema_version").toInt(),
                feedVersion = metaMap.getValue("feed_version"),
                feedStart = feedStart,
                feedEnd = feedEnd,
                builtAtUtc = metaMap["built_at_utc"] ?: "",
                agencyName = metaMap["agency_name"] ?: "",
                routes = metaMap["routes"]?.toInt() ?: 0,
                trips = metaMap["trips"]?.toInt() ?: 0,
                stops = metaMap["stops"]?.toInt() ?: 0,
                stations = metaMap["stations"]?.toInt() ?: 0,
            )

            // 1. Stations
            data class RawStation(val id: Int, val name: String, val folded: String, val lat: Double, val lon: Double, val wd: Int)
            val rawStations = ArrayList<RawStation>(2048)
            source.forEachStation { id, name, folded, lat, lon, wd ->
                rawStations.add(RawStation(id, name, folded, lat, lon, wd))
            }
            rawStations.sortBy { it.id }
            val stationCount = rawStations.size
            val stationIds = IntArray(stationCount)
            val stationNames = Array(stationCount) { "" }
            val stationNamesFolded = Array(stationCount) { "" }
            val stationLats = DoubleArray(stationCount)
            val stationLons = DoubleArray(stationCount)
            val stationWeeklyDepartures = IntArray(stationCount)
            val stationIdToIdx = HashMap<Int, Int>(stationCount * 2)
            val stationNameToIdx = HashMap<String, Int>(stationCount * 2)
            rawStations.forEachIndexed { idx, s ->
                stationIds[idx] = s.id
                stationNames[idx] = s.name
                stationNamesFolded[idx] = s.folded
                stationLats[idx] = s.lat
                stationLons[idx] = s.lon
                stationWeeklyDepartures[idx] = s.wd
                stationIdToIdx[s.id] = idx
                stationNameToIdx[s.name] = idx
            }

            // 2. Stops
            data class RawStop(val id: String, val idx: Int, val stationId: Int, val lat: Double, val lon: Double)
            val rawStops = ArrayList<RawStop>(4096)
            source.forEachStop { id, idx, stationId, lat, lon ->
                rawStops.add(RawStop(id, idx, stationId, lat, lon))
            }
            rawStops.sortBy { it.idx }
            val stopCount = rawStops.size
            val stopIds = Array(stopCount) { "" }
            val stopStationIdx = IntArray(stopCount)
            val stopLats = DoubleArray(stopCount)
            val stopLons = DoubleArray(stopCount)
            val stopIdToIdx = HashMap<String, Int>(stopCount * 2)
            val stopsPerStationCount = IntArray(stationCount)
            rawStops.forEachIndexed { i, s ->
                stopIds[i] = s.id
                val stIdx = stationIdToIdx.getValue(s.stationId)
                stopStationIdx[i] = stIdx
                stopLats[i] = s.lat
                stopLons[i] = s.lon
                stopIdToIdx[s.id] = i
                stopsPerStationCount[stIdx]++
            }
            val stationStopOffsets = IntArray(stationCount + 1)
            for (i in 0 until stationCount) {
                stationStopOffsets[i + 1] = stationStopOffsets[i] + stopsPerStationCount[i]
            }
            val stationStops = IntArray(stopCount)
            val stationCursor = stationStopOffsets.copyOf(stationCount)
            for (stopIdx in 0 until stopCount) {
                val stIdx = stopStationIdx[stopIdx]
                stationStops[stationCursor[stIdx]++] = stopIdx
            }

            // 3. Routes
            data class RawRoute(val id: String, val idx: Int, val sn: String, val ln: String, val c: String?, val tc: String?, val net: String?)
            val rawRoutes = ArrayList<RawRoute>(600)
            source.forEachRoute { id, idx, sn, ln, c, tc, net ->
                rawRoutes.add(RawRoute(id, idx, sn, ln, c, tc, net))
            }
            rawRoutes.sortBy { it.idx }
            val routeCount = rawRoutes.size
            val routeIds = Array(routeCount) { "" }
            val routeShortNames = Array(routeCount) { "" }
            val routeLongNames = Array(routeCount) { "" }
            val routeColors = arrayOfNulls<String>(routeCount)
            val routeTextColors = arrayOfNulls<String>(routeCount)
            val routeNetworks = arrayOfNulls<String>(routeCount)
            val routeIdToIdx = HashMap<String, Int>(routeCount * 2)
            rawRoutes.forEachIndexed { i, r ->
                routeIds[i] = r.id
                routeShortNames[i] = r.sn
                routeLongNames[i] = r.ln
                routeColors[i] = r.c
                routeTextColors[i] = r.tc
                routeNetworks[i] = r.net
                routeIdToIdx[r.id] = i
            }

            // 4. Patterns & Pattern Stops
            data class RawPattern(val id: Int, val routeId: String, val lastStationId: Int)
            val rawPatterns = ArrayList<RawPattern>(1500)
            source.forEachPattern { id, routeId, lastStationId ->
                rawPatterns.add(RawPattern(id, routeId, lastStationId))
            }
            rawPatterns.sortBy { it.id }
            val patternCount = rawPatterns.size
            val patternIdToIdx = HashMap<Int, Int>(patternCount * 2)
            val patternRouteIdx = IntArray(patternCount)
            val patternLastStationIdx = IntArray(patternCount)
            rawPatterns.forEachIndexed { i, p ->
                patternIdToIdx[p.id] = i
                patternRouteIdx[i] = routeIdToIdx.getValue(p.routeId)
                patternLastStationIdx[i] = stationIdToIdx.getValue(p.lastStationId)
            }

            val patternStopLists = Array(patternCount) { ArrayList<Pair<Int, Int>>() } // (seq, stopIdx)
            var totalPatternStops = 0
            source.forEachPatternStop { patId, seq, stopId ->
                val pIdx = patternIdToIdx.getValue(patId)
                patternStopLists[pIdx].add(seq to stopIdToIdx.getValue(stopId))
                totalPatternStops++
            }
            val patternStopOffsets = IntArray(patternCount + 1)
            val patternStops = IntArray(totalPatternStops)
            val stopPatternDegree = IntArray(stopCount)
            var psCursor = 0
            for (pIdx in 0 until patternCount) {
                patternStopOffsets[pIdx] = psCursor
                val list = patternStopLists[pIdx]
                list.sortBy { it.first }
                for ((seq, stopIdx) in list) {
                    patternStops[psCursor++] = stopIdx
                    stopPatternDegree[stopIdx]++
                }
            }
            patternStopOffsets[patternCount] = psCursor

            val stopPatternOffsets = IntArray(stopCount + 1)
            for (s in 0 until stopCount) {
                stopPatternOffsets[s + 1] = stopPatternOffsets[s] + stopPatternDegree[s]
            }
            val stopPatterns = IntArray(totalPatternStops)
            val stopPatternSeqs = IntArray(totalPatternStops)
            val spCursor = stopPatternOffsets.copyOf(stopCount)
            for (pIdx in 0 until patternCount) {
                val start = patternStopOffsets[pIdx]
                val end = patternStopOffsets[pIdx + 1]
                for (pos in start until end) {
                    val seq = pos - start
                    val stopIdx = patternStops[pos]
                    val outIdx = spCursor[stopIdx]++
                    stopPatterns[outIdx] = pIdx
                    stopPatternSeqs[outIdx] = seq
                }
            }

            // 5. Services
            val totalFeedDays = ServiceCalendarBitset.numDaysInclusive(feedStart, feedEnd)
            data class RawService(val id: String, val startDate: LocalDate, val bits: ByteArray)
            val rawServices = ArrayList<RawService>(256)
            source.forEachService { id, startStr, bits ->
                rawServices.add(RawService(id, LocalDate.parse(startStr), bits))
            }
            rawServices.sortBy { it.id }
            val serviceCount = rawServices.size
            val serviceIds = Array(serviceCount) { "" }
            val serviceStartEpochDay = LongArray(serviceCount)
            val serviceNumDays = IntArray(serviceCount)
            val serviceBits = Array(serviceCount) { ByteArray(0) }
            val serviceIdToIdx = HashMap<String, Int>(serviceCount * 2)
            rawServices.forEachIndexed { i, svc ->
                serviceIds[i] = svc.id
                serviceStartEpochDay[i] = svc.startDate.toEpochDay()
                serviceNumDays[i] = totalFeedDays
                serviceBits[i] = svc.bits
                serviceIdToIdx[svc.id] = i
            }

            // 6. Trips (ordered by patternIdx, sortOrder)
            data class RawTrip(val id: String, val patIdx: Int, val svcIdx: Int, val sortOrder: Int)
            val rawTrips = ArrayList<RawTrip>(10_000)
            source.forEachTrip { id, patId, svcId, sortOrder ->
                rawTrips.add(RawTrip(id, patternIdToIdx.getValue(patId), serviceIdToIdx.getValue(svcId), sortOrder))
            }
            rawTrips.sortWith(compareBy({ it.patIdx }, { it.sortOrder }, { it.id }))

            val tripCount = rawTrips.size
            val tripIds = Array(tripCount) { "" }
            val tripPatternIdx = IntArray(tripCount)
            val tripServiceIdx = IntArray(tripCount)
            val tripTimeOffsets = IntArray(tripCount)
            val tripIdToIdx = HashMap<String, Int>(tripCount * 2)
            val patternTripCounts = IntArray(patternCount)

            var totalStopTimes = 0
            rawTrips.forEachIndexed { i, t ->
                tripIds[i] = t.id
                tripPatternIdx[i] = t.patIdx
                tripServiceIdx[i] = t.svcIdx
                tripTimeOffsets[i] = totalStopTimes
                tripIdToIdx[t.id] = i
                patternTripCounts[t.patIdx]++
                totalStopTimes += (patternStopOffsets[t.patIdx + 1] - patternStopOffsets[t.patIdx])
            }
            val patternTripOffsets = IntArray(patternCount + 1)
            for (p in 0 until patternCount) {
                patternTripOffsets[p + 1] = patternTripOffsets[p] + patternTripCounts[p]
            }

            // 7. Flat stop_times arrays (zero per-row objects, cached trip_id lookup for sorted WITHOUT ROWID cursor)
            val arrSeconds = IntArray(totalStopTimes)
            val depSeconds = IntArray(totalStopTimes)
            var lastTripId: String? = null
            var lastTripTimeBase = 0
            source.forEachStopTime { tripId, seq, arrS, depS ->
                val base = if (tripId === lastTripId || tripId == lastTripId) {
                    lastTripTimeBase
                } else {
                    val tIdx = tripIdToIdx.getValue(tripId)
                    val b = tripTimeOffsets[tIdx]
                    lastTripId = tripId
                    lastTripTimeBase = b
                    b
                }
                val pos = base + seq
                arrSeconds[pos] = arrS
                depSeconds[pos] = depS
            }

            val patternMinDep = IntArray(patternCount) { Int.MAX_VALUE }
            val patternMaxArr = IntArray(patternCount) { Int.MIN_VALUE }
            for (p in 0 until patternCount) {
                val pStopCount = patternStopOffsets[p + 1] - patternStopOffsets[p]
                val tStart = patternTripOffsets[p]
                val tEnd = patternTripOffsets[p + 1]
                for (t in tStart until tEnd) {
                    val base = tripTimeOffsets[t]
                    val firstDep = depSeconds[base]
                    val lastArr = arrSeconds[base + pStopCount - 1]
                    if (firstDep < patternMinDep[p]) patternMinDep[p] = firstDep
                    if (lastArr > patternMaxArr[p]) patternMaxArr[p] = lastArr
                }
            }

            // 8. Footpaths CSR
            data class RawFootpath(val fromIdx: Int, val toIdx: Int, val meters: Int, val seconds: Int, val sameStation: Boolean)
            val rawFootpaths = ArrayList<RawFootpath>(12_000)
            val footpathDegree = IntArray(stopCount)
            source.forEachFootpath { fromId, toId, meters, seconds, sameStation ->
                val u = stopIdToIdx[fromId] ?: return@forEachFootpath
                val v = stopIdToIdx[toId] ?: return@forEachFootpath
                if (u == v) return@forEachFootpath
                rawFootpaths.add(RawFootpath(u, v, meters, seconds, sameStation))
                footpathDegree[u]++
            }
            val footpathOffsets = IntArray(stopCount + 1)
            for (s in 0 until stopCount) {
                footpathOffsets[s + 1] = footpathOffsets[s] + footpathDegree[s]
            }
            val footpathToStop = IntArray(rawFootpaths.size)
            val footpathMeters = IntArray(rawFootpaths.size)
            val footpathSeconds = IntArray(rawFootpaths.size)
            val footpathSameStation = BooleanArray(rawFootpaths.size)
            val fpCursor = footpathOffsets.copyOf(stopCount)
            for (fp in rawFootpaths) {
                val idx = fpCursor[fp.fromIdx]++
                footpathToStop[idx] = fp.toIdx
                footpathMeters[idx] = fp.meters
                footpathSeconds[idx] = fp.seconds
                footpathSameStation[idx] = fp.sameStation
            }

            return TimetableGraph(
                metadata = metadata,
                stationCount = stationCount,
                stationIds = stationIds,
                stationNames = stationNames,
                stationNamesFolded = stationNamesFolded,
                stationLats = stationLats,
                stationLons = stationLons,
                stationWeeklyDepartures = stationWeeklyDepartures,
                stationIdToIdx = stationIdToIdx,
                stationNameToIdx = stationNameToIdx,
                stationStopOffsets = stationStopOffsets,
                stationStops = stationStops,
                stopCount = stopCount,
                stopIds = stopIds,
                stopStationIdx = stopStationIdx,
                stopLats = stopLats,
                stopLons = stopLons,
                stopIdToIdx = stopIdToIdx,
                routeCount = routeCount,
                routeIds = routeIds,
                routeShortNames = routeShortNames,
                routeLongNames = routeLongNames,
                routeColors = routeColors,
                routeTextColors = routeTextColors,
                routeNetworks = routeNetworks,
                patternCount = patternCount,
                patternRouteIdx = patternRouteIdx,
                patternLastStationIdx = patternLastStationIdx,
                patternStopOffsets = patternStopOffsets,
                patternStops = patternStops,
                patternTripOffsets = patternTripOffsets,
                patternMinDep = patternMinDep,
                patternMaxArr = patternMaxArr,
                stopPatternOffsets = stopPatternOffsets,
                stopPatterns = stopPatterns,
                stopPatternSeqs = stopPatternSeqs,
                tripCount = tripCount,
                tripIds = tripIds,
                tripIdToIdx = tripIdToIdx,
                tripPatternIdx = tripPatternIdx,
                tripServiceIdx = tripServiceIdx,
                tripTimeOffsets = tripTimeOffsets,
                arrSeconds = arrSeconds,
                depSeconds = depSeconds,
                serviceCount = serviceCount,
                serviceIds = serviceIds,
                serviceStartEpochDay = serviceStartEpochDay,
                serviceNumDays = serviceNumDays,
                serviceBits = serviceBits,
                footpathOffsets = footpathOffsets,
                footpathToStop = footpathToStop,
                footpathMeters = footpathMeters,
                footpathSeconds = footpathSeconds,
                footpathSameStation = footpathSameStation,
            )
        }
    }
}
