# Odhod v1.1.0 — widget styles, black theme, quality-of-life (design)

Approved by the user on 2026-12-17 ("Yes, build it").

## Intent
The user installed v1.0.0 on their phone. They want the home-screen widget to be adjustable (size) and recolourable, especially a black mode and a filled background, plus more settings (light/dark/black) and everyday conveniences.

## Goals
- **Size-responsive widget:** small (next bus only, large type, "in N min"), medium (3 departures), tall (up to 6).
- **Per-widget style, chosen in the setup screen with a live preview and changeable later (the widget is reconfigurable):**
  - look: Follow phone / Light / Dark / Black;
  - background: Filled 100 % / 75 % / 50 % / See-through;
  - accent: 6 swatches;
  - text size: Normal / Large.
- **Widget buttons:** ⇄ reverse direction, ↻ refresh.
- **App theme:** System / Light / Dark / Black (pure #000 backgrounds). Wallpaper colours (dynamic colour) can be switched on or off.
- **"Search from" offset:** now / +5 / +10 / +15 min.
- **Countdowns:** "in N min" on result cards.
- **Launcher shortcuts:** the top 3 favourite routes.
- **Share a journey as text.**

## Non-goals and anti-goals
- No turquoise accent (no Arriva branding).
- No invented data in shared text or on the widget.
- No network use.
- No breaking of existing favourites or widgets: the Room migration must keep data.
- Strings in EN + SL with full plurals.

## Approaches
1. **Chosen:** widget style stored per widget in the Room `widget_config` table (new columns, migration v2→v3), and rendered with Glance `SizeMode.Responsive`. Style survives app updates, and each widget can differ.
2. Store the style in Glance per-widget DataStore state. Simpler, but the setup screen is a separate activity, and it would need a migration path anyway. Rejected.
3. One global widget style in app settings. Simplest, but every widget would look the same. Rejected: the user asked for adjustable widgets.

## Left to the builder
Exact swatch colours, size breakpoints, icon choice and string wording.
