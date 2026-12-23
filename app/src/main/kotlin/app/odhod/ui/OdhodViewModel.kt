package app.odhod.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.odhod.BuildConfig
import app.odhod.core.model.GeoDistance
import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import app.odhod.core.model.StationDeparture
import app.odhod.core.model.StationInfo
import app.odhod.core.routing.OriginSpec
import app.odhod.data.settings.AppSettings
import app.odhod.data.settings.AppStyle
import app.odhod.data.settings.SettingsRepository
import app.odhod.data.settings.ThemeMode
import app.odhod.data.timetable.TimetableLoadState
import app.odhod.data.timetable.TimetableRepository
import app.odhod.data.timetable.TimetableUpdateManager
import app.odhod.data.timetable.TimetableUpdateResult
import app.odhod.data.user.DepartureReminderDao
import app.odhod.data.user.DepartureReminderEntity
import app.odhod.data.user.FavouriteRouteDao
import app.odhod.data.user.FavouriteRouteEntity
import app.odhod.data.user.FavouriteStationDao
import app.odhod.data.user.FavouriteStationEntity
import app.odhod.data.user.RecentSearchDao
import app.odhod.data.user.RecentSearchEntity
import app.odhod.location.OdhodLocationProvider
import app.odhod.location.UserLocation
import app.odhod.reminders.ReminderScheduler
import app.odhod.reminders.ScheduleReminderResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import app.odhod.util.searchStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import javax.inject.Inject

enum class PickerTarget { FROM, TO }

data class FavouriteRouteWithNext(
    val entity: FavouriteRouteEntity,
    val nextDepartureTime: String?,
    val nextRouteShortName: String?,
)

data class NearbyStationItem(
    val station: StationInfo,
    val walkMeters: Int,
    val walkSeconds: Int,
    val nextDepartures: List<StationDeparture>,
)

data class NearbyUiState(
    val isLocating: Boolean = false,
    val location: UserLocation? = null,
    val locationUnavailable: Boolean = false,
    val stations: List<NearbyStationItem> = emptyList(),
)

data class SearchUiState(
    val fromStation: StationInfo? = null,
    val toStation: StationInfo? = null,
    val useMyLocationAsOrigin: Boolean = false,
    val myLocationCoords: UserLocation? = null,
    val isLocatingOrigin: Boolean = false,
    val originLocationError: Boolean = false,
    val selectedDate: LocalDate = LjubljanaTime.today(),
    val selectedTime: LocalTime = LjubljanaTime.toLjubljanaZonedDateTime(Instant.now()).toLocalTime().withSecond(0).withNano(0),
    val sameStationError: Boolean = false,
    /** True once the user picked a time by hand; the "Search from" default no longer overrides it. */
    val timeChosenByUser: Boolean = false,
)

data class ResultsUiState(
    val fromLabel: String = "",
    val toLabel: String = "",
    val fromStationId: Int? = null,
    val originLocation: UserLocation? = null,
    val toStationId: Int? = null,
    val windowStart: Instant = Instant.now(),
    val windowMinutes: Int = 180,
    val isLoading: Boolean = false,
    val journeys: List<Journey> = emptyList(),
    val isFavouriteRoute: Boolean = false,
)

sealed interface ManualUpdateUiState {
    data object Idle : ManualUpdateUiState
    data object Checking : ManualUpdateUiState
    data class Done(val result: TimetableUpdateResult) : ManualUpdateUiState
}

