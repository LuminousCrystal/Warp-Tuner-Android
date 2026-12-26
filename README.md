<div align="center">

<img src="docs/logo.svg" width="112" alt="WARP Tuner logo">

# WARP Tuner

**Find a Cloudflare WARP endpoint that works well on your network, then connect in one tap.**

![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![License: MIT](https://img.shields.io/badge/License-MIT-F4761B)
![No root](https://img.shields.io/badge/root-not%20required-blue)

*Independent tool · Not affiliated with Cloudflare*

</div>

## Screenshots

| Home | Servers | Settings | Stats |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/home.png" width="200" alt="Home screen"> | <img src="docs/screenshots/servers.png" width="200" alt="Servers tab"> | <img src="docs/screenshots/settings.png" width="200" alt="Settings"> | <img src="docs/screenshots/stats.png" width="200" alt="Connection stats"> |

## Features

| | |
|---|---|
| **Scanning** | Ranks endpoints by latency, jitter and loss. Presets and a longer Deep Test. |
| **Connecting** | One-tap toggle and two Quick Settings tiles (on/off, rescan). |
| **Reliability** | Optional background failover. |
| **Control** | Split tunnelling (bypass or include-only), LAN access, custom DNS and MTU. |
| **Appearance** | Material You styles and popular developer palettes. |
| **Support** | Settings export/import and previewable diagnostics. |

## How it works

```mermaid
flowchart TD
    A([Tap the toggle]) --> B{Saved endpoint?}
    B -- Yes --> C[Start WireGuard tunnel]
    B -- No --> D[Scan endpoints]
    D --> C
    C --> E{Server replied?}
    E -- Yes --> F([Connected])
    E -- "No, saved endpoint" --> D
    E -- "No replies left" --> G([Show error])
```

### Background failover

```mermaid
flowchart TD
    W[Wait: 30 s, or 2 min on Battery Saver / metered] --> T{New traffic?}
    N[Network changed] --> P
    T -- Yes --> W
    T -- No --> P{WARP check passes?}
    P -- Yes --> W
    P -- "3 failures" --> R[Rescan or try the next server]
    R --> W
```

Recovery runs at most once every 5 minutes. Monitoring pauses while there is no network.

## Install

1. Download the APK from the [Releases page](https://github.com/LuminousCrystal/Warp-Tuner-Android/releases/latest).
2. Allow installation from your browser or file manager.
3. Turn off other VPNs, open WARP Tuner and tap the toggle.

The first scan registers a free WARP account, which accepts Cloudflare's terms.

## Build from source

Needs JDK 17, Android SDK 35 and Gradle 8.9.

```bash
git clone https://github.com/LuminousCrystal/Warp-Tuner-Android.git
cd Warp-Tuner-Android
gradle :app:assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`. To sign with your own key, set `KEYSTORE_FILE` and `KEYSTORE_PASSWORD` (key alias `warptuner`). Otherwise a debug key is used.

## Privacy

- Your WireGuard key is stored in the app's private storage and is never exported.
- Diagnostics stay on your phone unless you copy them. Review them before posting.
- The app talks to Cloudflare for registration, scanning, the tunnel and health checks.
- Opening the About page asks GitHub for the latest release.

## Limitations

- Traffic may leave the tunnel while failover is reconnecting.
- Failover can be delayed while the phone is in deep sleep.
- Deep Test measures handshake loss, not download speed.
- WARP does not let you choose a country.

## Credits and licence

An Android port of [Warp-Tuner](https://github.com/LuminousCrystal/Warp-Tuner). Released under the MIT licence; see `LICENSE`.
