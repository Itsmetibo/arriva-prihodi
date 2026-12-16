# Things only you can do

The agents carry on without you. These items need you, whenever you have time. **Blocking** marks the point at which the build stops without the item.

| # | Added | Item | Needed by | Status |
|---|---|---|---|---|
| 1 | 2026-12-16 | **Install Android Studio** (needs admin/UAC). Open it once so it finishes SDK setup, and check that the `hermes` emulator appears in Device Manager (build prompt Part A, step 1). | Phase 6 asks you to confirm the project opens and runs in Android Studio. Phases 1–5 can go ahead without it. | Open |
| 2 | 2026-12-16 | **Keep the PC from sleeping while the build runs.** My request to hold the PC awake was refused by the app's permission check. Either turn on **"Keep awake for this session"** in this Claude session's title-bar menu, or leave the PC on mains power with sleep off while you're away. If the PC sleeps, the build just pauses. | Whenever you leave the PC alone | Open |
| 3 | 2026-12-16 | **Confirm Android Studio sync** once the project is ready (Neon will say when). | Phase 6 definition of done | Later |
| 4 | 2026-12-16 | **Back up the release keystore** once Neon creates it (`%USERPROFILE%\.odhod\release.jks`, password in your password manager). If it's lost, friends can't update the app. | After Phase 6 | Later |
