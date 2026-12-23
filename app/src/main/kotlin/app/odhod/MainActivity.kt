package app.odhod

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import app.odhod.data.user.FavouriteRouteDao
import app.odhod.shortcuts.FavouriteShortcuts
import app.odhod.ui.OdhodApp
import app.odhod.widget.WidgetRefreshWorker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WidgetRouteRequest(
    val fromStationName: String,
    val toStationName: String?,
    val requestNonce: Long,
)

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val pendingWidgetRoute = mutableStateOf<WidgetRouteRequest?>(null)
    private var lastWidgetResumeRefreshMs: Long = 0L

    @Inject lateinit var favouriteRouteDao: FavouriteRouteDao

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeWidgetIntent(intent)
        // Keep the launcher shortcuts (long-press the app icon) in step with the favourite routes.
        lifecycleScope.launch {
            favouriteRouteDao.observeAll().collect { FavouriteShortcuts.update(applicationContext, it) }
        }
        setContent {
            OdhodApp(
                pendingWidgetRoute = pendingWidgetRoute.value,
                onWidgetRouteConsumed = { pendingWidgetRoute.value = null },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // Keep home-screen widgets fresh on OEM ROMs (ColorOS/Realme UI, MIUI/HyperOS) that throttle
        // background WorkManager runs; throttled to once every 2 minutes to avoid extra battery use.
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastWidgetResumeRefreshMs >= WIDGET_RESUME_REFRESH_INTERVAL_MS) {
            lastWidgetResumeRefreshMs = nowMs
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { WidgetRefreshWorker.refreshAllIfAny(applicationContext) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeWidgetIntent(intent)
    }

    private fun consumeWidgetIntent(intent: Intent?) {
        val from = intent?.getStringExtra(EXTRA_WIDGET_FROM)?.takeIf { it.isNotBlank() }
        val to = intent?.getStringExtra(EXTRA_WIDGET_TO)?.takeIf { it.isNotBlank() }
        if (from != null && to != null) {
            pendingWidgetRoute.value = WidgetRouteRequest(
                fromStationName = from,
                toStationName = to,
                requestNonce = System.nanoTime(),
            )
            return
        }
        val stationOnly = intent?.getStringExtra(EXTRA_WIDGET_STATION)?.takeIf { it.isNotBlank() } ?: return
        pendingWidgetRoute.value = WidgetRouteRequest(
            fromStationName = stationOnly,
            toStationName = null,
            requestNonce = System.nanoTime(),
        )
    }

    companion object {
        const val EXTRA_WIDGET_FROM = "odhod.extra.widget_from"
        const val EXTRA_WIDGET_TO = "odhod.extra.widget_to"
        const val EXTRA_WIDGET_STATION = "odhod.extra.widget_station"
        private const val WIDGET_RESUME_REFRESH_INTERVAL_MS = 2 * 60 * 1000L
    }
}
