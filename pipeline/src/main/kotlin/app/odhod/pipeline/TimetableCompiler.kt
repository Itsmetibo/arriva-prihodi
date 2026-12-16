package app.odhod.pipeline

import app.odhod.core.model.GeoDistance
import app.odhod.core.model.LjubljanaTime
import app.odhod.core.model.ServiceCalendarBitset
import app.odhod.core.model.StationNameFolding
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.floor

internal data class CompiledStation(
    val id: Int,
    val name: String,
    val nameFolded: String,
    val lat: Double,
    val lon: Double,
    val weeklyDepartures: Int,
)

internal data class CompiledStop(
    val id: String,
    val idx: Int,
    val stationId: Int,
    val lat: Double,
    val lon: Double,
)

internal data class CompiledRoute(
    val id: String,
    val idx: Int,
    val shortName: String,
    val longName: String,
    val color: String?,
    val textColor: String?,
    val network: String?,
)

internal data class CompiledPattern(
    val id: Int,
    val routeId: String,
    val lastStationId: Int,
    val stopIds: List<String>,
)

internal data class CompiledStopTime(
    val seq: Int,
    val arrS: Int,
    val depS: Int,
)

internal data class CompiledTrip(
    val id: String,
    val patternId: Int,
    val serviceId: String,
    val sortOrder: Int,
    val stopTimes: List<CompiledStopTime>,
)

internal data class CompiledService(
    val id: String,
    val startDate: LocalDate,
    val bits: ByteArray,
)

internal data class CompiledFootpath(
    val fromStop: String,
    val toStop: String,
    val meters: Int,
    val seconds: Int,
    val sameStation: Boolean,
)

internal data class CompiledTimetable(
    val agencyName: String,
    val feedVersion: String,
    val feedStart: LocalDate,
    val feedEnd: LocalDate,
    val stations: List<CompiledStation>,
    val stops: List<CompiledStop>,
    val routes: List<CompiledRoute>,
    val patterns: List<CompiledPattern>,
    val trips: List<CompiledTrip>,
    val services: List<CompiledService>,
    val footpaths: List<CompiledFootpath>,
    val basePatternCount: Int,
    val patternSplits: Int,
    val stopTimeCount: Int,
    val afterMidnightStopTimeCount: Int,
    val sameStationFootpathCount: Int,
    val omittedFarSameStationPairs: Int,
    val maxStationSpreadMeters: Int,
)

/**
 * Filters a DUJPP GTFS source strictly to Arriva agencies and compiles stations,
 * service-day bitsets, FIFO-split patterns, and walking footpaths.
 */
object TimetableCompiler {
    private val GTFS_DATE: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE

    private data class RawAgency(val id: String, val name: String)
    private data class RawRoute(
        val id: String,
        val agencyId: String,
        val shortName: String,
        val longName: String,
        val color: String?,
        val textColor: String?,
    )
    private data class RawTrip(val id: String, val routeId: String, val serviceId: String)
    private data class RawStopTime(
        val stopSequence: Int,
        val stopId: String,
        val arrS: Int,
        val depS: Int,
    )
    private data class RawStop(val id: String, val name: String, val lat: Double, val lon: Double)
    private data class RawCalendar(
        val weekdays: BooleanArray, // Monday=0 .. Sunday=6
        val startDate: LocalDate,
        val endDate: LocalDate,
    ) {
        fun isWeekdayActive(dayOfWeek: DayOfWeek): Boolean = weekdays[dayOfWeek.value - 1]
    }
    private data class FeedInfo(
        val feedVersion: String,
        val feedStart: LocalDate,
        val feedEnd: LocalDate,
    )

