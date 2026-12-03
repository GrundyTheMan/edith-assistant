# Printer page: the plan to reach parity with Jarvis (written 28 November 2026)

**Goal.** Everything Jarvis's Printer page can do, Edith's Printer page can do, at home and away, with Jarvis still the only implementation of the printer's logic
(`jarvis-printer-feed-spec.md` part 1: Edith draws state and sends typed commands; she never builds G-code). This plan lists what is missing, in what order to build
it, who builds each piece (Edith, or Jarvis first), how each piece is checked, and what the owner has to decide.

**Status of this document.** A plan, not a commitment: nothing in it is built. It was made by reading Jarvis `origin/main` (28 November, through `967aa1f`) and this repo's
code. Where a fact could not be checked it says so.

## 1. Where Edith's Printer page stands

Built (C39 stages 1 to 3, K3.4, K3.7), shared by Android and the iPhone, **never tried on a phone against the real printer**:
Status, Camera (snapshot polling), Temperatures with a chart and presets, Toolhead, Fans and light, Limits and retraction, Sensors, Filament slots, Macros (grouped, with
parameters), Files (detail, Print, Delete, Add to queue, Upload), Objects, Queue, History, Console with history, System, Bed mesh; the Controls switch and the confirm
sheet; `printer_control` in chat. The Home tile and `printer_status` fall back to Jarvis when the printer is not reachable directly.

**Not built although Jarvis already serves it** (the routes exist since the 18 November J-series, so these are Edith-only work):

| Item | Jarvis route (done) | Edith today |
|---|---|---|
| Print alerts (finished, failed, paused, Klipper stopped, error) | `GET /v1/printer/events` | `PrinterFeedApi.events` exists; no watcher, no notification, no Settings row (E12) |
| Recordings (time-lapses) | `recordings`, `recordings/info`, `recordings/video` | wire types only; no card (E13) |
| Live moving camera | `camera/{id}/stream` (MJPEG, at most 2 at once) | snapshot polling only (E14) |
| Taps on the printer's own screen | `command` kind `screenTap` | command type exists; no screen view with taps (E14) |

## 2. What Jarvis added on 28 November, and whether a phone can reach it

Jarvis classifies every Printer-page channel in `src/main/feed/printerParity.ts` and fails its tests if one is unclassified. Everything new since the J-series was
marked **`pc-only` for now**, with the note that a phone route needs a line in the Edith spec first. So most of the gap needs **Jarvis work first**.

