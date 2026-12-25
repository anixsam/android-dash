# Ride Dash

A handlebar dashboard for a spare Android phone (built on a Redmi 12) on a motorcycle. It shows GPS speed, the
next turn from Google Maps, and your iPhone's calls, notifications and music,
in a dark frosted-glass design. Nothing is installed on the iPhone: the app
uses Apple's built-in accessory services, ANCS (notifications and calls) and
AMS (media), over Bluetooth Low Energy.

Design: the canvas "Bike dashboard for Redmi 12". Plan: "Redmi bike dash:
implementation plan".

## Status

| Milestone | State |
| --- | --- |
| 1. Bluetooth link: advertise, pair, subscribe to ANCS and AMS | Works on a real iPhone |
| 2. Calls: Accept / Decline / Hide | Written, needs a real-phone test |
| 3. Music: now playing, play/pause, skip, volume | Written, needs a real-phone test |
| 4. Glass UI: dash, call screen, toast, setup, landscape + portrait | Written |
| 5. Navigation: map, offline routing and search, voice, turn popup, sharing | Written, needs a ride test |
| 6. Hardening: boot, home screen, MIUI, heat | Partly: home-screen mode, setup checks, heat dimming |

Online album art lookup is planned for v2; v1 shows a gradient tile.

## Build and install

1. Open this folder in Android Studio (Ladybug or newer). Let it sync; accept
   any suggested Gradle or plugin upgrade.
2. On the dash phone: Settings › About phone › tap "OS version" 7 times, then turn on
   USB debugging under Additional settings › Developer options.
   On MIUI/HyperOS also turn on "Install via USB".
3. Connect the dash phone by USB and press Run. Or build `app-release.apk`
   (Build › Build APK) and copy it to the phone.
4. On first start the app renames the phone's Bluetooth name to "Ride Dash",
   the name the iPhone shows. Rename it in Settings › Bluetooth if you prefer;
   the app won't change it again.

## First run

The app opens a setup checklist:

1. Allow Bluetooth, location and notifications.
2. Give it notification access (for Google Maps turns).
3. Battery: No restrictions. MIUI Autostart: on. Lock it in Recents.
4. Press Home, pick Ride Dash, "Always".

Then pair: on the iPhone go to Settings › Bluetooth, tap the dash phone under
Other Devices, confirm the code on both phones, and allow "Share System
Notifications". The setup screen shows a live Bluetooth log; the gear icon on
the dash's rail opens it again later.

The setup screen's "iPhone connection" card lists the phones already paired
with the dash phone, marks the one in use, and has Use this, Reconnect, Forget and
Bluetooth settings buttons. A new iPhone can't be found from the dash phone:
iPhones don't advertise themselves, so the first pairing always starts from the
iPhone's Settings › Bluetooth.

## Map and routing

Tap the map card on the dash, or the Map tile in the rail, to open the map.

- Tap **Where to?** to type with the dash's own big-key keyboard (works with gloves).
  Results show their distance; pick one to preview it, then **Go** or **Set Home**.
  Long-press the map to drop a pin. Recent places are listed before you type.
- While routing, the map card and the green banner show the next turn, spoken
  directions play (toggle with the speaker button), and leaving the route by about
  60 m reroutes. When another app is in front, a turn card floats over it
  (needs "Display over other apps", on the setup screen).
- **Stop** ends the route; it also ends itself 30 s after you arrive.

### Offline

Open **Offline maps** (download button on the map screen), pick City (30 km),
District (80 km) or State (160 km) around where you are, and download on Wi-Fi:

1. **Map**: OpenFreeMap vector tiles, zoom 0–14, stored by MapLibre.
2. **Road data**: BRouter's 5°×5° `.rd5` files from brouter.de. Routing then
   runs on the phone with the BRouter engine (`brouter/`, MIT), car profile at 70 km/h.
3. **Search index**: places, shops and roads pulled out of the map tiles into
   an SQLite full-text index, ranked by match and distance.

