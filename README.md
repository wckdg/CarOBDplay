# TurboReady

Floating engine-temperature and turbo-cooldown badge for Android head units and phones.
Built for a **BMW E92 330xd (N57, xDrive)**, but works with any OBD2 car and an ELM327 adapter.

![screenshots](docs/screenshots-1.1.png)

## What it does
- **Warm-up badge** over every app (navigation, music, split screen). It never takes a window or focus, so you can keep using the maps.
  - Signature style (default): black body, ring fills **red → white**, label **EASY / ALMOST / PUSH**.
  - Traffic-light style: solid red / orange / green.
  - The number is oil temperature (`OIL`), or coolant (`COOL`) if oil isn't available.
- **Turbo cooldown**: watches the last 5 min for hard driving (load > 70 % or rpm > 3500 or speed > 150 km/h, all adjustable). Stop at idle and the badge turns ice-blue and counts down **30–90 s** depending on the load score. At zero you get a vibration and chime and **SAFE TO SWITCH OFF**. Calm drives never trigger it.
- **Pill contents (v1.1)**: pick up to **5** values in any order: main temp, oil, water (coolant), RPM, turbo, load, speed, status. Shown with **icons**, **text** (OIL, RPM, TRB, H2O, KMH) or values only. During a cooldown the turbo value becomes the countdown (added first if it's not in your list).
- **Themes (v1.1)**: Signature, Stealth, M Sport, Alpine (white), Carbon & Gold, Traffic light, or **Custom**: set every colour (body, text, cold, warming, ready, cooldown) from swatches or hex. Optional solid fill. Live preview in settings.
- **Dashboard app (v1.1)**: open TurboReady as a normal app, full screen or **in split screen next to your music player**, and it shows everything (big gauge + oil, water, RPM, turbo, load, speed). While it's on screen the floating pill hides; swipe back to music and the pill returns. The layout adapts to any window size. Optional "keep screen on".
- **Pinch to resize (v1.1)**: two fingers on the pill: spread = bigger, pinch = smaller (32–130 dp). Text, icons and the ring scale together. A long pill never grows wider than the screen.
- **Tap** = details for 5 s · **short hold or move** = drag (snaps to edge, position remembered) · **long hold (1.2 s)** = hide for 10 min.
- Foreground service, autostart on boot / charger / Bluetooth, auto-reconnect when the ignition comes on.
- **Demo mode** with a simulated drive (4.5-minute loop).

## Install
1. Copy `TurboReady-1.1.apk` to the head unit or phone and install it (allow "unknown sources"). Installing over 1.0 keeps your settings.
2. Open TurboReady → **Permissions**: allow *Display over other apps*, *Nearby devices / Location*, *Notifications*, *Unrestricted battery*.
3. Pair the ELM327 in Android Bluetooth settings (PIN `1234` or `0000`). BLE adapters (Vgate iCar Pro BLE) don't need pairing.
4. **OBD adapter → Select** → pick it. Protocol `6` = CAN 500 kbit, correct for E9x (D-CAN).
5. Turn on **Running**. Done: from now on it starts by itself.

Head units (FYT/TS10/PX5…) often only sleep. The service keeps running and reconnects when you start the car. If your unit has an *Autostart* whitelist, add TurboReady to it.

## BMW oil temperature (custom command)
Standard PID `5C` (oil temp) is usually **not** supported by the BMW DDE. The app detects this and falls back to coolant (`05`) automatically.
To get real oil temperature, enter the manufacturer request in **Custom oil temperature command** (the same fields as a Car Scanner custom PID):

| Field | BMW D-CAN typical value | Meaning |
|---|---|---|
| Header (ATSH) | `6F1` | BMW tester address |
| Ext. addr (ATCEA) | `12` | DDE (engine ECU) |
| Rx filter (ATCRA) | `612` | DDE response ID |
| Request | `22xxxx` | the DID for oil temperature, taken from Car Scanner / forum |
| Formula | e.g. `A-40` | A, B, C… = bytes after `62xxxx` |

Press **Test**. It shows the value and the raw answer. Use the **Adapter terminal** to try requests by hand, and **Diagnostic log → Verbose → Export/Share** to keep the raw traffic.
Note: `ATCEA` needs a genuine ELM327 v1.4b+/v2.x or an OBDLink. Cheap "v1.5" clones often answer `?` (the app tells you so).

## Build
```
./gradlew testDebugUnitTest assembleDebug     # needs Android SDK 35, JDK 17+
./gradlew connectedDebugAndroidTest           # pinch-resize test on a device/emulator
```
Kotlin, Jetpack Compose (settings), plain Views for the overlay (light, no lifecycle needed), coroutines.

| Path | Purpose |
|---|---|
| `core/` | pure logic: ELM parser, formula evaluator, cooldown score, demo simulator (unit-tested) |
| `obd/` | SPP + BLE transports, `Elm327` client (init, PIDs, custom command) |
| `engine/TurboEngine.kt` | connection loop, polling, reconnect, state |
| `overlay/` | floating badge (pinch resize, pill cells), details panel, `BadgeModels` (what the pill shows) |
| `service/` | foreground service, boot receiver, alerts |
| `ui/` | dashboard (split-screen aware) + settings (Compose) |
