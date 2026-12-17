# Odhod v1.1.0 — Widget styles, black theme, QoL — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship v1.1.0 with size-responsive, per-widget styled widgets, a Black app theme, more settings, countdowns, launcher shortcuts and journey sharing, with no loss of user data on upgrade.

**Architecture:**
- The widget style lives in new columns of the Room `widget_config` table. There is a real `Migration(2, 3)`, which replaces the destructive fallback.
- Pure-Kotlin helpers hold all testable logic: palette resolution, countdown, share text and the search-start offset. Glance (`SizeMode.Responsive`) and Compose only render.
- App-wide settings stay in the DataStore `SettingsRepository`.

**Tech Stack:** Kotlin, Compose M3, Glance 1.2.0, Room 2.8.5, DataStore, Robolectric (unit tests), core-ktx `ShortcutManagerCompat`.

**Spec:** `docs/superpowers/specs/2026-12-17-widget-styles-settings-design.md`

## Global Constraints
- All UI text in `res/values/strings.xml` (EN) and `res/values-sl/strings.xml` (natural SL). Minute counts use plurals with `one/two/few/other`.
- No turquoise accent (hue 160°–200° excluded), no Arriva branding.
- No invented data: the share text uses only times, route short names, station names and transfers.
- No network.
- Times in Europe/Ljubljana via `LjubljanaTime`, 24-hour.
- Upgrading from v1.0.0 (user DB v2) must keep favourites, recents, reminders and widget configs.
- `versionCode = 2`, `versionName = "1.1.0"`.

## Review Focus
1. **v1.0.0 → v1.1.0 upgrade with existing favourites and widgets:** data survives. Covered by the migration test (Task 2) and the on-device upgrade (Task 8).
2. **A widget whose favourite was deleted, or whose stations aren't in the new timetable:** it shows the "no departures" text, never crashes. Existing behaviour; keep it under the new layout.
3. **Reverse on a widget:** it flips only that widget, persists, and the tap-to-open goes to the reversed route.
4. **Black theme on Android 12+ with wallpaper colours on:** backgrounds are still pure #000 (Task 1 test).
5. **Departure exactly now, or ≥ 60 min away:** the countdown shows "now" or is hidden, never negative (Task 3 test).

---

### Task 1: Black theme + wallpaper-colour switch
**Files:**
- Modify: `data/settings/SettingsRepository.kt`, `ui/theme/Theme.kt`, `ui/screens/SettingsScreen.kt`, `ui/OdhodViewModel.kt`, `ui/OdhodApp.kt`, strings EN/SL.
- Test: `app/src/test/kotlin/app/odhod/ui/theme/ThemeColorsTest.kt`.

**Produces:**
- `enum class ThemeMode { SYSTEM, LIGHT, DARK, BLACK }`.
- `AppSettings.useWallpaperColors: Boolean = true`; `SettingsRepository.setUseWallpaperColors(Boolean)`.
- `fun blackify(scheme: ColorScheme): ColorScheme` in `Theme.kt`. It sets background, surface and surfaceContainer* to `Color.Black`, and surfaceVariant to `0xFF1A1A1A`.
- `OdhodTheme(themeMode, useWallpaperColors, content)`.

Steps:
- [ ] Test `blackify_setsPureBlackBackgrounds`: `blackify(darkColorScheme()).background == Color.Black && .surface == Color.Black`.
- [ ] Implement. BLACK means dark mode plus `blackify` (applied after the dynamic scheme too). Dynamic colour is used only when `useWallpaperColors && SDK >= 31`.
- [ ] Settings: a 4th theme chip "Black / Črna" and a Switch "Wallpaper colours / Barve ozadja" (shown only on SDK ≥ 31).
- [ ] Run `.\gradlew.bat :app:testDebugUnitTest`: PASS. Commit.

### Task 2: User DB v3 migration with widget style columns
**Files:**
- Modify: `data/user/UserEntities.kt`, `data/user/UserDatabase.kt` (version 3, `MIGRATION_2_3` in the companion), `di/AppModule.kt`.
- Test: `app/src/test/kotlin/app/odhod/data/user/UserDbMigrationTest.kt` (Robolectric).

**Produces:**
- `WidgetConfigEntity` adds: `look: String = "SYSTEM"` (SYSTEM|LIGHT|DARK|BLACK), `bgAlphaPercent: Int = 100` (100|75|50|0), `accentIndex: Int = 0` (0..5), `largeText: Boolean = false`, `reversed: Boolean = false`.
- `MIGRATION_2_3`: one `ALTER TABLE widget_config ADD COLUMN … NOT NULL DEFAULT …` per column.
- `AppModule` uses `.addMigrations(UserDatabase.MIGRATION_2_3)` and `.fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)` only.