With data, search also asks Photon and merges the results, and trips that leave
the offline area are routed by the public OSRM server.

### Navigate with Google Maps (default)

Settings › Navigate with: **Google Maps** or **Ride Dash**. With Google Maps, Go (or a
place or route sent from the phone) opens Google Maps navigation on the dash phone,
stops included, in the travel mode below (two-wheeler for Bike). The dash plans
nothing itself: its turn card, distance and ETA are Google's own, read from Maps'
navigation notification. Google Maps stays in front while it guides, with the Dash
chip and the remove-phone reminder floating over it; tap **Dash ›** to bring the dash back. Google doesn't share its route line, so
the dash map shows just the destination and stop pins. Settings › Dash's own route line ›
Show draws the dash's own line when its length matches Google's (within 10 %), from the
next trip on; it can still follow different roads. **Stop** on the dash also presses *Exit navigation* on
Google Maps' notification; if that doesn't work, the dash says so. Over Google Maps a small chip shows speed
and taps back to the dash; the dash's route bar has a Google Maps button to go back.
Stops and arrival raise a bubble on the dash, checked with the dash's own GPS.
For use without data, download an offline area in Google Maps too.

### Calls and messages over other apps

Over Google Maps the "Dash ›" chip shows your speed. Tap its left side (km/h ▾) to open it
up: the time, the iPhone's link and battery, the dash phone's battery, the trip (destination,
distance left, arrival), what's playing, and a standing "take the phone off the holder"
reminder. Tap the top row's left side again to close it; "Dash ›" opens the dash.
While a trip runs with Google Maps in front and Holder reminder on, a separate small float on
the left edge says "Don't forget to remove phone" (drag it anywhere; touches elsewhere still reach Maps).
After answering a call from the dash, the green call timer closes when music resumes on the
iPhone, or tap it; iOS doesn't tell the dash when a call ends.

While Google Maps or another app is in front, a ringing call floats along the bottom of the
screen with **Decline** and **Accept**; the arrow hides it and the phone keeps ringing.
iPhone notifications float as the same bubbles as on the dash, on the right edge below
the back-to-dash chip (only who it's from while riding). The chip itself shows speed and the
iPhone: a green dot and its battery while linked, a red dot and "No phone" when not. The
iPhone doesn't share its mobile signal over Bluetooth, so that can't be shown. All of this
needs *Calls and turns over other apps* on the setup screen.

### Riding mode

From about 10 km/h, messages show only who they're from, place search is locked, and the music,
map and route buttons get bigger. It ends 3 s after you stop. The dash's own notes (stop reached,
arrived) always show. Settings › Riding mode turns it off.

### Overspeed alert

Off until you turn it on in Settings › Overspeed alert and set your own limit in steps of
5 km/h. Above it, the speed turns red (also on the chip over Google Maps) and the dash beeps,
again every 15 s until you slow to 3 km/h under the limit. It doesn't know each road's limit.
The beep plays at the phone's media volume.

### Holder reminder

At the end of a ride (at least 3 minutes moving) the dash reminds you to take the
phone off the handlebar, only once you've stopped: 15 s after the bike's power to the
phone goes off, when your pocket phone's Bluetooth link drops (you walked away), 10 s after
stopping at your destination, or after 5 minutes parked. The card goes away by itself when
you ride on, and the next stop can remind you again. It sounds, vibrates and shows a full-screen card
on the dash; with Google Maps or another app in front it floats over it instead (with
*Calls and turns over other apps* on), so Maps stays up.
Settings › Holder reminder turns it off; "Test reminder in 5 s" there shows it without a ride
(switch to Google Maps meanwhile to see it float).

### Car, bike or walking

The map's mode button (or Settings › Route for) switches how routes are planned:
**Car** (90 km/h target), **Bike** (motorcycle: 70 km/h, avoids expressways) or
**Walk** (paths and footways, 4.7 km/h). Changing it re-plans a running route.
Times come from the routing engine's own speed model on OpenStreetMap roads, with
no live traffic, so they won't match Google Maps exactly.

