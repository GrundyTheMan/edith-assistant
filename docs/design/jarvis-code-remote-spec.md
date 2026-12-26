# Remote Control: the wire contract (Jarvis ↔ Edith)

**Status: built on both sides (Edith: [C77](chunks/C77-code-remote.md), merged); not yet run on a device against a real Jarvis.** Copied here from the Jarvis repository's `docs/plans/remote-01-contract.md`, the way `jarvis-feed-spec.md`
and `jarvis-printer-feed-spec.md` live there. This is the one document both sides build to. If you must change the contract, change this file in the same pull request and say so in the report.

It extends the existing feed (`docs/design/jarvis-feed-spec.md`, written to by `src/main/feed/` in Jarvis). **Everything in parts 5 and 6 of that spec still applies unchanged**: HTTPS only, private and Tailscale callers only,
`Authorization: Bearer <device token>`, JSON in and out, `Cache-Control: no-store`, the error shape `{"error":{"code","message"}}`, the per-phone request limit, the 60-second request timeout, request bodies of at most 64 KB. This part adds routes under `/v1/code/`.
Nothing in `/v1/hello`, pairing or the existing routes changes except the one field in 1.

## 0. Words

- **Live session**: the Code session that is open on the Code page of Jarvis on the PC. Only that one can be driven from the phone. (The agent runs inside Jarvis's window; there is no other place it can run.)
- **Share**: the owner's switch "Show Code sessions on my phone" (read-only access).
- **Control**: the owner's two switches that allow a phone to do things: the global "Let phones drive Code sessions" and that phone's own tick.
- **Armed**: the phone has asked, for a few minutes, to use control. It turns itself off (3.5). This is the same idea as the printer's "Controls".
- **Snapshot**: what Jarvis last heard from the Code page about the live session; **revision** (`rev`) counts its changes; **epoch** is a number chosen when Jarvis starts (a phone that has an old one starts over).

## 1. Finding out whether Jarvis can do this

`GET /v1/shared` (existing) gets one more optional field:

```json
"code": { "shared": true, "control": true }
```
`shared`: the owner switched on sharing of Code sessions. `control`: the global control switch is on **and** this phone is ticked. The field is **absent** when this Jarvis has no Remote Control (an older Jarvis): the phone then hides the feature.
Both false-or-absent → every route below answers `404 NOT_SHARED` (same sentence for every reason, so nothing is revealed).

## 2. Data shapes

```ts
interface WireMessage {
  index: number            // position in the session, from 0
  role: 'user' | 'assistant' | 'tool' | 'note'   // note = a message Jarvis added (a hook's output, a finished background job)
  text: string             // user/assistant text (at most 6000 characters; notes 500); '' for a tool
  thinking?: string        // what the model thought before an assistant reply: only the 5 newest replies that have any
                           // carry it, at most 4000 characters (the latest part, with `…` at the start when cut)
  at: number               // ms since 1970
  error?: string           // the model call failed (at most 500 characters)
  stopped?: boolean        // the reply was stopped by the user
  images?: number          // how many pictures the message has; the pictures are never sent
  tool?: {                 // when role is 'tool'
    name: string           // 'edit_file', 'run_command', …
    summary: string        // what it acts on in one short piece of text: the file, the command, the address
    status: 'awaiting' | 'running' | 'done' | 'error' | 'denied'
    diff?: string          // at most 5000 characters
    output?: string        // at most 1500 characters
  }
}

type WireWaiting =
  | { kind: 'approval'; id: string; approval: 'edit' | 'command' | 'extension' | 'plan' | 'web'; tool: string; summary: string; diff?: string; text?: string }
  | { kind: 'question'; id: string; question: string; options: string[] }   // options may be empty: free text answer

interface LiveSession {
  sessionId: string; title: string
  project: string          // the project folder's name only, never its path
  model: string
  mode: 'ask' | 'acceptEdits' | 'acceptSafe' | 'plan' | 'auto'
  busy: boolean            // the agent is working
  queued: number           // messages sent while it works, not yet handed over
  waiting: WireWaiting | null
  total: number            // how many messages the session has
  at: number               // when the PC's Code page made this snapshot
}
```
`WireWaiting.id` changes every time the agent starts waiting; it is how a phone answers **the thing it is looking at** and not a later one (3.6).
For an `approval` of kind `plan`, `text` is the plan (at most 4000 characters). `diff` is the change for an edit. For a command, `summary` is the command line made one line and cut at 80 characters; when it was cut the phone shows what it has and says that the rest is on the PC.
Messages are never edited by the phone; the live session may rewrite its own (a streaming reply grows).

## 3. Routes

All need the device token. All answer `404 NOT_SHARED` unless `code.shared` is true. Times are ms since 1970. Query numbers are whole numbers.

### 3.1 `GET /v1/code/status`
```json
{ "pcName": "BEN-PC",
  "control": { "allowed": true, "armed": false, "until": null, "defaultMinutes": 30, "maxMinutes": 120 },
  "live": { "sessionId": "…", "title": "…", "busy": true, "waiting": "approval" } ,
  "epoch": 1830442, "rev": 17 }
```
`live` is `null` when no session is open (or the Code page has not reported for 90 seconds). `waiting` is `"approval"`, `"question"` or `null`. `control.allowed` is the same as `code.control` in part 1; `until` is set while armed.
**Asking this counts as interest**: for the next 90 seconds the Code page keeps Jarvis up to date.

### 3.2 `GET /v1/code/sessions?limit=30`
`{ "items": [ { "id", "title", "project", "model", "updatedAt", "live": boolean, "busy": boolean, "waiting": "approval"|"question"|null } ], "more": boolean }`, newest first, `limit` 1 to 100. All saved sessions of every project.

### 3.3 `GET /v1/code/session?id=<id>&from=<index>&limit=<n>`
One session's messages, for reading history. `from` is the index of the first message wanted (default: the last 40), `limit` at most 100 (default 40).
```json
{ "id": "…", "title": "…", "project": "…", "model": "…", "total": 212, "from": 172, "live": false, "messages": [ WireMessage ], "more": true }
```
`more` is true when there are older messages before `from`. The answer is cut from the oldest end to fit 150 000 characters of JSON; `from` then says where it starts. An id that does not exist: `404 NOT_FOUND`. This route works for any saved session, live or not; for the live one the newest messages may be a few seconds newer than the disk.

### 3.4 `GET /v1/code/live?epoch=&after=&session=&have=&wait=`
The long poll that keeps a phone showing the live session. All parameters optional.

- `epoch`, `after`: the epoch and revision the phone has. If they are missing, or the epoch is not Jarvis's current one, or `after` is older than the current revision, Jarvis answers **at once**. Otherwise it waits up to `wait` seconds (0 to 25, default 0) for a change and then answers with the same revision (the phone just asks again).
- `session`, `have`: the session id the phone shows and how many messages of it the phone holds (the count, so the next index it needs is `have`). Jarvis answers with the message the phone already has last (it may have grown) and everything after it.

Answer with a live session:
```json
{ "epoch": 1830442, "rev": 18, "reset": false, "from": 211,
  "sessionId": "…", "title": "…", "project": "…", "model": "…", "mode": "ask", "busy": true, "queued": 0, "waiting": null,
  "total": 213, "at": 1783000000000, "messages": [ WireMessage, … ] }
```
`messages[0].index` equals `from`. **`reset: true`** means "throw away what you hold for this session and use these messages as they are": it is sent when the phone has no session, a different session, more messages than there are (the session was rewound), a gap (it holds fewer messages than the oldest Jarvis keeps in its snapshot, which is the last 60), or when the answer had to be cut. After a reset with `from > 0` the phone can fetch older messages with 3.3.
Answer with no live session: `{ "epoch": 1830442, "rev": 18, "none": true }`.
**Asking this counts as interest** (3.1). While nothing changes, a phone that asks with `wait=25` costs Jarvis one idle request per 25 seconds.

### 3.5 `POST /v1/code/arm`, `POST /v1/code/disarm`
`arm` body: `{ "minutes": 30 }` (optional; 5 to 120; default 30). Answer `{ "armed": true, "until": 1783001800000, "minutes": 30 }`. Needs `code.control`, else `403 CODE_CONTROL_OFF`. `disarm` (empty body) answer `{ "armed": false }`.
Armed ends by itself at `until`; **every command Jarvis accepts moves `until` to now plus the same number of minutes**. Quitting Jarvis, switching control off in Settings, removing the phone, or the owner's "Disconnect phones" button ends it at once.
A phone that wants to do a command must be armed first; the app should ask the person ("Let this phone control Jarvis for 30 minutes?") and then call `arm`. Jarvis shows "Phone connected: <name>" on the Code page while any phone is armed.

### 3.6 `POST /v1/code/command`
Body: `{ "requestId": "<8-64 letters, digits, - or _>", "command": { … } }`. The `command` is one of:

| `type` | fields | what the PC does |
|---|---|---|
| `send` | `text` (1 to 8000 characters; must not start with `/`), `sessionId?` | The text is sent as a user message in the live session; if the agent is working it is queued for the agent's next step (like typing while it works). `sessionId`, when given, must be the live one (`409 CODE_STALE` otherwise). |
| `approve` | `approvalId`, `decision`: `"approve"` or `"deny"` | Answers the waiting approval **once**. `"always"` is **refused** (`400 BAD_REQUEST`): always-allow is for the PC only. `approvalId` must be the `WireWaiting.id` of the approval now waiting (`409 CODE_STALE` if not). |
| `answer` | `questionId`, `answer`: text (at most 2000) or `null` to skip | Answers the agent's question (`ask_user`). `409 CODE_STALE` if that question is not the one waiting. |
| `stop` | none | Stops the agent as the Stop button does. Nothing running: `200` with `"message": "Nothing was running."`. |
| `open` | `sessionId` | Opens that saved session on the Code page (the PC's screen changes to it). `409 CODE_BUSY` while the agent is working; `404 NOT_FOUND` if the session is gone. Works with no session open. |

Not in this version: starting a new session, changing the permission mode or model, attaching pictures or files, `/` commands, "always allow", rewinding, editing a message.

Answer `200`: `{ "ok": true, "message": "Sent.", "repeat": false }`. `repeat: true` means this `requestId` was already done and this is the first answer again (a retry after a lost reply never does the command twice; answers are remembered for 5 minutes, at most 200 per phone).
Errors: `403 CODE_CONTROL_OFF` (the global switch or this phone's tick is off), `403 CODE_NOT_ARMED`, `409 CODE_NO_SESSION`, `409 CODE_STALE`, `409 CODE_BUSY`, `404 NOT_FOUND`, `400 BAD_REQUEST`, `429 TOO_MANY` (more than 5 commands in a second from one phone), `503 CODE_UNAVAILABLE` (the Code page on the PC did not answer within 10 seconds, or Jarvis has no window), `401 UNAUTHORIZED`.
The order of checks is: authorised → shared → body valid → control allowed → armed → rate limit → request id repeat → the PC. So an unarmed phone learns "not armed" before anything else about the session.

### 3.7 Push (phone closed)
The existing push registration (`POST /v1/push/register`, the push spec in the Edith repository) accepts four more kinds in `kinds`: `code:approval`, `code:question`, `code:done`, `code:failed`. Jarvis sends one when the live session starts waiting for approval, asks a question, finishes a turn that took at least 10 seconds, or fails,
**and no phone has asked for the live session in the last 20 seconds** (and only while sharing is on and some phone is registered for a `code:` kind: Jarvis keeps the PC's Code page reporting for that, so a phone whose app is closed still gets its alert) (a phone that is looking does not need a banner). The payload's `edith` object: `{ "v": 1, "kind": "code:approval", "at": <ms>, "key": "code:<sessionId>:<n>", "session": "<sessionId>" }`; tapping it opens the Code screen on that session.
**What Apple sees is never code or commands:** the title is `Code: needs your approval` / `Code: has a question` / `Code: finished` / `Code: stopped with an error`, and the body is the project's folder name when the owner kept "Include names in alerts" on (the existing push setting), else `Open Edith to see it.` No command, file name, diff or message text.

## 4. Behaviour that is easy to get wrong

1. **The PC's Code page is the only place the agent runs.** If Jarvis's window is closed, minimised-to-tray is fine, but if there is no window or the Code page has not reported for 90 seconds, `live` is `null` and commands answer `CODE_NO_SESSION` or `CODE_UNAVAILABLE`. The phone says "Jarvis isn't showing a Code session".
2. **A phone never sees a stale approval as current.** An approval or question is only answerable by its `id`. After the PC user answers first, the phone's answer gets `409 CODE_STALE` and the phone refreshes (the next `live` answer shows no `waiting`).
3. **Both ends can type.** A message from the phone and one typed on the PC interleave like two messages typed in the PC's box; the phone sees the PC's through `live` and the PC sees the phone's tagged "from <phone name>".
4. **Revisions are not message counts.** `rev` changes for anything (a streamed word, a status change). A phone uses `have` and `from` to know what to draw and `rev` only to know whether to ask again.
5. **Contents are never logged on the Jarvis side**: not message text, commands, diffs, ids of approvals, titles. Logs say the route, the status, how many messages came back and how long it took (as the rest of the feed does). The phone does the same (no conversation text in release logs).
6. **The snapshot is cut for size:** the last 60 messages only; text, thinking, outputs and diffs are cut at the limits in part 2 with `…` at the cut.
7. **Time:** `at` is the PC's clock. This version sends no server time, so a phone shows times relative to its own clock and accepts small errors.

## 5. Changes to existing contracts

- `GET /v1/shared`: the optional `code` field (part 1).
- `POST /v1/push/register`: four more allowed `kinds` (3.7). A Jarvis that does not know them ignores them (existing behaviour: unknown kinds are dropped), so a newer Edith can still register.
- `FeedErrorCode` (the list of `error.code` values): adds `CODE_CONTROL_OFF`, `CODE_NOT_ARMED`, `CODE_NO_SESSION`, `CODE_STALE`, `CODE_BUSY`, `CODE_UNAVAILABLE`. A phone that meets an unknown code shows the message text.