Steps:
- [ ] Test `migration2to3_keepsFavouritesAndWidgetConfig`:
  - Build a v2 DB file with `FrameworkSQLiteOpenHelperFactory`, using the v2 `CREATE TABLE` SQL copied from the generated `UserDatabase_Impl` at v2. Insert 1 favourite_route row and 1 widget_config row.
  - Open with Room plus the migration.
  - Assert the favourite count is 1, and the widget row has `look == "SYSTEM"`, `bgAlphaPercent == 100` and `reversed == false`.
- [ ] Implement; run the tests: PASS. Commit.

### Task 3: Pure helpers — countdown, search start offset, share text
**Files:**
- Create: `app/src/main/kotlin/app/odhod/util/QolFormat.kt`.
- Test: `app/src/test/kotlin/app/odhod/util/QolFormatTest.kt`.

**Produces:**
- `fun minutesUntil(now: Instant, departure: Instant): Int?`:
  - returns null if `departure < now − 59 s` or if it is ≥ 60 min away;
  - otherwise returns the floor in whole minutes, ≥ 0.
- `fun searchStart(now: Instant, offsetMinutes: Int): Instant` = `now + offset`. The offset is coerced to {0, 5, 10, 15}.
- `fun journeyShareText(j: Journey, from: String, to: String, directLabel: String, transfersLabel: (Int) -> String): String`. Format: `"HH:mm → HH:mm · <route1>, <route2> · <from> → <to> · <Direct|N transfers>"`.

Tests (exact values):
- `minutesUntil(t, t) == 0`.
- `minutesUntil(t, t+12m30s) == 12`.
- `minutesUntil(t, t+60m) == null`.
- `minutesUntil(t, t−2m) == null`.
- `searchStart(t, 10) == t+10m`.
- `searchStart(t, 7) == t` (invalid → 0).
- The share text for a 1-ride journey 05:25→06:04 A6330 equals `"05:25 → 06:04 · A6330 · Kranj AP → Ljubljana AP · Direct"`.

Steps: test → fail → implement → pass → commit.

### Task 4: Settings "Search from" + results countdown + share
**Files:**
- Modify: `SettingsRepository.kt` (`searchOffsetMinutes: Int = 0`, `setSearchOffsetMinutes`), `OdhodViewModel.kt` (default `selectedTime` and `runNamedRouteSearch` use `searchStart(now, offset)`), `SettingsScreen.kt` (chips Now/+5/+10/+15), `ResultsScreen.kt` (`JourneyResultCard` shows `pluralStringResource(R.plurals.departs_in_minutes, m, m)` or `R.string.departs_now` when `minutesUntil` is non-null), `TripDetailScreen.kt` (a Share icon button in the top bar → `Intent.ACTION_SEND` text/plain via `Intent.createChooser`), strings EN/SL.
- Plurals:
  - `departs_in_minutes`: EN `in %d min`; SL `čez %d min` (all quantities).
  - `departs_now`: EN "now", SL "zdaj".

Steps: implement → `:app:testDebugUnitTest` PASS → commit.

### Task 5: Widget palette model
**Files:**
- Create: `widget/WidgetStyle.kt`.
- Test: `app/src/test/kotlin/app/odhod/widget/WidgetStyleTest.kt`.

**Produces:**
- `enum class WidgetLook { SYSTEM, LIGHT, DARK, BLACK }`.
- `data class WidgetStyle(look, bgAlphaPercent, accentIndex, largeText)` plus `fun WidgetConfigEntity.style()`.
- `val WIDGET_ACCENTS: List<Long>` with 6 ARGB values: indigo `0xFF3F51B5`, amber `0xFFFFA000`, green `0xFF2E7D32`, red `0xFFC62828`, purple `0xFF7B1FA2`, slate `0xFF546E7A`.
- `data class WidgetPalette(bg: Long, text: Long, muted: Long, accent: Long, chipBg: Long)`.
- `fun resolvePalette(style: WidgetStyle, systemDark: Boolean): WidgetPalette`:
  - BLACK → bg RGB 000000;
  - LIGHT → light bg `0xF7F8FC`;
  - DARK → `0x1E1F24`;
  - SYSTEM → LIGHT or DARK depending on `systemDark`;
  - the bg alpha byte = `round(255 × pct/100)`;
  - in dark/black looks the accent is lightened (blended 40 % toward white) for contrast.

Tests:
- `black_isPureBlackOpaque`: `bg == 0xFF000000`.
- `alpha50`: `(bg ushr 24) == 128`.
- `seeThrough`: alpha byte 0.
- `system_followsDark`.
- `noTurquoiseAccent`: every accent's hue lies outside 160°–200°.
- `accentIndexOutOfRange_clampsTo0`.

