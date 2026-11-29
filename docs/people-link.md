# People link

How TabDesk's desktop shows a big Pixel Person for the chat that's open in DroidACP: who it is, what it's doing, and
in step with the person DroidACP draws. DroidACP says what to show and TabDesk draws it, from the same `sprites.txt`.
It shows only what DroidACP already shows on its own screen, and it decides nothing: it's only drawn, never trusted.

**Status:** version 1, the user's idea, agreed between TabDesk and DroidACP on 2026-11-29. DroidACP's agent checked
it against its side, including both release keys. The user asked for switches for the chat's name and for the line
that says what it's doing.

- **TabDesk's half** is released in TabDesk 1.8.0: `PeopleLink`, `PeopleState`, `PersonItem`, and the AIDL in
  `app/src/main/aidl/com/droidacp/people/`. It passed on the emulator for the link's own states (DroidACP not
  installed, or without `PeopleService`), and for DroidACP's states fed in by the debug build's broadcast.
- **DroidACP's half,** `PeopleService`, was built the same morning. It comes in DroidACP 0.1.126, its first release
  with it.
- **Both halves passed end to end** on the emulator (Android 16), with release-signed test builds of TabDesk and
  DroidACP 0.1.126, run by DroidACP's agent:
  - the room before DroidACP ever ran, then the real `watch`, accepted by DroidACP's key check;
  - an idle chat asleep, and a painting turn animating with all three lines;
  - DroidACP's switch off and on;
  - a disconnected chat's empty chair;
  - a frozen DroidACP: TabDesk's bind unfroze it, and `watch` answered normally;
  - `install -r` of DroidACP with the desktop in front: back by itself;
  - 40 tool calls 30 ms apart: the last state always arrived;
  - the desktop's person pixel for pixel the same as DroidACP's.
- **On the tablet** (2026-11-29), with TabDesk 1.8.0 and DroidACP 0.1.128, both released: the item showed the chat
  open in DroidACP at the laptop, in step with DroidACP's strip, with all three lines (the chat and agent, "running a
  command", and the tool's title).

```
DroidACP's open chat  ──(watch / onChanged, Binder)──▶  TabDesk's desktop: the Pixel Person item
   PeopleService                                        draws it from its own sprites.txt
```

This is separate from [agent control](agent-control.md). It doesn't use the agent link, its approval or its weekly
renewal, so it works for every chat, including ones that never use the tablet. It can't read or touch anything on the
tablet.

# Part 1: the Binder interface

## Finding the service

- **The service:** `PeopleService` in the package `com.droidacp`, exported, found by the action
  `com.droidacp.action.PEOPLE`. It's a small service of its own, apart from DroidACP's AgentService.
- **When it exists:** DroidACP binds `PeopleService` to itself from its Application, so it's there whenever DroidACP's
  process is alive, and gone when the process dies.
- **Package visibility:** TabDesk, a launcher, already holds QUERY_ALL_PACKAGES, so it needs no `<queries>` entry.
  DroidACP's manifest already lists `dev.tabdesk`.

## The AIDL

Both files are in the package `com.droidacp.people`, and both apps keep a copy.

```aidl
// IPeopleService.aidl
package com.droidacp.people;

import com.droidacp.people.IPeopleCallback;

interface IPeopleService {
    /** Sends the whole state to callback now, and again after every change. A caller that isn't TabDesk gets a SecurityException. */
    void watch(IPeopleCallback callback);
    /** Stops sending to callback. */
    void unwatch(IPeopleCallback callback);
}
```

```aidl
// IPeopleCallback.aidl
package com.droidacp.people;

oneway interface IPeopleCallback {
    /** The whole state, as the JSON in Part 2. */
    void onChanged(String json);
}
```

A later version only adds methods at the end of an interface, so the older ones keep their transaction numbers.

## When TabDesk binds

- **Only while the desktop is in front, and only when it has a Pixel Person item.** TabDesk binds in the home
  screen's `onStart`, and calls `unwatch` and unbinds in its `onStop`.
- **Never `BIND_AUTO_CREATE`.** TabDesk binds with flags 0, so it never starts DroidACP's process. Starting it could
  reconnect the tablet's relay after a reboot. The connection is made when DroidACP's process starts by itself.
- **Calls run on a worker thread,** never the main thread: `watch` and `unwatch` are two-way.
- **When the connection changes:**
  - `onServiceConnected`: TabDesk checks DroidACP's certificate (below), then calls `watch`.
  - `onServiceDisconnected`: DroidACP's process died. TabDesk shows "DroidACP isn't running" and keeps the binding:
    Android connects it again when the process comes back.
  - `onBindingDied` (DroidACP updated or force-stopped): TabDesk shows "DroidACP isn't running", unbinds and binds
    again.
  - `onNullBinding`, or `bindService` answering false (DroidACP isn't installed, or is a version without
    `PeopleService`): TabDesk shows "Needs a newer DroidACP", or "DroidACP isn't installed", and unbinds. It tries
    again when `com.droidacp` is installed or updated (`PACKAGE_ADDED`, `PACKAGE_REPLACED`), not in a loop.
  - `watch` throws a `SecurityException`: DroidACP refused. TabDesk shows "DroidACP didn't let TabDesk see its chat"
    and unbinds until the next `onStart`.
  - `watch` throws any other `RemoteException`: not a refusal. From Android 12, a cached DroidACP can be frozen, and a
    two-way call into it can fail. TabDesk shows "DroidACP isn't running" and tries again on the next `onStart`, or
    when the binding connects again.

