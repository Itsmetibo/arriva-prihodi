package app.odhod.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.odhod.core.model.RoutingOptions
import app.odhod.util.SEARCH_OFFSET_CHOICES
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "odhod_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK, BLACK }

enum class AppStyle { GLASS, FROSTED, MATERIAL_YOU }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appStyle: AppStyle = AppStyle.GLASS,
    val useWallpaperColors: Boolean = true,
    val reduceBlur: Boolean = false,
    /** "Search from" offset in minutes (0, 5, 10 or 15). */
    val searchOffsetMinutes: Int = 0,
    val maxTransfers: Int = 3,
    val minTransferMinutes: Int = 3,
    val maxWalkMeters: Int = 400,
    val lastTimetableCheckEpochMs: Long = 0L,
    val schemaTooNew: Boolean = false,
    val lastAppUpdateCheckEpochMs: Long = 0L,
    val availableAppReleaseTag: String? = null,
    val availableAppReleaseUrl: String? = null,
    val dismissedAppReleaseTag: String? = null,
) {
    fun toRoutingOptions(windowMinutes: Int = 180): RoutingOptions = RoutingOptions(
        windowMinutes = windowMinutes,
        maxTransfers = maxTransfers.coerceIn(0, 4),
        minTransferMinutes = minTransferMinutes.coerceIn(1, 10),
        maxWalkMeters = maxWalkMeters.coerceIn(200, 1000),
    )

    val visibleAppUpdate: Pair<String, String>?
        get() {
            val tag = availableAppReleaseTag ?: return null
            val url = availableAppReleaseUrl ?: return null
            return if (tag != dismissedAppReleaseTag) tag to url else null
        }
}

interface UpdateStateStore {
    suspend fun getLastTimetableCheckEpochMs(): Long
    suspend fun setLastTimetableCheckEpochMs(epochMs: Long)
    suspend fun setSchemaTooNew(value: Boolean)
    suspend fun getLastAppUpdateCheckEpochMs(): Long
    suspend fun setLastAppUpdateCheckEpochMs(epochMs: Long)
    suspend fun setAvailableAppRelease(tag: String?, url: String?)
}

