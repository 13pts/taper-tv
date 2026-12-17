# Taper TV

A Google TV / Android TV app for the Internet Archive's [Live Music Archive](https://archive.org/details/etree):
every band, every show, every taper. It also covers the [Tapers Section](https://archive.org/details/taperssection), where artists without their own Live Music Archive collection live. Remote-in-hand, no phone needed.

![TV banner](docs/banner-preview.png)

## What it does (v1)

- **Artists → year → show → source.** Pick a band, a year, a night, then which tape of that night.
- **Sort sources** by rating, by taper, soundboards first, or most played.
- **Tapers.** Search a taper by name, follow them, and browse everything they've recorded,
  newest first or by band. Every recording links to "More from <taper>".
- **Search** by band, venue, city or date.
- **On This Day** and **Favorites** (bands, tapers, shows), stored on the TV.
- **Recently Played**: the last 100 shows you pressed play on, newest first, stored on the TV. Home
  shows the latest 15 as a shelf of cassettes.
- **The tape-shelf look**: every show is its own cassette, the logo's cassette at its true shape with
  the band on the label. Lists of shows are stacks of tape spines, the stripe colored by the best tape
  of the night (gold soundboard, orange matrix, tan audience). Keys press down like a tape deck's,
  and whatever the remote is on turns the shell's yellow.
- **Background playback**: the show keeps playing when the screen idles.
- **Screensaver** after two idle minutes of music: silent nature video or vintage film from
  archive.org, a **live cam**, or the visualizer. The live cams are public cams run by US agencies.
  **Live video** comes from USGS's three cameras on the rim of Kīlauea's summit crater, played full
  screen in YouTube's own player, muted under the music, with no caption (YouTube's embed rules
  don't allow anything drawn over its player). **Pictures** that update every minute to every 15
  come from Crater Lake, Mount Rainier, Lake Crescent, Glacier, Yellowstone, the Grand Canyon and the
  Smokies (NPS), plus the Pacific Northwest and the whole Earth from NOAA's GOES satellites and the
  Sun from NASA's Solar Dynamics Observatory. **Tour** moves to a new place every 10 minutes,
  skipping places where the sun is down. Pick one under Settings → Live cams.
- **On the TV's home screen**: while a show plays, the launcher's Now Playing card shows the show's
  tape label and opens the player. A **Recently Played** row puts your last 15 shows there too, each
  card opening that show (in Projectivy, switch it on under Edit channels).
- **Self-updating**: Home shows an "Update ready" button whenever a newer build is published.
- **Quick to get around**: screens you've opened before show at once from a copy kept on the TV, then
  refresh quietly if it's old. Resting on a band, year or show for a moment starts loading it, and
  Back lands on the row you left.

No account, no backend. The app talks straight to archive.org's public search and metadata APIs.

## Install on the TV

Every push to `main` builds an APK and publishes it as the rolling `latest` release.
Every build is signed with the same key, so new builds install over old ones.

1. In the Downloader app on the TV, enter
   `https://github.com/13pts/taper-tv/releases/latest/download/taper-tv.apk`
   (or a short code for it from [go.aftvnews.com](https://go.aftvnews.com/)).
2. Install, and allow installs from Downloader when asked.
3. After that the app updates itself from the Home screen.

## Beta channel

Pushing to the `beta` branch publishes a separate rolling prerelease, tagged `beta`. It never becomes "latest".
TVs only see it when **Beta builds** is switched on in Settings (the gear on Home); previews then arrive through the normal Update button.
Build numbers rise across both channels, so once a change is merged to `main` the regular build supersedes the preview.

## Build

```
./gradlew assembleDebug
```

Kotlin, Jetpack Compose, Media3, and `androidx.tvprovider` for the home-screen row. Networking is `HttpURLConnection` + `org.json` on purpose: no extra dependencies.

CI ships the `debug` build type, so that type is set up like a release: not debuggable, and shrunk and
optimized by R8 (`app/proguard-rules.pro`). Names aren't obfuscated, so crash traces stay readable.

## Where things live

| Path | What |
| --- | --- |
| `app/src/main/java/.../data/Archive.kt` | archive.org client and data models |
| `app/src/main/java/.../data/Cache.kt` | archive.org answers kept on the TV, and how long each counts as fresh |
| `app/src/main/java/.../data/Favorites.kt` | on-device favorites |
| `app/src/main/java/.../data/History.kt` | on-device play history |
| `app/src/main/java/.../playback/` | Media3 service and the UI's handle on it |
| `app/src/main/java/.../tv/` | home-screen extras: the Recently Played row and each show's tape-label picture |
| `app/src/main/res/font/` | Caprasimo (band names and titles) and Barlow Semi Condensed (everything else) |
| `app/src/main/assets/fonts/` | the two fonts' licenses (SIL Open Font License) |
| `app/src/main/java/.../ui/` | screens, navigation, shared components |
| `app/src/main/java/.../ui/Theme.kt` | the tape-shelf colors, the two fonts, and how dates are written |
| `app/src/main/java/.../ui/Tape.kt` | a show's cassette on screen, and the cassette tiles on the Home shelf |
| `app/src/main/java/.../ui/Glyphs.kt` | the handful of icons, drawn in code |
| `app/src/main/java/.../ui/Loads.kt` | every load a screen makes, results kept while the app runs, prefetching |
| `app/src/main/java/.../ui/Focus.kt` | which card takes focus when a screen opens, and Back landing on the row you left |
| `brand/` | TaperTV cassette logo: the original (black body) and the yellow-body version the app uses on dark |
| `docs/tighten-up.md` | shortcuts taken to ship v1, to do properly later |

— Vega
