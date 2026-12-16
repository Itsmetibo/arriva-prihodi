package app.odhod.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.odhod.R
import app.odhod.ui.screens.ResultsScreen
import app.odhod.ui.screens.SearchScreen
import app.odhod.ui.screens.SettingsScreen
import app.odhod.ui.screens.StationPickerScreen
import app.odhod.ui.screens.TripDetailScreen
import app.odhod.ui.theme.OdhodTheme

object Routes {
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val PICKER = "picker/{target}"
    const val RESULTS = "results"
    const val DETAIL = "detail"

    fun picker(target: PickerTarget): String = "picker/${target.name}"
}

@Composable
fun OdhodApp(viewModel: OdhodViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val timetableState by viewModel.timetableState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val favourites by viewModel.favouriteRoutes.collectAsStateWithLifecycle()
    val recents by viewModel.recentSearches.collectAsStateWithLifecycle()
    val favStations by viewModel.favouriteStations.collectAsStateWithLifecycle()
    val pickerQuery by viewModel.pickerQuery.collectAsStateWithLifecycle()
    val pickerResults by viewModel.pickerResults.collectAsStateWithLifecycle()
    val resultsState by viewModel.resultsState.collectAsStateWithLifecycle()
    val selectedJourney by viewModel.selectedJourney.collectAsStateWithLifecycle()
    val manualUpdateState by viewModel.manualUpdateState.collectAsStateWithLifecycle()

    OdhodTheme(themeMode = settings.themeMode) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val showBottomBar = currentRoute == Routes.SEARCH || currentRoute == Routes.SETTINGS

        Scaffold(
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = currentRoute == Routes.SEARCH,
                            onClick = {
                                navController.navigate(Routes.SEARCH) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(imageVector = Icons.Default.Search, contentDescription = null) },
                            label = { Text(text = stringResource(R.string.nav_search)) },
                        )
                        NavigationBarItem(
                            selected = currentRoute == Routes.SETTINGS,
                            onClick = {
                                navController.navigate(Routes.SETTINGS) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(imageVector = Icons.Default.Settings, contentDescription = null) },
                            label = { Text(text = stringResource(R.string.nav_settings)) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = Routes.SEARCH,
                modifier = Modifier.padding(innerPadding),
            ) {
                composable(Routes.SEARCH) {
                    SearchScreen(
                        searchState = searchState,
                        timetableState = timetableState,
                        settings = settings,
                        favourites = favourites,
                        recents = recents,
                        onPickStation = { target ->
                            viewModel.openPicker()
                            navController.navigate(Routes.picker(target))
                        },
                        onSwapStations = viewModel::swapStations,
                        onSelectDate = viewModel::selectDate,
                        onSelectTime = viewModel::selectTime,
                        onSearch = {
                            if (viewModel.canRunSearch()) {
                                viewModel.runCurrentSearch()
                                navController.navigate(Routes.RESULTS)
                            }
                        },
                        onOpenRoute = { from, to ->
                            viewModel.runNamedRouteSearch(from, to)
                            navController.navigate(Routes.RESULTS)
                        },
                        onDeleteFavourite = viewModel::deleteFavouriteRoute,
                        onDeleteRecent = viewModel::deleteRecentSearch,
                        onDismissAppUpdate = viewModel::dismissAppUpdate,
                        onRetryLoad = viewModel::retryTimetableLoad,
                    )
                }

                composable(
                    route = Routes.PICKER,
                    arguments = listOf(navArgument("target") { type = NavType.StringType }),
                ) { entry ->
                    val targetName = entry.arguments?.getString("target") ?: PickerTarget.FROM.name
                    val target = runCatching { PickerTarget.valueOf(targetName) }.getOrDefault(PickerTarget.FROM)
                    StationPickerScreen(
                        target = target,
                        query = pickerQuery,
                        results = pickerResults,
                        favouriteStationNames = favStations.map { it.stationName }.toHashSet(),
                        onQueryChanged = viewModel::onPickerQueryChanged,
                        onStationSelected = { station ->
                            viewModel.selectStation(target, station)
                            navController.popBackStack()
                        },
                        onToggleFavouriteStation = viewModel::toggleFavouriteStation,
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(Routes.RESULTS) {
                    ResultsScreen(
                        state = resultsState,
                        onBack = { navController.popBackStack() },
                        onToggleFavourite = viewModel::toggleFavouriteCurrentRoute,
                        onEarlier = { viewModel.shiftWindow(-resultsState.windowMinutes.toLong()) },
                        onLater = { viewModel.shiftWindow(resultsState.windowMinutes.toLong()) },
                        onTryTomorrow = viewModel::tryTomorrow,
                        onJourneyClick = { journey ->
                            viewModel.selectJourney(journey)
                            navController.navigate(Routes.DETAIL)
                        },
                    )
                }

                composable(Routes.DETAIL) {
                    val journey = selectedJourney
                    if (journey != null) {
                        TripDetailScreen(
                            journey = journey,
                            fromLabel = resultsState.fromLabel,
                            toLabel = resultsState.toLabel,
                            isFavouriteRoute = resultsState.isFavouriteRoute,
                            onBack = { navController.popBackStack() },
                            onToggleFavourite = viewModel::toggleFavouriteCurrentRoute,
                        )
                    }
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        settings = settings,
                        timetableState = timetableState,
                        manualUpdateState = manualUpdateState,
                        onSetThemeMode = viewModel::setThemeMode,
                        onSetMaxTransfers = viewModel::setMaxTransfers,
                        onSetMinTransferMinutes = viewModel::setMinTransferMinutes,
                        onSetMaxWalkMeters = viewModel::setMaxWalkMeters,
                        onCheckUpdatesNow = viewModel::checkTimetableUpdatesNow,
                    )
                }
            }
        }
    }
}
