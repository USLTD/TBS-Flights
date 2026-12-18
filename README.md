# TBS Flights

Native Android and offline web flight boards for Tbilisi Airport. Uses TAV Mobile data, local caching and optional foreground refresh. Android 6 or newer.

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

## Duty calendar

All times use Tbilisi local time. **On duty** covers the sector that started at the most recent 10:00 exchange. **Incoming** covers the next daily handover. Before 10:00, tap Incoming to see the duty starting this morning. At 10:00 that selection becomes On duty. This also works between 09:50 and 10:00.

Tap the date below the duty tabs to open **Duty calendar**. Choose **Previous duty**, a specific start date, or **My next duty**. A calendar selection stays on that date while the board is open. Return to either live tab for automatic rollover. A roster date can be known before TAV publishes its flights.

### Sector rotation

Set **Options → Sector rotation → My sector**. The default is Sector 4. The reference is Sector 1 starting on 17 December 2026 at 10:00. Choose a known start date and its incoming sector to change the reference.

| Start date at 10:00 | Sector taking over |
| --- | --- |
| 16/12/2026 | 4 |
| 17/12/2026 | 1 |
| 18/12/2026 | 2 |
| 19/12/2026 | 3 |
| 20/12/2026 | 4 |

For a temporary three-sector schedule, select **Sector away** and the inclusive first and last dates of reassignment. Set a reference date before the change. Leave **None** selected until the dates are known. The board skips the reassigned sector and resumes normal numeric order after the final day. If the returning order differs, set a new confirmed reference once the rotation resumes. One temporary interval can be configured at a time.

**2 duties** shows the duty on shift and the incoming one, or a calendar date and its successor. Each TAV key appears once. Flights qualifying for both are labeled **Both duties** and placed in the first section. Tap **Shared only** on Android or **Shared flights only** on the web to isolate them. Tap **1 duty** to return. The two sections use the selected sort order independently.

## Counting rules

**ARR** uses the scheduled landing from 10:00 inclusive to the following 10:00 exclusive. A changed estimate can move the row in passenger activity order without changing duty membership.

**DEP** uses passenger handling. The expected opening equals scheduled departure minus the check-in lead. The later of scheduled and estimated departure must be after **Active from** on the first day. The opening must be no later than **Last opening (inclusive)** on the next day. Both clocks default to 09:50. A delay can prolong handling without postponing the opening.

| Departure on handover day | Expected opening with 120-minute lead | Outgoing | Incoming |
| --- | --- | --- | --- |
| 09:50, no delay | 07:50 | Yes | No |
| 10:30 | 08:30 | Yes | Yes |
| 11:50 | 09:50 | Yes | Yes |
| 11:51 | 09:51 | No | Yes |

These examples show duty membership. Status determines how an eligible flight contributes to the counters.

- **Remaining** includes scheduled, delayed, go-to-gate and unknown flights.
- **Check-in open**, **Boarding** and **Last call** appear as separate additions. Final call and last call share the last-call category.
- **Active flights** includes Remaining plus those three groups.
- **Counted** includes Remaining, completed, cancelled and diverted flights. Tap the totals strip for the counting explanation.
- **Gate closed** contributes to no counter. All flights includes excluded rows.
- A missing remark gets a display label derived from the timetable. TAV's actual time alone does not mark the flight complete.

Set **Options → Check-in times** for the two passenger clocks and global check-in lead. **Airline and destination rules** accepts a three-letter destination or two-character airline code and 15–360 minutes. For TBS → SHJ on G9, an SHJ override wins over a G9 override. Removing both restores the global lead.

## Using the board

