# Tighten-up list

Shortcuts taken to get v1 on the TV. None of these block using it.

- [ ] **Never run on a real TV before the first PR.** Built blind in CI; first boot is the real test.
- [ ] **Focus styling is hand-rolled** on plain Compose instead of the Compose-for-TV library. Works with the D-pad; swap to `androidx.tv` for proper focus restoration.
- [x] **Back returns to the top of a list**, not the row you left. Fixed in #17: Back lands on the row you left.
- [ ] **No global taper index.** archive.org has no cheap "list all tapers" call, so Tapers is search + follow. A nightly-built index (Cloudflare Worker) would allow real A–Z browsing.
- [ ] **Taper names are whatever the uploader typed.** "J. Smith" and "John Smith" are two tapers. Needs an alias map.
- [ ] **Tapers Section artists are grouped by typed name.** "John Scofield" also pulls "John Scofield Band", but "Medeski Scofield Martin & Wood" shows up under four spellings. Needs a name-merge pass.
- [ ] **The Artists home grid is Live Music Archive bands only.** Tapers Section artists only appear when you search for them.
- [ ] **Switching versions stacks screens.** Recording → versions → recording; Back walks through each one instead of swapping in place.
- [ ] **"Highest rated" falls back to most played** when nobody has rated a tape, which is most tapes outside the big bands.
- [ ] **Updater checks only when Home opens**, and asks GitHub directly (60 checks an hour per network, plenty for one TV).
- [ ] **Beta is one shared lane.** Only one thing can be staged at a time; staging something new replaces the last preview.
- [ ] **Turning Beta off does not roll you back.** A TV on a beta build stays on it until a newer regular build ships.
- [ ] **The rail is a plain full-height strip** on the right: Search, plus Home off the Home screen (Back dropped 2026-11-28; the remote has its own). It works from any row; a proper TV nav drawer (Home, Search, Now Playing) would be nicer.
- [x] **New Home works but looks rough** (Spencer on beta build 37, 2026-11-25: "still kind of ugly"). Redesigned in #18: the tape-shelf look across every screen.
- [ ] **Screensaver footage is filtered by title keywords**, not hand-picked. Odd clips will slip through; a curated list would be better.
- [ ] **Screensaver starts after a fixed two minutes** of no remote input while music plays. No setting for the delay yet.
- [ ] **Vintage films are cropped to fill the screen**, so 4:3 footage loses its top and bottom.
- [ ] **MP3 only.** Lossless (FLAC) toggle not built yet.
- [ ] **Gapless depends on the MP3 derivatives.** Media3 plays the queue back to back; true sample-accurate gapless needs FLAC.
- [ ] **On This Day is one big OR query** across every year. Untested against the live API at scale.
- [ ] **On This Day groups only the 300 most-played tapes** of the date, so show counts per band or year are of that slice, not the whole archive.
- [ ] **Year list is first-year-to-last-year**, so a band with a hiatus shows empty years.
- [ ] **Search field + D-pad** can be clumsy getting out of the on-screen keyboard.
- [ ] **Signing key is checked into the repo** (sideload-only debug key). Replace before any store release.
- [ ] **Recently Played is per TV and capped at 100 shows.** It logs a show the moment you press play, not after you've listened a while, and it doesn't sync between devices.
- [ ] **Home redesign was built from a hand sketch and a chat mock**, with no real screenshot before it shipped to beta. Spacing and focus order need a pass on a TV.
- [x] **Home's Artist tab shows bands 4 across; the full Artists screen still shows 3.** Fixed in #18: both are 4 across.
- [ ] **Date tab is by year only**, top 300 tapes of that year by plays. No month or exact-date picker yet.
- [ ] **No resume**: closing the app forgets the queue position.
- [ ] **Home-screen card and Recently Played row were built away from the TV.** Projectivy's side (how it lists app channels, what it draws on the Now Playing card) was read from its changelog, not tested.
- [ ] **The Recently Played row is rebuilt from scratch** whenever the list changes: old cards out, new cards in. Fine for 15 cards; updating in place would be gentler on the launcher.
- [ ] **Tape-label pictures use Caprasimo**, a free Cooper-style font that's close to the logo's lettering but isn't it.
- [ ] **The shipped build is the `debug` build type set up like a release** (#17). CI runs `assembleDebug`, and moving to a proper `release` build means editing the workflow. Rename it the next time the workflow changes.
- [ ] **Cache and prefetch numbers are educated guesses** (#17): how long answers count as fresh, the 24 MB cache folder, the 350 ms rest before a prefetch and two prefetches at once. None tuned on a TV.
- [ ] **A refresh can shift a list under you** (#17). When an old copy is swapped for a fresh one, new shows slide in, so the row under focus can change.
- [ ] **Back only finds your row if it's still there** (#17). Focus is remembered by what a row shows (band, date, recording). If a refresh drops that row, nothing has focus until you press a direction.
- [ ] **No baseline profile for TaperTV's own code.** The libraries' profiles are in the APK; one for the app's screens needs a run on a device (Macrobenchmark) and would speed up the first launches after an update.
- [ ] **Kīlauea's live video rides on YouTube's player** (#19). The three USGS cams play in a web view through YouTube's IFrame player, muted and full screen, with the caption off because YouTube's embed rules bar drawing anything over the player. The stream comes from USGS's short links (`url.usgs.gov/v1cam`, `v2cam`, `v3cam`), followed one redirect at a time; when a link doesn't name a stream, the ids seen in Dec 2026 stand in and may be stale. The page identifies itself as `https://net.thirteenpoints.tapertv`, as YouTube asks of embedders. If YouTube tightens its embed checks, a cam that won't play hands off to the next one (or to the visualizer). Never seen running on a TV.
- [ ] **Old Faithful isn't in** (#19). Its livestream is public domain, but where NPS serves it is unconfirmed, and the YouTube copies are unofficial restreams.
- [ ] **Lake Crescent's address is unchecked** (#19). It follows the NPS air-quality cams' address pattern (`.../webcams/images/olymlarge.jpg`), but the build machine can't reach nps.gov to confirm it. If it shows "Tuning in…" forever on the TV, the address needs fixing. The tour skips a cam that doesn't answer.
- [ ] **The tour's "daylight" is the sun's height, not the weather** (#19). A cam in fog or snow still counts as lit.
- [ ] **The tape-shelf look was built away from the TV** (#18). It was designed as HTML mocks and checked by compiling; the real screens weren't seen before beta. Type sizes, spacing and where focus rings land need a look on the TV.
- [ ] **Launcher pictures changed shape** (#18). Recently Played cards are now 3:2 so the whole cassette shows; the Now Playing card is square with the cassette across the middle. Not checked in Projectivy, which may crop either one.
- [ ] **Spine colors are a guess from words** (#18). Soundboard, matrix or audience comes from "sbd", "matrix" and the like in the recording's id and source notes, so a mislabeled upload gets the wrong stripe.
- [ ] **Icons are drawn in code** (#18). Barlow has no ★ ▶ ⏸ ⏭, so a dozen simple icons live in `Glyphs.kt`. An icon font would be more even.
- [ ] **Turning reels redraw the whole cassette every frame** (#18), label lettering included, on the Reels look and the mini deck. If it ever stutters, keep the still parts as a picture and draw only the reels.

— Vega
