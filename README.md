<div align="center">

<img src="docs/logo.svg" width="112" alt="WARP Tuner logo">

# WARP Tuner

**Get Cloudflare WARP working when your ISP blocks or throttles the usual servers.**

[Download](#getting-started) · [How it works](#how-it-works) · [FAQ](#faq) · [Build](#building-from-source)

Android 7.0+ · No root · MIT · Not affiliated with Cloudflare

</div>

## Why this exists

The official WARP app connects through a small set of default addresses. Some ISPs block or slow exactly those, so WARP hangs on "Connecting" or crawls.

However, WARP is reachable through many other addresses and ports. WARP Tuner tests them from your phone, on your network, ranks the ones that answer, and connects to the best one.

## Screenshots

| Home | Servers | Settings | Stats |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="200" alt="Home screen"> | <img src="docs/screenshots/servers.png" width="200" alt="Servers tab"> | <img src="docs/screenshots/settings.png" width="200" alt="Settings"> | <img src="docs/screenshots/stats.png" width="200" alt="Connection stats"> |

## Getting started

> [!IMPORTANT]
> The first scan creates a free WARP account for you, which means accepting [Cloudflare's Terms of Service and Privacy Policy. ](https://developers.cloudflare.com/warp-client/legal/)

**Option A — Direct APK**
1. Download the APK from the [latest release](https://github.com/LuminousCrystal/Warp-Tuner-Android/releases/latest) and install it. Android may ask you to allow installs from your browser.
2. Turn off any other VPN.
3. Tap the toggle. The app finds a server and connects.

**Option B — Obtainium (automatic updates)**
Add this repository URL in Obtainium:
```text
https://github.com/LuminousCrystal/Warp-Tuner-Android
```

## How it works

```mermaid
flowchart LR
    A[Try many addresses and ports] --> B[Keep the ones that reply]
    B --> C[Rank by delay and dropped packets]
    C --> D[Connect over WireGuard]
```

If a saved server stops answering when you connect, the app scans for another. You can also turn on background failover, which watches the connection and switches servers after repeated failed checks.

## What else it does

- **Deep Test** probes the top three servers for longer, to catch ones that drop packets intermittently.
- **Split tunnelling** lets you exclude apps from the VPN, or send only chosen apps through it.
- **Quick Settings tiles** toggle the VPN or rescan without opening the app.
- **Scan presets**, including a data saver, plus custom ports, targets, DNS and MTU.
- **Themes**, including Material You, Catppuccin, Rosé Pine and Gruvbox.
- **Backup and diagnostics** to move your settings or report a bug.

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

No root, no paid plan. First scan registers a free WARP account (which means accepting Cloudflare's terms). Paid WARP+ / Zero Trust accounts aren't supported as of now.

</details>

<details>
<summary><strong>Can I choose a country?</strong></summary>
<br>

No. WARP routes you to the closest/best edge it picks, not a country you choose.

</details>

### Connections & Setup

<details>
<summary><strong>Can I use split tunnelling?</strong></summary>
<br>

Yes. Inside WARP Tuner you can use bypass or include-only split tunnelling, along with LAN access, custom DNS, and MTU tweaks.

</details>

<details>
<summary><strong>Can I run another VPN or proxy at the same time?</strong></summary>
<br>

No. Android only lets one VPN service hold the tunnel at a time, so turn other VPNs off first.

</details>

<details>
<summary><strong>How do I stop Android killing failover?</strong></summary>
<br>

Set WARP Tuner's battery usage to <strong>Unrestricted</strong> in Android's app info page.

</details>

<details>
<summary><strong>Will scanning eat my battery or mobile data?</strong></summary>
<br>

Very little data and negligible battery. A quick scan is light; <strong>Deep Test</strong> sends more probes and takes longer, so keep an eye on it if you're on a tight data cap. Background failover also backs off on Battery Saver or metered connections.

</details>

### Censorship & Troubleshooting

<details>
<summary><strong>Registration fails on my network.</strong></summary>
<br>

Your network is likely blocking WARP registration. It's rare, but if it happens, turn on another VPN temporarily (e.g. <a href="https://protonvpn.com">ProtonVPN</a>), do the first scan (or go to <strong>Settings &gt; Connection &gt; Register new key</strong>), then turn that VPN off before scanning again.

</details>

<details>
<summary><strong>The scan finds nothing. What should I do?</strong></summary>
<br>

Turn off other VPNs first, then try the <strong>Thorough</strong> preset or switch networks (Wi-Fi vs mobile data). If UDP or WireGuard itself is blocked on that network, scanning won't fix it. AmneziaWG support may come later.

</details>

<details>
<summary><strong>It says connected, but sites don't load.</strong></summary>
<br>

Check <code>https://1.1.1.1/cdn-cgi/trace</code> for <code>warp=on</code>. If it says <code>warp=off</code>, make sure your browser is in the same Android profile (like Private Space) as the app and isn't excluded by split tunnelling.

</details>

<details>
<summary><strong>Does it work against heavy censorship?</strong></summary>
<br>

It helps when specific WARP IPs or ports are blocked. It won't save you if the network detects and drops WireGuard itself, there's no obfuscation here.

TL;DR: Outside places doing full WireGuard protocol blocking (like Russia, China, or Iran), it usually works. I built it because my own network is known for blocking WARP endpoints while leaving WireGuard alone. AmneziaWG may show up eventually.

</details>

<details>
<summary><strong>Why does failover take a while?</strong></summary>
<br>

It waits for a few failed checks before reacting, and Android can stall background work in deep sleep. Traffic can also leak briefly while it reconnects. If this is a problem for you, keep background failover disabled.

</details>

### Privacy & Bugs

<details>
<summary><strong>Is my private key shared?</strong></summary>
<br>

No. The private key never leaves the app. Registration sends the public key and additional details, such as your phone model, to Cloudflare.

</details>

<details>
<summary><strong>How do I report a bug?</strong></summary>
<br>

Open an issue and paste <strong>About &gt; Copy diagnostics</strong>. Read the preview first and strip anything you don't want public.

</details>

## Privacy

Your WireGuard key stays in the app's private storage and is never exported. Diagnostics stay on your phone until you copy them.

The app contacts Cloudflare to register, scan, carry VPN traffic and check the connection. It contacts GitHub to look for updates when you open the About page.

## Building from source

You need JDK 17, Android SDK 35 and Gradle 8.9.

```bash
git clone https://github.com/LuminousCrystal/Warp-Tuner-Android.git
cd Warp-Tuner-Android
gradle :app:assembleRelease
```

The APK appears in `app/build/outputs/apk/release/`. To sign it with your own key, set `KEYSTORE_FILE` and `KEYSTORE_PASSWORD` (key alias `warptuner`). Otherwise a debug key is used.

## Credits

An Android version of [Warp-Tuner](https://github.com/LuminousCrystal/Warp-Tuner), the Linux command-line tool. Released under the [MIT Licence.](LICENSE)
