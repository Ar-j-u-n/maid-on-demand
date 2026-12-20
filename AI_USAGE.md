# AI usage

## Tools and models

- **Claude Code** (Anthropic's coding agent), run from the VS Code extension, with **Claude Opus 5.5**
  (`claude-opus-5-5`). It read and wrote files, ran Gradle, `xcodebuild`, `adb` and `simctl`, and looked
  at screenshots from the Android emulator and iOS simulator.
- For larger batches, Claude Code ran **parallel sub-agents** (the same model), each in its own copy of the
  projects, then merged their work with a script that refuses to overwrite anything changed on both sides. The
  built-in backend and the "Choose your professional" screens were built this way, in parallel.
- No other AI tools or code generators were used. The project skeleton (Gradle wrapper, `iosApp/` Xcode
  shell) was copied from JetBrains' public `KMP-App-Template` and then adapted. The app icons are our own,
  drawn by `scripts/app_icons.py`.
- Committed agent instructions: [`CLAUDE.md`](CLAUDE.md). It holds build commands, architecture rules and
  the money-safety invariants that any agent (or person) changing the code must keep.

## What was delegated, and what was reviewed

| Work | Who did it |
|---|---|
| Requirements and scope (the brief), "no Git" constraint | Developer |
| Toolchain choice (Kotlin 2.5, CMP 1.13, AGP 9.5, compileSdk 37.2), module layout | Claude Code, after reading the JetBrains template and the installed SDKs |
| Architecture, built-in backend, checkout state machine, all Kotlin and Compose code | Claude Code |
| Unit tests (516 in the apps, 541 in the server) and running them on JVM and iOS simulator | Claude Code |
| Manual end-to-end checks on a Galaxy S23, an Android 16 emulator and the iOS 26 simulator, via adb, uiautomator and screenshots | Claude Code |
| Product direction (layouts like the apps customers know, the partner app, tracking, start rules), design approval (icons, pages) | Developer |
| README, DESIGN, this file | Claude Code (first draft) |
| Code review, product decisions, final acceptance | Developer (see notes below) |

### Developer review notes

_To be completed by the developer: what you read line by line, what you changed, and what you accepted
on the strength of the tests._

## Key decisions (and why)

1. **Hold, then pay, with a separate idempotency key for each.** A slot is secured before money moves,
   and every failure is clearly either "nothing charged" or "charged, slot safe".
2. **Never re-pay when the outcome is unknown; poll instead.** Timeouts and bank-pending payments go to a
   status check. Pay stays disabled until the outcome is definite.
3. **A fake network layer that can lose responses after the server has done the work.** Without it,
   idempotency can't be shown to matter. Tests prove a lost response plus a retry with the same key
   charges once.
4. **An injected `AppClock` fixed to IST, tied to the coroutine test scheduler in tests.** Holds, bank
   delays and backoff run in virtual time. Checked on a device set to New York time.
5. **Checkout state as a serialisable snapshot in `SavedStateHandle`.** Process death mid-payment resumes
   by checking status. This was verified on Android with `am kill`.
6. **No DI framework or expect/actual.** The only platform piece is a key-value store passed in at startup.

## Where the AI was wrong, and how it was caught

Verification found these, not review of the AI's own claims:

- Test names with commas compile on the JVM but not on Kotlin/Native. Caught by running the tests on the
  iOS simulator target; the names were fixed.
- Checkout tests first ran the engine in `backgroundScope`, which `advanceUntilIdle()` doesn't drive.
  11 tests failed; the test scope was fixed, not the production code.
- A ViewModel test asserted "busy" after the zero-latency fake had already finished. The assertion was
  wrong and was removed.
- The first process-death check on the emulator was invalid: a second `am start` stacked a new activity on
  the restored one. It was redone with `am kill` and a launcher relaunch, and then passed.
- Copy issues seen in screenshots were fixed: "Details are locked" shown after a finished checkout, and
  the professional's name duplicated in the profile title.
- Layout faults that only showed on a real screen, all fixed after a device check: a four-option time-of-day
  control that cut "Afternoon" off, start times wrapping onto two lines, a tip row where the first chip pushed the
  others off screen, and refund deadlines already in the past shown at checkout (now filtered, with a test).
- An "isn't responding" report on the emulator was traced, from the system's stack dump, to the emulator running
  out of memory, not to app code: no app frames were on the stalled thread.
- The kotlinx-datetime 0.9 deprecations (`TimeZone.of`, `toInstant` without a transition handler) were
  replaced with the new APIs.
