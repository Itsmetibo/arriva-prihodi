package app.odhod.shortcuts

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.odhod.MainActivity
import app.odhod.R
import app.odhod.data.user.FavouriteRouteEntity

private const val MAX_SHORTCUTS = 3
private const val SHORT_LABEL_MAX = 25

/** Launcher short labels are limited to ~25 characters; longer ones are cut with an ellipsis. */
fun shortcutShortLabel(from: String, to: String): String {
    val full = "$from → $to"
    return if (full.length <= SHORT_LABEL_MAX) full else full.take(SHORT_LABEL_MAX - 1) + "…"
}

/** Only the first three favourites get a launcher shortcut. */
fun shortcutFavouriteIds(ids: List<Long>): List<Long> = ids.take(MAX_SHORTCUTS)

/** Long-press the app icon: jump straight to a favourite route's departures. */
object FavouriteShortcuts {
    fun update(context: Context, favourites: List<FavouriteRouteEntity>) {
        val keep = shortcutFavouriteIds(favourites.map { it.id }).toSet()
        val shortcuts = favourites.filter { it.id in keep }.map { fav ->
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(MainActivity.EXTRA_WIDGET_FROM, fav.fromStationName)
                putExtra(MainActivity.EXTRA_WIDGET_TO, fav.toStationName)
            }
            ShortcutInfoCompat.Builder(context, "fav_${fav.id}")
                .setShortLabel(shortcutShortLabel(fav.fromStationName, fav.toStationName))
                .setLongLabel("${fav.fromStationName} → ${fav.toStationName}")
                .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                .setIntent(intent)
                .build()
        }
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts) }
    }
}
