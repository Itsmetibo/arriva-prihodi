# Arriva Prihodi

**Arriva Prihodi** is an offline-first Android app for searching scheduled **Arriva Slovenija** bus trips from A to B across Slovenia, including automatic transfers. It compiles the official national DUJPP GTFS timetable feed every night into a compact SQLite database (`odhod.db.gz`) that phones download when updated and query completely offline.

> **Disclaimer / Opozorilo:** Arriva Prihodi is not an official Arriva app. / Arriva Prihodi ni uradna aplikacija družbe Arriva.

## Data Source & Licence
- **Source:** Official national public transport GTFS feed from [DUJPP](https://dujpp.si/gtfs/dujpp-ijpp.zip) (listed on nap.si), filtered strictly to Arriva Slovenija routes.
- **Data licence:** The compiled database assets published under the [`data-latest`](https://github.com/Itsmetibo/arriva-prihodi/releases/tag/data-latest) prerelease (`odhod.db.gz` and `manifest.json`) are a derived dataset licensed under **CC BY-SA 4.0**.
  - *Vir podatkov: DUJPP (nap.si), licenca CC BY-SA 4.0*
  - *Data source: DUJPP (nap.si), licensed CC BY-SA 4.0*
- Map tiles in the app use OpenFreeMap (*© OpenStreetMap contributors, OpenFreeMap*).

## Releases
- **Timetable data (nightly):** Published automatically to the [`data-latest`](https://github.com/Itsmetibo/arriva-prihodi/releases/tag/data-latest) prerelease.
- **Android APKs:** Signed sideload releases (`ArrivaPrihodi-v*.apk`) are published under `app-v*` release tags.

## Privacy
Arriva Prihodi collects **zero** user data: no accounts, no analytics, no ads, no crash uploaders, and no Google Play Services location APIs. All trip searches, favourites, recents, reminders, and widgets run locally on your phone; network access is limited to checking GitHub Releases (timetable data and app releases) and loading map tiles when you open the map.