Steps: test → fail → implement → pass → commit.

### Task 6: Responsive widget with style, reverse and refresh
**Files:**
- Modify: `widget/OdhodWidget.kt`, `res/xml/odhod_widget_info.xml` (`minWidth="110dp"`, `minHeight="40dp"`, `minResizeWidth="110dp"`, `minResizeHeight="40dp"`, `maxResizeHeight` none).
- Create: `widget/WidgetActions.kt` (`ReverseRouteAction`, `RefreshAction` : `ActionCallback`).

**Behaviour:**
- `sizeMode = SizeMode.Responsive(setOf(DpSize(110.dp, 40.dp), DpSize(180.dp, 110.dp), DpSize(250.dp, 200.dp)))`.
- Row count: height < 100 dp → "small" layout (next departure only, 28 sp time, "in N min", route chip); < 180 dp → 3 rows; otherwise 6.
  - `computeSnapshot` takes 6 journeys; the snapshot stores `depEpochSec` per row so the countdown is computed at render time from the `updatedAt` instant. Countdown = `minutesUntil(updatedAt, dep)`, refreshed by the existing worker.
- Text sizes ×1.2 when `largeText`.
- `reversed` swaps from/to for the search, header and open-intent.
- Header row: route text (`maxLines=1`), plus ⇄ and ↻ icons (24 dp, tinted `muted`) when width ≥ 180 dp.
  - Reverse: toggles `reversed` via `WidgetConfigDao.upsert`, then `refreshOne`.
  - Refresh: `refreshOne`.
- Colours from `resolvePalette(style, systemDark = (context.resources.configuration.uiMode and UI_MODE_NIGHT_MASK) == UI_MODE_NIGHT_YES)`.
- Corner radius 16 dp.
- Vector drawables `ic_widget_swap.xml`, `ic_widget_refresh.xml` (Material icons, Apache 2.0).
- New `contentDescription` strings EN/SL.

Steps: implement → `:app:assembleDebug` → install on the emulator, add the widget, resize it to 3 sizes, screenshot each, test the ⇄/↻ taps → commit.

### Task 7: Widget setup screen with style picker and live preview; launcher shortcuts
**Files:**
- Modify: `widget/OdhodWidgetConfigActivity.kt`.
- Create: `widget/WidgetPreview.kt` (a Compose approximation using `resolvePalette`), `shortcuts/FavouriteShortcuts.kt`.

**Behaviour:**
- Step 1: choose a favourite. When reconfiguring, preselect the existing config's favourite and style.
- Step 2: style section:
  - chip rows Look (Follow phone/Light/Dark/Black) and Background (Filled/75 %/50 %/See-through);
  - 6 accent swatch circles (48 dp touch target, selected = check icon);
  - Large-text switch;
  - live preview card (sample rows from the real next departures if loaded, else placeholder times "--:--");
  - "Save / Shrani" button → upsert → `refreshOne` → `RESULT_OK`.
- `FavouriteShortcuts.update(context, favourites: List<FavouriteRouteEntity>)`:
  - dynamic shortcuts for the first 3 favourites (id `fav_<id>`, short label `"<from> → <to>"` truncated to 25 chars, icon `R.mipmap.ic_launcher`);
  - intent = `MainActivity` with `EXTRA_WIDGET_FROM`/`EXTRA_WIDGET_TO`, action `Intent.ACTION_VIEW`.
  - Called from the ViewModel `init`, collecting the favourite-routes flow.

Steps: implement → build → emulator check (configure a widget in Black + Filled, then reconfigure it to Light + 50 %; long-press the app icon to see the shortcuts) → commit.

### Task 8: Version, full verification, upgrade test, release
- [ ] `versionCode = 2`, `versionName = "1.1.0"`.
- [ ] `.\gradlew.bat :pipeline:test :core:routing:test :app:testDebugUnitTest :app:lintRelease`: all green.
- [ ] Upgrade test on `hermes`:
  1. Install the v1.0.0 release APK.
  2. Add a favourite (Kranj AP → Ljubljana AP) and a widget.
  3. `adb install -r` the v1.1.0 signed APK.
  4. The favourite and the widget still exist, and the widget shows the Follow-phone style.
- [ ] Airplane-mode check: search works; Black theme screenshot; widget screenshots in 3 sizes × Black/Light.
- [ ] `:app:packageReleaseApk` → `Odhod-v1.1.0.apk` (the `packageReleaseApk` task already names it after versionName), then `apksigner verify` with the same cert digest `9a9c3900…736e`.
- [ ] `gh release create app-v1.1.0 … --latest` with notes; verify the download sha.
- [ ] Commit, push, report.