### Sending a place to the dash

- **On the dash phone**: Share from Google Maps (or open a map link / `geo:` link)
  and pick Ride Dash. The place opens with **Go**.
- **From the phone (quiet, recommended)**: make a Shortcut "Send to Ride Dash" with
  *Show in Share Sheet* on (accepts URLs, Text, Maps) and these actions:
  1. *Get URLs from Input* (Shortcut Input)
  2. *Expand URL* (so the dash needs no data for short links)
  3. *Text*: `{"rd":1,"url":"` + Expanded URL + `"}`
  4. *Show Notification*: title `Ride Dash`, body the Text.

  The `"rd"` marks the notification as data: the dash clears it on the phone straight
  away and shows its own bubble ("Route to …") with **Go** (start it on the dash) and,
  once tapped open, **Google Maps** (show the route there without starting it). Nothing
  starts until you tap. Only the Shortcuts app can do this: the same text in a chat shows
  as a normal message. Add `"go":true` to start at once, `"go":false` to open it on the map.
  To stop the phone itself buzzing: Settings › Notifications › Shortcuts, turn off
  Sounds and Banners but keep Notification Centre on (the dash only gets
  notifications that reach Notification Centre).
- **Data format**, for your own Shortcuts:
  `{"rd":1, "from":…, "via":[…], "to":…, "go":true}`. Each place is `[lat, lon]`,
  `[lat, lon, "Name"]`, `{"lat":…, "lon":…, "name":…}` or a name / address to look up.
  `from` is optional (defaults to here). `url` can carry a Maps link instead of `to`.
- **Simple version**: one action, *Show Notification* with the Shortcut Input. The
  place shows as a normal bubble with **Go** and **Google Maps**.
- **From a chat**: a WhatsApp or Messages notification with a map link gets a
  **Go** button on its bubble that starts the route at once. Tap the bubble to open it:
  **Google Maps** shows the place in Google Maps on the dash phone without starting a
  route; a message with any other link gets **Open**, which opens it on the dash phone
  (browser, YouTube…). The notification list has the same buttons (Maps / Open). They're
  hidden while riding. Turn on *Start routes
  from messages* on the setup screen to start them without a tap (6-second Cancel window).

### Phones

