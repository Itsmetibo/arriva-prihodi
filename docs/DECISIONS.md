# Engineering Decisions — Odhod

Small judgment calls made during the build, each with a one-line rationale. Major architectural decisions live in [BUILD-PROMPT.md](BUILD-PROMPT.md).

## Phase 0
- **Default Git branch `main`**: Initialized with `git init -b main` instead of Git's system default (`master`) so the repository matches the nightly workflow requirement (`data/last-run.json` committed to `main`).
- **Repo-local Git author identity**: Global `user.name`/`user.email` were unset, so repo-local identity was set to `Tibos <189468068+Itsmetibo@users.noreply.github.com>` (from `gh api user`) to avoid committing a personal/school email into a future public repo.
- **Gradle wrapper seeded at 9.2.1**: Generated the Phase 0 wrapper using the locally cached Gradle 9.2.1 distribution (`~/.gradle/wrapper/dists/gradle-9.2.1-bin`) to avoid downloading a large distribution in Phase 0; Phase 1 will verify the exact stable AGP/Kotlin/Gradle compatibility matrix and bump the wrapper if needed (e.g., to Gradle 9.6+ for AGP 9.5).
- **`local.properties` generated for Android SDK**: `ANDROID_HOME` is unset on this PC, so `sdk.dir` was written to the gitignored `local.properties` pointing to `%LOCALAPPDATA%\Android\Sdk`.

## Phase 1
- **Additive transfer-time rule (`dep >= arr + walkSeconds + minTransferSeconds`)**: Applied uniformly to every transfer between distinct trips (both same-stop transfers where `walkSeconds = 0` and walking transfers, including same-station cross-street walks), while initial origin walks ("My location") and final walks to destination do not add `minTransferSeconds`; prevents zero-buffer transfers after walking and ensures identical semantics between `:core:routing` and the reviewer's CSA oracle.
- **Footpath distance & duration rounding**: Walking distance is `round(haversineMeters * 1.3)` (Earth radius 6,371,000 m), duration is `0` when `meters == 0` else `ceil(meters / 75.0) * 60` seconds (4.5 km/h rounded up to whole minutes); both directions stored with no self-loops; all same-station pairs stored with `same_station = 1` and exempt from `maxWalkMeters`.
- **Service-day bitset layout**: Indexed `0..numDays-1` from `feed_start` to `feed_end` inclusive, LSB-first (`byteIndex = dayIndex / 8`, `mask = 1 shl (dayIndex % 8)`), for direct bit testing in Kotlin and Python.
- **Cross-day DST-safe RAPTOR indexing**: Active trips from service days `{D-1, D, D+1}` are projected onto a single query epoch anchored at `serviceDayStart(D)` using each service day's exact `noon minus 12 h` start in `Europe/Ljubljana`, and scanned per `(pattern, serviceDay)` FIFO slice so DST 23 h / 25 h days and midnight crossings never violate binary-search monotonicity.
- **No `sqlite-jdbc` leakage into `:app`**: `:core:routing` exposes a `TimetableSource` abstraction and keeps `sqlite-jdbc` strictly on `testImplementation` and a dedicated `cliRuntime` configuration for `:core:routing:run`, so `:app` uses only platform `SQLiteDatabase`.
- **Kotlin `2.4.21` with AGP `9.5.3` + KSP `2.3.15` + Hilt `2.61` + Gradle `9.6.0`**: Verified compatible stable toolchain (KSP 2.3.15 officially supports Kotlin `2.2.10`–`2.4.x`, avoiding bleeding-edge `2.5.0` KSP risk); Gradle wrapper will pin `distributionSha256Sum`.
- **Target `compileSdk = 36` (pending Phase 1 gate confirmation)**: Uses already-installed `android-36` platform with `compose-bom 2026.06.01` (`ui 1.11.4`, `material3 1.4.0`) and `core-ktx 1.18.0`, avoiding downloading `platforms;android-37` unless Claude opts in.
- **Per-app language via `AppCompatActivity` + `AppCompatDelegate.setApplicationLocales`**: Ensures the language switcher works identically across `minSdk 26` through `targetSdk 36` alongside `android:localeConfig`.