## Who may talk to whom

Each side checks the other from Android, never from anything sent.

- **DroidACP checks TabDesk** in `watch`:
  - `Binder.getCallingUid()`, then `getPackagesForUid`, must be exactly `["dev.tabdesk"]`;
  - then `hasSigningCertificate(uid, <TabDesk's key>, CERT_INPUT_SHA256)` with TabDesk's release key,
    `7c63cc45e5e6b1ab21fa6174902439a38285a172ec7fbf6eb46e9f57a1f560ff`. This follows TabDesk's v3 signing lineage.
  - DroidACP's minSdk is 26 and that call needs 28. On Android 8.0 and 8.1, DroidACP compares the SHA-256 of
    `GET_SIGNATURES` instead, without the lineage. TabDesk needs Android 12 anyway.
  - Anyone else gets a `SecurityException`.
- **TabDesk checks DroidACP** before `watch`: it binds with `setPackage("com.droidacp")`, then
  `hasSigningCertificate("com.droidacp", <DroidACP's key>, CERT_INPUT_SHA256)` with DroidACP's release key,
  `6e6fbe313cc8711fe35532c339e36f09fe078c7c0f07f5ca2451099fac60f381`. Otherwise it unbinds and shows "Not DroidACP's
  own build". DroidACP's debug builds use the public development key, so they don't count, just as with agent
  approval.
- **DroidACP's switch:** "Show the open chat on TabDesk's desktop", in DroidACP's settings and on by default. While it's
  off, DroidACP sends only `{"v":1,"chat":null,"sharing":false}`. Switching it on sends the whole state at once.

## What DroidACP sends

- **The whole state each time,** never only the parts that changed: once in `watch`, then after every change.
- **Only when it differs** from the last JSON sent to that callback.
- **At most one every 250 ms,** since tool calls can come fast. A change inside the 250 ms is held, and the newest
  state goes when they're up, so the last state is never lost.
- **To every watcher,** kept in a `RemoteCallbackList`, which also drops a callback whose process died.

# Part 2: the JSON

```json
{
  "v": 1,
  "sharing": true,
  "chat": "TabDesk",
  "phase_id": "<tabId, else sessionId>",
  "agent": "Claude",
  "colors": "claude",
  "person": {"skin": "…", "hair": "…", "haircolor": "…", "letter": "T", "shirt": "…", "bottom": "…",
             "bottomcolor": "…", "accessories": ["glasses", "headphones"]},
  "pose": "paint",
  "words": "making art",
  "detail": "Write app/src/main/assets/people/sprites.txt",
  "busy": true
}
```

| Field | What it is |
| --- | --- |
| `v` | The format's version, 1. |
| `sharing` | False only while DroidACP's switch is off. Left out means true. |
| `chat` | The open chat's name, as DroidACP's label has it: the folder of the chat's working directory (PlasmaLLM's tab name), else the profile's name. For DroidACP's built-in and cloud agents, whose folder is on the phone, it's the agent's name in DroidACP. `null` when no chat is open. |
| `phase_id` | Exactly what DroidACP's strip passes to `PixelPeople.phaseOf`: the chat's `tabId`, else its `sessionId`. TabDesk passes it to its own `phaseOf`, so both people move in step. |
| `agent` | The agent's name as DroidACP's strip shows it ("Claude", "Gemini"), not the raw ACP name. Left out when the agent hasn't said its name; line 1 is then the chat alone. |
| `colors` | The `sprites.txt` agent key DroidACP picked (`claude`, `gemini`, …, `unknown`): the shirt's colours and stripes, and the bar's. |
| `person` | DroidACP's resolved look, its default included when the agent chose none. The keys are those of `_meta` "dev.tabdesk/agent"'s `person` in agent control, with the values as DroidACP's `sprites.txt` names them. Every key is always sent except two, whose absence means something: `shirt` left out means the shirt in `colors` (the agent's own colours and stripes), and `letter` left out means no letter. TabDesk doesn't work out a look of its own. |
| `pose` | The `sprites.txt` pose DroidACP draws now (`Activity.poseFor`). |
| `words` | DroidACP's words for it (`Activity.describe`), like "making art" or "not running". |
| `detail` | Optional: the running tool's title, at most 80 characters, as PlasmaLLM cuts it. It's the "Write …" in DroidACP's long-press menu, and can hold file paths or command text. |
| `busy` | Optional: true while the chat's agent is working on a turn. TabDesk doesn't use it in version 1. |

**The open chat** is DroidACP's one chat: one controller, one connection, one session. MainActivity is singleTask, and
the widget's Quick Ask uses the same controller. With DroidACP in the background, it's still the same chat.

**A chat that's connecting or reconnecting** is sent with pose `think` and words "starting", and **a failed
connection** with pose `oops` and words "something went wrong".

