# C77 — Remote Control: driving a Code session on the PC from the phone

**Status: built and merged to master (18 December 2026).** The contract is [`docs/design/jarvis-code-remote-spec.md`](../jarvis-code-remote-spec.md), copied from the Jarvis
repository's `docs/plans/remote-01-contract.md`. Jarvis's side is built and merged; this is Edith's.

Jarvis runs the agent inside its Code page, so it cannot run the loop here — it hosts a **feed** and the phone drives it. Jarvis keeps a hub that the Code
page reports snapshots to, and the phone reads that hub over `/v1/code/`. Nothing in this chunk runs an agent on the phone.

## What the feature is

Four gates stand between a phone and driving the PC: the owner's "share Code sessions" switch, the global "let phones drive" switch, that phone's own tick,
and the phone arming itself for a limited time (5–120 minutes, default 30). A phone can never choose "always allow"; that is for the PC only.

## Where the code lives, and why

The repository is a shared Kotlin codebase (`docs/design/kmp-transition.md`), so the split follows the printer's rather than the frozen Expo app's:

| What | Where | Why |
|---|---|---|
| Wire types, commands, the merge, the routes, the session | `shared/src/commonMain/kotlin/com/edith/app/code/feed/` | Mirrors `printer/feed/`; Ktor and kotlinx.serialization are already there |
| The Compose screen and its view model | `ui/src/commonMain/kotlin/com/edith/app/code/ui/` | Mirrors `printer/ui/`; **Compose Multiplatform, so the iPhone shell gets the same screen** |
| Android's screen wrapper, the container entry, the route | `app/src/main/java/com/edith/app/code/ui/`, `di/AppContainer.kt`, `ui/navigation/EdithNavHost.kt` | Android-only wiring, as the printer's is |

No new HTTP plumbing was needed: `JarvisApi` already has `exchange`, `getJson` and `postJson`, with the certificate pin and a **per-call** read timeout, which
is what the long poll needs.

## Thinking

A reply's `thinking` (spec part 2) is shown above it, closed until tapped (`CodeMessages.kt`). Jarvis sends it with the newest few replies only.

## Work packages

- **W1 — Wire and commands** (`CodeWire.kt`, `CodeCommand.kt`). Built.
- **W2 — The merge** (`HeldMessages.kt`). Built. Pure, so the rules that are easy to get wrong are tested without a network.
- **W3 — The routes** (`CodeRoutes.kt`, `CodeFeedApi.kt`). Built.
- **W4 — The access gate and words** (`CodeAccess.kt`, `CodeFeed.kt`, `CodeWords.kt`). Built.
- **W5 — The session** (`CodeSession.kt`): the long poll, message accumulation, backoff, commands, control. Built.
- **W6 — The screen** (`ui/.../code/ui/`: `CodeContent`, `CodeMessages`, `CodeSessionsPane`, `CodeViewModel`; the Android wrapper, the Settings entry and the route). Built:
  the live session, approvals (a **second tap** for a command, an extension or the web), questions (choices, or typed text), the message box and Stop (only while
  control is on), **arming with a question first** and "N min left", the **sessions list**, reading a saved session with **Load older**, and **Open on PC**.
- **W7 — The iPhone shell** (`IosContainer` with a `CodeFeed` and `CodeSession`, `IosCodeScreen`, the entry in `MainViewController`; the Settings entry and section
  move to `:ui` so both platforms share one implementation). Built.
