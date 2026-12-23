package app.odhod.ui.screens

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.odhod.ui.theme.GlassCard
import app.odhod.ui.components.GlassSegmented
import app.odhod.ui.components.LargeTitle
import app.odhod.ui.components.LocalChromePadding
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.odhod.R
import app.odhod.config.MapConfig
import app.odhod.core.model.GeoDistance
import app.odhod.core.model.StationDeparture
import app.odhod.core.model.StationInfo
import app.odhod.core.routing.TimetableGraph
import app.odhod.data.timetable.TimetableLoadState
import app.odhod.location.UserLocation
import app.odhod.ui.NearbyStationItem
import app.odhod.ui.NearbyUiState
import app.odhod.util.OdhodDateTimeFormatter
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyScreen(
    nearbyState: NearbyUiState,
    timetableState: TimetableLoadState,
    hasLocationPermission: Boolean,
    isOnline: Boolean,
    onPermissionResult: (Boolean) -> Unit,
    onRefreshNearby: () -> Unit,
    onSelectFromHere: (StationInfo) -> Unit,
    onSelectToHere: (StationInfo) -> Unit,
    onMapTabVisibleChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = List, 1 = Map
    var permissionDeniedOnce by remember { mutableStateOf(false) }

    DisposableEffect(selectedTab, hasLocationPermission, isOnline) {
        onMapTabVisibleChange(hasLocationPermission && isOnline && selectedTab == 1)
        onDispose { onMapTabVisibleChange(false) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        permissionDeniedOnce = !granted
        onPermissionResult(granted)
    }

    LaunchedEffect(hasLocationPermission, timetableState is TimetableLoadState.Ready) {
        if (hasLocationPermission && timetableState is TimetableLoadState.Ready && nearbyState.location == null && !nearbyState.isLocating) {
            onRefreshNearby()
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(top = LocalChromePadding.current.calculateTopPadding())) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LargeTitle(text = stringResource(R.string.nearby_title), modifier = Modifier.weight(1f))
            if (hasLocationPermission) {
                IconButton(onClick = onRefreshNearby, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.nearby_refresh),
                    )
                }
            }
        }

        if (!hasLocationPermission) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.nearby_permission_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = stringResource(R.string.nearby_permission_rationale),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (permissionDeniedOnce) {
                            Text(
                                text = stringResource(R.string.nearby_permission_denied),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Button(
                            onClick = {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                    ),
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text(text = stringResource(R.string.nearby_permission_grant))
                        }
                        if (permissionDeniedOnce) {
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null),
                                    )
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                            ) {
                                Text(text = stringResource(R.string.nearby_open_settings))
                            }
                        }
                    }
                }
            }
            return
        }

        GlassSegmented(
            options = listOf(stringResource(R.string.nearby_tab_list), stringResource(R.string.nearby_tab_map)),
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

        when (selectedTab) {
            0 -> NearbyListContent(
                nearbyState = nearbyState,
                onRefresh = onRefreshNearby,
                onSelectFromHere = onSelectFromHere,
                onSelectToHere = onSelectToHere,
            )
            1 -> Box(modifier = Modifier.fillMaxSize().padding(bottom = LocalChromePadding.current.calculateBottomPadding())) {
              NearbyMapContent(
                timetableState = timetableState,
                userLocation = nearbyState.location,
                isOnline = isOnline,
                onSwitchToList = { selectedTab = 0 },
                onSelectFromHere = onSelectFromHere,
                onSelectToHere = onSelectToHere,
            )
            }
        }
    }
}

@Composable
private fun NearbyListContent(
    nearbyState: NearbyUiState,
    onRefresh: () -> Unit,
    onSelectFromHere: (StationInfo) -> Unit,
    onSelectToHere: (StationInfo) -> Unit,
) {
    when {
        nearbyState.isLocating && nearbyState.stations.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text(text = stringResource(R.string.nearby_locating))
                }
            }
        }
        nearbyState.locationUnavailable -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.nearby_no_location),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(
                            onClick = onRefresh,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(text = stringResource(R.string.search_retry))
                        }
                    }
                }
            }
        }
        nearbyState.stations.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.nearby_no_stations),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(
                            onClick = onRefresh,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(text = stringResource(R.string.nearby_refresh))
                        }
                    }
                }
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp + LocalChromePadding.current.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(nearbyState.stations, key = { it.station.id }) { item ->
                    NearbyStationCard(
                        item = item,
                        onFromHere = { onSelectFromHere(item.station) },
                        onToHere = { onSelectToHere(item.station) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NearbyStationCard(
    item: NearbyStationItem,
    onFromHere: () -> Unit,
    onToHere: () -> Unit,
) {
    val walkMinutes = (item.walkSeconds / 60).coerceAtLeast(1)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = item.station.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.nearby_distance_walk, item.walkMeters, walkMinutes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (item.nextDepartures.isEmpty()) {
                Text(
                    text = stringResource(R.string.nearby_no_departures_soon),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (dep in item.nextDepartures) {
                        DepartureRow(dep)
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onFromHere,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.nearby_from_here))
                }
                OutlinedButton(
                    onClick = onToHere,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.nearby_to_here))
                }
            }
        }
    }
}