- **↕ Activity** sorts departures by expected check-in opening and arrivals by estimated landing, falling back to schedule. Tap to switch to the scheduled order. Day dividers and collapsible hours follow the selected order.
- **Filters** offers delayed departures and arrivals due within 45 minutes. Save a named combination of direction, search, delay and time horizon to reuse it from the board. Shortcuts wrap onto extra lines when needed. The separate match count keeps the summary on the full selected duty or timeline.
- Tap a **+N** badge to inspect that direction and status. Swipe the list left for departures or right for arrivals. Pull down at the top to refresh. Tap the compact summary to expand it. **Jump to now** finds the nearest visible flight in the selected order.
- **Row details** controls gate, check-in counter, carousel and countdown. The countdown follows estimated flight time. Turn off **Options → Row details → Show changes on rows** to hide yellow change notices. The current gate, times, status, change history and pinned-flight alerts remain available. Choose density, AMOLED black and English or ქართული in Options.
- **Outlook** shows cumulative openings in 30, 60 and 90 minutes, peak overlap and published schedule coverage by direction. Peak overlap counts simultaneous flights. Each bar counts all flights active at any point during that half hour, so it can exceed the peak. Tap a bar to inspect them. The first and last bars can be partial. Each flight can appear in several bars. Published coverage shows the first and last returned schedules before filtering.
- **Changes** keeps unread observations until marked read. Open **History** to revisit read events or inspect one flight from its details. The app timestamps changes when this device observes them. Matching uses the TAV key where available and otherwise uses direction, number, schedule and route.

## Reports, annotations and transfers

The **Report** action covers the complete board regardless of filters. It summarizes the counts, shared active flights, and projected peak from overlapping activity windows. It uses actual times when available. This is a workload model. The automatic local archive keeps the latest summary statistics for up to 120 duty dates observed on this device. Opening an older schedule still depends on TAV or the schedule cache.

Tap a flight and choose **Notes and aircraft** to record private notes, aircraft type, registration or configured seats. The app also reads supported fields when available. The estimate multiplies available seats by assumed occupancy (initially 80%). It excludes cancelled and diverted flights, shows how many flights have seat data and leaves unknown loads blank. It cannot measure actual passenger counts. Country flags identify mapped airports in the route panel.

Use CSV or Excel XML for schedule rows. Print or save to PDF for a report and table when the system supports printing. Exports include aircraft details and omit notes. No report is sent automatically.

**Options → Settings and data** controls arrival activity duration, occupancy, automatic deletion of read history and explicit history deletion. Zero days keeps read entries. Clearing all history requires confirmation. Export and import a JSON settings file to transfer board layout, check-in rules, sector rotation, activity and common alert settings between installations. The destination validates the file and asks before replacing settings. Notes, history, pins, individual alerts, saved searches, system permissions and device-specific settings stay local. There is no hosted synchronization or live aircraft tracking service.

## Alerts and widget

Long-press a row to pin, copy or share. In a pinned flight’s details, open **Alerts** to select gate, status and time events. The estimated and actual delay thresholds are independent. Zero allows any corresponding time change. Gate and status alerts are independent.

In **Options → Refresh and alerts**, set the foreground interval (1–60 minutes) and quiet hours using the Tbilisi clock. Equal start and end times disable quiet hours. Changes are still recorded during quiet hours.

Android checks pins and updates the on-duty widget with a periodic job (15–1440 minutes, default 15). Android can defer background work. Allow notifications for background alerts and use notification channel settings to choose a sound. Add TBS Flights from the launcher’s Widgets menu. Tap the widget to open the board.

The PWA compares flights on successful refreshes while the app is open. It can show device notifications with permission or in-app alerts. Browser audio settings may restrict the optional in-app sound. There is no server-side push service.

The app uses the TAV Mobile getList endpoint and embedded public client key. Run `python verify-tav.py` or `python audit-tav-status.py` for live diagnostics.

## Airline images

The app uses TAV Mobile's airlineImage filename, normalizing GIF names to PNG and falling back to a two-character airline code when the filename is missing or invalid. Images come from https://mobileapp.tavitlab.com/airlines-new/ over HTTPS without the flight API token. The flight board remains usable while they load. A plane icon appears if the logo is unavailable.

The app keeps 48 decoded thumbnails in memory and up to 8 MiB of original images in its cache directory. Disk entries are refreshed after seven days on a memory miss. Stale images can be reused offline. Clear the app cache in Android settings to remove downloaded files.

Flight details decode a larger airline image from the cached original (up to 2048 px). Tap the image to expand it.

