package app.odhod.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import dagger.hilt.android.EntryPointAccessors

/** ⇄ on the route widget: show this widget's favourite route in the opposite direction (and back). */
class ReverseRouteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val ep = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        val dao = ep.widgetConfigDao()
        val config = dao.getByWidgetId(appWidgetId) ?: return
        dao.upsert(config.copy(reversed = !config.reversed))
        OdhodWidget.refreshOne(context, glanceId)
    }
}

/** ↻ on the route widget: recompute the departures now. */
class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        OdhodWidget.refreshOne(context, glanceId)
    }
}

/** ↻ on the station board widget: recompute upcoming station departures now. */
class RefreshStationWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        StationBoardWidget.refreshOne(context, glanceId)
    }
}

/** ↻ on the multi-route widget: recompute next departures for all favourite routes now. */
class RefreshMultiWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        MultiRouteWidget.refreshOne(context, glanceId)
    }
}
