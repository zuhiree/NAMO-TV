# NAMO TV — Next Generation

A new home screen for Android TV boxes: a live 3D water background, two clean rows of apps,
**Netflix and Apple TV+ lists with ratings**, and a Settings Center built for the remote.
Installed from your computer over Wi-Fi with one command — **no root, no firmware flashing,
no factory reset**, and your original launcher stays installed so you can go back any time.

![Home screen](docs/screenshots/home.jpg)

| Movies tab | Settings Center |
|---|---|
| ![Movies](docs/screenshots/movies.jpg) | ![Settings](docs/screenshots/settings.jpg) |

**Step-by-step guide (PDF):** [`NAMO-TV-Install-Guide.pdf`](NAMO-TV-Install-Guide.pdf) — every tool you need,
the exact commands, and a ready-made prompt you can paste into Claude so the AI walks you through it.

---

## What you get

- **Live 3D background** — a flowing water surface whose colors change every 5 seconds. It pauses while
  you move the air-mouse pointer, and falls back to a still wallpaper if your box's GPU refuses it.
- **Home** — a featured card plus exactly two rows: *My Apps* (your favorites, in your order) and
  *All Apps* (everything else, grouped by category).
- **Movies & Series tabs**
  - Netflix's official weekly **Top 10** (films and series) — works without any account or key
  - **Popular** and **Top rated** on Netflix and on Apple TV+, for your country, with a ★ rating out of 10
    on every poster — needs a free TMDB key (2 minutes, see below)
  - Full movies uploaded by the studios themselves to their official YouTube channels
  - A page for every title: rating and votes, year, genres, runtime or seasons, story, trailer,
    and **Open in Netflix / Open in Apple TV**
- **Settings Center** — air-mouse cursor lab, remote button tester, wallpapers (or your own photos),
  home-screen layout, country and language (English, العربية, Français, Deutsch), app manager,
  network, storage, live performance, animation speed, and *Restore Launcher*.

> **NAMO TV does not play Netflix or Apple TV+ itself and does not unlock anything.** Titles open in the
> official Netflix and Apple TV apps, which need your own subscription. NAMO TV only shows what's on.

## What you need

- A Mac or a Linux computer (Windows: use WSL with the Linux platform-tools — not tested)
- Google's free **Android SDK Platform-Tools** (ADB): <https://developer.android.com/tools/releases/platform-tools>
- An Android TV box with **Android 9 or newer**, on the same network as the computer
  (built and tested on an **HK1 X3**, Android 9, 1080p; other boxes should work but are untested)

## Install

1. On the box: **Settings › About** (on some boxes *Settings › Device Preferences › About*) → press
   **Build number** 7 times → open **Developer options** → turn on **USB debugging** (ADB debugging).
   Note the box's **IP address** (Settings › Network).
2. Download **`NAMO-TV.zip`** from [Releases](../../releases/latest) and unzip it into **Downloads**
   (or use the green **Code** button → **Download ZIP**; the folder is then `NAMO-TV-main`, so type
   `cd ~/Downloads/NAMO-TV-main` below).
   Unzip Google's `platform-tools` into **Downloads** too (on Linux, `sudo apt install adb` also works).
3. Open **Terminal** and run:

```bash
cd ~/Downloads/NAMO-TV
bash namo.sh all
```

The first run asks for your box's IP address (saved for next time). When the TV shows
**"Allow USB debugging?"**, tick *Always allow from this computer* and press **OK**.

`namo.sh all` then: writes a diagnostic report → backs up your original launcher and settings →
installs NAMO TV → **asks before** making it the Home app → tests it by pressing remote keys
(with screenshots) → offers an optional air-mouse measurement → packs a small report in `reports/`.

### Optional: full Netflix & Apple TV+ lists (free TMDB key)

1. Create a free account at [themoviedb.org](https://www.themoviedb.org/signup)
2. **Settings › API** → request a developer key (personal / non-commercial) → copy the **API Key**
3. Run `bash namo.sh tmdb YOUR_API_KEY` (or type it on the TV: *Settings › Movies & Series*)

The key is checked with TMDB first, is never written to the logs, and is stored only in NAMO's
private settings on the box. Keep it to yourself.

## Go back to the original launcher

```bash
bash namo.sh rollback
```

Restores the original Home app, pointer speed and animation settings from the backup taken before
any change. On the TV: *NAMO Settings › Restore Launcher*. Full details: [ROLLBACK.md](ROLLBACK.md).

## All commands

| Command | What it does |
|---|---|
| `bash namo.sh all` | everything above, in order |
| `bash namo.sh diagnose` | read-only device report |
| `bash namo.sh backup` | records launcher, settings and package lists |
| `bash namo.sh install` | installs / updates NAMO TV, optionally sets it as Home |
| `bash namo.sh test` | automated remote-control test with screenshots |
| `bash namo.sh mouse` | air-mouse measurement + guided pointer-speed comparison |
| `bash namo.sh pointer 3` | sets pointer speed (−7…7, Android default 0) |
| `bash namo.sh animations 0.5` | sets animation speed (1, 0.5 or 0) |
| `bash namo.sh home namo` / `home original` | switches the Home app |
| `bash namo.sh wallpaper ~/Pictures/photo.jpg` | adds your own wallpaper |
| `bash namo.sh icon <package> image.png` | custom artwork for an app |
| `bash namo.sh tmdb YOUR_KEY` | saves your TMDB key |
| `bash namo.sh status` | what is active right now |
| `bash namo.sh rollback` | original launcher and settings back |

Another box, or the IP changed? `rm .namo-device` (you'll be asked again) or
`NAMO_DEVICE=192.168.1.50 bash namo.sh all`.

## Safety

The tool never roots, flashes firmware, factory-resets, unlocks the bootloader, disables ADB,
removes the original launcher or uninstalls system apps. Every ADB command it runs is written to
`reports/session-*.log`; Wi-Fi names, hardware addresses and the Android ID are hidden in reports.
System changes (Home app, pointer speed, animations) always ask first and are undone by `rollback`.
Use at your own risk.

## Build from source

`app/build.sh` builds the APK on Linux (Ubuntu packages `aapt dalvik-exchange zipalign apksigner
android-sdk-platform-23` and a JDK) — Java, no Gradle, no third-party libraries. Your build is signed
with your own new key, so uninstall the released app before installing it.

## Credits

- Netflix Top 10 data: [Netflix Tudum Top 10](https://www.netflix.com/tudum/top10)
- Ratings, posters and details: [TMDB](https://www.themoviedb.org) — *This product uses the TMDB API but
  is not endorsed or certified by TMDB.* Streaming availability by **JustWatch**.
- Series ratings without a key: [TVmaze](https://www.tvmaze.com) (CC BY-SA) · title IDs: [Wikidata](https://www.wikidata.org)

NAMO TV is an independent project, not affiliated with Netflix, Apple, Google, TMDB or the box makers.
Netflix and Apple TV are trademarks of their owners.

Made with Claude (Anthropic) for the **Top Tutorials** YouTube channel.