The Route dialog shows origin and destination in travel order. All times refer to Tbilisi. The displayed offset uses actual time when present, otherwise estimated time, compared with schedule.

## Reading the board offline

Both apps recalculate the visible board every 30 seconds and on return to the foreground. The clock uses Tbilisi time. **In 2h 5m** means time until the estimated arrival or departure (scheduled time if there is no estimate). **Past 5m** means that time passed five minutes ago. A departure’s counter icon marks the estimated opening, calculated from the scheduled departure and its check-in rule.

Tap the sync time for the last successful observation. **Saved** identifies a cached active remark on an offline or stale board, or after the expected time has passed. The apps continue to update countdowns, local workload estimates and duty selection. They never infer boarding, a closed gate, a landing or a departure from elapsed time. The last TAV status still determines the counts. A later successful sync compares observations and can trigger alerts. Changes that happen and revert between observations cannot be reconstructed.

Open both duties online before disconnecting. On the PWA, **Options → Offline access → Save both duties offline** saves both at once. In a browser, open **Install & offline access** for the same action. A missing schedule is shown as unavailable. In **Options → Refresh and alerts**, review notification access. Android also checks the flight alert channel, and requests permission when you first pin. Denying notifications preserves pins and history. The PWA needs an open app and a connection to observe new changes.

## In-app updates

In the PWA, use **Options → Check for updates**. Reload when the new app files are ready.

On Android, use the toolbar download icon to refresh release information, read release notes and choose a channel. The app checks at startup with a 24-hour metadata cache. Prerelease APKs initially include development builds. Stable and Termux builds start on the stable channel. Channel selection persists. A new version triggers an in-app alert once per version. A gold icon remains until updated. Each new signed GitHub release includes latest.json with the version, tag, prerelease flag, APK URL, name, byte size, SHA-256 and commit.

Download checks the release checksum against the GitHub asset digest when present, verifies the downloaded bytes, then checks the Android package name, version and signing certificate. Install repeats verification and opens Android's installer. If asked, allow installs from this app and return to Install. The private copy survives cancellation, permission failure and restarts. Each release channel keeps its current verified APK until a newer package replaces it or the installed version catches up. When offline the last known release is used. A different signing key cannot update an existing install.

Edit CHANGELOG.md before publishing. The native viewer supports headings, bullets, bold, inline code and GitHub links. Main builds stamp the dev run number into versionName so successive prereleases can update each other. Keep increasing versionCode and versionName for stable releases.

## Offline-first web app

Serve the published folder `docs/` directly. In Settings → Pages → Build and deployment, select GitHub Actions as the source. The Publish Pages workflow deploys only pushes to main that change `docs/**`. The separate Web app workflow runs browser tests without deploying. Android skips docs-only pushes and pull requests. Release tags and manual Android builds remain available. No server-side service or package installation is needed. The live address is https://tbs.usltd.ge/. To test locally, run `python3 -m http.server 8080` at the repository root and open http://localhost:8080/docs/.

Select Install to open the browser prompt directly when supported. Otherwise the app shows platform-specific instructions. On Android the banner offers the latest signed APK with a separate version and size label. Closing the banner keeps it hidden on this device. Options retains a download link when online. The Install web app button installs the PWA separately. The app uses the GitHub releases API for cross-origin discovery and remembers the last working link. A new service worker shows a Reload action after caching the new app files. On iOS, use Safari → Share → Add to Home Screen → Add. Open the installed app online and select Options → Offline access → Save both duties offline. Confirm App files shows Ready and both shifts show saved times. Browser and installed-app data may be separate. The service worker caches the interface and up to 48 logos. The four most recent validated date ranges and settings are saved locally. Offline results show the last sync time. Missing shifts require a connection and browser storage can be cleared. The app only refreshes while visible. TAV Mobile requests use the same public client token and flight status rules as Android.

Change the shell cache version in `docs/sw.js` whenever modifying precached files. The Web app workflow exercises shift selection, filters, details, failed refresh and offline reload in Chromium and WebKit.
