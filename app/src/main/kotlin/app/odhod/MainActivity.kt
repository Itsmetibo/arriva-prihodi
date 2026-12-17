package app.odhod

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import app.odhod.ui.OdhodApp
import androidx.lifecycle.lifecycleScope
import app.odhod.data.user.FavouriteRouteDao
import app.odhod.shortcuts.FavouriteShortcuts
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WidgetRouteRequest(
    val fromStationName: String,
    val toStationName: String,
    val requestNonce: Long,
)

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val pendingWidgetRoute = mutableStateOf<WidgetRouteRequest?>(null)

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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeWidgetIntent(intent)
    }

    private fun consumeWidgetIntent(intent: Intent?) {
        val from = intent?.getStringExtra(EXTRA_WIDGET_FROM)?.takeIf { it.isNotBlank() } ?: return
        val to = intent.getStringExtra(EXTRA_WIDGET_TO)?.takeIf { it.isNotBlank() } ?: return
        pendingWidgetRoute.value = WidgetRouteRequest(
            fromStationName = from,
            toStationName = to,
            requestNonce = System.nanoTime(),
        )
    }

    companion object {
        const val EXTRA_WIDGET_FROM = "odhod.extra.widget_from"
        const val EXTRA_WIDGET_TO = "odhod.extra.widget_to"
    }
}
