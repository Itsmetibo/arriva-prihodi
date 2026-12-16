package app.odhod.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import app.odhod.MainActivity
import app.odhod.R
import app.odhod.data.user.FavouriteRouteDao
import app.odhod.data.user.FavouriteRouteEntity
import app.odhod.data.user.WidgetConfigDao
import app.odhod.data.user.WidgetConfigEntity
import app.odhod.ui.theme.OdhodTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class OdhodWidgetConfigActivity : AppCompatActivity() {
    @Inject lateinit var favouriteRouteDao: FavouriteRouteDao
    @Inject lateinit var widgetConfigDao: WidgetConfigDao

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(RESULT_CANCELED)

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            OdhodTheme {
                var favourites by remember { mutableStateOf<List<FavouriteRouteEntity>?>(null) }
                val scope = rememberCoroutineScope()

                LaunchedEffect(Unit) {
                    favourites = favouriteRouteDao.getAll()
                }

                Scaffold(
                    topBar = {
                        TopAppBar(title = { Text(text = stringResource(R.string.widget_config_title)) })
                    },
                ) { innerPadding ->
                    val list = favourites
                    if (list == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                        )
                    } else if (list.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .padding(20.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.widget_no_favourites),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Button(
                                        onClick = {
                                            startActivity(
                                                Intent(this@OdhodWidgetConfigActivity, MainActivity::class.java),
                                            )
                                            finish()
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp),
                                    ) {
                                        Text(text = stringResource(R.string.widget_open_app))
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(list, key = { it.id }) { fav ->
                                OutlinedCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            scope.launch {
                                                widgetConfigDao.upsert(
                                                    WidgetConfigEntity(
                                                        appWidgetId = appWidgetId,
                                                        favouriteRouteId = fav.id,
                                                        fromStationName = fav.fromStationName,
                                                        toStationName = fav.toStationName,
                                                    ),
                                                )
                                                WidgetRefreshWorker.schedulePeriodic(this@OdhodWidgetConfigActivity)
                                                val manager = GlanceAppWidgetManager(this@OdhodWidgetConfigActivity)
                                                runCatching {
                                                    val glanceId = manager.getGlanceIdBy(appWidgetId)
                                                    OdhodWidget.refreshOne(this@OdhodWidgetConfigActivity, glanceId)
                                                }
                                                val resultIntent = Intent().putExtra(
                                                    AppWidgetManager.EXTRA_APPWIDGET_ID,
                                                    appWidgetId,
                                                )
                                                setResult(RESULT_OK, resultIntent)
                                                finish()
                                            }
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp)
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Star,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.results_route_header,
                                                fav.fromStationName,
                                                fav.toStationName,
                                            ),
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