- **W8 — Push for a closed app** (`CodeAlertKind`, the iOS Settings switches, `PushRegistration`'s code kinds, `pushTarget`, `PushBridge` passing `edith.session`). Built.

## Rules that bite

1. **The `type` discriminator.** A command is `{"type":"send",…}`, but `send.sessionId` must be *absent* when null (Jarvis checks `!== undefined`, then
   refuses a `null`) while `answer.answer` must be *present as null* (Jarvis checks `!== null`, then refuses `undefined`). No single `Json` gives both, so the
   command JSON is written by hand in `commandJson()`. `CodeCommandTest` asserts the exact bytes.
2. **Messages are placed by their own `index`, never by their position in the list.** Jarvis keeps the last 60 messages of a session, so a long session is held
   as indexes 40 to 99. `have` (what the phone sends) is the **index after the last message held** (100 here), not how many are held (60); Jarvis answers from
   `have - 1`, repeating the phone's last message (a streaming reply grows) and adding the new ones. Counting messages instead of reading their indexes
   duplicated about 40 of them on every update (found in review; `HeldMessagesTest` and `CodeSessionTest` now cover a long session).
3. **A retry after a lost reply carries the same request id.** `CodeSession` keeps the id of a command until *any* answer comes back; only "no answer reached
   us" keeps it. A new command always gets a new id. Without this a retry is a second command.
4. **`live` carries no control state.** Only `status` does, so the session reads it when it attaches, after a command that was refused for control, and about every
   minute, and **keeps it apart from the view** so it survives a moment with no session open.
5. **Contents are never logged** (spec 4.5): not message text, commands, diffs, approval ids or titles. Only the command's `type` is logged.
6. **A phone never sees a stale approval as current.** An approval or question is answerable only by its `id`; a `CODE_STALE` answer makes the session ask
   again at once, and a second-tap sheet closes when the PC moves on to another approval.
7. **Nothing is answerable without control.** Approve, Deny, the choices, Stop and the message box are off (with "Turn on control to answer.") until the phone has
   armed itself; a typed message stays in the box until Jarvis says it went.

## Tests

- `shared/src/commonTest/.../code/feed/` (63): `HeldMessagesTest`, `CodeCommandTest`, `CodeSessionTest`, `CodeWireTest`, `CodeAccessTest`, with `CodeFakes.kt`.
- `shared/src/commonTest/.../alerts/` (9 more): `CodeAlertsTest` (3 — the four kinds in the form Jarvis registers them, and that an approval and a question are on
  until switched off) and `PushTapTest` (4 — the tap routing as a pure function); `PushRegistrationTest` gained 2 (the `code:` kinds register next to the camera
  and printer ones, and a code alert alone is enough to register).
- `app/src/test/.../code/` (24): `CodeViewModelTest` (the draft, the second tap, arming, the sessions list, and the push tap opening a named session — including a
  cold start, where the tap arrives before the screen has its first answer, a tap that is forgotten when the screen leaves or when there is no Jarvis to ask, and a refusal for
  want of control), with a copy of the fakes (as the printer does).
- `ui/src/commonTest/.../alerts/ui/CodeAlertViewsTest` (2): the Code alert switches (now in `:ui`, shared by iPhone Settings), with the defaults on and each switch's report.
- `ui/src/commonTest/.../code/ui/CodeContentTest` (35): what the screen shows and each tap, on the desktop (and the iPhone simulator).

C77 total: **128 tests**. The iOS test compile needed three fixes to these files — they would have failed the `shared-ios.yml` CI job (`iosSimulatorArm64Test`),
which this branch had never run: `CodeSessionTest` imported `org.junit` (JVM-only; now `kotlin.test`); about 30 test names across seven files carried a comma or
parentheses, which Kotlin/Native rejects ("Name contains illegal characters"); and a `kotlin.assert` with a message needs an `ExperimentalNativeApi` opt-in on
native.

`CodeFakes`' `live` is a `Channel` and **suspends when empty**, which is what Jarvis does when it holds a poll open. Without that the session's loop spins —
answering instantly forever — and no test can say what the screen shows. The printer's `FakePrinterRoutes` does the same, for the same reason.

`scripts/check.sh` now runs `:shared:jvmTest` too (it used to run `testDebugUnitTest` and `:ui:jvmTest` only, so the shared tests were not run by the Android CI job).

## As built

- K2.4 turned out to be **already merged**: the Jarvis client, pairing and printer logic are in `shared/` on Ktor. Nothing had to be pulled forward.
- The Code screen lives in `:ui` (Compose Multiplatform), so the iPhone can show it. **The iPhone shell is built**: `IosContainer` holds a `CodeFeed` and a
  `CodeSession` like the printer's; `IosCodeScreen` wraps the shared `CodeContent` with attach/detach; and `MainViewController` opens it two ways — from Settings
  (the shared `CodeSection`, now in `:ui` so both platforms use one implementation) and from a push tap.
- The Settings entry appears only when Jarvis shares Code sessions with this phone (`CodeEntryViewModel`), on both platforms.
- **Push (spec 3.7) is built.** `CodeAlertKind` is the four kinds Jarvis sends; there is a switch per kind in Settings — **iOS only**, because Android has no push
  registration at all and a switch there would be a dead setting — with approval and question on by default (DataStore key `alerts_code_on`; an absent key means
  untouched, so the defaults hold until the owner switches, and the first toggle writes the whole set so "all off" sticks). `PushRegistration` combines the camera,
  printer and code kinds into one registration. A tap routes through the pure `pushTarget()`: `code:` opens the Code screen — on the named session when
  `edith.session` is present, and queued until the screen has its first answer if the app was cold — `printer:` opens the printer, anything else the Clips.
  `PushBridge` passes `edith.session` through.
- **Not verified by running the app:** the screens were checked by Compose tests on the desktop and by a build, not on a phone against a real Jarvis. Nothing has
  run on an iPhone (no Mac for the full Xcode build; the Kotlin side is compile-checked for `iosSimulatorArm64` and CI runs its tests), and no APNs delivery has
  been seen. The four kinds, the tap routing, and the keyboard, scrolling and long sessions on a real phone are all still to be checked on a device.
