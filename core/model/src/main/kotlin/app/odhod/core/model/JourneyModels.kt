package app.odhod.core.model

import java.time.Instant
import java.time.LocalDate

data class StationInfo(
    val id: Int,
    val name: String,
    val nameFolded: String,
    val lat: Double,
    val lon: Double,
    val weeklyDepartures: Int,
)

data class StopInfo(
    val id: String,
    val idx: Int,
    val stationId: Int,
    val stationName: String,
    val lat: Double,
    val lon: Double,
)

data class RouteInfo(
    val id: String,
    val shortName: String,
    val longName: String,
    val color: String?,
    val textColor: String?,
    val network: String?,
)

data class IntermediateStop(
    val stopId: String,
    val stationId: Int,
    val stationName: String,
    val arrival: Instant,
    val departure: Instant,
)

sealed interface JourneyLeg {
    val departure: Instant
    val arrival: Instant

    data class Ride(
        val route: RouteInfo,
        val tripId: String,
        val serviceDate: LocalDate,
        val lastStationName: String,
        val fromStopId: String,
        val fromStationId: Int,
        val fromStationName: String,
        val toStopId: String,
        val toStationId: Int,
        val toStationName: String,
        override val departure: Instant,
        override val arrival: Instant,
        val intermediateStops: List<IntermediateStop>,
    ) : JourneyLeg

    data class Walk(
        val fromStopId: String?,
        val fromLabel: String,
        val toStopId: String,
        val toStationId: Int,
        val toStationName: String,
        val meters: Int,
        val seconds: Int,
        val sameStation: Boolean,
        override val departure: Instant,
        override val arrival: Instant,
    ) : JourneyLeg
}

data class Journey(
    val legs: List<JourneyLeg>,
) {
    val departure: Instant get() = legs.first().departure
    val arrival: Instant get() = legs.last().arrival
    val rideCount: Int get() = legs.count { it is JourneyLeg.Ride }
    val transfers: Int get() = (rideCount - 1).coerceAtLeast(0)
    val totalWalkMeters: Int get() = legs.filterIsInstance<JourneyLeg.Walk>().sumOf { it.meters }
    val hasWalk: Boolean get() = legs.any { it is JourneyLeg.Walk && it.meters > 0 }
}

data class RoutingOptions(
    val windowMinutes: Int = 180,
    val maxTransfers: Int = 3,
    val minTransferMinutes: Int = 3,
    val maxWalkMeters: Int = 400,
) {
    init {
        require(windowMinutes > 0) { "windowMinutes must be > 0" }
        require(maxTransfers in 0..4) { "maxTransfers must be in 0..4" }
        require(minTransferMinutes in 1..10) { "minTransferMinutes must be in 1..10" }
        require(maxWalkMeters in 200..1000) { "maxWalkMeters must be in 200..1000" }
    }

    val minTransferSeconds: Int get() = minTransferMinutes * 60
}

data class StationDeparture(
    val route: RouteInfo,
    val tripId: String,
    val serviceDate: LocalDate,
    val stopId: String,
    val lastStationName: String,
    val departure: Instant,
)
