# Engineering Decisions — Odhod

Small judgment calls made during the build, each with a one-line rationale. Major architectural decisions live in [BUILD-PROMPT.md](BUILD-PROMPT.md).

## Phase 0
- **Default Git branch `main`**: Initialized with `git init -b main` instead of Git's system default (`master`) so the repository matches the nightly workflow requirement (`data/last-run.json` committed to `main`).
- **Repo-local Git author identity**: Global `user.name`/`user.email` were unset, so repo-local identity was set to `Tibos <189468068+Itsmetibo@users.noreply.github.com>` (from `gh api user`) to avoid committing a personal/school email into a future public repo.
- **Gradle wrapper seeded at 9.2.1**: Generated the Phase 0 wrapper using the locally cached Gradle 9.2.1 distribution (`~/.gradle/wrapper/dists/gradle-9.2.1-bin`) to avoid downloading a large distribution in Phase 0; Phase 1 will verify the exact stable AGP/Kotlin/Gradle compatibility matrix and bump the wrapper if needed (e.g., to Gradle 9.6+ for AGP 9.5).
- **`local.properties` generated for Android SDK**: `ANDROID_HOME` is unset on this PC, so `sdk.dir` was written to the gitignored `local.properties` pointing to `%LOCALAPPDATA%\Android\Sdk`.