    internal fun compile(source: GtfsSource, today: LocalDate): CompiledTimetable {
        // 1. Read feed_info.txt
        val feedInfo = readFeedInfo(source)

        // 2. Filter agencies strictly by agency_name starting with "Arriva" (fail loud!)
        val allAgencies = ArrayList<RawAgency>()
        source.openRequired("agency.txt").use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                allAgencies.add(
                    RawAgency(
                        id = row.field(h, "agency_id").trim(),
                        name = row.field(h, "agency_name").trim(),
                    )
                )
            }
        }
        val matchingAgencies = allAgencies.filter { it.name.startsWith("Arriva") }
        if (matchingAgencies.isEmpty()) {
            throw PipelineGateException(
                "No agency with agency_name starting with 'Arriva' found in agency.txt " +
                    "(agencies present: ${allAgencies.map { "${it.id}:${it.name}" }})"
            )
        }
        val matchingAgencyIds = matchingAgencies.map { it.id }.toHashSet()
        val combinedAgencyName = matchingAgencies.map { it.name }.distinct().sorted().joinToString("; ")

        // 3. Read networks.txt and route_networks.txt (optional)
        val networkNames = HashMap<String, String>()
        source.openOptional("networks.txt")?.use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                val id = row.field(h, "network_id").trim()
                val name = row.field(h, "network_name").trim()
                if (id.isNotEmpty() && name.isNotEmpty()) networkNames[id] = name
            }
        }
        val routeNetworks = HashMap<String, MutableSet<String>>()
        source.openOptional("route_networks.txt")?.use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                val netId = row.field(h, "network_id").trim()
                val routeId = row.field(h, "route_id").trim()
                val netName = networkNames[netId] ?: netId
                if (routeId.isNotEmpty() && netName.isNotEmpty()) {
                    routeNetworks.getOrPut(routeId) { LinkedHashSet() }.add(netName)
                }
            }
        }

        // 4. Filter routes.txt to matching Arriva agencies
        val rawRoutes = ArrayList<RawRoute>()
        source.openRequired("routes.txt").use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                val agencyId = row.field(h, "agency_id").trim()
                if (agencyId in matchingAgencyIds) {
                    rawRoutes.add(
                        RawRoute(
                            id = row.field(h, "route_id").trim(),
                            agencyId = agencyId,
                            shortName = row.field(h, "route_short_name").trim(),
                            longName = row.field(h, "route_long_name").trim(),
                            color = row.optionalField(h, "route_color")?.trim(),
                            textColor = row.optionalField(h, "route_text_color")?.trim(),
                        )
                    )
                }
            }
        }
        rawRoutes.sortBy { it.id }
        val routeIds = rawRoutes.mapTo(HashSet(rawRoutes.size * 2)) { it.id }

        // 5. Filter trips.txt to Arriva routes
        val rawTrips = HashMap<String, RawTrip>()
        source.openRequired("trips.txt").use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                val routeId = row.field(h, "route_id").trim()
                if (routeId in routeIds) {
                    val tripId = row.field(h, "trip_id").trim()
                    val serviceId = row.field(h, "service_id").trim()
                    rawTrips[tripId] = RawTrip(tripId, routeId, serviceId)
                }
            }
        }

        // 6. Stream stop_times.txt and retain only Arriva trips (parsing times as Int seconds)
        val stopTimesByTrip = HashMap<String, ArrayList<RawStopTime>>(rawTrips.size * 2)
        val usedStopIds = HashSet<String>(4096)
        var afterMidnightCount = 0
        var totalStopTimes = 0

        source.openRequired("stop_times.txt").use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                val tripId = row.field(h, "trip_id").trim()
                if (tripId in rawTrips) {
                    val arrS = LjubljanaTime.parseGtfsTimeSeconds(row.field(h, "arrival_time"))
                    val depS = LjubljanaTime.parseGtfsTimeSeconds(row.field(h, "departure_time"))
                    val seq = row.field(h, "stop_sequence").trim().toInt()
                    val stopId = row.field(h, "stop_id").trim()
                    if (arrS >= 86_400 || depS >= 86_400) afterMidnightCount++
                    totalStopTimes++
                    usedStopIds.add(stopId)
                    stopTimesByTrip.getOrPut(tripId) { ArrayList(24) }.add(
                        RawStopTime(stopSequence = seq, stopId = stopId, arrS = arrS, depS = depS)
                    )
                }
            }
        }

        // Verify every retained trip has at least 2 stops and sort by stop_sequence
        val validTrips = ArrayList<Pair<RawTrip, List<RawStopTime>>>(rawTrips.size)
        for (trip in rawTrips.values.sortedBy { it.id }) {
            val stList = stopTimesByTrip[trip.id]
            if (stList == null || stList.size < 2) {
                throw PipelineGateException("Arriva trip '${trip.id}' has fewer than 2 stop_times (${stList?.size ?: 0})")
            }
            stList.sortBy { it.stopSequence }
            validTrips.add(trip to stList)
        }

        // 7. Filter stops.txt to stops referenced by Arriva stop_times
        val rawStopsById = HashMap<String, RawStop>(usedStopIds.size * 2)
        source.openRequired("stops.txt").use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                val stopId = row.field(h, "stop_id").trim()
                if (stopId in usedStopIds) {
                    rawStopsById[stopId] = RawStop(
                        id = stopId,
                        name = row.field(h, "stop_name").trim(),
                        lat = row.field(h, "stop_lat").trim().toDouble(),
                        lon = row.field(h, "stop_lon").trim().toDouble(),
                    )
                }
            }
        }
        val missingStops = usedStopIds - rawStopsById.keys
        if (missingStops.isNotEmpty()) {
            throw PipelineGateException("Missing ${missingStops.size} stop_ids referenced by Arriva stop_times: ${missingStops.take(10)}")
        }

        // 8. Filter and expand calendars + calendar_dates for used service_ids
        val usedServiceIds = validTrips.mapTo(HashSet()) { it.first.serviceId }
        val rawCalendars = HashMap<String, RawCalendar>()
        source.openOptional("calendar.txt")?.use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                val serviceId = row.field(h, "service_id").trim()
                if (serviceId in usedServiceIds) {
                    val weekdays = booleanArrayOf(
                        row.field(h, "monday").trim() == "1",
                        row.field(h, "tuesday").trim() == "1",
                        row.field(h, "wednesday").trim() == "1",
                        row.field(h, "thursday").trim() == "1",
                        row.field(h, "friday").trim() == "1",
                        row.field(h, "saturday").trim() == "1",
                        row.field(h, "sunday").trim() == "1",
                    )
                    rawCalendars[serviceId] = RawCalendar(
                        weekdays = weekdays,
                        startDate = LocalDate.parse(row.field(h, "start_date").trim(), GTFS_DATE),
                        endDate = LocalDate.parse(row.field(h, "end_date").trim(), GTFS_DATE),
                    )
                }
            }
        }
        val addedDatesByService = HashMap<String, MutableSet<LocalDate>>()
        val removedDatesByService = HashMap<String, MutableSet<LocalDate>>()
        source.openOptional("calendar_dates.txt")?.use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                val serviceId = row.field(h, "service_id").trim()
                if (serviceId in usedServiceIds) {
                    val date = LocalDate.parse(row.field(h, "date").trim(), GTFS_DATE)
                    when (val exType = row.field(h, "exception_type").trim().toInt()) {
                        1 -> addedDatesByService.getOrPut(serviceId) { HashSet() }.add(date)
                        2 -> removedDatesByService.getOrPut(serviceId) { HashSet() }.add(date)
                        else -> throw PipelineGateException("Unknown calendar_dates exception_type=$exType for $serviceId on $date")
                    }
                }
            }
        }

        fun isServiceActive(serviceId: String, date: LocalDate): Boolean {
            if (addedDatesByService[serviceId]?.contains(date) == true) return true
            if (removedDatesByService[serviceId]?.contains(date) == true) return false
            val cal = rawCalendars[serviceId] ?: return false
            if (date.isBefore(cal.startDate) || date.isAfter(cal.endDate)) return false
            return cal.isWeekdayActive(date.dayOfWeek)
        }

        val compiledServices = usedServiceIds.sorted().map { serviceId ->
            CompiledService(
                id = serviceId,
                startDate = feedInfo.feedStart,
                bits = ServiceCalendarBitset.build(feedInfo.feedStart, feedInfo.feedEnd) { date ->
                    isServiceActive(serviceId, date)
                },
            )
        }

        // Precompute active days in the next 7 days per service for station weekly_departures ranking
        val activeDaysNext7 = HashMap<String, Int>(usedServiceIds.size * 2)
        for (serviceId in usedServiceIds) {
            var count = 0
            for (d in 0L until 7L) {
                if (isServiceActive(serviceId, today.plusDays(d))) count++
            }
            activeDaysNext7[serviceId] = count
        }

        // 9. Group stops by exact stop_name into Stations
        val stopsByName = rawStopsById.values.groupBy { it.name }
        val sortedStationNames = stopsByName.keys.sorted()
        val stationNameToId = HashMap<String, Int>(sortedStationNames.size * 2)
        sortedStationNames.forEachIndexed { idx, name -> stationNameToId[name] = idx + 1 }

        val stopToStationId = HashMap<String, Int>(rawStopsById.size * 2)
        for (stop in rawStopsById.values) {
            stopToStationId[stop.id] = stationNameToId.getValue(stop.name)
        }

        // Compute weekly_departures per station (counting boarding departures: seq 0 until size-1)
        val weeklyDeparturesByStation = IntArray(sortedStationNames.size + 1)
        for ((trip, stList) in validTrips) {
            val daysActive = activeDaysNext7[trip.serviceId] ?: 0
            if (daysActive == 0) continue
            for (i in 0 until stList.size - 1) {
                val stId = stopToStationId.getValue(stList[i].stopId)
                weeklyDeparturesByStation[stId] += daysActive
            }
        }

        val compiledStations = ArrayList<CompiledStation>(sortedStationNames.size)
        var maxStationSpreadMeters = 0
        for ((idx, name) in sortedStationNames.withIndex()) {
            val stationId = idx + 1
            val group = stopsByName.getValue(name)
            val avgLat = group.sumOf { it.lat } / group.size
            val avgLon = group.sumOf { it.lon } / group.size

            // Measure max pairwise spread inside this station (Phase 1 S3)
            for (i in group.indices) {
                for (j in i + 1 until group.size) {
                    val m = GeoDistance.walkingMeters(group[i].lat, group[i].lon, group[j].lat, group[j].lon)
                    if (m > maxStationSpreadMeters) maxStationSpreadMeters = m
                }
            }

            compiledStations.add(
                CompiledStation(
                    id = stationId,
                    name = name,
                    nameFolded = StationNameFolding.fold(name),
                    lat = avgLat,
                    lon = avgLon,
                    weeklyDepartures = weeklyDeparturesByStation[stationId],
                )
            )
        }

        val compiledStops = rawStopsById.values.sortedBy { it.id }.mapIndexed { idx, s ->
            CompiledStop(
                id = s.id,
                idx = idx,
                stationId = stopToStationId.getValue(s.id),
                lat = s.lat,
                lon = s.lon,
            )
        }

        val compiledRoutes = rawRoutes.mapIndexed { idx, r ->
            val net = routeNetworks[r.id]?.sorted()?.joinToString(", ")
            CompiledRoute(
                id = r.id,
                idx = idx,
                shortName = r.shortName,
                longName = r.longName,
                color = r.color,
                textColor = r.textColor,
                network = net,
            )
        }

        // 10. Group trips into patterns by (route_id, stop_id sequence) and FIFO-split overtaking trips
        data class BasePatternKey(val routeId: String, val stopIds: List<String>)
        val tripsByBasePattern = LinkedHashMap<BasePatternKey, ArrayList<Pair<RawTrip, List<RawStopTime>>>>()
        for (pair in validTrips) {
            val key = BasePatternKey(pair.first.routeId, pair.second.map { it.stopId })
            tripsByBasePattern.getOrPut(key) { ArrayList() }.add(pair)
        }

        val sortedBaseKeys = tripsByBasePattern.keys.sortedWith(
            compareBy<BasePatternKey>({ it.routeId }, { it.stopIds.size }, { it.stopIds.joinToString("\u0000") })
        )

        val compiledPatterns = ArrayList<CompiledPattern>(sortedBaseKeys.size)
        val compiledTrips = ArrayList<CompiledTrip>(validTrips.size)
        var nextPatternId = 1

        for (key in sortedBaseKeys) {
            val groupTrips = tripsByBasePattern.getValue(key)
            // Sort by departure at first stop, then arrival at last stop, then trip_id
            groupTrips.sortWith(
                compareBy<Pair<RawTrip, List<RawStopTime>>>(
                    { it.second.first().depS },
                    { it.second.last().arrS },
                    { it.first.id },
                )
            )

            // Greedy FIFO bucketing: every trip in a bucket must satisfy
            // prev.arrS[seq] <= curr.arrS[seq] AND prev.depS[seq] <= curr.depS[seq] for ALL seq.
            val buckets = ArrayList<ArrayList<Pair<RawTrip, List<RawStopTime>>>>()
            for (candidate in groupTrips) {
                var placed = false
                for (bucket in buckets) {
                    val prev = bucket.last().second
                    val curr = candidate.second
                    if (isFifoNonOvertaking(prev, curr)) {
                        bucket.add(candidate)
                        placed = true
                        break
                    }
                }
                if (!placed) {
                    buckets.add(arrayListOf(candidate))
                }
            }

            val lastStationId = stopToStationId.getValue(key.stopIds.last())
            for (bucket in buckets) {
                val patternId = nextPatternId++
                compiledPatterns.add(
                    CompiledPattern(
                        id = patternId,
                        routeId = key.routeId,
                        lastStationId = lastStationId,
                        stopIds = key.stopIds,
                    )
                )
                // Self-verify FIFO invariant on the bucket
                for (i in 1 until bucket.size) {
                    if (!isFifoNonOvertaking(bucket[i - 1].second, bucket[i].second)) {
                        throw IllegalStateException("FIFO invariant violated inside pattern $patternId")
                    }
                }
                bucket.forEachIndexed { sortOrder, (trip, stList) ->
                    compiledTrips.add(
                        CompiledTrip(
                            id = trip.id,
                            patternId = patternId,
                            serviceId = trip.serviceId,
                            sortOrder = sortOrder,
                            stopTimes = stList.mapIndexed { seq, st ->
                                CompiledStopTime(seq = seq, arrS = st.arrS, depS = st.depS)
                            },
                        )
                    )
                }
            }
        }

        val basePatternCount = sortedBaseKeys.size
        val patternSplits = compiledPatterns.size - basePatternCount

        // 11. Build footpaths (spatial grid for <= 1,000 m cross-station + explicit same-station with 1,500 m guard)
        val footpathResult = buildFootpaths(compiledStops, compiledStations)

        return CompiledTimetable(
            agencyName = combinedAgencyName,
            feedVersion = feedInfo.feedVersion,
            feedStart = feedInfo.feedStart,
            feedEnd = feedInfo.feedEnd,
            stations = compiledStations,
            stops = compiledStops,
            routes = compiledRoutes,
            patterns = compiledPatterns,
            trips = compiledTrips,
            services = compiledServices,
            footpaths = footpathResult.footpaths,
            basePatternCount = basePatternCount,
            patternSplits = patternSplits,
            stopTimeCount = totalStopTimes,
            afterMidnightStopTimeCount = afterMidnightCount,
            sameStationFootpathCount = footpathResult.sameStationCount,
            omittedFarSameStationPairs = footpathResult.omittedFarSameStationPairs,
            maxStationSpreadMeters = maxStationSpreadMeters,
        )
    }

    private fun isFifoNonOvertaking(prev: List<RawStopTime>, curr: List<RawStopTime>): Boolean {
        for (i in prev.indices) {
            if (prev[i].arrS > curr[i].arrS || prev[i].depS > curr[i].depS) {
                return false
            }
        }
        return true
    }

    private data class FootpathBuildResult(
        val footpaths: List<CompiledFootpath>,
        val sameStationCount: Int,
        val omittedFarSameStationPairs: Int,
    )

    private fun buildFootpaths(
        stops: List<CompiledStop>,
        stations: List<CompiledStation>,
    ): FootpathBuildResult {
        val stationNameById = stations.associate { it.id to it.name }
        val result = ArrayList<CompiledFootpath>(stops.size * 4)

        // Spatial grid: ~1,111 m lat x ~1,150 m lon at 46 deg N -> guarantees every pair
        // with walking distance <= 1,000 m (haversine <= 769 m) lies in a 3x3 cell neighborhood.
        val cellLat = 0.01
        val cellLon = 0.015
        val grid = HashMap<Long, ArrayList<CompiledStop>>(stops.size)
        fun cellKey(latCell: Int, lonCell: Int): Long =
            (latCell.toLong() shl 32) or (lonCell.toLong() and 0xFFFF_FFFFL)

        for (s in stops) {
            val lc = floor(s.lat / cellLat).toInt()
            val nc = floor(s.lon / cellLon).toInt()
            grid.getOrPut(cellKey(lc, nc)) { ArrayList(4) }.add(s)
        }

        // Cross-station footpaths (same_station = false, meters <= 1000)
        for (u in stops) {
            val lc = floor(u.lat / cellLat).toInt()
            val nc = floor(u.lon / cellLon).toInt()
            for (dl in -1..1) {
                for (dn in -1..1) {
                    val bucket = grid[cellKey(lc + dl, nc + dn)] ?: continue
                    for (v in bucket) {
                        if (u.id == v.id || u.stationId == v.stationId) continue
                        val meters = GeoDistance.walkingMeters(u.lat, u.lon, v.lat, v.lon)
                        if (meters <= GeoDistance.MAX_CROSS_STATION_FOOTPATH_METERS) {
                            result.add(
                                CompiledFootpath(
                                    fromStop = u.id,
                                    toStop = v.id,
                                    meters = meters,
                                    seconds = GeoDistance.walkingSeconds(meters),
                                    sameStation = false,
                                )
                            )
                        }
                    }
                }
            }
        }

        // Same-station footpaths (same_station = true, both directions, guarded at <= 1,500 m per Phase 1 S3)
        var sameStationCount = 0
        var omittedFarPairs = 0
        val stopsByStation = stops.groupBy { it.stationId }
        for ((stationId, group) in stopsByStation) {
            if (group.size < 2) continue
            for (i in group.indices) {
                for (j in i + 1 until group.size) {
                    val u = group[i]
                    val v = group[j]
                    val meters = GeoDistance.walkingMeters(u.lat, u.lon, v.lat, v.lon)
                    if (meters > GeoDistance.MAX_SAME_STATION_FOOTPATH_METERS) {
                        omittedFarPairs++
                        System.err.println(
                            "[pipeline] WARNING: omitting far-apart same-station footpath (> ${GeoDistance.MAX_SAME_STATION_FOOTPATH_METERS}m): " +
                                "station='${stationNameById[stationId]}' stops=${u.id}<->${v.id} walkingMeters=$meters"
                        )
                        continue
                    }
                    val seconds = GeoDistance.walkingSeconds(meters)
                    result.add(CompiledFootpath(u.id, v.id, meters, seconds, sameStation = true))
                    result.add(CompiledFootpath(v.id, u.id, meters, seconds, sameStation = true))
                    sameStationCount += 2
                }
            }
        }

        result.sortWith(compareBy({ it.fromStop }, { it.toStop }))
        return FootpathBuildResult(
            footpaths = result,
            sameStationCount = sameStationCount,
            omittedFarSameStationPairs = omittedFarPairs,
        )
    }

    private fun readFeedInfo(source: GtfsSource): FeedInfo {
        var found: FeedInfo? = null
        source.openRequired("feed_info.txt").use { stream ->
            CsvReader.forEachRow(stream) { h, row ->
                if (found == null) {
                    val version = row.field(h, "feed_version").trim()
                    val start = LocalDate.parse(row.field(h, "feed_start_date").trim(), GTFS_DATE)
                    val end = LocalDate.parse(row.field(h, "feed_end_date").trim(), GTFS_DATE)
                    found = FeedInfo(version, start, end)
                }
            }
        }
        return found ?: throw PipelineGateException("feed_info.txt contained no rows")
    }
}
