package app.odhod.core.routing.cli

import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import app.odhod.core.model.RoutingOptions
import app.odhod.core.routing.OriginSpec
import app.odhod.core.routing.RaptorEngine
import app.odhod.core.routing.TimetableGraph
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import kotlin.system.exitProcess

@Serializable
data class CliQueryEcho(
    val from: String,
    val to: String,
    val date: String,
    val time: String,
    val window: Int,
    val maxTransfers: Int,
    val minTransfer: Int,
    val maxWalk: Int,
)

@Serializable
data class CliLegJson(
    val type: String,
    val routeShortName: String? = null,
    val routeId: String? = null,
    val tripId: String? = null,
    val serviceDate: String? = null,
    val direction: String? = null,
    val fromStopId: String? = null,
    val fromStation: String,
    val toStopId: String,
    val toStation: String,
    val departure: String,
    val arrival: String,
    val meters: Int? = null,
    val seconds: Int? = null,
    val sameStation: Boolean? = null,
    val intermediateStopCount: Int? = null,
)

@Serializable
data class CliJourneyJson(
    val departure: String,
    val arrival: String,
    val durationSeconds: Long,
    val transfers: Int,
    val totalWalkMeters: Int,
    val legs: List<CliLegJson>,
)

@Serializable
data class CliResultJson(
    val query: CliQueryEcho,
    val journeys: List<CliJourneyJson>,
    val error: String? = null,
)

private data class CliArgs(
    val dbPath: Path,
    val batchFile: Path? = null,
    val from: String? = null,
    val to: String? = null,
    val date: String? = null,
    val time: String? = null,
    val window: Int = 180,
    val maxTransfers: Int = 3,
    val minTransfer: Int = 3,
    val maxWalk: Int = 400,
    val jsonOutput: Boolean = false,
)

fun main(args: Array<String>) {
    try {
        val parsed = parseCliArgs(args)
        val graph = JdbcTimetableSource.loadGraph(parsed.dbPath)
        val engine = RaptorEngine(graph)
        val compactJson = Json { encodeDefaults = false }
        val prettyJson = Json { prettyPrint = true; encodeDefaults = false }

        val out = BufferedWriter(OutputStreamWriter(System.out, StandardCharsets.UTF_8))
        if (parsed.batchFile != null) {
            runBatch(graph, engine, parsed, compactJson, out)
        } else {
            val from = requireNotNull(parsed.from) { "Missing --from" }
            val to = requireNotNull(parsed.to) { "Missing --to" }
            val date = requireNotNull(parsed.date) { "Missing --date" }
            val time = requireNotNull(parsed.time) { "Missing --time" }
            val echo = CliQueryEcho(
                from = from,
                to = to,
                date = date,
                time = time,
                window = parsed.window,
                maxTransfers = parsed.maxTransfers,
                minTransfer = parsed.minTransfer,
                maxWalk = parsed.maxWalk,
            )
            val result = executeSingle(graph, engine, echo)
            if (parsed.jsonOutput) {
                out.write(prettyJson.encodeToString(result))
                out.newLine()
            } else {
                writeHumanReadable(result, out)
            }
        }
        out.flush()
    } catch (e: Throwable) {
        System.err.println("[routing-cli] ERROR: ${e.message}")
        exitProcess(1)
    }
}

private fun runBatch(
    graph: TimetableGraph,
    engine: RaptorEngine,
    defaults: CliArgs,
    json: Json,
    out: BufferedWriter,
) {
    val lines = Files.readAllLines(defaults.batchFile!!, StandardCharsets.UTF_8)
    for (rawLine in lines) {
        val line = rawLine.trim().removePrefix("\uFEFF")
        if (line.isEmpty() || line.startsWith("#")) continue
        val parts = line.split(';')
        if (parts.size < 4) {
            val errEcho = CliQueryEcho(
                from = parts.getOrElse(0) { "" },
                to = parts.getOrElse(1) { "" },
                date = parts.getOrElse(2) { "" },
                time = parts.getOrElse(3) { "" },
                window = defaults.window,
                maxTransfers = defaults.maxTransfers,
                minTransfer = defaults.minTransfer,
                maxWalk = defaults.maxWalk,
            )
            out.write(json.encodeToString(CliResultJson(errEcho, emptyList(), "Malformed batch line: '$line'")))
            out.newLine()
            continue
        }
        val echo = CliQueryEcho(
            from = parts[0].trim(),
            to = parts[1].trim(),
            date = parts[2].trim(),
            time = parts[3].trim(),
            window = parts.getOrNull(4)?.trim()?.takeIf { it.isNotEmpty() }?.toInt() ?: defaults.window,
            maxTransfers = parts.getOrNull(5)?.trim()?.takeIf { it.isNotEmpty() }?.toInt() ?: defaults.maxTransfers,
            minTransfer = parts.getOrNull(6)?.trim()?.takeIf { it.isNotEmpty() }?.toInt() ?: defaults.minTransfer,
            maxWalk = parts.getOrNull(7)?.trim()?.takeIf { it.isNotEmpty() }?.toInt() ?: defaults.maxWalk,
        )
        val result = executeSingle(graph, engine, echo)
        out.write(json.encodeToString(result))
        out.newLine()
    }
}