class SettingsRepository(private val dataStore: DataStore<Preferences>) : UpdateStateStore {
    constructor(context: Context) : this(context.settingsDataStore)

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_STYLE = stringPreferencesKey("app_style")
        val USE_WALLPAPER_COLORS = booleanPreferencesKey("use_wallpaper_colors")
        val REDUCE_BLUR = booleanPreferencesKey("reduce_blur")
        val SEARCH_OFFSET_MIN = intPreferencesKey("search_offset_min")
        val MAX_TRANSFERS = intPreferencesKey("max_transfers")
        val MIN_TRANSFER_MIN = intPreferencesKey("min_transfer_min")
        val MAX_WALK_METERS = intPreferencesKey("max_walk_meters")
        val LAST_TIMETABLE_CHECK_MS = longPreferencesKey("last_timetable_check_ms")
        val SCHEMA_TOO_NEW = booleanPreferencesKey("schema_too_new")
        val LAST_APP_UPDATE_CHECK_MS = longPreferencesKey("last_app_update_check_ms")
        val AVAILABLE_APP_TAG = stringPreferencesKey("available_app_tag")
        val AVAILABLE_APP_URL = stringPreferencesKey("available_app_url")
        val DISMISSED_APP_TAG = stringPreferencesKey("dismissed_app_tag")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val theme = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.SYSTEM)
        val styleStr = prefs[Keys.APP_STYLE] ?: AppStyle.GLASS.name
        val style = runCatching { AppStyle.valueOf(styleStr) }.getOrDefault(AppStyle.GLASS)
        AppSettings(
            themeMode = theme,
            appStyle = style,
            useWallpaperColors = prefs[Keys.USE_WALLPAPER_COLORS] ?: true,
            reduceBlur = prefs[Keys.REDUCE_BLUR] ?: false,
            searchOffsetMinutes = (prefs[Keys.SEARCH_OFFSET_MIN] ?: 0).takeIf { it in SEARCH_OFFSET_CHOICES } ?: 0,
            maxTransfers = (prefs[Keys.MAX_TRANSFERS] ?: 3).coerceIn(0, 4),
            minTransferMinutes = (prefs[Keys.MIN_TRANSFER_MIN] ?: 3).coerceIn(1, 10),
            maxWalkMeters = (prefs[Keys.MAX_WALK_METERS] ?: 400).coerceIn(200, 1000),
            lastTimetableCheckEpochMs = prefs[Keys.LAST_TIMETABLE_CHECK_MS] ?: 0L,
            schemaTooNew = prefs[Keys.SCHEMA_TOO_NEW] ?: false,
            lastAppUpdateCheckEpochMs = prefs[Keys.LAST_APP_UPDATE_CHECK_MS] ?: 0L,
            availableAppReleaseTag = prefs[Keys.AVAILABLE_APP_TAG],
            availableAppReleaseUrl = prefs[Keys.AVAILABLE_APP_URL],
            dismissedAppReleaseTag = prefs[Keys.DISMISSED_APP_TAG],
        )
    }

    suspend fun currentSettings(): AppSettings = settingsFlow.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAppStyle(style: AppStyle) {
        dataStore.edit { it[Keys.APP_STYLE] = style.name }
    }

    suspend fun setUseWallpaperColors(value: Boolean) {
        dataStore.edit { it[Keys.USE_WALLPAPER_COLORS] = value }
    }

    suspend fun setReduceBlur(value: Boolean) {
        dataStore.edit { it[Keys.REDUCE_BLUR] = value }
    }

    suspend fun setSearchOffsetMinutes(value: Int) {
        dataStore.edit { it[Keys.SEARCH_OFFSET_MIN] = if (value in SEARCH_OFFSET_CHOICES) value else 0 }
    }

    suspend fun setMaxTransfers(value: Int) {
        dataStore.edit { it[Keys.MAX_TRANSFERS] = value.coerceIn(0, 4) }
    }

    suspend fun setMinTransferMinutes(value: Int) {
        dataStore.edit { it[Keys.MIN_TRANSFER_MIN] = value.coerceIn(1, 10) }
    }

    suspend fun setMaxWalkMeters(value: Int) {
        dataStore.edit { it[Keys.MAX_WALK_METERS] = value.coerceIn(200, 1000) }
    }

    suspend fun dismissAppRelease(tag: String) {
        dataStore.edit { it[Keys.DISMISSED_APP_TAG] = tag }
    }

    override suspend fun getLastTimetableCheckEpochMs(): Long = currentSettings().lastTimetableCheckEpochMs

    override suspend fun setLastTimetableCheckEpochMs(epochMs: Long) {
        dataStore.edit { it[Keys.LAST_TIMETABLE_CHECK_MS] = epochMs }
    }

    override suspend fun setSchemaTooNew(value: Boolean) {
        dataStore.edit { it[Keys.SCHEMA_TOO_NEW] = value }
    }

    override suspend fun getLastAppUpdateCheckEpochMs(): Long = currentSettings().lastAppUpdateCheckEpochMs

    override suspend fun setLastAppUpdateCheckEpochMs(epochMs: Long) {
        dataStore.edit { it[Keys.LAST_APP_UPDATE_CHECK_MS] = epochMs }
    }

    override suspend fun setAvailableAppRelease(tag: String?, url: String?) {
        dataStore.edit {
            if (tag == null || url == null) {
                it.remove(Keys.AVAILABLE_APP_TAG)
                it.remove(Keys.AVAILABLE_APP_URL)
            } else {
                it[Keys.AVAILABLE_APP_TAG] = tag
                it[Keys.AVAILABLE_APP_URL] = url
            }
        }
    }
}
