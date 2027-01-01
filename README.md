# رفيق المحطة — Proximity Voice Alert (Android App)

An accessibility-first Android application built with **Kotlin, Jetpack Compose, and Material 3** for blind and low-vision passengers relying on **TalkBack**. It monitors live travel progress in a Foreground Service and delivers an **internal high-priority musical chime + Arabic/English TTS announcement + tactile vibration** before arriving at a destination, with automatic offline distance/geofence fallback inside tunnels or low-signal areas.

---

## Highlights & Features (v2.4.0)

- **Accessibility-First TalkBack UI**: Logical focus order, large touch targets, customizable in-app **Font Size scaling**, high-contrast Dark & Light Mode, and clear Arabic/English semantics across Search, Favorites, Active Trip, and categorized Settings.
- **«أين أنا الآن؟» & «المعالم القريبة»**: High-accuracy GPS location & nearby landmark announcements with musical intro chime + Arabic/English TTS.
- **Smart Auto-SMS Trip Sharing (`SmsTriggerEngine`)**:
  - Sends automatic SMS updates with current location, Google Maps pin, and expected arrival clock time based on **distance traveled** (configurable, default every 2 km).
  - Sends an **instant SMS** whenever the expected arrival clock time shifts (e.g. `كان 03:00 م ← أصبح 03:10 م`).
  - Sends an automatic **arrival confirmation SMS** upon reaching the destination (`لقد وصلت الآن إلى المكان المحدد`).
  - Dual-SIM aware with a 1-tap Messages app fallback if an OEM restricts silent background SMS, and live contact management right inside the Active Trip screen.
- **Traffic Congestion & Road Incident Alerts (`TrafficDelayDetector`)**: Detects heavy traffic or prolonged road standstills, announces delays verbally, and notifies your SMS contact.
- **Rich Sound Library & Danger Wake-Up Alarm**: 15 bundled alert chimes (PA chimes, alarms, clocks, timers) + custom audio file picker + optional loud Danger Alarm + selectable TTS engine & independent app volume.
- **Automatic In-App Updates via GitHub Releases**: Pre-configured to check [GitHub Releases](https://github.com/mohamedelminshawi-crypto/rafiq-al-mahatta/releases) automatically with zero manual links — checks silently on launch and downloads/installs APKs directly inside the app via `FileProvider`.

---

## 1. Plugging In a Real Routing API Key & Custom Providers

### Routing / Live ETA (`RouteEtaProvider`)
By default, the app uses `OfflineSpeedRouteEtaProvider` when no API key is configured so it runs smoothly offline and in local tests.

To enable live traffic-aware ETA via Google Distance Matrix API:
1. Open `local.properties` in the project root and add:
   ```properties
   ROUTING_API_KEY=YOUR_GOOGLE_MAPS_DISTANCE_MATRIX_API_KEY
   ```
2. Rebuild the app. `AppContainer` injects `BuildConfig.ROUTING_API_KEY` into `RemoteDirectionsRouteEtaProvider`.
3. Whenever the network drops (metro tunnel, weak signal, timeout), `RemoteDirectionsRouteEtaProvider` returns `RouteEtaResult.Unavailable`, and `AlertTriggerEngine` switches seamlessly to `TrackingMode.OFFLINE_DISTANCE` (Haversine distance + OS `GeofencingClient`).

### Place Search & Reverse Geocoding (`PlacePickerProvider` / `ReverseGeocoderProvider`)
`HybridPlaceSearchProvider` and `HybridReverseGeocoderProvider` use OpenStreetMap Nominatim (no API key needed) online and automatically fall back to the bundled Arabic-normalized local station directory offline. You can swap them in `di/AppContainer.kt` for Google Places or Mapbox at any time.

---

## 2. Bundled & Custom Alert Audio Files (`res/raw`)

Bundled audio resources in `app/src/main/res/raw/`:
- `alert_chime_airline_intro.ogg` — **CC0 1.0 Public Domain** transit/cabin musical announcement chime (from Wikimedia Commons: `File:Airplane_Chime_Sound_Effect.ogg`), set as the default intro music before TTS speaks.
- `alert_chime_station.wav` — 3-tone transit chime.
- `alert_chime_gentle.wav` — soft 2-tone chime (also used for calm periodic location updates).
- `alert_chime_urgent.wav` — high-visibility chime for noisy trains.

To add your own sound: drop a lowercase `.ogg`, `.wav`, or `.mp3` into `app/src/main/res/raw/`, add an enum entry to `AlertSoundOption`, and map it inside `AlertAudioManager.playChimeInternal()`.

---

## 3. Testing with TalkBack & Mocked GPS Coordinates

### Option A: Built-in Indoor Demo Mode
1. Open **رفيق المحطة** and tap any saved or favorite place (e.g., **محطة مترو الشهداء**).
2. On **Trip Setup**, optionally enable **"نطق مكانك الحالي كل فترة زمنية"** and enable **"وضع المحاكاة التجريبي (للاختبار)"**.
3. Tap **اختبار الصوت الداخلي** or **اختبار النطق** to preview audio, then tap **ابدأ الرحلة الآن**.
4. During the simulated ride, test:
   - Musical intro chime + Arabic TTS alerts & periodic current-place announcements
   - **"اقرأ موقعي وحالة الرحلة صوتياً"** on-demand readout
   - Live periodic speech ON/OFF toggle
   - **"محاكاة دخول نفق"** for `Online ETA <-> Offline Distance` fallback switching
   - **غفوة (+2 دقيقة)** and **إيقاف الرحلة**.

### Option B: Mocked GPS via ADB
```bash
adb emu geo fix 31.2461 30.0300   # ~3.5 km away (Pre-alert)
adb emu geo fix 31.2461 30.0485   # ~1.5 km away (Primary alert)
adb emu geo fix 31.2461 30.0550   # ~800 m away (Offline fallback test with Airplane Mode ON)
adb emu geo fix 31.2461 30.0619   # Arrival
```

---

## 4. Building & Running Unit Tests

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```