Tap the phone status in the top bar (it shows the phone's battery while connected)
to see recent phones, newest first, and **Connect** to any of them. The same list is
in Settings. A phone that has never paired can't appear: pair it once from the
phone's Settings › Bluetooth.

### Notifications

Phone notifications float as bubbles in the top-right corner, newest on top. Swipe
one sideways or up to dismiss it; tap it to expand it (its timer stops) and show
Clear / Dismiss.

### Notification list

The bell on the rail (with an unread count) opens every notification since the dash
started, up to 50: Go for locations, Clear (also clears it on the iPhone), swipe to
remove, Clear all. If none arrive, check Settings › Bluetooth › Ride Dash (i) ›
Share System Notifications on the iPhone; the log on the setup screen lists each one.
If one app is missing (say WhatsApp), check that it isn't locked with **Require Face ID**
(long-press its icon): iOS doesn't share a locked app's notifications.

### Settings

The Settings button on the rail: Dark or Light theme (the map switches to a light
style too, and offline areas cover both), a 12- or 24-hour clock, and **Dim after dark**:
on bike power the screen is at full brightness by day and eases down to 35 % around sunset,
worked out from your position without data.

### Big map

The corner button on the dash's map switches to a big map: the music card and tiles
step aside and a one-line player sits on the map. It turns on by itself when a
route starts.

**Whole routes**: share directions instead of a place (Google Maps: plan the route
with stops, then Share; links like `/maps/dir/A/B/C` or `?api=1&origin=…&waypoints=…`,
Apple Maps `saddr`/`daddr`). The dash finds every stop (offline index first, then
online), shows "From here → 1. … → destination", and routes through the stops in order.
A start that isn't where you are becomes the first stop; a start within 1 km is
skipped. Stops count as reached within 60 m, and reroutes keep the ones still ahead.

Google's short links (maps.app.goo.gl) need data to open; Apple Maps links and
full Google links carry coordinates and work offline.

### Voice in the helmet

Pair the helmet headset with the dash phone as its second phone (most Sena,
Cardo and similar units take two). The iPhone stays the main phone for calls and
music; the dash speaks turns on the second channel.

## Android Auto and CarPlay with Open Headunit

The **Auto** tile (next to Go Home) opens
[Open Headunit](https://github.com/andreknieriem/open-headunit), an open-source
(AGPL-3.0) app that turns the dash phone into an Android Auto or Apple CarPlay
screen. It's a separate app, so its code isn't bundled into Ride Dash; if it
isn't installed, the tile opens its download page.

- **iPhone (CarPlay):** plug a USB CarPlay box such as the Carlinkit
  CPC200-CCPA (or another AutoKit-compatible dongle) into the dash phone with a
  USB-C OTG adapter, then turn on Settings › CarPlay › USB CarPlay Box in Open
  Headunit. The box holds the Apple MFi chip, so nothing else is needed. The
  app's native CarPlay modes skip the box but need your own MFi certificate
  and key, which you can't get as an individual. CarPlay support is
  experimental. Siri must be on, or the screen stays black.
  See the [CarPlay guide](https://headunit.andrerinas.com/guides/carplay/).
- **Android phone (Android Auto):** connect it with a USB OTG cable, or
  wirelessly with Open Headunit's "Wireless Helper" on the same hotspot.
- The dongle uses the dash phone's only USB-C port, so to charge from the bike
  at the same time use an OTG hub with charging pass-through.
- Press Home to come back to the dash.

## Layout

```
protocol/   Pure Kotlin: ANCS/AMS byte formats, reply reassembly, Maps text parser,
            OSRM/Photon parsing and route guidance.
            Unit tested on the JVM: ./gradlew :protocol:test
brouter/    BRouter routing core (MIT), vendored unchanged; see brouter/README.md
app/        Android app
  ble/        PhoneLink (advertise, GATT server, GATT client, ANCS + AMS), GattQueue
  service/    DashService: foreground service that owns Bluetooth, GPS and battery
  location/   SpeedTracker: GPS speed at 1 Hz, smoothed
  nav/        NavEngine (search, routing, guidance, rerouting), OfflineRouter (BRouter), Voice
  offline/    OfflineStore (downloads), PlaceIndex (search index), Http, MapConfig
  maps/       MapsNotificationListener: reads Google Maps' navigation notification
  state/      DashState + DashRepository: one StateFlow the UI draws
  ui/         Compose screens: DashScreen, MapScreen, CallOverlay, NotificationToast, SetupScreen
  ui/map/     DashMap: MapLibre map view with the route line and your position
```

## What was checked

- GitHub Actions builds the whole app and runs the `protocol` unit tests on every pull
  request and on `main` (`.github/workflows/build.yml`).
- The Bluetooth, GPS, Maps and state code compiles against the Android 15
  framework classes.
- The Compose screens, including the map, compile against Compose 1.7, Haze 1.1.1
  and MapLibre 11.6.1.
- The iPhone link has been confirmed on a real phone. The map and routing have
  not run on a device yet.

## Known limits

- No call audio on the dash phone: calls stay on the iPhone and the helmet.
- No dialling, text replies, contacts or album art from iOS.
- After the iPhone restarts, unlock it once before notifications flow.
- Maps' notification text is undocumented; if an update breaks parsing, the
  banner shows the raw text.

Fonts: Barlow and Barlow Condensed, SIL Open Font License (see `licenses/`).
