# Redmi Dash

A handlebar dashboard for a Redmi 12 on a motorcycle. It shows GPS speed, the
next turn from Google Maps, and your iPhone's calls, notifications and music,
in a dark frosted-glass design. Nothing is installed on the iPhone: the app
uses Apple's built-in accessory services, ANCS (notifications and calls) and
AMS (media), over Bluetooth Low Energy.

Design: the canvas "Bike dashboard for Redmi 12". Plan: "Redmi bike dash:
implementation plan".

## Status

| Milestone | State |
| --- | --- |
| 1. Bluetooth link: advertise, pair, subscribe to ANCS and AMS | Written, needs a real-phone test |
| 2. Calls: Accept / Decline / Hide | Written, needs a real-phone test |
| 3. Music: now playing, play/pause, skip, volume | Written, needs a real-phone test |
| 4. Glass UI: dash, call screen, toast, setup, landscape + portrait | Written |
| 5. Navigation: Maps turn banner and GPS speed | Banner + speed written; offline map card still a placeholder |
| 6. Hardening: boot, home screen, MIUI, heat | Partly: home-screen mode, setup checks, heat dimming |

Online album art lookup is planned for v2; v1 shows a gradient tile.

## Build and install

1. Open this folder in Android Studio (Ladybug or newer). Let it sync; accept
   any suggested Gradle or plugin upgrade.
2. On the Redmi: Settings › About phone › tap "OS version" 7 times, then turn on
   USB debugging under Additional settings › Developer options.
   On MIUI/HyperOS also turn on "Install via USB".
3. Connect the Redmi by USB and press Run. Or build `app-release.apk`
   (Build › Build APK) and copy it to the phone.
4. Optional: rename the Redmi's Bluetooth name to "Redmi Dash"
   (Settings › Bluetooth › Device name). That is the name the iPhone shows.

## First run

The app opens a setup checklist:

1. Allow Bluetooth, location and notifications.
2. Give it notification access (for Google Maps turns).
3. Battery: No restrictions. MIUI Autostart: on. Lock it in Recents.
4. Press Home, pick Redmi Dash, "Always".

Then pair: on the iPhone go to Settings › Bluetooth, tap the Redmi under
Other Devices, confirm the code on both phones, and allow "Share System
Notifications". The setup screen shows a live Bluetooth log; the gear icon on
the dash's rail opens it again later.

The setup screen's "iPhone connection" card lists the phones already paired
with the Redmi, marks the one in use, and has Use this, Reconnect, Forget and
Bluetooth settings buttons. A new iPhone can't be found from the Redmi:
iPhones don't advertise themselves, so the first pairing always starts from the
iPhone's Settings › Bluetooth.

## Layout

```
protocol/   Pure Kotlin: ANCS/AMS byte formats, reply reassembly, Maps text parser.
            Unit tested on the JVM: ./gradlew :protocol:test
app/        Android app
  ble/        IphoneLink (advertise, GATT server, GATT client, ANCS + AMS), GattQueue
  service/    DashService: foreground service that owns Bluetooth, GPS and battery
  location/   SpeedTracker: GPS speed at 1 Hz, smoothed
  maps/       MapsNotificationListener: reads Google Maps' navigation notification
  state/      DashState + DashRepository: one StateFlow the UI draws
  ui/         Compose screens: DashScreen, CallOverlay, NotificationToast, SetupScreen
```

## What was checked

- `protocol` builds and its 22 unit tests pass.
- The Bluetooth, GPS, Maps and state code compiles against the Android 15
  framework classes.
- The Compose screens compile against Compose 1.7 and Haze 1.1.1.
- `MainActivity` and `DashService` have not been compiled yet (they need the
  AndroidX libraries from Google's Maven repository). Android Studio's first
  sync and build will be their first check.
- Nothing has run on a real Redmi or iPhone yet. Milestone 1's test is the
  first thing to do: pair, then watch the Bluetooth log for notifications.

## Known limits

- No call audio on the Redmi: calls stay on the iPhone and the helmet.
- No dialling, text replies, contacts or album art from iOS.
- After the iPhone restarts, unlock it once before notifications flow.
- Maps' notification text is undocumented; if an update breaks parsing, the
  banner shows the raw text.

Fonts: Barlow and Barlow Condensed, SIL Open Font License (see `licenses/`).
