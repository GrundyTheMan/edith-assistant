# The Printer page: the owner's checks with the real printer (plan C3)

Everything on Edith's Printer page was built and tested against a pretend Jarvis and a pretend printer. **None of it has been tried on a phone against the real printer.**
This list is the order that is safest to find out in: look first, then things that only read, then things that move or change the printer. Each step in the last
part needs the owner at the printer, and the owner approves that exact action before it is done. Nothing here should be done by an assistant on its own.

Set up once: Jarvis running on the PC with the feed on, the phone paired, the printer shared, and a **dev build** of Edith on the phone (Android dev APK or the TestFlight build).
Note anything wrong with the card name and what was on screen.

## Part 1: only looking (nothing can move or change)

| # | Check | Expect |
|---|---|---|
| 1 | Open the Printer page | Status card shows the real state; the connection chip is not red |
| 2 | Camera card | the webcam, not the printer's screen, comes first; a picture appears within a few seconds |
| 3 | Temperatures | real temperatures; the chart fills; the preset names match Jarvis |
| 4 | Arrange cards | order changes and is still there after leaving and coming back |
| 5 | Calibration card, Read | probe, screws, drivers and tuning values appear (while idle) |
| 6 | Status card | Jarvis's notes show (idle only) |
| 7 | Maintenance and History | upkeep intervals, costs, how prints ended; a Picture button on recent rows, and the picture opens |
| 8 | Recordings card | the list appears (or "set up on the PC"); each row gets a picture and length |
| 9 | Alerts | switch one kind on in Settings; make Jarvis record an event (a finished print) and check the notification, with its picture; with Edith closed on the iPhone, the Apple push arrives |

## Part 2: reads that cost the printer something

| # | Check | Expect |
|---|---|---|
| 10 | Recordings, Save one | the video downloads once, only after tapping, and plays from Files or Photos |
| 11 | Camera, live view | the live picture moves (Android and iPhone). **iPhone:** if it stays on "Connecting…", the stream body is not arriving piece by piece (known open question) |
| 12 | Open the Calibration card during a print | Jarvis refuses; Read anyway works and the print is not disturbed |

## Part 3: things that move or change the printer (owner present, approve each one first)

Controls must be switched on, and each of these shows a confirm sheet written by Jarvis. Read it before pressing the confirm button.

| # | Check | Approve first |
|---|---|---|
| 13 | Pressure advance on the Temperatures card | the exact numbers |
| 14 | A prices or interval change on the Maintenance card | the exact number |
| 15 | **Screen taps** on the printer's own screen picture | **which button**: the printer's native screen has cancel and firmware buttons, and Controls is the only guard |
| 16 | **Bed-leveling check** (homes and probes the bed) | bed clear, printer idle, then the confirm sheet |
| 17 | Starting a print, pause, resume, cancel | with a harmless file |

After 16, read the screws list: if it stays empty or "Not checked yet", the result did not land in `screws_tilt_adjust` the way Klipper documents it (the same open point as Jarvis's bed helper).

## Found out of scope

Playing a recording inside Edith (there is only Save), a Maintenance reminder set from the phone, and the camera check settings stay on the PC by design.
