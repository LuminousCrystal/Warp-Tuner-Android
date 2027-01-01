<div align="center">

<img src="docs/logo.svg" width="112" alt="WARP Tuner logo">

# WARP Tuner

Default WARP endpoints are often slow, congested, or outright blocked behind restrictive ISPs. `Warp Tuner` tests accessible endpoints directly, filters out the best ones, and applies.  

[Download](#getting-started) · [How it works](#how-it-works) · [FAQ](#faq) · [Build](#building-from-source)

Android 7.0+ · No root · MIT · Not affiliated with Cloudflare

</div>

---

## Why this exists

The official WARP app connects through a small set of default addresses. Some ISPs block or throttle those specifically, leaving WARP stuck on "Connecting" or crawling.

WARP however is actually still accessible on many other addresses and ports. WARP Tuner probes them from your phone, on your network, ranks the ones that respond, and connects to the best one over WireGuard.

## Screenshots
| Home | Servers | Settings | Stats |
| :---: | :---: | :---: | :---: |
| <img src="docs/home.png" width="190" alt="Home screen"> | <img src="docs/servers.png" width="190" alt="Servers tab"> | <img src="docs/settings.png" width="190" alt="Settings"> | <img src="docs/stats.png" width="190" alt="Connection stats"> |

## Getting started

> [!IMPORTANT]
> The first scan registers a free WARP account for you, which means accepting [Cloudflare's Terms of Service and Privacy Policy](https://developers.cloudflare.com/warp-client/legal/).

**Option A: Direct APK**
1. Grab the APK from the [latest release](https://github.com/LuminousCrystal/Warp-Tuner-Android/releases/latest) and install it.
2. Disable any other active VPN.
3. Tap the toggle. The app scans for a working endpoint and connects.

**Option B: Obtainium *(auto-updates)***

Add this URL in Obtainium, or click on the button below:

    https://github.com/LuminousCrystal/Warp-Tuner-Android

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/LuminousCrystal/Warp-Tuner-Android">
  <img src="https://img.shields.io/badge/Add%20to-Obtainium-2F6F4E?style=for-the-badge&logo=android&logoColor=white" alt="Add to Obtainium">
</a>

### Themes
A limited themes showcase
| Dark | Light |
| :---: | :---: |
| <img src="docs/dark.jpg" width="190" alt="Dark Themes"> | <img src="docs/light.jpg" width="190" alt="Light Themes"> |

## How it works
```
[Probe addresses & ports] -> [Filter responsive ones] -> [Rank by latency & loss] -> [Connect via WireGuard]
```
If a saved server stops answering on reconnect, the app rescans automatically. Optional background failover monitors the tunnel and switches servers after repeated failed checks.

## Features

- **Deep Test** — probes the top three servers longer to catch intermittent packet loss.
- **Split tunnelling** — exclude apps from the VPN, or route only selected apps through it.
- **Per-app network blocking** — cut off internet access for specific apps over the tunnel.
- **AdGuard DNS toggle** — quick switch to enable AdGuard DNS for ad and tracker blocking.
- **Export WireGuard config** — export your profile as a standard `.conf` file for other WireGuard clients.
- **Quick Settings tiles** — toggle the VPN or rescan without opening the app.
- **Scan presets** — includes a data-saver preset, plus custom ports, targets, DNS, and MTU.
- **Themes** — Material You, Catppuccin, Rosé Pine, Gruvbox, and more.
- **Backup & diagnostics** — export/import settings or generate sanitized bug reports.

## FAQ

### Basics

<details>
<summary><strong>Is this an official Cloudflare app?</strong></summary>
<br>

No. It's an independent project with no affiliation with or endorsement from Cloudflare.

</details>

<details>
<summary><strong>Do I need root or a paid account?</strong></summary>
<br>

No root, no paid plan. First scan registers a free WARP account (which means accepting Cloudflare's terms). Paid WARP+ / Zero Trust accounts aren't supported right now.

</details>

<details>
<summary><strong>Can I choose a country?</strong></summary>
<br>

No. WARP routes you to the closest edge Cloudflare picks, not a country you select.

</details>

### Connections & setup

<details>
<summary><strong>Can I use split tunnelling?</strong></summary>
<br>

Yes. Both bypass and include-only modes are supported, along with LAN access, custom DNS, and MTU tweaks.

</details>

<details>
<summary><strong>Can I run another VPN or proxy at the same time?</strong></summary>
<br>

No. Android only allows one VPN service to hold the tunnel at a time, so turn other VPNs off first.

</details>

<details>
<summary><strong>How do I stop Android from killing failover?</strong></summary>
<br>

Set WARP Tuner's battery usage to <strong>Unrestricted</strong> in Android's app info page.

</details>

<details>
<summary><strong>Will scanning eat my battery or mobile data?</strong></summary>
<br>

Very little data and negligible battery. A quick scan is light; <strong>Deep Test</strong> sends more probes and takes longer, so keep an eye on it if you're on a tight cap. Background failover backs off on Battery Saver or metered connections.

</details>

### Censorship & troubleshooting

<details>
<summary><strong>Registration fails on my network.</strong></summary>
<br>

Your network is likely blocking WARP registration. Turn on another VPN temporarily (e.g. <a href="https://protonvpn.com">ProtonVPN</a>), run the first scan (or go to <strong>Settings > Connection > Register new key</strong>), then turn that VPN off before scanning again.

</details>

<details>
<summary><strong>The scan finds nothing. What should I do?</strong></summary>
<br>

Turn off other VPNs first, then try the <strong>Thorough</strong> preset or switch networks (Wi-Fi vs. mobile data). If UDP or WireGuard itself is blocked, scanning won't fix it. AmneziaWG support may come later.

</details>

<details>
<summary><strong>It says connected, but sites don't load.</strong></summary>
<br>

Check <code>https://1.1.1.1/cdn-cgi/trace</code> for <code>warp=on</code>. If it says <code>warp=off</code>, verify your browser is in the same Android profile (e.g. Private Space) and isn't excluded by split tunnelling.

</details>

<details>
<summary><strong>Does it work against heavy censorship?</strong></summary>
<br>

It helps when specific WARP IPs or ports are blocked. It won't help if the network detects and drops WireGuard itself—there's no obfuscation here. Outside places doing full WireGuard blocking (like Russia, China, or Iran), it usually works.

</details>

<details>
<summary><strong>Why does failover take a while?</strong></summary>
<br>

It waits for a few failed checks before reacting, and Android can stall background work in deep sleep. Traffic can leak briefly while reconnecting; if that's an issue, leave background failover disabled.

</details>

## Privacy

Your WireGuard private key stays in private app storage and is never exported. During registration, only your public key and basic metadata (such as your phone model) are sent to Cloudflare.

Diagnostics stay on-device until you copy them. To report a bug, open **About > Copy diagnostics**, review the output, and strip anything sensitive before posting.

Network requests go only to Cloudflare (registration, scanning, VPN traffic, health checks) and GitHub (update checks when opening the About screen).

## Building from source

Requires JDK 17, Android SDK 35, and Gradle 8.9.

    git clone https://github.com/LuminousCrystal/Warp-Tuner-Android.git
    cd Warp-Tuner-Android
    gradle :app:assembleRelease

The APK outputs to `app/build/outputs/apk/release/`. Set `KEYSTORE_FILE` and `KEYSTORE_PASSWORD` (key alias `warptuner`) to sign with your own key; otherwise a debug key is used.

## Credits

Android port of [Warp-Tuner](https://github.com/LuminousCrystal/Warp-Tuner). Released under the [MIT License](LICENSE).
