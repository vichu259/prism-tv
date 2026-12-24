<p align="center">
  <img src="docs/images/banner.png" alt="Prism TV" width="460" />
</p>

<h1 align="center">Prism TV</h1>

<p align="center">
  <strong>A fast, pure-black IPTV player for Android TV, Google TV, and LG webOS TV — built as a modern alternative to STB Emu.</strong>
</p>

<p align="center">
  <a href="https://github.com/vichu259/prism-tv/releases/latest"><strong>⬇ Download Latest Release (APK &amp; LG webOS IPK)</strong></a>
</p>

Prism connects to the same **Stalker / Ministra portals** that MAG boxes and STB Emu use (portal URL + MAC address), plus **Xtream Codes** logins and plain **M3U** playlists. Designed from the ground up for the TV remote: pure pitch-black (`#000000`) OLED-friendly UI, zero ads, instant startup, online subtitles with live sync, and private Incognito Mode.

> Prism is strictly a media player. It does not include, host, or sell any channels or content. Use it only with a service you subscribe to or legally free streams.

---

## Feature Tour

### Cinema Launch Intro & Signature Chime
<p align="center">
  <img src="docs/images/launch-splash.jpg" alt="Prism TV Animated Launch Splash" width="100%" />
</p>

- Pure pitch-black animated startup screen featuring the glowing 3D glass play-prism emblem, expanding `P R I S M` wordmark, spectral light beam, and an original synthesized stereo cinema launch chime — while Home loads silently in the background.

---

### Home Hub — Resume Watching, My List & History Controls
<p align="center">
  <img src="docs/images/home-hero.jpg" alt="Prism TV Home Hub" width="100%" />
</p>

- **Full-bleed cinematic hero** with instant metadata, synopsis, episode pill, and cyan progress bar.
- **Continue Watching & Recently Watched:** press **OK** to resume right where you left off.
- **Delete individual or all history:** **Hold OK** on any history poster to remove just that title (and reset its resume position), or click **Clear all** next to the row header to wipe all watch history for the active source.
- **My List & Favorite Channels:** quick-access rails built entirely from local TV storage so Home opens instantaneously.

---

### Streaming Recommendations — Netflix, Prime Video, Apple TV+, Max & Disney+
<p align="center">
  <img src="docs/images/recommendations.jpg" alt="Prism TV Streaming Platform Recommendations" width="100%" />
</p>

- **Dedicated Top Movies & Top Series rows** for **Netflix**, **Prime Video**, **Apple TV+**, **Max**, and **Disney+** — powered by live public catalogs (zero API keys, 6-hour cache, zero extra calls to your IPTV portal on startup).
- **One-click Video Club search:** highlight any recommended title to preview its widescreen backdrop, IMDb rating, and synopsis, then press **OK** to jump straight into **Video Club** searching for that title across all categories.

---

### Live TV — Category Sidebar, Voice Search & Instant Preview
<p align="center">
  <img src="docs/images/live-tv.jpg" alt="Prism TV Live TV" width="100%" />
</p>

- **Always-visible left category sidebar:** channels automatically grouped by language and theme with collapsible groups and auto-scroll to your active category.
- **Always-visible category-scoped Search + Voice Search:** search filters strictly within your selected category, with a one-click **microphone button** on Android TV / Google TV.
- **Live preview & Now/Next EPG:** pause on a channel to preview it beside the list; press **OK** to go fullscreen with zero re-buffering.
- **Smart rate-limit protection (HTTP 429):** debounced EPG fetches, automatic 2-minute EPG backoff on 429, and cached per-source portal sessions across profile switches.

---

### Video Club — Netflix Poster Grid & Split Cinema Showcase
<p align="center">
  <img src="docs/images/video-club.jpg" alt="Prism TV Video Club" width="100%" />
</p>

- Switch anytime between the **5-column pure-art Poster Grid** and the **Split Cinema Showcase List** (compact poster thumbnails on the left + full-bleed backdrop and synopsis on the right).
- **Series & Episodes:** full season/episode picker, **Continue S·E** tracking, and a **10-second Up Next** auto-play card at the end of an episode.
- **Category-scoped search:** search inside a specific language or genre without mixing results from the whole catalog.