@Composable
private fun DepartureRow(dep: StationDeparture) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = OdhodDateTimeFormatter.formatTime24h(dep.departure),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.small,
        ) {
            Text(
                text = dep.route.shortName.ifBlank { dep.route.longName },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Text(
            text = stringResource(R.string.detail_direction, dep.lastStationName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun NearbyMapContent(
    timetableState: TimetableLoadState,
    userLocation: UserLocation?,
    isOnline: Boolean,
    onSwitchToList: () -> Unit,
    onSelectFromHere: (StationInfo) -> Unit,
    onSelectToHere: (StationInfo) -> Unit,
) {
    if (!isOnline) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.WifiOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            text = stringResource(R.string.nearby_tab_map),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = stringResource(R.string.nearby_map_offline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onSwitchToList,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(text = stringResource(R.string.nearby_tab_list))
                    }
                }
            }
        }
        return
    }

    val graph = (timetableState as? TimetableLoadState.Ready)?.graph
    if (graph == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hitSlopPx = with(LocalDensity.current) { 24.dp.toPx() }
    var selectedStation by remember { mutableStateOf<StationInfo?>(null) }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var mapStyle by remember { mutableStateOf<Style?>(null) }

    val stationsGeoJson by produceState<FeatureCollection?>(initialValue = null, key1 = graph) {
        value = withContext(Dispatchers.Default) { buildStationsGeoJson(graph) }
    }
    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)
        MapView(context).apply {
            onCreate(null)
        }
    }

    LaunchedEffect(mapStyle, stationsGeoJson) {
        val style = mapStyle ?: return@LaunchedEffect
        val fc = stationsGeoJson ?: return@LaunchedEffect
        style.getSourceAs<GeoJsonSource>(SOURCE_STATIONS)?.setGeoJson(fc)
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    // Update user location dot & camera when userLocation arrives
    LaunchedEffect(mapRef, userLocation) {
        val map = mapRef ?: return@LaunchedEffect
        val loc = userLocation ?: return@LaunchedEffect
        map.style?.getSourceAs<GeoJsonSource>(SOURCE_USER_LOC)
            ?.setGeoJson(Point.fromLngLat(loc.lon, loc.lat))
        map.animateCamera(
            CameraUpdateFactory.newLatLngZoom(LatLng(loc.lat, loc.lon), 14.0),
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = {
                mapView.getMapAsync { map ->
                    mapRef = map
                    map.uiSettings.isAttributionEnabled = false
                    map.uiSettings.isLogoEnabled = false

                    val initialLat = userLocation?.lat ?: DEFAULT_SLOVENIA_LAT
                    val initialLon = userLocation?.lon ?: DEFAULT_SLOVENIA_LON
                    val initialZoom = if (userLocation != null) 14.0 else 8.5
                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(initialLat, initialLon))
                        .zoom(initialZoom)
                        .build()

                    map.setStyle(Style.Builder().fromUri(MapConfig.STYLE_URL)) { style ->
                        addStationLayers(
                            style,
                            FeatureCollection.fromFeatures(emptyArray()),
                            userLocation,
                        )
                        mapStyle = style
                    }

                    map.addOnMapClickListener { latLng ->
                        val screenPt = map.projection.toScreenLocation(latLng)
                        val box = RectF(
                            screenPt.x - hitSlopPx,
                            screenPt.y - hitSlopPx,
                            screenPt.x + hitSlopPx,
                            screenPt.y + hitSlopPx,
                        )
                        val unclustered = map.queryRenderedFeatures(box, LAYER_STATIONS)
                        val hit = unclustered.firstOrNull()
                        if (hit != null && hit.hasProperty(PROP_STATION_ID)) {
                            val stId = hit.getNumberProperty(PROP_STATION_ID).toInt()
                            selectedStation = graph.stationInfoById(stId)
                            return@addOnMapClickListener true
                        }
                        val clusters = map.queryRenderedFeatures(box, LAYER_CLUSTERS)
                        if (clusters.isNotEmpty()) {
                            val nextZoom = (map.cameraPosition.zoom + 2.0).coerceAtMost(16.0)
                            map.animateCamera(CameraUpdateFactory.newLatLngZoom(latLng, nextZoom))
                            return@addOnMapClickListener true
                        }
                        false
                    }
                }
                mapView
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Required OpenStreetMap + OpenFreeMap attribution chip
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
            shape = MaterialTheme.shapes.small,
            tonalElevation = 2.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp),
        ) {
            Text(
                text = stringResource(R.string.nearby_map_attribution),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        if (userLocation != null) {
            FloatingActionButton(
                onClick = {
                    mapRef?.animateCamera(
                        CameraUpdateFactory.newLatLngZoom(
                            LatLng(userLocation.lat, userLocation.lon),
                            14.5,
                        ),
                    )
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = stringResource(R.string.cd_center_my_location),
                )
            }
        }
    }

    selectedStation?.let { station ->
        val departures = remember(station.id, graph) {
            graph.nextDeparturesFromStation(
                stationId = station.id,
                fromInstant = Instant.now(),
                windowMinutes = 180,
                limit = 5,
            )
        }
        val walkMeters = userLocation?.let {
            GeoDistance.walkingMeters(it.lat, it.lon, station.lat, station.lon)
        }
        val walkMin = walkMeters?.let { (GeoDistance.walkingSeconds(it) / 60).coerceAtLeast(1) }

        ModalBottomSheet(onDismissRequest = { selectedStation = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = station.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (walkMeters != null && walkMin != null) {
                    Text(
                        text = stringResource(R.string.nearby_distance_walk, walkMeters, walkMin),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = stringResource(R.string.nearby_next_departures),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (departures.isEmpty()) {
                    Text(
                        text = stringResource(R.string.nearby_no_departures_soon),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (dep in departures) {
                            DepartureRow(dep)
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Button(
                        onClick = {
                            selectedStation = null
                            onSelectFromHere(station)
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(text = stringResource(R.string.nearby_from_here))
                    }
                    OutlinedButton(
                        onClick = {
                            selectedStation = null
                            onSelectToHere(station)
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(text = stringResource(R.string.nearby_to_here))
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

private fun buildStationsGeoJson(graph: TimetableGraph): FeatureCollection {
    val features = ArrayList<Feature>(graph.stationCount)
    for (i in 0 until graph.stationCount) {
        val f = Feature.fromGeometry(Point.fromLngLat(graph.stationLons[i], graph.stationLats[i]))
        f.addNumberProperty(PROP_STATION_ID, graph.stationIds[i])
        f.addStringProperty(PROP_STATION_NAME, graph.stationNames[i])
        features.add(f)
    }
    return FeatureCollection.fromFeatures(features)
}

private fun addStationLayers(
    style: Style,
    stations: FeatureCollection,
    userLocation: UserLocation?,
) {
    if (style.getSource(SOURCE_STATIONS) == null) {
        style.addSource(
            GeoJsonSource(
                SOURCE_STATIONS,
                stations,
                GeoJsonOptions()
                    .withCluster(true)
                    .withClusterRadius(45)
                    .withClusterMaxZoom(12),
            ),
        )
    }
    if (style.getLayer(LAYER_CLUSTERS) == null) {
        style.addLayer(
            CircleLayer(LAYER_CLUSTERS, SOURCE_STATIONS).apply {
                setFilter(Expression.has("point_count"))
                setProperties(
                    PropertyFactory.circleColor(Color.parseColor("#2C3E6B")),
                    PropertyFactory.circleRadius(18f),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(2f),
                )
            },
        )
    }
    if (style.getLayer(LAYER_CLUSTER_COUNT) == null) {
        style.addLayer(
            SymbolLayer(LAYER_CLUSTER_COUNT, SOURCE_STATIONS).apply {
                setFilter(Expression.has("point_count"))
                setProperties(
                    PropertyFactory.textField(Expression.toString(Expression.get("point_count"))),
                    PropertyFactory.textSize(12f),
                    PropertyFactory.textColor(Color.WHITE),
                    PropertyFactory.textIgnorePlacement(true),
                    PropertyFactory.textAllowOverlap(true),
                )
            },
        )
    }
    if (style.getLayer(LAYER_STATIONS) == null) {
        style.addLayer(
            CircleLayer(LAYER_STATIONS, SOURCE_STATIONS).apply {
                setFilter(Expression.not(Expression.has("point_count")))
                setProperties(
                    PropertyFactory.circleColor(Color.parseColor("#2C3E6B")),
                    PropertyFactory.circleRadius(7f),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(2f),
                )
            },
        )
    }

    if (style.getSource(SOURCE_USER_LOC) == null) {
        val userFeature = if (userLocation != null) {
            FeatureCollection.fromFeature(
                Feature.fromGeometry(Point.fromLngLat(userLocation.lon, userLocation.lat)),
            )
        } else {
            FeatureCollection.fromFeatures(emptyArray())
        }
        style.addSource(GeoJsonSource(SOURCE_USER_LOC, userFeature))
    }
    if (style.getLayer(LAYER_USER_LOC) == null) {
        style.addLayer(
            CircleLayer(LAYER_USER_LOC, SOURCE_USER_LOC).apply {
                setProperties(
                    PropertyFactory.circleColor(Color.parseColor("#E08A1E")),
                    PropertyFactory.circleRadius(9f),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(3f),
                )
            },
        )
    }
}

private const val SOURCE_STATIONS = "odhod-stations-source"
private const val SOURCE_USER_LOC = "odhod-user-loc-source"
private const val LAYER_CLUSTERS = "odhod-stations-clusters"
private const val LAYER_CLUSTER_COUNT = "odhod-stations-cluster-count"
private const val LAYER_STATIONS = "odhod-stations-unclustered"
private const val LAYER_USER_LOC = "odhod-user-loc-layer"
private const val PROP_STATION_ID = "station_id"
private const val PROP_STATION_NAME = "station_name"
private const val DEFAULT_SLOVENIA_LAT = 46.1512
private const val DEFAULT_SLOVENIA_LON = 14.9955
