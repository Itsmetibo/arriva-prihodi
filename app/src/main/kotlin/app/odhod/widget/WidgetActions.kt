package app.odhod.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import dagger.hilt.android.EntryPointAccessors

/** ⇄ on the widget: show this widget's favourite route in the opposite direction (and back). */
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

/** ↻ on the widget: recompute the departures now. */
class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        OdhodWidget.refreshOne(context, glanceId)
    }
}