---

### Fullscreen Player — Online Subtitles & Live Sync Mode
<p align="center">
  <img src="docs/images/player-subtitles.jpg" alt="Prism TV Player and Subtitles" width="100%" />
</p>

- **One-click Online Subtitles (no API key):** searches **OpenSubtitles v3 + Cinemeta** directly from the player (including **season batch download** for series and **MATCH** badges matched against video FPS/resolution).
- **Zero-reload SRT overlay:** switch, download, delete, or adjust subtitle **Size**, **Style**, and **Vertical Position** live without restarting the video.
- **Live Subtitle Sync:** nudge timing by `±0.5s`, snap directly to dialogue lines, or toggle `24 ↔ 25 fps` speed — saved automatically per track.
- **Pro playback controls:** **Aspect ratio** (`Fit / Zoom / Fill`), **Playback speed** (`0.75×–1.5×`), buffered progress bar, and automatic expired-link refresh.

---

### Settings — Sources, Copy Config & Incognito Mode
<p align="center">
  <img src="docs/images/settings-setup.jpg" alt="Prism TV Settings and Sources" width="100%" />
</p>

- **Tabbed Settings (`Sources` | `Modes`):** clean left navigation rail keeping portal management and viewing modes separate.
- **Copy / Save as copy:** duplicate an existing Stalker/Xtream source in one click so you can swap just the portal URL or MAC without retyping your serial number or STB model.
- **Incognito Mode (`Settings → Modes`):** pauses all watch history, resume positions, and last channel/episode recording. When enabled, a compact violet Incognito icon appears in the top header — click it anytime to turn Incognito off and hide the icon.

---

## Step-by-Step Setup Walkthrough

### Part 1 — Install Prism TV on Your TV

<details open>
<summary><strong>Option A: Android TV / Google TV (Sony, TCL, Nvidia Shield, Chromecast, Onn, Fire TV)</strong></summary>

#### Method 1: Downloader App (No Computer Needed)
1. Install **Downloader** by AFTVnews from the Google Play Store on your TV.
2. Enable installing unknown apps for Downloader:
   - Go to **Settings → Apps → Security & restrictions → Unknown sources** (or **Settings → Privacy → Security & restrictions**) and turn **Downloader** ON.