fun executeSingle(
    graph: TimetableGraph,
    engine: RaptorEngine,
    echo: CliQueryEcho,
): CliResultJson {
    val fromStation = graph.stationInfoByName(echo.from)
        ?: return CliResultJson(echo, emptyList(), "Unknown origin station: '${echo.from}'")
    val toStation = graph.stationInfoByName(echo.to)
        ?: return CliResultJson(echo, emptyList(), "Unknown destination station: '${echo.to}'")

    val date = LocalDate.parse(echo.date)
    val time = LocalTime.parse(echo.time)
    val options = RoutingOptions(
        windowMinutes = echo.window,
        maxTransfers = echo.maxTransfers,
        minTransferMinutes = echo.minTransfer,
        maxWalkMeters = echo.maxWalk,
    )
    val journeys = engine.search(
        origin = OriginSpec.Station(fromStation.id),
        destinationStationId = toStation.id,
        date = date,
        earliestDeparture = time,
        options = options,
    )
    return CliResultJson(
        query = echo,
        journeys = journeys.map { it.toJson() },
    )
}

private fun Journey.toJson(): CliJourneyJson = CliJourneyJson(
    departure = LjubljanaTime.formatIsoOffset(departure),
    arrival = LjubljanaTime.formatIsoOffset(arrival),
    durationSeconds = Duration.between(departure, arrival).seconds,
    transfers = transfers,
    totalWalkMeters = totalWalkMeters,
    legs = legs.map { leg ->
        when (leg) {
            is JourneyLeg.Ride -> CliLegJson(
                type = "ride",
                routeShortName = leg.route.shortName,
                routeId = leg.route.id,
                tripId = leg.tripId,
                serviceDate = leg.serviceDate.toString(),
                direction = leg.lastStationName,
                fromStopId = leg.fromStopId,
                fromStation = leg.fromStationName,
                toStopId = leg.toStopId,
                toStation = leg.toStationName,
                departure = LjubljanaTime.formatIsoOffset(leg.departure),
                arrival = LjubljanaTime.formatIsoOffset(leg.arrival),
                intermediateStopCount = leg.intermediateStops.size,
            )
            is JourneyLeg.Walk -> CliLegJson(
                type = "walk",
                fromStopId = leg.fromStopId,
                fromStation = leg.fromLabel,
                toStopId = leg.toStopId,
                toStation = leg.toStationName,
                departure = LjubljanaTime.formatIsoOffset(leg.departure),
                arrival = LjubljanaTime.formatIsoOffset(leg.arrival),
                meters = leg.meters,
                seconds = leg.seconds,
                sameStation = leg.sameStation,
            )
        }
    },
)

private fun writeHumanReadable(result: CliResultJson, out: BufferedWriter) {
    if (result.error != null) {
        out.write("ERROR: ${result.error}")
        out.newLine()
        return
    }
    val q = result.query
    out.write("${q.from} -> ${q.to} on ${q.date} from ${q.time} (+${q.window}m): ${result.journeys.size} Pareto journeys")
    out.newLine()
    result.journeys.forEachIndexed { idx, j ->
        val durMin = j.durationSeconds / 60
        out.write("  #${idx + 1}: ${j.departure} -> ${j.arrival} (${durMin} min, ${j.transfers} transfers, walk ${j.totalWalkMeters}m)")
        out.newLine()
        for (leg in j.legs) {
            if (leg.type == "ride") {
                out.write("      RIDE ${leg.routeShortName} [trip=${leg.tripId}, svc=${leg.serviceDate}, -> ${leg.direction}] ${leg.fromStation}(${leg.fromStopId}) ${leg.departure} -> ${leg.toStation}(${leg.toStopId}) ${leg.arrival}")
            } else {
                out.write("      WALK ${leg.meters}m (${leg.seconds}s, sameStation=${leg.sameStation}) ${leg.fromStation}(${leg.fromStopId}) ${leg.departure} -> ${leg.toStation}(${leg.toStopId}) ${leg.arrival}")
            }
            out.newLine()
        }
    }
}

private fun parseCliArgs(args: Array<String>): CliArgs {
    var dbPath: Path? = null
    var batchFile: Path? = null
    var from: String? = null
    var to: String? = null
    var date: String? = null
    var time: String? = null
    var window = 180
    var maxTransfers = 3
    var minTransfer = 3
    var maxWalk = 400
    var jsonOutput = false

    var i = 0
    fun nextVal(flag: String): String {
        if (i + 1 >= args.size) throw IllegalArgumentException("Missing value for $flag")
        return args[++i]
    }
    while (i < args.size) {
        when (val a = args[i]) {
            "--db" -> dbPath = Path.of(nextVal(a))
            "--batch" -> batchFile = Path.of(nextVal(a))
            "--from" -> from = nextVal(a)
            "--to" -> to = nextVal(a)
            "--date" -> date = nextVal(a)
            "--time" -> time = nextVal(a)
            "--window" -> window = nextVal(a).toInt()
            "--max-transfers" -> maxTransfers = nextVal(a).toInt()
            "--min-transfer" -> minTransfer = nextVal(a).toInt()
            "--max-walk" -> maxWalk = nextVal(a).toInt()
            "--json" -> jsonOutput = true
            else -> throw IllegalArgumentException("Unknown argument: $a")
        }
        i++
    }
    return CliArgs(
        dbPath = requireNotNull(dbPath) { "Missing required --db <path>" },
        batchFile = batchFile,
        from = from,
        to = to,
        date = date,
        time = time,
        window = window,
        maxTransfers = maxTransfers,
        minTransfer = minTransfer,
        maxWalk = maxWalk,
        jsonOutput = jsonOutput,
    )
}
