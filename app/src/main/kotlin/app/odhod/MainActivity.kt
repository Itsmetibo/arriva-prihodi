package app.odhod

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import app.odhod.ui.OdhodApp
import dagger.hilt.android.AndroidEntryPoint

data class WidgetRouteRequest(
    val fromStationName: String,
    val toStationName: String,
    val requestNonce: Long,
)

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val pendingWidgetRoute = mutableStateOf<WidgetRouteRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeWidgetIntent(intent)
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