3. Open **Downloader** and go to the [**Latest Release**](https://github.com/vichu259/prism-tv/releases/latest) page.
4. Download **`prism-tv-<version>.apk`**, choose **Install**, then **Open**.

#### Method 2: Wireless ADB from Mac / Windows / Linux
1. On your TV: **Settings → System → About** → click **Android TV OS build** 7 times to enable Developer options.
2. Open **Settings → System → Developer options** and turn ON **USB debugging** (or **Wireless debugging** on Android 11+).
3. From your computer (with [Android platform-tools](https://developer.android.com/tools/releases/platform-tools)):
   ```bash
   # Classic ADB (port 5555)
   adb connect <TV_IP>:5555
   adb install -r prism-tv-<version>.apk

   # Or Android 11+ Wireless Debugging (pair once, then install)
   adb pair <TV_IP>:<PAIRING_PORT>
   adb install -r prism-tv-<version>.apk
   ```
4. Turn debugging back OFF when finished. Future updates install cleanly over the old APK and keep all your sources, favorites, and history.

</details>

<details open>
<summary><strong>Option B: LG webOS TV</strong></summary>

1. Download **`tv.prism.app_<version>_all.ipk`** from the [**Latest Release**](https://github.com/vichu259/prism-tv/releases/latest) page.
2. On your LG TV:
   - Open the **LG Content Store** and install the official **Developer Mode** app.
   - Open **Developer Mode**, sign in with a free LG Developer account, turn **Dev Mode Status** **ON**, and turn **Key Server** **ON**.
3. Install the `.ipk` from your computer using either:
   - **[webOS Dev Manager](https://github.com/webosbrew/dev-manager-desktop)** (easiest GUI): add your TV's IP + Key Server passphrase → click **Install** → select `tv.prism.app_<version>_all.ipk`.
   - **LG webOS CLI (`@webos-tools/cli`)**:
     ```bash
     ares-install -d <tv-name> tv.prism.app_<version>_all.ipk
     ```
4. Launch **Prism TV** from your LG webOS home launcher.
   > **How Stalker works on LG webOS:** The `.ipk` bundles a native Node.js Luna service (`tv.prism.app.service`) right inside the package, so Stalker `Cookie` / `User-Agent` / `X-User-Agent` headers, cross-host redirects, Xtream, M3U, and OpenSubtitles work natively on the TV with no external server.

</details>

---

### Part 2 — Add Your IPTV Source (First-Time Setup)

When you open Prism TV for the first time (or go to **⚙ Settings → Sources → + Add source**), choose your provider type:

| Source Type | What to Enter | Where to Find It |
|---|---|---|
| **Portal (MAC)** *(Stalker / Ministra)* | **Portal URL**, **MAC address** (`00:1A:79:...`), **STB Model** (e.g. `MAG424`), **Serial Number** *(optional)* | From your provider or **STB Emu → Settings → Profiles → Portal settings / STB configuration** |
| **Xtream login** | **Server URL**, **Username**, **Password** | Provided by your IPTV service |
| **M3U playlist** | **Playlist URL** (`.m3u` / `.m3u8`) | Provided by your service or a public free playlist |

1. Enter your details and select **Save and load channels**.
2. Prism automatically discovers the portal endpoint (`/portal.php`, `/server/load.php`, or `/stalker_portal/server/load.php`) and follows cross-host redirects cleanly.
3. **Switching or testing a backup portal?** Go to **⚙ Settings → Sources**, press **Copy** next to your existing source, change only the **Portal URL**, and save — your MAC, STB model, and serial number are pre-filled automatically.

---

### Part 3 — Everyday Remote Controls

| Where | Action | Remote Control |
|---|---|---|
| **Home** | Play / resume title | **OK** |
| **Home** | Options / **Remove from history** | **Hold OK** on a history poster |
| **Home** | Clear all watch history | Click **Clear all** next to the row title |
| **Live TV** | Preview channel | Highlight and pause ~0.6s |
| **Live TV** | Fullscreen / Favorite | **OK** (fullscreen) · **Hold OK** (favorite) |
| **Fullscreen Live** | Next / previous channel | **CH+ / CH−** or **▲ / ▼** |
| **Fullscreen Movie** | Seek, Subtitles, Sync, Speed, Aspect | **OK** to open HUD · **◀ / ▶** to seek |
| **Anywhere** | Enable / Disable **Incognito Mode** | Enable in **⚙ Settings → Modes** · click top-bar icon to disable |

---

## Build from Source

### Android TV / Google TV (`android/`)
Requirements: **JDK 17** and **Android SDK** (platform 34, build-tools 34).

```bash
cd android
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties
./gradlew testDebugUnitTest        # run unit tests
./gradlew assembleRelease          # APK -> android/app/build/outputs/apk/release/app-release.apk
```

### LG webOS TV (`webos/`)
Requirements: **Node.js 18+**.

```bash
node webos/build-ipk.mjs           # IPK -> webos/dist/tv.prism.app_<version>_all.ipk
```

### Project Layout

```text
prism-tv/
├── android/                       # Android TV / Google TV (Kotlin, Jetpack Compose, Media3)
│   └── app/src/main/java/tv/prism/app/
│       ├── data/                  # Stalker, Xtream, M3U, subtitles, history, caching
│       ├── player/                # Shared Media3 ExoPlayer, SRT overlay, VOD buffer tuning
│       └── ui/                    # Home, Live TV, Video Club, Player, Tabbed Settings
├── webos/                         # LG webOS TV (HTML/CSS/JS + bundled Node.js Luna Service)
│   ├── app/                       # Pure-black TV UI, Magic Remote nav, player, subtitles
│   ├── service/                   # tv.prism.app.service (HTTP header bridge & stream proxy)
│   └── build-ipk.mjs              # Zero-dependency .ipk packager
└── docs/images/                   # README showcase artwork
```

---

## Privacy

Prism has **no accounts, no analytics, and no ads**. Your sources, favorites, watch history, and subtitle preferences stay strictly on your TV. Enable **Incognito Mode** anytime under **Settings → Modes** to stop recording watch history completely.
