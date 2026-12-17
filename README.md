# TBS Flights

Native Java flight board for Tbilisi Airport. Uses TAV Mobile data, local caching and optional foreground refresh. Android 6 or newer.

## Build in Termux

```sh
pkg install git
git clone https://github.com/USLTD/TBS-Flights.git
cd TBS-Flights
bash setup-termux.sh
termux-open dist/TBS-Flights.apk
```

Use `bash build.sh` for later builds and `bash test.sh` for the Java tests. Keep the original `.tools/tbs-debug.p12` when changing directories or use the APK_KEYSTORE environment variable to point at the existing file. The local build generates a new key if the file is missing. Back up the original key privately.

## GitHub Actions

Pull requests and main pushes test the app and produce an unsigned R8-optimized APK and mapping file. Main pushes also publish a signed prerelease with a unique dev run number. Stable publishing runs separately on a matching version tag or a manual Android run from main with **publish** selected. Update versionCode and versionName before each new release. The version tag must match the manifest, for example v2.12.0.

Set repository Actions secrets APK_KEYSTORE_BASE64 (base64-encoded PKCS12), APK_KEYSTORE_PASSWORD and APK_KEY_ALIAS. The local build uses the same password for store and key. The release job signs and verifies the APK before publishing it with a SHA-256 checksum. Keep the mapping artifact for crash analysis.

## Using the board

- **Activity** sorts departures by expected check-in opening and arrivals by estimated landing, falling back to schedule. Tap the sort control to switch to scheduled times. Day dividers and collapsible hours follow the selected order. Times use the Tbilisi clock.
- **Options → Lead times** accepts a three-letter destination or two-character airline code and 15–360 minutes. For TBS → SHJ on G9, an SHJ override wins over a G9 override. Removing both restores the global lead. Open a departure for its passenger window.
- **Handover** combines the two shifts. Each TAV flight key appears once. **Shared only** restricts the list to flights that qualify for both shifts. Tap **Both shifts ×** to leave. Save both shifts before going offline.
- **Filters** offers delayed departures and arrivals due within 45 minutes. Save a named combination of direction, search, delay and time horizon to reuse it from the board. Swipe the Android tool strip horizontally to reach more shortcuts. Search and filters show a separate match count while the summary keeps the full shift totals.
- Tap a **+N** badge to inspect its direction and status. Swipe the list left for departures or right for arrivals. Pull down at the top to refresh. Tap the compact summary to expand it. **Jump to now** finds the nearest visible flight in the selected order.
- **Options → Row details** controls gate, check-in counter, carousel and countdown. The countdown follows estimated flight time. Density and AMOLED black are also in Options.
- **Outlook** shows cumulative openings in 30, 60 and 90 minutes, peak overlap and published schedule coverage by direction. Each bar counts open flights whose passenger windows overlap that half hour. Tap a bar for the list. The first and last bars can be partial. Arrivals contribute 30 minutes from estimated landing and departures contribute their check-in window. Each flight can appear in several bars. Published coverage shows the first and last returned schedules before filtering.
- **Changes** keeps unread observations until marked read. Open **History** to revisit read events or inspect one flight from its details. A refresh shows previous and new values on changed rows. Observations are local to this installation and carry the time the change was seen. Matching uses the TAV flight key where available and otherwise uses direction, flight number, schedule and route.

## Alerts and widget

Long-press a row to pin, copy or share. In a pinned flight’s details, open **Alerts** to select gate, status and time events. A minimum delay limits time alerts. Zero allows any time change. Gate and status alerts work independently.

Android checks pinned flights and refreshes the current-shift widget with a best-effort 15-minute periodic job. The OS can defer it. Allow notifications to receive background alerts. Add TBS Flights from your launcher's Widgets menu. The widget shows unfiltered remaining arrivals, departures and the last update. Tap it to open the board.

The PWA compares flights on successful refreshes of the loaded schedules. It can show device notifications with permission or in-app alerts. Open the PWA to refresh. There is no server-side push service. Pins and preferences are local to each installation.

## Flight counts

All times use Asia/Tbilisi. In Options, select English or ქართული and set Start and End tomorrow. The end is exclusive. If a shift ends before the next start, Current shows the upcoming shift during that gap. By default, from 09:50 the current shift ends the following morning at 11:00. Before 09:50 the current view covers the remaining time through 11:00 today. Next starts at the next 09:50.