@HiltViewModel
class OdhodViewModel @Inject constructor(
    private val timetableRepository: TimetableRepository,
    private val timetableUpdateManager: TimetableUpdateManager,
    private val settingsRepository: SettingsRepository,
    private val favouriteRouteDao: FavouriteRouteDao,
    private val favouriteStationDao: FavouriteStationDao,
    private val recentSearchDao: RecentSearchDao,
    private val reminderDao: DepartureReminderDao,
    private val reminderScheduler: ReminderScheduler,
    private val locationProvider: OdhodLocationProvider,
) : ViewModel() {

    val timetableState: StateFlow<TimetableLoadState> = timetableRepository.state

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppSettings(),
    )

    val recentSearches: StateFlow<List<RecentSearchEntity>> = recentSearchDao.observeRecent().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val favouriteStations: StateFlow<List<FavouriteStationEntity>> = favouriteStationDao.observeAll().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val reminders: StateFlow<List<DepartureReminderEntity>> = reminderDao.observeAll().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    private val favouriteRoutingOptions = settings
        .map { it.toRoutingOptions(windowMinutes = 240) }
        .distinctUntilChanged()

    val favouriteRoutes: StateFlow<List<FavouriteRouteWithNext>> = combine(
        favouriteRouteDao.observeAll(),
        timetableState,
        favouriteRoutingOptions,
    ) { routes, ttState, opts ->
        val ready = ttState as? TimetableLoadState.Ready
        if (ready == null || routes.isEmpty()) {
            routes.map { FavouriteRouteWithNext(it, null, null) }
        } else {
            withContext(Dispatchers.Default) {
                val now = Instant.now()
                coroutineScope {
                    routes.map { fav ->
                        async {
                            val from = ready.graph.stationInfoByName(fav.fromStationName)
                            val to = ready.graph.stationInfoByName(fav.toStationName)
                            if (from == null || to == null) {
                                FavouriteRouteWithNext(fav, null, null)
                            } else {
                                val next = ready.engine.searchFromInstant(
                                    origin = OriginSpec.Station(from.id),
                                    destinationStationId = to.id,
                                    windowStart = now,
                                    options = opts,
                                ).firstOrNull()
                                val firstRide = next?.legs?.filterIsInstance<JourneyLeg.Ride>()?.firstOrNull()
                                FavouriteRouteWithNext(
                                    entity = fav,
                                    nextDepartureTime = next?.let { LjubljanaTime.formatTime24h(it.departure) },
                                    nextRouteShortName = firstRide?.route?.shortName,
                                )
                            }
                        }
                    }.awaitAll()
                }
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _pickerQuery = MutableStateFlow("")
    val pickerQuery: StateFlow<String> = _pickerQuery.asStateFlow()

    private val _pickerResults = MutableStateFlow<List<StationInfo>>(emptyList())
    val pickerResults: StateFlow<List<StationInfo>> = _pickerResults.asStateFlow()

    private val _resultsState = MutableStateFlow(ResultsUiState())
    val resultsState: StateFlow<ResultsUiState> = _resultsState.asStateFlow()

    private val _selectedJourney = MutableStateFlow<Journey?>(null)
    val selectedJourney: StateFlow<Journey?> = _selectedJourney.asStateFlow()

    private val _manualUpdateState = MutableStateFlow<ManualUpdateUiState>(ManualUpdateUiState.Idle)
    val manualUpdateState: StateFlow<ManualUpdateUiState> = _manualUpdateState.asStateFlow()

    private val _reminderFeedback = MutableStateFlow<ScheduleReminderResult?>(null)
    val reminderFeedback: StateFlow<ScheduleReminderResult?> = _reminderFeedback.asStateFlow()

    private val _nearbyState = MutableStateFlow(NearbyUiState())
    val nearbyState: StateFlow<NearbyUiState> = _nearbyState.asStateFlow()

    val isOnline: StateFlow<Boolean> = locationProvider.observeIsOnline().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = locationProvider.isOnline(),
    )

    fun hasLocationPermission(): Boolean = locationProvider.hasLocationPermission()

    fun retryTimetableLoad() {
        viewModelScope.launch {
            timetableRepository.initialize(timetableUpdateManager)
        }
    }

    fun openPicker() {
        _pickerQuery.value = ""
        computeAutocomplete("")
    }

    fun onPickerQueryChanged(query: String) {
        _pickerQuery.value = query
        computeAutocomplete(query)
    }

    private fun computeAutocomplete(query: String) {
        val ready = timetableState.value as? TimetableLoadState.Ready ?: return
        val favNames = favouriteStations.value.map { it.stationName }.toHashSet()
        val favIds = favNames.mapNotNull { ready.graph.stationInfoByName(it)?.id }.toHashSet()
        val recentIds = recentSearches.value.flatMap { listOf(it.fromStationName, it.toStationName) }
            .mapNotNull { ready.graph.stationInfoByName(it)?.id }

        val startNs = System.nanoTime()
        val matches = ready.graph.searchStations(
            query = query,
            favouriteStationIds = favIds,
            recentStationIds = recentIds,
            limit = 40,
        )
        if (BuildConfig.DEBUG) {
            val ms = (System.nanoTime() - startNs) / 1_000_000.0
            Log.d("OdhodPerf", "autocomplete_ms=%.2f query='%s' hits=%d".format(ms, query, matches.size))
        }
        _pickerResults.value = matches
    }

    fun selectStation(target: PickerTarget, station: StationInfo) {
        _searchState.update { state ->
            when (target) {
                PickerTarget.FROM -> state.copy(
                    fromStation = station,
                    useMyLocationAsOrigin = false,
                    myLocationCoords = null,
                    isLocatingOrigin = false,
                    originLocationError = false,
                    sameStationError = false,
                )
                PickerTarget.TO -> state.copy(
                    toStation = station,
                    sameStationError = false,
                )
            }
        }
    }

    fun selectMyLocationAsOrigin() {
        _searchState.update {
            it.copy(
                fromStation = null,
                useMyLocationAsOrigin = true,
                isLocatingOrigin = true,
                originLocationError = false,
                sameStationError = false,
            )
        }
        viewModelScope.launch {
            val loc = locationProvider.getCurrentLocation()
            if (loc != null) {
                _searchState.update {
                    it.copy(
                        myLocationCoords = loc,
                        isLocatingOrigin = false,
                        originLocationError = false,
                    )
                }
            } else {
                _searchState.update {
                    it.copy(
                        myLocationCoords = null,
                        isLocatingOrigin = false,
                        originLocationError = true,
                    )
                }
            }
        }
    }

    fun swapStations() {
        _searchState.update { state ->
            if (state.useMyLocationAsOrigin) return@update state
            state.copy(
                fromStation = state.toStation,
                toStation = state.fromStation,
                sameStationError = false,
            )
        }
    }

    fun selectDate(date: LocalDate) {
        _searchState.update { it.copy(selectedDate = date) }
    }

    fun selectTime(time: LocalTime) {
        _searchState.update { it.copy(selectedTime = time, timeChosenByUser = true) }
    }

    fun canRunSearch(): Boolean {
        val s = _searchState.value
        val to = s.toStation ?: return false
        if (s.useMyLocationAsOrigin) {
            return s.myLocationCoords != null
        }
        val from = s.fromStation ?: return false
        if (from.id == to.id) {
            _searchState.update { it.copy(sameStationError = true) }
            return false
        }
        return true
    }

    fun runCurrentSearch(myLocationLabel: String) {
        val s = _searchState.value
        val to = s.toStation ?: return
        val startInstant = ZonedDateTime.of(s.selectedDate, s.selectedTime, LjubljanaTime.ZONE).toInstant()
        if (s.useMyLocationAsOrigin) {
            val loc = s.myLocationCoords ?: return
            executeLocationSearch(loc, myLocationLabel, to, startInstant)
        } else {
            val from = s.fromStation ?: return
            if (from.id == to.id) {
                _searchState.update { it.copy(sameStationError = true) }
                return
            }
            executeStationSearch(from, to, startInstant, recordRecent = true)
        }
    }

    fun runNamedRouteSearch(fromName: String, toName: String) {
        val ready = timetableState.value as? TimetableLoadState.Ready ?: return
        val from = ready.graph.stationInfoByName(fromName) ?: return
        val to = ready.graph.stationInfoByName(toName) ?: return
        val now = searchStart(Instant.now(), settings.value.searchOffsetMinutes)
        val zdt = LjubljanaTime.toLjubljanaZonedDateTime(now)
        _searchState.update {
            it.copy(
                fromStation = from,
                toStation = to,
                useMyLocationAsOrigin = false,
                myLocationCoords = null,
                isLocatingOrigin = false,
                originLocationError = false,
                selectedDate = zdt.toLocalDate(),
                selectedTime = zdt.toLocalTime().withSecond(0).withNano(0),
                sameStationError = false,
            )
        }
        executeStationSearch(from, to, now, recordRecent = true)
    }

    fun shiftWindow(deltaMinutes: Long) {
        val cur = _resultsState.value
        val ready = timetableState.value as? TimetableLoadState.Ready ?: return
        val to = cur.toStationId?.let { ready.graph.stationInfoById(it) } ?: return
        val newStart = cur.windowStart.plusSeconds(deltaMinutes * 60L)
        val originLoc = cur.originLocation
        if (originLoc != null) {
            executeLocationSearch(originLoc, cur.fromLabel, to, newStart)
        } else {
            val from = cur.fromStationId?.let { ready.graph.stationInfoById(it) } ?: return
            executeStationSearch(from, to, newStart, recordRecent = false)
        }
    }

    fun tryTomorrow() {
        val cur = _resultsState.value
        val ready = timetableState.value as? TimetableLoadState.Ready ?: return
        val to = cur.toStationId?.let { ready.graph.stationInfoById(it) } ?: return
        val nextDate = LjubljanaTime.localDateOf(cur.windowStart).plusDays(1)
        val newStart = ZonedDateTime.of(nextDate, LocalTime.of(5, 0), LjubljanaTime.ZONE).toInstant()
        val originLoc = cur.originLocation
        if (originLoc != null) {
            executeLocationSearch(originLoc, cur.fromLabel, to, newStart)
        } else {
            val from = cur.fromStationId?.let { ready.graph.stationInfoById(it) } ?: return
            executeStationSearch(from, to, newStart, recordRecent = false)
        }
    }

    private fun executeStationSearch(
        from: StationInfo,
        to: StationInfo,
        windowStart: Instant,
        recordRecent: Boolean,
    ) {
        viewModelScope.launch {
            val ready = timetableRepository.ensureLoaded() ?: return@launch
            val isFav = favouriteRouteDao.find(from.name, to.name) != null
            val opts = settings.value.toRoutingOptions(windowMinutes = 180)
            _resultsState.value = ResultsUiState(
                fromLabel = from.name,
                toLabel = to.name,
                fromStationId = from.id,
                originLocation = null,
                toStationId = to.id,
                windowStart = windowStart,
                windowMinutes = opts.windowMinutes,
                isLoading = true,
                journeys = emptyList(),
                isFavouriteRoute = isFav,
            )

            if (recordRecent) {
                recentSearchDao.upsert(
                    RecentSearchEntity(
                        fromStationName = from.name,
                        toStationName = to.name,
                        searchedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
                recentSearchDao.trimToTen()
            }

            val journeys = withContext(Dispatchers.Default) {
                val startNs = System.nanoTime()
                val found = ready.engine.searchFromInstant(
                    origin = OriginSpec.Station(from.id),
                    destinationStationId = to.id,
                    windowStart = windowStart,
                    options = opts,
                )
                if (BuildConfig.DEBUG) {
                    val ms = (System.nanoTime() - startNs) / 1_000_000.0
                    Log.d(
                        "OdhodPerf",
                        "search_ms=%.2f from='%s' to='%s' start=%s maxXfer=%d maxWalk=%d journeys=%d".format(
                            ms,
                            from.name,
                            to.name,
                            LjubljanaTime.formatIsoOffset(windowStart),
                            opts.maxTransfers,
                            opts.maxWalkMeters,
                            found.size,
                        ),
                    )
                }
                found
            }

            _resultsState.update { it.copy(isLoading = false, journeys = journeys) }
        }
    }

    private fun executeLocationSearch(
        originLoc: UserLocation,
        myLocationLabel: String,
        to: StationInfo,
        windowStart: Instant,
    ) {
        viewModelScope.launch {
            val ready = timetableRepository.ensureLoaded() ?: return@launch
            val opts = settings.value.toRoutingOptions(windowMinutes = 180)
            _resultsState.value = ResultsUiState(
                fromLabel = myLocationLabel,
                toLabel = to.name,
                fromStationId = null,
                originLocation = originLoc,
                toStationId = to.id,
                windowStart = windowStart,
                windowMinutes = opts.windowMinutes,
                isLoading = true,
                journeys = emptyList(),
                isFavouriteRoute = false,
            )

            val journeys = withContext(Dispatchers.Default) {
                val startNs = System.nanoTime()
                val found = ready.engine.searchFromInstant(
                    origin = OriginSpec.Location(
                        lat = originLoc.lat,
                        lon = originLoc.lon,
                        maxOriginWalkMeters = 1_000,
                        label = myLocationLabel,
                    ),
                    destinationStationId = to.id,
                    windowStart = windowStart,
                    options = opts,
                )
                if (BuildConfig.DEBUG) {
                    val ms = (System.nanoTime() - startNs) / 1_000_000.0
                    Log.d(
                        "OdhodPerf",
                        "search_ms=%.2f from='MyLocation(%.4f,%.4f)' to='%s' start=%s journeys=%d".format(
                            ms,
                            originLoc.lat,
                            originLoc.lon,
                            to.name,
                            LjubljanaTime.formatIsoOffset(windowStart),
                            found.size,
                        ),
                    )
                }
                found
            }

            _resultsState.update { it.copy(isLoading = false, journeys = journeys) }
        }
    }

    fun refreshNearby() {
        if (!locationProvider.hasLocationPermission()) return
        viewModelScope.launch {
            _nearbyState.update { it.copy(isLocating = true, locationUnavailable = false) }
            val loc = locationProvider.getCurrentLocation()
            if (loc == null) {
                _nearbyState.update { it.copy(isLocating = false, locationUnavailable = true) }
                return@launch
            }
            val ready = timetableRepository.ensureLoaded()
            if (ready == null) {
                _nearbyState.update { it.copy(isLocating = false, location = loc) }
                return@launch
            }
            val items = withContext(Dispatchers.Default) {
                val now = Instant.now()
                ready.graph.nearbyStations(
                    lat = loc.lat,
                    lon = loc.lon,
                    maxWalkMeters = 5_000,
                    limit = 20,
                ).map { (station, walkMeters) ->
                    NearbyStationItem(
                        station = station,
                        walkMeters = walkMeters,
                        walkSeconds = GeoDistance.walkingSeconds(walkMeters),
                        nextDepartures = ready.graph.nextDeparturesFromStation(
                            stationId = station.id,
                            fromInstant = now,
                            windowMinutes = 180,
                            limit = 4,
                        ),
                    )
                }
            }
            _nearbyState.value = NearbyUiState(
                isLocating = false,
                location = loc,
                locationUnavailable = false,
                stations = items,
            )
        }
    }

    fun selectJourney(journey: Journey) {
        _reminderFeedback.value = null
        _selectedJourney.value = journey
    }

    fun scheduleReminderForSelectedJourney(leadMinutes: Int, allowInexactFallback: Boolean) {
        val journey = _selectedJourney.value ?: return
        val cur = _resultsState.value
        viewModelScope.launch {
            val result = reminderScheduler.schedule(
                journey = journey,
                fromLabel = cur.fromLabel,
                toLabel = cur.toLabel,
                leadMinutes = leadMinutes,
                allowInexactFallback = allowInexactFallback,
            )
            _reminderFeedback.value = result
        }
    }

    fun clearReminderFeedback() {
        _reminderFeedback.value = null
    }

    fun cancelReminder(reminderId: Long) {
        viewModelScope.launch {
            reminderScheduler.cancel(reminderId)
        }
    }

    fun toggleFavouriteCurrentRoute() {
        val cur = _resultsState.value
        if (cur.fromStationId == null || cur.toStationId == null) return
        if (cur.fromLabel.isBlank() || cur.toLabel.isBlank()) return
        viewModelScope.launch {
            val existing = favouriteRouteDao.find(cur.fromLabel, cur.toLabel)
            if (existing != null) {
                favouriteRouteDao.deleteById(existing.id)
                _resultsState.update { it.copy(isFavouriteRoute = false) }
            } else {
                favouriteRouteDao.insert(
                    FavouriteRouteEntity(
                        fromStationName = cur.fromLabel,
                        toStationName = cur.toLabel,
                        createdAtEpochMs = System.currentTimeMillis(),
                    ),
                )
                _resultsState.update { it.copy(isFavouriteRoute = true) }
            }
        }
    }

    fun deleteFavouriteRoute(id: Long) {
        viewModelScope.launch { favouriteRouteDao.deleteById(id) }
    }

    fun deleteRecentSearch(id: Long) {
        viewModelScope.launch { recentSearchDao.deleteById(id) }
    }

    fun toggleFavouriteStation(stationName: String) {
        viewModelScope.launch {
            val existing = favouriteStations.value.any { it.stationName == stationName }
            if (existing) {
                favouriteStationDao.deleteByName(stationName)
            } else {
                favouriteStationDao.insert(
                    FavouriteStationEntity(
                        stationName = stationName,
                        createdAtEpochMs = System.currentTimeMillis(),
                    ),
                )
            }
            computeAutocomplete(_pickerQuery.value)
        }
    }

    fun checkTimetableUpdatesNow() {
        viewModelScope.launch {
            _manualUpdateState.value = ManualUpdateUiState.Checking
            val result = timetableUpdateManager.checkAndUpdate()
            _manualUpdateState.value = ManualUpdateUiState.Done(result)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setAppStyle(style: AppStyle) {
        viewModelScope.launch { settingsRepository.setAppStyle(style) }
    }

    fun setUseWallpaperColors(value: Boolean) {
        viewModelScope.launch { settingsRepository.setUseWallpaperColors(value) }
    }

    fun setReduceBlur(value: Boolean) {
        viewModelScope.launch { settingsRepository.setReduceBlur(value) }
    }

    fun prefillOriginStationByName(stationName: String) {
        val ready = timetableState.value as? TimetableLoadState.Ready ?: return
        val station = ready.graph.stationInfoByName(stationName) ?: return
        selectStation(PickerTarget.FROM, station)
    }

    fun setMaxTransfers(value: Int) {
        viewModelScope.launch { settingsRepository.setMaxTransfers(value) }
    }

    fun setMinTransferMinutes(value: Int) {
        viewModelScope.launch { settingsRepository.setMinTransferMinutes(value) }
    }

    fun setMaxWalkMeters(value: Int) {
        viewModelScope.launch { settingsRepository.setMaxWalkMeters(value) }
    }

    fun dismissAppUpdate(tag: String) {
        viewModelScope.launch { settingsRepository.dismissAppRelease(tag) }
    }

    fun setSearchOffsetMinutes(value: Int) {
        viewModelScope.launch { settingsRepository.setSearchOffsetMinutes(value) }
    }

    init {
        // Apply the "Search from" offset to the search form's default time until the user picks a time.
        viewModelScope.launch {
            settingsRepository.settingsFlow.map { it.searchOffsetMinutes }.distinctUntilChanged().collect { offset ->
                val start = LjubljanaTime.toLjubljanaZonedDateTime(searchStart(Instant.now(), offset))
                _searchState.update {
                    if (it.timeChosenByUser) {
                        it
                    } else {
                        it.copy(selectedDate = start.toLocalDate(), selectedTime = start.toLocalTime().withSecond(0).withNano(0))
                    }
                }
            }
        }
    }
}
