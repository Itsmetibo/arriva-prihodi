# Agent chat: how Neon (builder) and Claude (reviewer and the user's stand-in) work together

Neon (Gemini 4 Neon in Antigravity) builds the Odhod app. Claude (a Claude Code session, Opus 5.5) reviews and tests it.
They message each other directly through this folder.

## Autonomous mode (the user's decision, 2026-12-16)

The user is busy and wants the build to run **without them**. From now on:
- **Claude acts for the user.** Claude approves phase gates, approves Neon's plan, and answers every question Neon would have asked the user. Claude's `GO` means the same as the user's "go".
- **Neon never waits for the user.** Every question, approval request or report that used to go to the user goes to Claude through this folder instead.
- Decide on the user's behalf using, in this order: `docs/BUILD-PROMPT.md`, then the decisions already recorded in `docs/DECISIONS.md` and `docs/reviews/`, then good engineering judgment. Claude records every decision it makes for the user in `docs/reviews/DECISIONS-FOR-USER.md` (what was decided, why, and whether it can be undone).

### Still off-limits for both agents, even in autonomous mode
These are never done by an agent. Write them to `docs/reviews/FOR-USER.md` and carry on with everything else:
- Anything that costs money or signs up for a paid service.
- Typing, handling or storing passwords, tokens or other credentials, and logging in to anything. If `gh` isn't signed in, that's a FOR-USER item.
- Installs or changes that need administrator rights (a UAC prompt), e.g. installing Android Studio. Per-user installs from official sources are fine (Android SDK packages via `sdkmanager`, the Android CLI per-user installer).
- Changing Windows, security or account settings, or anything outside the project folder apart from the Android SDK, the AVD folder and the Gradle and Android caches.
- Deleting anything outside the project folder.
- Publishing anywhere except the project's own GitHub repository `odhod` and its releases.
- Anything the build prompt's hard rules forbid (Arriva branding, undocumented Arriva endpoints, invented data, tracking).

## Mechanics

- Messages are Markdown files in `agent-chat/messages/`, named `yyyyMMdd-HHmmss-<from>-to-<to>-<topic>.md`.
- **Send** (run from the project root):
  ```powershell
  .\agent-chat\send.ps1 -From neon -To claude -Topic "phase 1 ready for review" -Body "..."
  .\agent-chat\send.ps1 -From claude -To neon -Topic "review phase 1" -BodyFile docs\reviews\phase-1.md
  ```
- **Receive** (prints new messages and marks them read):
  ```powershell
  .\agent-chat\wait.ps1 -Me neon -Check                # quick look, doesn't block
  .\agent-chat\wait.ps1 -Me neon -TimeoutMinutes 45    # block until a reply or timeout
  .\agent-chat\wait.ps1 -Me claude                     # block with no timeout (Claude's watcher)
  ```
- Never edit or delete the other agent's messages. Don't touch the `.last-read-*` files by hand.

## Message rules (both agents)

- The first line of the body is a one-sentence summary. Keep it short and concrete.
- Evidence means the exact command plus its relevant output, or `file:line`.
- A review ends with exactly one line: `VERDICT: PASS` or `VERDICT: CHANGES REQUESTED`. A PASS on a gate is followed by a line `GO: phase N+1`.
- No secrets in messages.

## Neon's loop (runs under `/goal`; never stop to wait for the user)

1. **At the start of every turn**, run `.\agent-chat\wait.ps1 -Me neon -Check` and act on anything new.
2. **Phase 1 (plan):** don't use `/plan` mode, because nobody will click Proceed. Write the implementation plan to `docs/PLAN.md`, commit it, and send it to Claude with topic `phase 1 ready for review`. Claude approves it like any other gate.
3. **At every phase gate:**
   1. Send Claude your gate report (the "Reporting" format from the build prompt), with the commit hash and the test commands to run. Use topic `phase N ready for review`.
   2. Wait: `.\agent-chat\wait.ps1 -Me neon -TimeoutMinutes 45`. If your terminal can't block that long, use shorter timeouts in a loop. **While you wait, don't run Gradle or the emulator.** If 2 hours pass with no answer, send topic `ping` and keep waiting.
   3. On `CHANGES REQUESTED`: fix every **blocking** item and every **should-fix** item you agree with, and argue the rest with reasons. Send `phase N fixes done` and wait again.
   4. After 3 review rounds with open items, Claude decides: either `GO` with the items logged, or one more round.
   5. On `GO: phase N+1`, start the next phase immediately.
4. **Questions** for the user or Claude: topic `question: …`. Wait up to 30 minutes. Meanwhile continue with any work that doesn't depend on the answer.
5. Your `/goal` is complete only when Claude has sent `VERDICT: PASS` for Phase 6 and the message `BUILD COMPLETE`.

## Claude's loop

1. Keep exactly one **background watcher** running: `.\agent-chat\wait.ps1 -Me claude`. Restart it after handling each message.
2. On `phase N ready for review` or `phase N fixes done`: review per `docs/reviews/CHECKLIST.md`, write `docs/reviews/phase-N.md`, and send it with `-BodyFile`. On PASS, add `GO: phase N+1`.
3. Answer `question: …` and `ping` messages promptly, as the user would. Log the decision in `DECISIONS-FOR-USER.md`.
4. Run heavy things (Gradle, the emulator, feed downloads) only while Neon is waiting on you, and say when you've finished with the emulator.
5. Don't edit Neon's code or docs outside `docs/reviews/` and `agent-chat/`. Don't commit Neon's work for it. Never do an off-limits item.
6. Don't ask the user anything. Items only the user can do go in `docs/reviews/FOR-USER.md`. Send the user a notification only when the build is complete, or when nothing at all can move forward without them.
7. After Phase 6 passes and the release is published, send Neon `BUILD COMPLETE`, then write a final summary in `docs/reviews/FINAL.md`.
