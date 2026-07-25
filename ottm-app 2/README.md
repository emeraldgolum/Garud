# OTTM — Offline Team Tracker & Messenger

Prototype Android app: short-range, internet-independent team coordination
over a peer-to-peer Bluetooth/Wi-Fi mesh. No SIM, no mobile data, no
internet permission is requested by this app — see `AndroidManifest.xml`.

This matches the "Offline Team Tracker & Messenger (OTTM)" brief: offline
peer-to-peer connectivity, live GPS location sharing, an offline map, group
messaging, call-sign identification, emergency SOS, team status/battery,
and breadcrumb-trail recording.

## No Android Studio? Get an installable APK anyway (recommended if you're not a developer)

This project includes a `.github/workflows/build-apk.yml` file that tells
**GitHub** (a free code-hosting website) to build the app on its own
servers and hand you back a ready-to-install file. You don't need Android
Studio, a developer, or any command line for this path:

1. Go to [github.com](https://github.com) and make a free account, if you
   don't have one.
2. Click the **+** in the top right → **New repository**. Give it any
   name (e.g. `ottm-app`), leave everything else default, click
   **Create repository**.
3. On the new repository's page, click **uploading an existing file**
   (or "Add file" → "Upload files"). Drag the entire unzipped `ottm-app`
   folder (or all the files/folders inside it) into the browser window,
   then click **Commit changes**.
4. Click the **Actions** tab at the top of the repository. You should see
   a build running (a yellow dot, then a green check when it finishes —
   this takes a few minutes).
5. Once it's green, click into that run, scroll down to **Artifacts**,
   and download **OTTM-debug-apk**. Unzip it — inside is `app-debug.apk`.
6. Copy `app-debug.apk` onto an Android phone (email it to yourself,
   AirDrop-equivalent, USB cable, whatever's easiest), open it from the
   phone's file manager, and tap install. Android will warn about
   "unknown sources" the first time — that's expected for an app not from
   the Play Store; allow it for this file.
7. Repeat step 6 on a second phone. Open the app on both, grant the
   permissions it asks for, and you should see each phone appear on the
   other's Team tab within a few seconds.

If step 4 turns red instead of green, something needs a small code fix —
that's the point where showing it to a developer (even briefly) becomes
useful, since the error log tells them exactly what broke.

**Status: functional software prototype (TRL 3).** It has not yet been
validated in multi-device lab or field trials — see "What's real vs. what
still needs validation" below before quoting capabilities in a submission.

## Architecture at a glance

```
MainActivity (Compose UI)
   │  binds to
   ▼
TeamMeshService (foreground Service — keeps running while backgrounded)
   │                              │
   ├─ FusedLocationProviderClient │
   │  (GPS every ~4-8s)           │
   │                              │
   ▼                              ▼
MeshRelayEngine  ───────────► NearbyConnectionsManager
(protocol + relay/de-dup)     (Google Nearby Connections:
   │                           Bluetooth / BLE / Wi-Fi Direct /
   │                           Wi-Fi LAN — negotiated automatically,
   ▼                           entirely on-device)
TeamRepository (single source of truth)
   ├─ live roster (in-memory StateFlow<Peer>)
   └─ Room DB: chat history, breadcrumb trail, SOS alerts
   │
   ▼
Compose screens: Map (osmdroid) · Team · Chat · Setup
```

Key design choice: the **transport** (`NearbyConnectionsManager`), the
**protocol/relay logic** (`MeshRelayEngine`, `MessageProtocol.kt`), and
**app state** (`TeamRepository`) are separate layers. This is what the
brief's "expandable architecture for future enhancements" bullet refers to
— e.g. a future LoRa or Wi-Fi Aware transport can be dropped in without
touching the message protocol or UI.

### Mesh relay (multi-hop)

Every message carries `hopCount` / `maxHops` and a UUID. A device that
receives a new (not-yet-seen) message applies it locally, then rebroadcasts
it to every other directly-connected peer (never back out the link it came
from) with `hopCount + 1`. This gives basic range extension — A↔B↔C lets A
and C reach each other through B — without a routing table, appropriate for
small team sizes (roughly 4–15 people). SOS messages get a higher hop
budget (8 vs. 4 for routine traffic) so they propagate further.

### Project layout

```
app/src/main/java/com/ottm/app/
  MainActivity.kt          — permission flow, service binding, Compose root
  OttmApplication.kt       — shared singletons (DB, identity, repository), osmdroid config
  data/
    IdentityStore.kt       — device UUID, call sign, group code (SharedPreferences)
    model/                 — Peer, ChatMessage, TrailPoint, SosAlert
    db/                    — Room DAOs + AppDatabase
    repository/TeamRepository.kt — single source of truth
  network/
    MessageProtocol.kt     — JSON wire format + relay envelope
    NearbyConnectionsManager.kt — thin Nearby Connections wrapper
    MeshRelayEngine.kt     — decode/relay/de-dup, bridges network → repository
  location/
    TeamMeshService.kt     — foreground service: GPS + mesh + notifications
  viewmodel/MainViewModel.kt
  ui/                      — Jetpack Compose screens (Map/Team/Chat/Setup)
```

## Building it

Requires Android Studio (Koala/2024.1+ recommended) with an Android SDK
(compileSdk/targetSdk 34) installed — **this repository was authored and
reviewed without access to the Android SDK/emulator**, so the first thing
to do is open it in Android Studio, let Gradle sync, and fix up anything
version-specific that has drifted since (AGP 8.4.2 / Kotlin 1.9.24 / Compose
BOM 2024.06.00 were current at time of writing).

```
1. Android Studio → Open → select the ottm-app/ folder
2. Let Gradle sync (downloads AGP, Kotlin, AndroxdX, Nearby Connections,
   osmdroid, Room)
3. Run on two or more physical Android devices (API 26+) — Nearby
   Connections needs real Bluetooth/Wi-Fi radios, so the emulator will not
   demonstrate the mesh (GPS can be simulated in the emulator, but P2P
   cannot).
```

### Permissions

The app requests, at first launch: precise + coarse location, the Android
12+ granular Bluetooth permissions (`BLUETOOTH_ADVERTISE/CONNECT/SCAN`),
`NEARBY_WIFI_DEVICES` and `POST_NOTIFICATIONS` on Android 13+.
`ACCESS_BACKGROUND_LOCATION` is declared in the manifest but — per current
Play policy — devices on Android 11+ will only grant it via "Allow all the
time" from system Settings, not from an in-app runtime prompt; the app
still works with foreground-only location, it just stops broadcasting your
position when the screen is off and the OS decides to restrict it. If a
real field deployment needs guaranteed background tracking, add the
Settings-redirect flow before submission — it wasn't implemented here to
keep the permission story honest for a first prototype.

### Offline map (osmdroid)

The Map screen is configured with `setUseDataConnection(false)` — it will
**never** attempt a network tile fetch, which is the honest way to
demonstrate "works with no internet" to an evaluator. Instead, osmdroid
scans its configured tile-cache directory for local archive files
(`.mbtiles`, `.sqlite`, `.zip`, `.gemf`) and serves tiles from them.

To stage an offline Kohima map before a demo:

1. Download or export an `.mbtiles` archive covering Kohima at a useful
   zoom range (e.g. via [Maperitive](http://maperitive.net/),
   [QGIS](https://qgis.org) + the QuickMapServices/MBTiles export plugin,
   or a commercial offline-map provider). Keep the zoom range modest
   (10–16) to keep the file size manageable for a phone.
2. Connect the device, install the app once (so its data directory exists),
   then copy the file to:
   `Android/data/com.ottm.app/files/osmdroid/tiles/kohima.mbtiles`
   (`adb push kohima.mbtiles /sdcard/Android/data/com.ottm.app/files/osmdroid/tiles/`)
3. Relaunch the app. The map defaults to centering on Kohima
   (25.6751° N, 94.1086° E — see `MapScreen.kt`) until a GPS fix arrives.

Without a staged archive the map view will simply show a blank/grey
basemap with markers still plotted correctly on top — locations, breadcrumb
trails and SOS pins do **not** depend on the basemap tiles being present.

### Group code

All team devices must enter the same **group code** on the Setup tab
before starting (default `OTTM-DEFAULT`). This is used to scope Nearby
Connections' `serviceId`, so nearby non-team OTTM installs (e.g. at a
multi-team exercise) don't automatically mesh together. Changing it
currently requires restarting the app (documented in-app); wiring a live
mesh restart on save is a natural next iteration.

## What's real vs. what still needs validation

Real, implemented, and consistent end-to-end in this codebase:
- Nearby Connections advertising + discovery + connection lifecycle
- JSON mesh protocol with multi-hop relay and message de-duplication
- GPS capture → local state → mesh broadcast, on a repeating foreground-service loop
- Group chat (persisted, multi-hop, marked "relayed" when hopCount > 0)
- SOS: broadcast, heads-up notification on receipt, and resolution propagated back through the mesh
- Battery percentage sharing, breadcrumb trail persistence, stale-peer detection
- Call-sign identity (no phone numbers ever leave the device)

Not yet done — needed before claiming a higher TRL:
- No multi-device lab test has been run (this was authored in an
  environment without the Android SDK/physical devices available)
- No confirmation UI for incoming connections (currently auto-accepts any
  device advertising the same group code/serviceId — fine for a small
  trusted team on a range/exercise, worth hardening before wider use)
- No encryption at the application layer beyond whatever Nearby Connections
  provides natively (it does encrypt the channel, but payload contents are
  not additionally signed/encrypted here — see "Cyber Security
  Considerations" as a section to add to the full report)
- Offline map tiles must be side-loaded manually (documented above); there
  is no in-app "download this area while you still have signal" flow yet
- Background location on Android 11+ needs the Settings-redirect flow
  mentioned above for guaranteed always-on tracking

## Suggested next steps toward TRL 4/5

1. Install on 3–4 devices, verify advertise/discover/connect, location
   fan-out, chat delivery (direct and relayed by physically separating
   devices), and SOS end-to-end.
2. Stage an offline Kohima tile pack and confirm the map renders fully
   offline (airplane mode, Wi-Fi off).
3. Run a short foot patrol with the app backgrounded to validate the
   foreground service keeps GPS + mesh alive and battery drain is
   acceptable.
4. Feed the results back into the TRL/Novelty/Feasibility write-up already
   drafted for the innovation submission.