| # | New in Jarvis (commit) | What it is | Phone route today | Edith work |
|---|---|---|---|---|
| 1 | Camera by default, not the screen (`5f1229d`, `6b2447b`) | `chooseCamera`: the picked one, else the saved webcam, else the first webcam, else the screen; the Home printer card keeps the webcam's picture | the camera list is already served | Edith's `startCamera` takes `cameras.firstOrNull()`: change to the same rule |
| 2 | Pressure advance command and per-preset values (`7314fa6`) | new command kind `pressureAdvance {advance, smoothTime}`; presets may carry `pressureAdvance` and `smoothTime` | **yes** (`printerWire.ts` accepts the kind) and the server keeps a preset's value when a phone saves presets | add the command (`PrinterCommand`), a control on the Temperatures card, the two preset fields in the editor |
| 3 | Time-left estimate corrected by past prints (`fd828b7`) | `print.timeLeftScale` marks an adjusted estimate | the state is passed through; `timeLeft` is already adjusted | show "about (adjusted)" when `timeLeftScale` is present (check the Kotlin wire copy ignores or reads the field) |
| 4 | Cards can be rearranged by dragging (`f442009`) | layout kept on the PC | none needed | an Arrange mode on the Printer page like the Today tab (K8.2), order kept on the phone |
| 5 | Calibration card (`694293a`) | pressure advance, probe, bed screws, stepper drivers, endstops, boards, tuning values; read on demand because drivers are read over their wire | **no** (`calibration`: pc-only) | route first, then a card |
| 6 | Bed-leveling helper (`ac62b10`) | runs `SCREWS_TILT_CALCULATE` (a macro: homes and probes), lists each screw with the turn to make, keeps a small history of the worst deviation | no route needed for the run (macro command exists); the results come from `calibration` | after 5: guided card, the history is phone-local |
| 7 | Checks before a print and what a restart would forget (`b18ae6a`) | `printerChecks(state, calibration)` warnings on Start, on Status and before Restart | **no** | Jarvis should serve the list (do not port the rules); Edith shows it |
| 8 | Maintenance reminders, print costs, how prints ended (`f98ad99`) | intervals by print hours and filament metres, "Done" marks, filament price and watts, history insights | **no** (`setTracking`: pc-only) | routes (read; write is an owner decision), then a Maintenance card and richer History |
| 9 | More alerts (`490988a`) | bed has cooled, a stepper driver fault or heat, each print's last picture kept | **no**: new event kinds and the picture are desktop-only | new event kinds in `events`, a picture route, Edith notification text |
| 10 | Print watch (`22f8828`) | a local vision model checks the camera during a print; alerts on a problem | settings and the model list stay on the PC (`pc-only`) | receive its alerts (item 9's mechanism); show status read-only if Jarvis serves it |
| 11 | Queue start reminder (`967aa1f`) | a reminder at a chosen time to start the queue | no | the reminder should reach the phone as an event; where it is set is an owner decision |
| 12 | Chat gets history and calibration; Plan my day knows a running print (`4fa7556`) | Jarvis's chat tools | not applicable to Edith directly | Edith's chat should gain read-only `printer_history` and `printer_calibration` once 5 and 8 have routes |

Deliberately **not** on the phone, unchanged: the printer's address and API key, the SSH key for recordings, forgetting or testing the connection (`pc-only`).

## 3. Principles for the work

1. **Jarvis computes, Edith draws.** Checks, adjusted times, insights and alert wording come from Jarvis; Edith does not port `printerChecks.ts`, `printerTimes.ts` or the alert rules.
2. **A line in the Edith spec before any new route** (Jarvis's own rule). Each Jarvis-side package starts with a numbered addition to `jarvis-printer-feed-spec.md` (a new part 16), the Jarvis session builds it and tests it against `e2e/fakeMoonraker.ts`, then Edith builds against `scripts/fake-jarvis.mjs` extended the same way.
3. **Safety is unchanged.** Every command still goes through Controls (the arm switch that turns itself off) and the confirm sheet; nothing here sends G-code. The first real-printer action of any new control needs the owner's approval for that exact action (`printer.md` 0.2).
4. **No new live load by default.** Calibration and checks are read when their card or the Print button is opened, not polled. The live stream is used only while its card is open and the page is on screen.
5. **A standing parity test on the Edith side**: a test that lists every channel in Jarvis's parity table and fails when one is unclassified in Edith's own table (the iOS audit already does this for the Expo app, `ios-app/src/audit.test.ts`). It is the check that this document does not rot.
6. **Public repo:** fixtures and docs use placeholders; no real printer address, no screenshots of the owner's printer files with personal names.

## 4. Phases

Sizes: S under a day, M one to three days, L more. Each package is its own small PR. Checks marked **owner** need the phone and (where it says so) the real printer.

### Phase A: what the feed already serves (Edith only; start now)

| Package | Work | Size | Check |
|---|---|---|---|
| **A1 Camera default** | `chooseCamera` rule in `PrinterCardData.startCamera`, in the Camera card's picker (the screen is selectable for the visit, never saved as the default) and for the Home printer tile; a test per branch | S | unit tests; owner: the page shows the webcam first |
| **A2 Pressure advance** | `PrinterCommand.PressureAdvance` (+ the 34th kind in the command tests), the Temperatures card control with the server's refusal text shown inline, `pressureAdvance`/`smoothTime` in the preset editor, "(adjusted)" for `timeLeftScale` | M | unit tests against the fake feed; owner: a preset applies the value (needs the real printer, with approval) |
| **A3 Arrange** | the Today tab's `TodayOrder` pattern for the Printer page's cards (`printer_card_order`); Jarvis's collapse state stays as is | S | unit tests; owner: order survives a restart |
| **A4 Print alerts (E12)** | `PrinterAlertWatcher`: loop `events(after, wait=20)`, one notification per event (id by seq), back off 5 s to 5 min, stop when off; `AlertPrefs.printer`, a Settings row, tap opens the Printer page. Android: the alerts service. iPhone: while the app is open (the foreground watcher), and **while closed through Jarvis's Apple push** once Jarvis sends printer events that way (Jarvis half, decision 3) | M | unit tests (dedupe, restart, backoff, switch off); owner: a finished print raises one notification |
| **A5 Recordings (E13)** | a Recordings card: list with thumbnails, info, play (Android Media3 is present; the iPhone has `IosClipPlayer` for HTTP with headers), save to the phone through the system picker | M to L | unit tests; owner: a real time-lapse plays and saves; mobile-data size warning (section 5, decision 4) |
| **A6 Live camera and screen taps (E14)** | the MJPEG stream replaces snapshot polling while the card is open (fallback to snapshots on error); the printer-screen view with taps (`screenTap`, the letterboxed point mapping of Jarvis's `screenPoint`, Controls on, one tap in flight, a ring marks the tap) | L | unit tests for the mapping and the fallback; owner: the picture moves; a tap reaches the printer screen (needs the real printer, with approval) |

### Phase B: needs Jarvis routes first

| Package | Jarvis side (separate session, repo `jarvis`) | Edith side | Size |
|---|---|---|---|
| **B0 The spec** | none: write **part 16** of `jarvis-printer-feed-spec.md` in this repo: the routes and wire shapes below, the new event kinds, how each is gated (Controls, per-phone control), what stays `pc-only`. Reviewed by the owner before Jarvis starts. | none | S |
| **B1 Calibration** | `GET /v1/printer/calibration` serving the existing `calibration()` result (drivers, probe, screws, endstops, boards, tuning); read on demand, rate-limited because drivers are read over their wire | Calibration card (read-only values first); the bed-leveling helper after it: a guided run through the existing `macro` command (confirm sheet, not while printing), the per-screw turns, a phone-local history of the worst deviation | M + M |
| **B2 Checks** | include `checks: [{level, text}]` in the answer of a new `GET /v1/printer/checks` (state + calibration), the same list the PC shows | warnings on the Print button's confirm sheet, the Status card and before Restart / Firmware restart; never blocking | S + S |
| **B3 Maintenance, costs, outcomes** | `GET /v1/printer/tracking` (intervals, done marks, price per kg, watts, history insights); a write route yes: the owner decided the phone may change prices and marks (section 5) | Maintenance card; History shows how prints ended, the cost and the insights | M + M |
| **B4 More alert kinds** | add `bed-cool`, `driver`, `watch-problem`, `queue-reminder` to the events list and `GET /v1/printer/history/{id}/picture` (the kept last picture); an Apple-push mapping for them (decided: yes, every kind, see section 5) | notification wording and channel per kind, the picture on the History row and in the notification, Settings switches per kind | M + M |
| **B5 Print watch (read-only)** | include the watch's state (on, model, last verdict) in the printer's shared entry | a status line on the Status card; turning it on stays on the PC | S + S |
| **B8 Print watch history (asked 2 December 2026)** | `GET /v1/printer/watch/reviews` (spec 16.10): the last 100 looks with status, reason and the frame | the Print watch card; **needs the Jarvis route (not built yet)**, until then the card says Jarvis keeps no history | S + M |
| **B6 Queue reminder** | emit the reminder as an event (B4); PC only by default (section 5, decision 2) | show it on the Queue card | S + S |
| **B7 Chat** | none | `printer_history` and `printer_calibration` read-only tools over the B1 and B3 routes; richer `printer_status` | S |

### Phase C: closing

- **C1 Standing parity test** (principle 5) and `docs/design/ios-parity.md` / `kmp-parity-audit.md` rows updated.
- **C2 Fake Jarvis and fixtures** kept in step with every package (this is part of each package, listed here so it is not forgotten).
- **C3 Owner's real-printer checklist**, one list at the end, in the order that is safest: read-only items first (A1, A3, B1 values, B2 checks), then recordings, then live stream, then the controls (A2, the screen taps, the bed-leveling run), each with the owner present and approving that exact action.

### Suggested order

A1, A2, A3 (small, visible, no dependencies) -> B0 (the spec, so Jarvis can start in parallel) -> A4 (alerts) -> A5, A6 while Jarvis builds B1 to B4 -> B1, B2 -> B3, B4 -> B5 to B7 -> C. A1 to A6 can ship as dev builds one by one; nothing waits for Phase B.

## 5. Decisions

**Answered by the owner (28 November):**
1. **The phone may change prices and maintenance marks** (B3 write). Jarvis therefore needs a write route for them (`POST /v1/printer/tracking`), gated like the other settings routes (a paired phone Jarvis allows to control, with the same validation the PC page uses); Edith gets an editor for the filament price, the printer's watts and each upkeep interval, and a "Done" button per item. B3's Jarvis side and Edith side both grow by one write path.
3. **Printer events should ideally be Apple pushes.** So Jarvis sends **every** printer event kind to the iPhone as an Apple push while Edith is closed (the camera-alert push, `fff3dc3`, is the pattern), not only finished, failed and Klipper stopped: finished, failed, paused, Klipper stopped, error, bed cooled, driver fault, print-watch problem and queue reminder, each with its own switch in Settings (all off until switched on, like the camera alerts). Android keeps the events poll in its alerts service. A4 and B4 are changed to match: A4 adds the iPhone push registration for printer events and the Settings switches; B4 includes the Jarvis push mapping for all kinds and the picture reference in the push.

**Not yet answered; I will use these defaults unless told otherwise:**
2. **Queue reminder:** set on the PC only; the phone receives it as a push.
4. **Recordings and the live stream away from home:** recordings are listed always and downloaded only on tap with the size shown; the stream starts only when its card is open and stops when it is closed.
5. **Order:** as suggested in section 4 (small fixes first, the live stream and screen taps last).


## 6. What this plan cannot promise

- **None of the existing printer page has been tried on a phone against the real printer.** Parity on paper is not parity in use; Phase C is where that is found out, and some packages will need changes after it.
- **Jarvis's new features have not been tried on the real printer either** (its own notes say so for the bed helper, the driver limits and the print watch). Edith inherits those uncertainties.
- The Jarvis checkout on this PC has uncommitted work from another session (`src/main/feed/`); nothing here touches it. Jarvis-side packages go to the Jarvis session as separate briefs.

## 7. Progress

| Package | State |
|---|---|
| Plan, decisions, spec part 16 (B0) | written (PR 98 merged; PR 99 open) |
| A1 Camera default | built; unit tests; not tried on a phone |
| A2 Pressure advance, "(adjusted)" time left | built; unit tests; not tried on a phone or the real printer |
| A3 Arrange the Printer page's cards | built; unit tests; not tried on a phone |
| A4 + B4 (alerts side) Print alerts, all nine kinds | built; unit tests; not tried on a phone. `PrinterAlertWatcher` (Android service and the iPhone's open-app loop), one switch per kind in Settings, `printer:<kind>` in the push registration, a tap opens the Printer page, the kept picture joins the Android notification. The iPhone tap routing is in `PushBridge.swift` (not compiled here). Jarvis PRs 54 to 58 are merged; the shapes are as in spec part 16, with these differences: calibration is refused `422 REFUSED` while a print runs, checks are `[]` while printing, finished and failed events get their picture only when asked a moment after the event, pushes use thread `printer-events`. |
| B1 (read-only part) Calibration card, B2 checks | built; unit and UI tests; not tried on a phone or the real printer. Calibration card reads on open and on Read again; Jarvis refuses it while a print runs (`422 REFUSED`), so the card offers Read anyway (`?force=1`). Jarvis's notes show on the Status card (idle only) and on the Print, Restart and Firmware restart confirm sheets (with the restart note); they never block a button. The bed-leveling helper (guided run) is not built. |
| B3 Maintenance card, prices and intervals editor (the phone may change them), History cost and insights | built; unit and UI tests; not tried on a phone or the real printer. Done, prices and intervals each send only their own key to `POST /v1/printer/tracking`; Jarvis refuses wrong numbers with a reason, shown in the editor. A look-only phone sees the card without buttons. `queueReminderAt` is shown, never set from the phone. |
| B5 print-watch line, B6 queue reminder, B7 chat tools | built; unit and UI tests; not tried on a phone or the real printer. The Status card says whether the print watch is on and what it last saw (read when the page opens; turning it on stays on the PC). The Queue card shows a future reminder set on the PC. `printer_history` and `printer_calibration` are read-only chat tools through Jarvis; `printer_status` is unchanged. |
| A5 Recordings | built; unit and UI tests; not tried on a phone or with a real time-lapse. The Recordings card lists Jarvis's recordings (newest first) with picture and length for the first eight, and Jarvis's own reason when recordings are not set up on the PC. **Save** shows the size and a mobile-data warning, downloads the whole video only after a yes, and hands it to the phone's own Save (Android's "create document" picker, the iPhone's Files picker). A frame set (FlashForge frames that never became a video) has no Save. **Not built: playing a recording inside Edith**: playback would need the pinned Jarvis client behind Media3 and AVPlayer, so for now a video is saved and played from the phone's own player. |
| A6 Live camera and screen taps | built; unit and UI tests; not tried on a phone or the real printer. While the Camera card is open the phone asks Jarvis for the MJPEG stream and shows every picture as it arrives (`MjpegReader`, `JarvisApi.stream`); when Jarvis refuses (two views already open, an older Jarvis, a camera that does not answer) it uses the one-a-second pictures for about 30 seconds and tries the stream again, and a stream that ended well (Jarvis closes it after ten minutes) is reopened. The printer's own screen (`screen` camera) can be tapped: the touch is mapped to the printer's 800 x 480 pixels as Jarvis's `screenPoint` does (a touch on the bars sends nothing) and sent as `screenTap` through the ordinary command route, only while Controls are on and no other command is in flight, with a ring marking the tap; a look-only phone has no tap area. Still open: whether the Darwin engine delivers the stream body incrementally on the iPhone (compiled, never run), and the real screen's reaction. |
| B1 (bed-leveling helper) | built; unit and UI tests; not tried on a phone or the real printer. "Check the bed screws" on the Calibration card sends the `macro` command `SCREWS_TILT_CALCULATE`; Jarvis asks for the yes (confirm sheet) and refuses it while printing, and the button is also off while a print runs or Controls are off. When the printer stops being busy the result is read (a kept earlier reading is never recorded) and each screw shows its turn in words (`BedLeveling`, the same rules as Jarvis). The worst spread of each check is kept on the phone (last 20, `printer.levelChecks`) and compared with the last one. A look-only phone sees the turns, no button. Open for the real printer: whether the result lands in `screws_tilt_adjust` as Klipper documents (the same open point as Jarvis PR H). |
| B4 (History picture) | built; unit and UI tests; not tried on a phone or the real printer. **Changed from the plan:** Jarvis has no `history/{id}/picture` route (spec 16.4 only has `pictures/{id}` for events), so the History card reads Jarvis's recent events when it opens (from the start, no waiting) and matches each ended job to the nearest `finished` or `failed` event with a picture within 10 minutes of its end (`HistoryPictures`, the same rule as Jarvis's page). Only the newest prints have one (Jarvis keeps 50 events and pictures). A row with a picture shows a Picture button; the JPEG is fetched when it is pressed and not kept. If a job's end time and its event ever differ by more than 10 minutes the row simply has no picture. |
| C1 Standing parity test, C2 fixtures, C3 owner's checklist | built. `PrinterParityTest` (shared) is Edith's side of Jarvis's `printerChannels` (37 as of 29 November): each channel is claimed by a card, a feature, the phone itself, or a short agreed PC-only list, and every card is claimed or listed as drawn from the live state. Edith cannot read Jarvis's source from a test, so the test keeps the list by hand: see "Keeping parity" below. The fake printer and fake Jarvis were kept in step with each package (C2). The checklist is `printer-real-printer-checklist.md`. Spec part 16.9 records Jarvis PRs 54 to 58. |

## 8. Keeping parity

Jarvis fails its own tests when a Printer-page channel is not classified in `src/main/feed/printerParity.ts`. Edith's half is `PrinterParityTest`. When Jarvis adds a channel, its PR classifies it as a route, PC-only or phone-local; the matching Edith change then (1) adds the card or control, (2) adds the channel to `jarvisChannels` and the table in the test, (3) adds a line to part 16 of `jarvis-printer-feed-spec.md`. A new PC-only channel needs the owner's agreement first (`agreedPcOnly` in the test), because PC-only means a phone can never do it.