Arrival shift membership uses scheduled time even when the activity sort uses estimated landing. Departures qualify when the estimated check-in period (default 120 minutes, adjustable from 15 to 360) overlaps the selected window. A later estimated departure extends the period. The same flight may affect adjacent shifts.

Remaining includes scheduled, delayed, go-to-gate and unknown flights. Counter open, boarding and last/final call appear only as separate additions. Gate closed appears only in All flights and contributes to no count. Total includes remaining, completed, cancelled and diverted. When TAV omits a remark, the app derives a neutral label from the timetable and indicates the missing remark in details.

The app uses the TAV mobile getList endpoint and embedded public client key. Run `python verify-tav.py` or `python audit-tav-status.py` for live diagnostics.

## Airline images

The app uses TAV Mobile's airlineImage filename, normalizing GIF names to PNG and falling back to a two-character airline code when the filename is missing or invalid. Images come from https://mobileapp.tavitlab.com/airlines-new/ over HTTPS without the flight API token. The flight board remains usable while they load. A plane icon appears if the logo is unavailable.

The app keeps 48 decoded thumbnails in memory and up to 8 MiB of original images in its cache directory. Disk entries are refreshed after seven days on a memory miss. Stale images can be reused offline. Clear the app cache in Android settings to remove downloaded files.

Flight details decode a larger airline image from the cached original (up to 2048 px). Tap the image to expand it.

The Route dialog shows origin and destination in travel order. All times refer to Tbilisi. The displayed offset uses actual time when present, otherwise estimated time, compared with schedule.

## In-app updates

Open the toolbar download icon to refresh release information, read release notes and choose a channel. The app checks at startup with a 24-hour metadata cache. Prerelease APKs initially include development builds. Stable and Termux builds start on the stable channel. Channel selection persists. A new version triggers an in-app alert once per version. A gold icon remains until updated. Each new signed GitHub release includes latest.json with the version, tag, prerelease flag, APK URL, name, byte size, SHA-256 and commit.

Download checks the release checksum against the GitHub asset digest when present, verifies the downloaded bytes, then checks the Android package name, version and signing certificate. Install repeats verification and opens Android's installer. If asked, allow installs from this app and return to Install. The private copy survives cancellation, permission failure and restarts. Switching channels or discovering a different current package replaces the cached selection. When offline the last known release is used. A different signing key cannot update an existing install.

Edit CHANGELOG.md before publishing. The native viewer supports headings, bullets, bold, inline code and GitHub links. Main builds stamp the dev run number into versionName so successive prereleases can update each other. Keep increasing versionCode and versionName for stable releases.

## Offline-first web app

Serve the published folder `docs/` directly. In Settings → Pages → Build and deployment, select GitHub Actions as the source. The Publish Pages workflow deploys only pushes to main that change `docs/**`. The separate Web app workflow runs browser tests without deploying. Android skips docs-only pushes and pull requests. Release tags and manual Android builds remain available. No server-side service or package installation is needed. The live address is https://tbs.usltd.ge/. To test locally, run `python3 -m http.server 8080` at the repository root and open http://localhost:8080/docs/.

Select Install to open the browser prompt directly when supported. Otherwise the app shows platform-specific instructions. On Android the banner offers the latest signed APK with a separate version and size label. Closing the banner keeps it hidden on this device. Options retains a download link when online. The Install web app button installs the PWA separately. The app uses the GitHub releases API for cross-origin discovery and remembers the last working link. A new service worker shows a Reload action after caching the new app files. On iOS, use Safari → Share → Add to Home Screen → Add. Open the installed app online and select Options → Offline access → Save both shifts offline. Confirm App files shows Ready and both shifts show saved times. Browser and installed-app data may be separate. The service worker caches the interface and up to 48 logos. The four most recent validated date ranges and settings are saved locally. Offline results show the last sync time. Missing shifts require a connection and browser storage can be cleared. The app only refreshes while visible. TAV Mobile requests use the same public client token and flight status rules as Android.

Change the shell cache version in `docs/sw.js` whenever modifying precached files. The Web app workflow exercises shift selection, filters, details, failed refresh and offline reload in Chromium and WebKit.