**A chat that's open but not running** is sent as DroidACP's strip has it: its name, pose `empty` and words "not
running". The `room` pose is for no chat at all, or DroidACP not running.

## How TabDesk reads it

The JSON comes from another app, so TabDesk cleans it as it cleans `_meta` in agent control:

- **Too big or broken:** JSON over 4 KiB, or JSON that doesn't parse, is ignored, and the last good state stays.
- **Another version:** a `v` other than 1 shows the room with "Needs a newer TabDesk".
- **Unknown fields** are ignored. That's how optional fields are added within version 1.
- **Text:** only letters, digits, spaces and plain punctuation, with no control or direction marks. At most 32
  characters for `chat`, 40 for `agent` and `phase_id`, 60 for `words`, 80 for `detail`, and 20 for each `person`
  value, with at most 4 accessories.
  - In `detail`, the characters of commands and paths are kept too: `~ " $ | < > = * @ % ; [ ] { }`. Any other
    character that isn't allowed, like a backtick, becomes a space, and a run of spaces becomes one, instead of the
    field being dropped. So "Write `app/…/sprites.txt`" reads "Write app/…/sprites.txt".
- **Names from `sprites.txt`:**
  - a `pose` TabDesk's `sprites.txt` doesn't have is drawn as `laptop`;
  - a `colors` it doesn't have is `unknown`;
  - `shirt` left out is the shirt in `colors`, and `letter` left out is no letter. Neither falls back to a default
    look;
  - any other `person` value that's missing, or that TabDesk's `sprites.txt` doesn't have, falls back to TabDesk's
    default look for `phase_id`, as `_meta` looks do.

  Both apps keep `sprites.txt` the same, so a new pose needs only the file.

# Part 3: TabDesk's desktop item

- **Adding it:** from the desktop's long-press menu, like a Folder View. A `DesktopItem` of its own type, `PERSON`,
  which can be moved and resized.
- **Drawing:** the person and its bar in `colors`, at the largest whole number of screen pixels per sprite pixel that
  fits, with no smoothing, as on the taskbar. Under it are up to three lines:
  1. the chat and the agent, "TabDesk · Claude";
  2. `words`;
  3. `detail`, smaller, when the item is tall enough.
- **Moving:** each moment comes from the clock and `phaseOf(phase_id)`, as the taskbar person's does. It only moves
  while it's on screen, and never with Android's "Remove animations" on.
- **The user's two switches,** in the item's long-press menu and both on by default. They're saved in the item's
  `opts`:
  - **Show the chat's name:** line 1.
  - **Show what it's doing:** lines 2 and 3.

  With both off, only the person shows. TalkBack and the tooltip follow the switches too: with both off they say
  "Pixel Person".
- **A tap** opens DroidACP, at its launch intent, which shows the open chat.

## What the item shows

| State | Pose | Text (when its switch is on) |
| --- | --- | --- |
| A chat is open | `pose` | the chat and agent; `words`; `detail` |
| A chat is open but not running | `empty` | its name; "not running" |
| DroidACP open, no chat | `room` | "No chat open in DroidACP" |
| DroidACP's switch is off | `room` | "DroidACP isn't sharing its chat" |
| DroidACP isn't running, or frozen (`watch` failed without a refusal) | `room` | "DroidACP isn't running" |
| DroidACP isn't installed, or too old | `room` | "DroidACP isn't installed", or "Needs a newer DroidACP" |
| Not DroidACP's own build, or `watch` refused (`SecurityException`) | `room` | "Not DroidACP's own build", or "DroidACP didn't let TabDesk see its chat" |
| A `v` TabDesk doesn't know | `room` | "Needs a newer TabDesk" |

The messages about DroidACP's state are about the link, not the chat, so they show even with "Show what it's doing"
off.

# Testing

On the emulator, with release builds of both apps (debug builds of DroidACP don't count):

- Each row of "What the item shows", including DroidACP's switch off and on, and both of TabDesk's switches.
- A frozen DroidACP: DroidACP in the background with no connection for a few minutes, then TabDesk's desktop brought
  to the front. The item should say "DroidACP isn't running" and come back by itself, not say it was refused.
- DroidACP updated, and force-stopped, while the desktop is in front: the room, then the chat again once DroidACP runs.
- Fast tool calls: the item ends on the last state.
- A caller that isn't TabDesk gets a `SecurityException` from `watch`.

Before DroidACP's side exists, TabDesk's **debug build** can be shown a state from adb, as if DroidACP had sent it.
The receiver is in `src/debug` only, never in a release, and only the shell may send to it (`android.permission.DUMP`):

```
adb shell "am broadcast -a dev.tabdesk.debug.PEOPLE -n dev.tabdesk/.people.DebugPeople --es json '{\"v\":1,...}' [--es reach NOT_RUNNING]"
```

The home screen's next start binds for real again.

# Versions

- **Version 1** is this document.
- **Within version 1:** new optional fields, and new methods at the end of an interface. TabDesk ignores what it
  doesn't know.
- **A field that changes meaning** or a method that changes makes version 2.
