# Android Gateway Development Checkpoint

Read **Resume here** first. Everything after it is chronological history: branches,
commits, tags, APKs and "uncommitted" notes there describe earlier local states.

## Resume here: 2026-12-30

**Status: first public alpha released; paused while waiting for user feedback.**
No development is in progress and nothing is uncommitted.

### What is published

- Repository: <https://github.com/emergencyhamnet/ehn-android-gateway> (public, MIT).
  Branch `master` is the only branch, and local `master` tracks it.
- Prerelease: [`v0.1.0-alpha1`](https://github.com/emergencyhamnet/ehn-android-gateway/releases/tag/v0.1.0-alpha1),
  published 2026-12-28, tag at `a634801`. App `versionCode` 1, `versionName` 0.1.0-alpha1.

  | Asset | SHA-256 |
  |---|---|
  | `EHN-Android-Gateway-0.1.0-alpha1-debug.apk` | `2baa2bf487b2d92925dedb0da72773f21c9596b1e7b0c0ca1b2d4ef30e9e42e9` |
  | `EHN-Android-Gateway-0.1.0-alpha1-source.zip` | `46a86adcd395699cae1a9066d140125f082cd68b8476ed5a26bd157d7dfed692` |

- Later commits changed documentation only: `QUICK_START.md`, including registration,
  and this checkpoint. App code is unchanged since the release. The source zip predates
  the quick start guide.
- [QUICK_START.md](QUICK_START.md) is the guide for new users. The version 5 manual under
  `docs/` is the full guide.

### Verified and not verified

- Verified: all 261 unit tests and a clean debug build; APK signature; public downloads
  match the published checksums.
- Not recorded as verified:
  - Installing and running the released APK on a phone. It was built separately from the
    build installed on 2026-12-22.
  - Following the quick start guide on a phone that has never had the app. The Android
    "Restricted setting", Play Protect and Samsung Auto Blocker steps are general Android
    guidance and have not been checked on a device.
  - The hardware and RF items in the README qualification boundary.

### Waiting for

User feedback through [GitHub Issues](https://github.com/emergencyhamnet/ehn-android-gateway/issues)
or directly to the operator. On 2026-12-30 there were no issues or pull requests.

### When resuming

1. Run `git pull` and `git status`, then `gh issue list --state all`.
2. Ask the operator for feedback received outside GitHub, and whether the released APK and
   quick start guide have been tried on a phone.
3. Sort feedback into install or guide problems, bugs and feature requests, and agree on
   priorities before changing code.
4. Ask before publishing a release, installing on a phone, connecting hardware or making
   live RF, SMS or GPS tests.

### For the next release

- Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
- Sign with the **same key** or users cannot update without losing their data. This release
  uses the debug key, normally `%USERPROFILE%\.android\debug.keystore` on the operator's
  computer. Certificate SHA-256:
  `509b0beead589cd6621f41d55b259da5f0f706be9f447958f1bff9eb8ad24e0b`.
  Confirm that the key is backed up. Never commit it.
- Create a new tag and release rather than replacing `v0.1.0-alpha1`, and include the quick
  start guide in the source zip.
- Build and test with `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`.

### Ideas not started

- Automatic reply when a registration is approved. On APRS it must respect the transmit
  setting. Today the operator has to tell the person.
- A dedicated release signing key. Moving to one needs a migration plan, because existing
  installations cannot simply update to it.

### Local-only files

- `dist/` (old APKs) and `alpha-release/` (copies of the release files) are ignored through
  `.git/info/exclude`, so they are not on GitHub.
- A private backup of the pre-release history is kept outside the repository. Do not publish
  or push it.

## Superseded status: 2026-12-24

Replaced by the section above and kept as history.

This is the **Android Gateway** project at `D:\Projects\ehn-android-gateway`,
not the separate Basestation project. The operator is pausing this project to
work elsewhere. On return, read this section first, then `README.md` and
`ARCHITECTURE.md`; the sections below are a chronological history and can
describe older builds or superseded plans.

### Preserve the work

- Branch: `master`; current HEAD: `2566a90` (`Preserve pre-MeshCore alpha checkpoint`).
  There are extensive intentional **uncommitted and untracked** changes, including
  the MeshCore implementation, tests, schemas, screenshots, documentation and
  a deleted/replaced SMS group relay file. Closing the folder does not commit or
  back up these changes. Do not reset, clean, discard, overwrite or commit them
  without the operator's direction. Inspect `git status --short` when resuming.
- This is a development build, not a released tester package. The operator plans
  an early alpha eventually, but is continuing development until a trial is
  requested. Do not publish, tag, or commit a release without explicit approval.
- The operator is editing the current user guide **outside this platform**. Do
  not overwrite their work or regenerate the PDF without coordinating with them.
  Supply additions separately in `USER_GUIDE_MESH_RELAY_UPDATE.md` and
  `USER_GUIDE_SNAPSHOT_UPDATE.md`. The local `USER_GUIDE.pdf` predates the latest
  relay and snapshot changes and is not the authoritative edited guide.

### Latest build and verification

- Debug APK: `app\build\outputs\apk\debug\app-debug.apk`.
  SHA-256: `108EE0E6675992B195063FF6D4F04C2AE77671008BCB9BBCB82009A750FAF0FD`.
  Installed on the phone on 2026-12-22 with approval and without clearing data;
  the installed checksum matched. The assistant did not launch the app. A build
  directory is not a permanent release archive; verify the file and checksum
  again before relying on it.
- The latest build and eight focused snapshot/settings unit tests passed. The
  preceding mesh-relay changes passed 79 focused unit tests and a debug build.
  These are not claims of a current full-suite pass or broad hardware qualification.
- The operator reported that "mesh to mesh seems to work"; the tested mesh mode
  was not specified. Do not infer that both Meshtastic and MeshCore same-network
  relay were independently verified over RF. The new snapshot setting has not
  been reported as manually verified after installation.

### Current behavior and next steps

- Daily gateway snapshots cover APRS messages plus Meshtastic and MeshCore logs,
  even after switching modes. SMS snapshots are independently selected and both
  require the master daily-export switch. The old APRS switch value is retained:
  if it was off, mesh snapshots are now off too. Recording and retention are
  separate from export.
- Both mesh modes support direct same-network EHN relay with approved, verified
  contacts, duplicate protection and explicit uncertain outcomes. Local
  submission is not proof of RF delivery. See the separate guide update for
  the mode-specific identity and message requirements.
- Ask the operator what they want to resume. Likely follow-ups, when requested:
  review the externally edited manual and its separate updates; verify the new
  snapshot UI and exports; clarify and complete any outstanding live mesh relay
  checks; then agree on alpha scope, qualification, packaging and release timing.
- Ask separately before reconnecting hardware, installing, launching the phone
  app, changing device settings, or performing live RF/SMS/GPS tests. Explicitly
  target devices and do not assume a previously observed wireless-debug address
  remains valid. USB connection can affect the radio or process queued traffic.
  Use an isolated emulator for automated UI tests when appropriate.

### Build commands

From the Android project directory in PowerShell, with Java 17 and the Android
SDK configured:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests 'org.emergencyham.androidgateway.logs.DailyLogWorkerTest' --tests 'org.emergencyham.androidgateway.settings.StationSettingsTest' :app:assembleDebug --console plain
```

Run the smallest tests relevant to the next change; a passing focused selection
does not replace full release qualification. No phone or radio is needed for
these JVM tests and the build.

## Daily gateway snapshots

- Replaced the APRS-only snapshot switch with a gateway snapshot switch covering
  APRS messages and both mesh logs, independently of the selected gateway. SMS
  remains separate; both switches require daily exports to be enabled. Recording
  and database retention are unchanged.
- The new switch retains the old APRS setting; an old off value now disables
  mesh snapshots too, as the operator selected.
- Eight focused unit tests and the debug build passed. Debug APK SHA-256:
  `108EE0E6675992B195063FF6D4F04C2AE77671008BCB9BBCB82009A750FAF0FD`.
  Installed on the phone with operator approval, without clearing data; its
  installed checksum matched. The assistant did not launch the app. Ask separately
  before reconnecting devices, installing another build or transmitting.
- Documentation for the operator's separate user-guide edit is in
  `USER_GUIDE_SNAPSHOT_UPDATE.md`; do not overwrite the guide being edited externally.

## Same-network mesh direct relay

- Added direct Meshtastic-to-Meshtastic and MeshCore-to-MeshCore relay for approved,
  verified contacts. Forwarded text identifies the original sender. Both paths
  suppress duplicates, reject self-relay and attributed messages, recheck contacts,
  and record submission without claiming RF delivery.
- MeshCore waits for its receive queue to drain before attempting relay. A missing
  sender timestamp or Meshtastic packet ID blocks duplicate-unsafe relay.
- The debug build and 79 focused unit tests passed, including receive-queue and
  duplicate cases. Debug APK SHA-256:
  `E5B2A8929B6F131B5D815A1155E0DA81B70D23815778C5DDE3BED0BB40D29B68`.
  Installed on the phone with operator approval, without clearing data; its
  installed checksum matched. The assistant did not launch the app. The operator
  reports "mesh to mesh seems to work"; the tested mesh mode was not specified.
  Ask separately before reconnecting devices or transmitting. The Markdown
  user guide was updated; the existing PDF still describes the previous behavior.

## User manual review preparation

- After the operator's final pass, updated the user guide with current inbox,
  contacts, settings, Meshtastic channel-log and contact-position screenshots.
  New examples use fictional data on an isolated emulator; the emulator was stopped.
- Corrected stale MeshCore switching, contact/relay and Meshtastic USB/position
  qualification descriptions. The guide remains a development-build manual for
  review, not a released tester distribution. Its 14 image links resolve.

## Meshtastic layout and contact position display

- The operator reports Meshtastic works, with cosmetic issues. Contact positions
  now show six decimal places and indicate reported Meshtastic precision; displayed
  digits do not imply GPS accuracy or restore information the sender did not share.
- Meshtastic **Logs > Channels** groups retained received broadcast text using the
  existing diagnostic records. The channel inventory moved to **Config**, and the
  mesh log tabs now match MeshCore's **Nodes, Log, Channels** order.
- Debug and instrumentation builds, Meshtastic repository unit tests, and six
  isolated emulator UI/database tests passed. The emulator was stopped. Debug APK
  SHA-256: `F44E1772FB147B0BC47729F2BDB0E172260498A05B0C732C1414A1B82F5E79F2`.
  Installed on the physical phone with operator approval, without clearing data;
  the installed APK checksum matched. The assistant did not launch the app.
  The operator will perform a final pass before updated manual screenshots.

## Manual screenshots and next step

- Updated the user guide with disconnected emulator examples for MeshCore group
  key controls, scheduled contact position requests and phone location messages.
  Corrected stale statements about configuration and implemented position features.
  All 12 guide image links resolve. The isolated emulator was stopped; no physical
  radio or phone was used for the screenshots.
- Next: review Meshtastic before the early test release. Do not commit yet. Ask
  separately before installing, reconnecting to hardware or conducting live tests.
  The existing Meshtastic-focused unit test selection passed: 101 tests in
  10 suites. This does not qualify hardware, RF delivery or vendor compatibility.

## MeshCore expected group key

- The selected private group key is editable in Base64 under **Gateway > Config**,
  with an option to load it from the connected node. The saved key is bound to the
  node, channel slot and name. The existing selected key is imported once when
  the node matches the saved MeshCore radio profile; an existing key is never
  silently replaced. The gateway does not change the node's channel configuration.
- Missing, invalid or mismatched expected keys block selected-group messages and
  relay; direct and other-channel traffic remain available. Channel preflight
  still checks for changes immediately before sending.
- Debug and instrumentation builds, 90 focused unit tests and three isolated
  emulator tests passed. The emulator was stopped. Debug APK SHA-256:
  `498B2DF274A0346115E75112598D9E523C045DDAC3A5704F5A46D9668754E64A`.
  Installed on the physical phone with approval, without clearing data; the
  installed checksum matched. The app was not launched and its existing channel
  key has not yet been imported. Ask separately before live hardware tests.

## MeshCore channel log

- **Logs > Channels** now displays retained received channel messages grouped
  by slot number, without duplicate relay/inbox records or the general log's
  200-message limit. The current channel inventory moved to **Config**.
- At this point Meshtastic compared its saved private group key with the node
  profile, while MeshCore only checked its current-session channel inventory.
- Debug and instrumentation builds, 79 MeshCore unit tests and eight emulator
  tests passed; the final configuration layout also passed two targeted
  emulator tests. The emulator was stopped. Debug APK SHA-256:
  `8F2AFA08A9E7EE590CAC0522C761F3D586F8C4AD073BBD70AA3742DCFCD97FD7`.
  Installed on the phone with operator approval, without clearing data; the
  installed checksum matched. The app was not launched by the installation.

## MeshCore configuration profile

- Added an editable node-bound profile for node name, radio settings, advert
  location and telemetry permissions. Transmit power and client repeat remain
  read-only, and channels are selected separately without changing names or keys.
  The firmware version read on connection is stored and compared per node.
- Saved-profile mismatches are restored serially and verified by fresh readback
  before EHN sends resume. Pending repairs are journaled; uncertain outcomes
  require operator review before retry. Radio writes preserve client repeat and
  unrelated bundled settings.
- Debug and instrumentation builds, 79 MeshCore unit tests and six isolated
  emulator tests passed. The emulator was stopped. Debug APK SHA-256:
  `E9976773791AC533E6DD8E85443286B1880AF4D13BDE7D87B7E3E66D8E650F85`.
  Installed on the phone with operator approval, without clearing data; the
  installed checksum matched. The app was not launched. Configuration writes
  have not been tested on a physical node; request separate approval before
  serial access or live testing.

## Scheduled MeshCore contact position requests

- Replaced the manual contact request button with an opt-in **Enable position
  requests** switch and per-contact 5, 10, 15, 30, 60, 120 or 1440 minute
  interval. The first eligible request is immediate; later requests follow the
  chosen interval while the MeshCore service runs. Existing manual permissions
  do not enable polling on migration. Schema 29 stores the new settings.
- Existing consent, unique-inventory and persistent one-minute gateway/five-minute
  per-contact limits remain. A no-position response or an uncertain/interrupted
  attempt disables requests for that contact until manually re-enabled. Missed
  intervals are not replayed; a busy/rejected attempt waits for the next period.
- Debug and instrumentation builds, 38 focused unit tests and ten isolated
  emulator tests passed, including upgrade, scheduling, recovery and contact UI
  persistence. The emulator was stopped. Debug APK SHA-256:
  `E98A7B14E8EDF2B7DA9DE10559E1BEE544C5196234699D332C6F810E4778EDB7`.
  Installed on the phone with operator approval, without clearing data; the
  installed APK checksum matched. The app was not launched by installation.
  The operator reported that polling works as expected; individual requests and
  responses were not independently inspected. Ask separately before serial
  access, hardware changes or further live RF.

## Basestation location labels

- Settings now groups the phone position under **Basestation Settings > Phone
  GPS**, with **Location messages**, **Add location rule**, and **Enable location
  messages** labels. The phone-rule explanation and conversion notes were
  removed from the screen; the guide retains the limitations. Enabling the rule
  still evaluates locally; the separate send switches control transmission.
  Contact proximity labels and behavior are unchanged.
- Debug and instrumentation builds and the isolated emulator location-rule UI
  test passed. The emulator was stopped. Debug APK SHA-256:
  `FE5D03E3E7AA47D16DBCCB3CBE28980762526115C146EF203F543951E791BFDD`.
  Installed on the phone with operator approval, without clearing data; the
  installed APK checksum matched. The app was not launched by the installation.

## Shared phone position

- Replaced independent gateway GPS requests with one shared in-memory phone
  position. When needed by an enabled phone proximity rule or the active
  gateway's phone-position setting, a foreground service refreshes the fix
  approximately every 60 seconds, including without a connected gateway.
  Settings refresh and gateway consumers use the same source; gateway-specific
  freshness, transmission and MeshCore five-minute/100 m update policies remain.
- Android may stop the service or restrict background startup; reopening the
  app resumes eligible monitoring. MeshCore scheduled adverts use the node's
  position and do not by themselves require phone GPS.
- Debug and instrumentation builds, 102 focused unit tests and six isolated
  emulator tests passed. The emulator tests used simulated location; the emulator
  was stopped. Debug APK SHA-256:
  `C45D13150A8E8F106090A3447E10AC14E31BC075FE182E436973A275D26D3707`.
  Installed on the physical phone with operator approval, without clearing
  data; the installed APK checksum matched. The app was not launched as part
  of installation. Live GPS and radio remain untested; ask separately before
  serial access, hardware changes or live tests.

## MeshCore scheduled position adverts

- Added independent, opt-in scheduled zero-hop adverts, off by default. The
  interval choices match APRS: 5, 10, 15, 30, 60, 120 and 1440 minutes; the
  default is 10. Scheduling runs while the MeshCore foreground service runs,
  waits a full interval after starting or changing the schedule, and continues
  while stationary. Missed attempts are not replayed.
- The verified node's last-reported advert-location policy must be on. Adverts
  use the node's position, including its own GPS; phone GPS sync is not required.
  The app cannot verify node fix age or guarantee that an advert includes a
  position. Scheduled adverts are distinguished in the log; node acceptance
  does not establish RF reception.
- Debug and instrumentation builds, 47 focused unit tests and three isolated
  emulator persistence/UI tests passed. The emulator was stopped. Debug APK
  SHA-256: `9AC0FD3910AAE195B28F79EA04218C365055757E9BF9ADEC04CDCECC7585E75A`.
  Installed on the physical phone with operator approval, without clearing data;
  the installed APK checksum matched. The app was not launched as part of
  installation. Scheduled RF has not been tested; ask separately before live
  tests or hardware changes.
- The operator reported that the previously installed phone-GPS build worked
  and manual adverts included position; this was not independently inspected.

## MeshCore phone-GPS synchronization

- Implemented optional phone-GPS synchronization, off by default. A verified
  companion can receive a fresh phone fix, then further updates require five
  minutes and 100 m of movement. At that stage adverts were manual and zero-hop
  only; scheduled zero-hop adverts were added later as described above. The
  node's last-reported advert-location policy is displayed but not changed.
- Attempts are journaled before submission; uncertain outcomes block automatic
  retries. Turning sync off and on acknowledges uncertainty while preserving the
  attempt time. A late response cannot overwrite a newer or acknowledged attempt.
  The phone clock determines the interval; clock changes can delay updates or
  shorten the actual elapsed time. The node may retain coordinates after sync is
  disabled, and acceptance does not prove an advert was sent or received.
- Debug and instrumentation builds, 38 focused unit tests and two isolated-emulator
  journal/UI tests passed. The emulator was stopped. Debug APK SHA-256:
  `360667C035329C4FAE8F3767BDBB3D82659FA4C7A7EE45BD567B42654FB08F84`.
  Installed on the physical phone with operator approval, without clearing data;
  the installed APK checksum matched. The app was not launched as part of the
  installation. Firmware compatibility, node-GPS interaction and live GPS/RF
  behavior are unverified. Ask separately before serial access, hardware changes
  or live tests.

## APRS screen captures and MeshCore UI review

- Added current APRS Status, transmit controls and log-view screenshots using a
  disconnected emulator with example callsigns, plus KV4P Radio status and
  stored-configuration screenshots from the connected phone. The guide labels
  their source and notes that radio values and readiness vary. No radio
  configuration was changed for the captures.
- Before the work above, MeshCore had Status, send, Nodes, Log and Channels views,
  but no radio-configuration or phone-GPS-to-node controls. Individual manual
  contact position requests are available; scheduled polling remains unimplemented.
- After APRS was disconnected, the operator approved switching the phone to
  MeshCore. The gateway selection was saved and the UI reported the companion
  verified. No node configuration or live test was initiated.
- For the next MeshCore UI work, the operator chose optional phone-GPS updates,
  off by default: send the first eligible fix to the companion, then update at
  most every five minutes and only after 100 m of movement. Keep adverts manual
  and zero-hop only. Reference companion firmware persists each coordinate
  update, so the policy limits writes; the connected firmware and any native
  GPS interaction still need verification. Stopping sync does not clear stored
  node coordinates. The implementation and verification are summarized above.

## APRS logs and movement messages

- APRS now has Full, Position and Messages views. Full records decoded
  app-visible receive traffic and recorded outbound traffic; Position filters
  supported position frames; Messages retains the previous directed-message
  view. Each view supports a 24-hour CSV export. New frame logs use the existing
  local retention policy and do not enter Inbox or enable participant tracking.
- New movement alerts require an EHN message in the contact editor and use the
  same ten-minute queue, destination checks and transmit controls as proximity.
  Existing message-free rules remain local-only. Rule changes cancel pending
  movement messages; interruption or uncertain submission is not blindly retried.
  Schema 28 preserves existing movement settings and defaults the message empty.
- Debug/instrumentation builds, nine focused unit tests and 57 isolated-emulator
  tests passed, including migrated local-only rules, queued movement messaging,
  cancellation, raw APRS position reception and log-tab selection. The new APK
  SHA-256 is `EDB1C0E7F2FC306E41378DF035F4666D23ABDD9E92D10D92D9BD75AC36FEAD91`.
  Installed on the phone on 2026-12-20 with operator approval, without clearing
  data; the installed APK checksum matched. Movement messages and new logs have
  not been tested with live radio or SMS.

## Longer proximity position age

- The maximum position age can now be configured from 10 seconds to 24 hours
  (86,400 seconds); existing values and the five-minute default are unchanged.
  Older positions may no longer reflect actual location, and reports can miss
  crossings. The rule editor and user guide show the longer limit.
- Debug and instrumentation builds, focused unit tests and 53 isolated-emulator
  tests passed, including a departure after a 23-hour-old baseline. The new APK
  SHA-256 is `AE21924CCF3DAE110BFD0BC3C5AE5769D3E6972F0BEE9CC3AA32F74B9959A3E2`.
  Installed on the phone on 2026-12-20 with operator approval, without clearing
  data; the installed APK checksum matched.

## Existing-position proximity baselines

- Saving or enabling a proximity rule now uses existing fresh, eligible phone
  and participant positions as its baseline without generating an event or
  message. A moving-reference rule can wait for one missing position while
  retaining the other if still fresh. Consent, source identity, freshness,
  unknown-fix-time and boundary uncertainty checks continue to apply.
- Debug and instrumentation builds, focused unit tests and 52 isolated-emulator
  tests passed. The new APK SHA-256 is
  `15A6E544FBDC7158CB8731DFE3326A2A0399575638188813EB264CE46E0CFD7B`.
  Installed on the phone on 2026-12-20 with operator approval, without clearing
  data; the installed APK checksum matched. The previously installed build is
  described below. An existing waiting rule must be saved again to use a suitable
  already-stored position.

## Proximity automatic delivery: simulated testing complete

- Room schemas 24 through 27 add independent entry/exit automatic switches,
  durable ten-minute actions, per-recipient delivery plans and a minimum message
  interval. Existing rules remain local-only with a zero interval. New rules
  default to a 60-second interval and sending switches off. Suppressed transitions
  remain local events and are not queued later; this is not an evaluation interval.
- The application runner processes eligible actions using existing EHN addressing,
  permissions and transport controls for SMS, APRS, Meshtastic and MeshCore.
  Plans freeze gateway, sender and destination; settings and eligibility are
  checked again before submission. The runner is serialized, observes pending
  actions and uses best-effort WorkManager retries. Android may delay background
  work. Interrupted or uncertain submissions are not blindly retried.
- APRS links a durable Inbox record before the write and waits for the TNC callback.
  SMS and mesh outcomes are conservatively marked uncertain on failures. Local
  submission or a TNC write does not establish delivery.
- Startup recovery excludes messages created at or after runner initialization so
  it does not mark new traffic as interrupted. This uses wall-clock creation times;
  a clock adjustment around startup can affect that distinction.
- Debug and instrumentation builds and focused unit tests passed. On an isolated
  emulator, 49 runtime-wakeup, UI, transport, recovery and position database/
  migration tests passed. The verified debug APK SHA-256 is
  `199B154943DCDA1544FA77390EC2465383BCF68E9A147713E7A82C4DD6C896AD`.
  Installed on the physical phone on 2026-12-20 with operator approval, without
  clearing data; the installed APK checksum matched. The app was not launched as
  part of installation. Automatic proximity delivery has not been tested with live
  RF, SMS or location. Ask separately before hardware changes or live tests.

## Earlier stage: phone-to-contact local proximity

- Implemented local-only contact-to-phone proximity as an additional reference
  for contact rules. Either a new participant report or an existing phone-location
  update can evaluate the pair; both must be fresh. Unknown participant fix time
  remains an explicit opt-in. Hysteresis and independent stored entry/exit text
  reuse the fixed-location rule engine; nothing is sent or queued.
- The last phone reference is held only in process memory, checked against
  location permission, and not persisted in Room. Source loss, stale data,
  ambiguous contacts or process restart require a new baseline. Phone updates
  use the existing location acquisition paths; no polling or continuous
  location service was added. Participant-to-participant rules remain deferred.
- Room schema 23 preserves existing fixed-location rules. Focused unit tests and
  debug/test builds passed; 19 isolated-emulator position database/migration tests
  passed, including each endpoint moving, cached-reference loss and duplicate
  identity. A fictional contact's phone-reference editor was saved on the
  emulator. The emulator was stopped.
- Previously installed development APK SHA-256:
  `CD5C04435F753A349BB8B314C8400A53050AD7A22CD228693EA39A423B2EBFDC`.
  Installed on the physical phone without clearing data after operator approval;
  the installed APK checksum matched. The operator reported that an APRS
  phone-to-contact test using manually selected radio positions seemed to work;
  entry and exit events were not independently inspected. No proximity messages
  were sent or queued by this local-only build.
  Ask separately before hardware changes, serial access or live RF/SMS/location
  tests; reconnecting or restarting the app may process traffic.
- The operator selected opt-in automatic message actions with a ten-minute
  expiry for unsent actions as the next stage. Existing rules must remain
  local-only unless explicitly changed; no new build is approved for phone
  installation or live transmission.
- The operator approved adding the durable queue and requested a simple UI with
  no extra send confirmations or warnings. Existing transport safety and
  permission controls still apply. The current send paths do not provide a
  shared expiring queue: APRS submission is asynchronous, and mesh group sends
  can fan out to SMS, so interruption and partial-send outcomes must be handled
  without blind retries. Automatic proximity messaging is not implemented yet.

## Fixed-location local proximity rules

- Implemented the first local-only fixed-coordinate proximity rules for the
  Android phone and consenting contacts. Multiple separately enabled rules
  support named locations, decimal coordinates or a comma-separated pair,
  radius, separate entry/exit EHN message text and configurable freshness.
  Text is stored for future work and displayed with local events, never sent or
  queued. New rules and unknown-fix-time permission start off.
- At that stage, rules evaluated existing phone location updates and accepted participant
  reports, without continuous acquisition or polling. Fix age defaults to
  300 seconds (10–300 configurable); receipt time is only an estimate when
  the operator explicitly allows an unknown fix time. Entry/exit use shared
  state and 10% hysteresis bounded to 10–100 m. Accuracy can be unknown;
  events are advisory and intermittent reports can miss crossings.
- Schema 22 adds separate proximity rules without replacing movement settings.
  Disabling contact position collection or changing the endpoint removes its
  proximity rules. Editing a proximity rule clears its baseline and last event.
  Moving-reference proximity and reviewed/automatic messaging remain future work.
  The Python Basestation has not been changed.
- Focused movement/proximity unit tests and debug/instrumentation builds passed;
  17 position database/migration tests passed on an isolated read-only emulator,
  which was stopped. An earlier editor build was checked with fictional coordinates
  and separately saved entry/exit messages; the final added freshness field has
  not been visually checked. No live proximity test was performed.
- Current development APK SHA-256:
  `5476D2886F03E28778AC050C125BF1FE4A521A4847D32D7D2BBC57F5BDEE97F0`.
  This build has **not** been installed on the physical phone. Ask before any
  installation, hardware switching, serial access or live RF/SMS/location test.

## Documentation and user manual

- Updated the README, architecture, position proposal and user guide for the
  current development build, distinguishing it from the preserved pre-MeshCore
  APK and describing position consent, manual MeshCore requests, local movement
  events, limitations and deferred tests.
- Added two cropped position-control examples to the user guide, captured with a
  fictional contact on an isolated read-only emulator. The example movement rule
  was saved and reopened; no radio request was sent. The emulator was stopped.
  Live movement testing remains outstanding.

## Local movement rules

- Implemented the first per-contact, opt-in local movement event. It evaluates
  only newly accepted observations, without polling or transmitting. The default
  threshold is 100 m, configurable from 25 to 5,000 m. Events are at least five
  minutes apart; a suppressed event does not advance the baseline. Contacts show
  the latest event, not an Android notification or position history.
- The first eligible observation establishes a baseline. Reports over one hour
  old, future reports, and repeated or older known fixes cannot trigger an event.
  A 24-hour eligible-report gap, rule change or observed duplicate identity
  establishes a new baseline. Disabled position consent removes the rule.
  Unknown fix time and actual accuracy each require separate explicit opt-in;
  no current adapter establishes actual accuracy. See `USER_GUIDE.md`.
- The operator chose to evaluate received reports rather than a 30-second
  periodic check. The 60-second minimum reporting interval, 60-minute periodic
  reports, 10-minute unsent expiry, and 24-hour map hiding were deferred to
  later message-action and map work.
- Debug/instrumentation builds and focused unit tests passed; 15 database and
  migration tests passed on an isolated read-only emulator, which was stopped.
  The contact UI and live movement remain unverified. Debug APK SHA-256:
  `F0D54CBB870BCA7A69956255A08FE4EA80CA1C60602048F0D7189421EA79324D`.
  Installed on the phone without clearing data after approval; the installed
  checksum matched. Ask before any hardware operation or live RF/location
  test. Existing Android work is uncommitted; preserve it.

## Manual MeshCore position requests

- The operator chose a manual contact request, not scheduled polling, and asked
  that a valid telemetry response with no position disable future requests and
  show an error on that contact. The uncommitted implementation adds a separate
  saved request permission and a confirmation before each transmission. It
  requires position consent and an approved, verified, enabled, unique contact
  in the complete verified MeshCore inventory.
- Attempts, including failures, are limited to one per minute gateway-wide and
  one per five minutes per contact across restarts. No automatic retry occurs.
  A no-position response disables request permission; reopen the contact and
  explicitly re-enable it after checking the participant's settings. Malformed
  responses, timeouts, rejections and uncertain outcomes are reported separately.
  A response does not establish when the fix was obtained. No position history
  or automatic polling was added. See `USER_GUIDE.md` for operation and limits.
- Room schema 20 preserves previous contacts and positions, and retains signed
  advert replay state when a request response updates the position. Responses
  cannot use a revoked or later re-enabled permission. Interrupted attempts
  recover as uncertain.
- Debug and instrumentation APKs built, the MeshCore unit tests passed, and 11
  position database/migration tests passed on an isolated read-only emulator,
  which was stopped. These are simulated tests, not live protocol validation.
  Development APK: `app\build\outputs\apk\debug\app-debug.apk`, SHA-256
  `97F23A464CA0F51E3FFC4C9FA1CA25701754E1E7735DC1999FD18D5D93CA8BD4`.
  Installed on the physical phone without clearing data after operator approval;
  the installed APK checksum matched.
- After separate approval, one manual request was sent to Paul's MeshCore
  contact. The app reported "Response contained no position; requests disabled."
  The previously stored position remained visible. This exercises the live
  no-position path; it does not independently establish why the node provided
  no coordinates. Do not retry without approval.
  Ask separately before further live requests or other hardware operation.
- The operator reports Paul's LilyGO T-Beam runs MeshCore `1.17.1-d929643`,
  has a fixed position and no GPS receiver. In that exact upstream firmware,
  the T-Beam sensor manager adds coordinates to telemetry only when `gps_active`
  and location permission are both set, even if a fixed position is configured.
  This explains why the observed result is expected with GPS inactive; the raw
  response was not retained, so its fields cannot be independently rechecked.
  Passive position-bearing advertisements remain an option.
- The operator subsequently enabled GPS and made another manual request. The
  contact showed "Position response received" and an updated receipt time.
  This verifies a live position-bearing response in that configuration; it
  does not independently establish the fix's age or source.
- The previous passive-position build is described below.
  Meshtastic autonomous beacon reception remains unverified and deferred.
  All Android changes remain uncommitted; preserve the existing worktree.

## Passive MeshCore participant positions

- The operator chose passive advertisements first, with polling for details to
  follow. At this milestone passive collection was implemented; see the newer
  section above for the subsequent manual request work.
- The companion can retain old coordinates when an advertisement has no position.
  Instead of using cached contacts, the app reads raw received advertisements,
  checks their Ed25519 signatures, and collects coordinates only when present.
  A positionless advertisement does not refresh the stored receipt time.
  A separately verified, approved, enabled, unique full-key contact must opt in.
  Latest position only; disabling collection or changing the key clears it.
- Upstream source inspected was MeshCore commit
  `0ec908371c9e3e6c9244edff323990cfcf794a88`. Raw packet notifications precede
  firmware signature and replay filtering, so the app verifies signatures itself
  and compares the sender timestamp to the last stored position. Replays remain
  possible, especially after clearing data; incorrect sender clocks can cause
  later reports to be skipped. Receipt time does not establish fix age. See
  `USER_GUIDE.md`. The implementation adds the Tink Android dependency.
- Debug and instrumentation APKs built; the MeshCore unit suite passed, and
  seven isolated-emulator position database and simulated receive tests passed.
  These included consent, duplicate identity, replay, signature verification,
  positionless and stationary advertisements. The read-only emulator was stopped.
  No live MeshCore hardware test has been performed.
- Passive milestone APK SHA-256:
  `546092CD37E363208A9DAE35A52446E25F424A06C5A1A4B13C175B2194881D51`.
  Installed on the physical phone without clearing data after operator approval;
  the installed APK hash matched. The operator connected MeshCore, sent a
  position-bearing advertisement, and confirmed that the contact displayed
  the correct position. This verifies that live test, not all firmware versions
  or autonomous advertisement intervals.
- Ask before installation, hardware switching, serial access, or live
  RF/location tests. Meshtastic autonomous beacon reception remains unverified
  and is deferred. All work remains uncommitted.

## Meshtastic participant positions: 2026-12-17

- Continued the approved passive-position stage with Meshtastic group broadcasts.
  The contact editor offers **Collect Meshtastic positions**, off by default,
  and displays the last eligible position and its available times. It retains
  reported precision and reduces displayed decimal places accordingly. No
  position request, history, rules or automatic messages were added.
- Collection requires a READY verified intended profile and EHN group channel
  1–7, a unique approved/verified/enabled consenting Meshtastic contact, and a
  usable receiving-node timestamp after consent. Public channel 0, cached node
  snapshots, delayed packets, MQTT and explicitly non-radio packets are excluded.
  A missing or future node reception time causes the report to be skipped. The
  node clock and its timestamps are not independently trustworthy; see the
  operating guide for limitations. Room schema 19 preserves existing positions.
- The complete unit suite, debug builds and five isolated-emulator database,
  migration and APRS-path tests passed. A separate emulator UI check verified the
  Meshtastic opt-in starts off and persists when enabled. The emulator was stopped.
- Current development APK:
  `app\build\outputs\apk\debug\app-debug.apk`, SHA-256
  `4BD4496A5CE81A51339298BDB208706543A031C85318B7062456ACBC4C274ECD`.
  Installed with operator approval without clearing data; its installed checksum
  matched. The operator selected Meshtastic, whose gateway reported READY. With
  approval, enabled position collection for `@lilygo`, node `!a1ad6a0c`.
  The contact displayed a position from that node in the live test below.
- With approval, inspected the LilyGO on COM5: it reported a fixed position, a
  900-second beacon interval, and position sharing enabled on channels 0 and 1.
  The operator approved sending its existing fixed position once on channel 1.
  The serial connection timed out before the send command ran and one retry
  failed while configuring the port; neither submitted a packet. After the
  operator reconnected the node, one position packet using its existing fixed
  coordinates was submitted to channel 1 over serial. The gateway contact showed
  the received position and the operator confirmed it matched. This verifies
  that test packet's receive-to-contact path, not autonomous beaconing or
  acquisition-time accuracy. Do not blindly resend an uncertain transmission.
- Ask before further installations or switching/testing radio hardware; queued
  traffic and autonomous transmission may occur. All work remains uncommitted.

## Live APRS position test: 2026-12-17

- With the operator's approval, installed the development APK described below
  on the Android phone without clearing data; its installed SHA-256 matched the
  local APK. The operator connected the KV4P and selected APRS, replacing the
  previously active MeshCore gateway. APRS showed receiving and radio safety
  `READY`; the APRS transmit preference was enabled. Do not change transmit
  settings or initiate RF traffic without the operator's approval.
- With the operator's confirmation, enabled and saved **Collect APRS positions**
  for the existing `N2DH-12` contact. The operator sent one position from that
  station. The contact then displayed a newly received position and receipt
  time, and the operator confirmed the location matched. This verifies the
  passive receive-to-contact path on live hardware, in addition to the earlier
  simulated tests. No position request or automatic action was tested.
- The position opt-in remains enabled for that contact, and APRS was the active
  gateway at the end of the test. Movement and area rules, position-triggered
  messaging and directed requests remain future work. Ask before further
  installation, live RF/SMS/location tests or hardware switching; reconnecting
  may process queued traffic or cause autonomous transmission.

## Resume after 2026-12-16: passive APRS participant positions

- The active project remains `D:\Projects\ehn-android-gateway`, not the
  Basestation workspace. Read this section, `POSITION_DEVELOPMENT_PROPOSAL.md`,
  `MAP_DEVELOPMENT_PROPOSAL.md`, and the participant-position section of
  `USER_GUIDE.md` before continuing.
- The operator approved starting with passive APRS position collection and
  contact display. It is implemented in the current **uncommitted** source:
  uncompressed `!`, `=`, `/`, and `@` reports received through the existing
  KISS/AX.25 path on port 0 can update a consenting contact's last position.
  The contact editor has an opt-in switch, off by default, and displays the
  last coordinates and receipt time. No position request or transmission is
  triggered by collection.
- Only a uniquely matched, approved, verified, enabled APRS contact with
  gateway access and collection enabled is eligible. A disabled duplicate
  still makes the callsign ambiguous. Unknown stations are not registered.
  Turning collection off and saving deletes the stored position; changing the
  callsign clears it and disables collection. Deleting the contact cascades.
  Consent timing prevents queued pre-consent reports from being stored later.
- Room schema 18 adds the consent fields and last-known position table, with a
  17-to-18 migration. Store receipt time separately from acquisition time:
  syntactically valid APRS timestamps are retained but are not resolved to a
  fix time. The operator prefers timestamp caveats in the operating guide,
  not warning prompts in the UI. See the guide for supported formats, privacy,
  spoofing, uncertain fix age and deletion limitations.
- Final validation passed: `:app:assembleDebug`, `:app:assembleDebugAndroidTest`,
  and the complete `:app:testDebugUnitTest`. Three instrumentation tests on
  `emulator-5580` passed for migration, consent/ambiguity/queued observations,
  and simulated KISS reception without transmission. A manual emulator check
  confirmed the opt-in remains enabled after saving and reopening. The temporary
  emulator was stopped. At that checkpoint, no live RF, SMS or physical-phone
  test had been performed and the build was not installed on the phone; see the
  newer live-test section above.
- The debug APK is `app\build\outputs\apk\debug\app-debug.apk`, SHA-256
  `816F70C9A03416D99577FC05F062540A6917804BF5E3386978E9B254BE77F57D`.
  This is a development build, not a release. The Android worktree contains
  substantial uncommitted and untracked position, MeshCore, messaging and
  documentation work, including generated Room schemas; preserve it all.
  A normal reboot should retain these files, but uncommitted changes are not a
  backup or part of the last commit.
- Movement, geofences, position-triggered messaging, directed requests and
  scheduled polling are **not implemented** by this increment. Continue in the
  approved stages, validating each before the next. Ask before installing on
  the physical phone or doing live RF/SMS/location tests: reconnecting may
  process queued messages or produce autonomous radio traffic. Do not retry
  the previously denied `adb shell lsusb`.
- Offline mapping remains a separate future development. An isolated MapLibre
  Native proof of concept rendered a locally imported vector PMTiles package
  with simulated markers; no permanent mapping dependency was added to the main
  app. The proposal records limitations, unmeasured older-phone performance,
  and untested raster/T-Deck compatibility.

## Resume after 2026-12-14

- The active project is `D:\Projects\ehn-android-gateway`, not the Basestation
  workspace. Read this checkpoint, `ARCHITECTURE.md` and `USER_GUIDE.md` before
  continuing. The latest source is **uncommitted**, including untracked MeshCore
  source, tests and Room schema; it survives a normal reboot but is not in the last
  commit (`2566a90`). Do not discard it or alter the pre-MeshCore release below.
- The installed development build includes MeshCore registration and the contact
  editor simplification described below.
  The operator wants MeshCore direct recipients to be
  approved directory contacts, as with Meshtastic; observed nodes alone are not
  approved. Channel broadcasts are separate. No flood-advert option is wanted.
- The contact editor no longer offers the companion-node picker: use manual key entry
  or a direct registration request. Focused contact/registration tests and the debug
  build passed. Installed with permission without clearing data; installed APK SHA-256
  `3E452FE643FACA65558887E0AD4576668F86BC44F9EF30473B43177B67307FE5`
  matched the build. The phone's existing MeshCore contact editor showed the key field
  and no picker. No contact was changed during this verification.
- The operator reported a successful gateway direct send. A public-channel send was
  blocked before transmission with "Channel changed"; a likely cause is varying bytes
  after the channel name's NUL terminator. Source now compares the meaningful name and
  full secret instead, retaining rejection of real name or key changes. MeshCore
  session tests and the debug build passed. Installed with permission without clearing
  data; APK SHA-256 `D423CEBCBBA1F7B24E93CE5F97DF59F5AA348DBEE8568896A508D52AD1469F27`
  matched the installed APK, and the companion reported `VERIFIED`. The operator
  reported the other node received both public- and private-channel sends.
- New source stages incoming MeshCore direct text until the same companion has a
  complete inventory, then places it in Inbox only for a unique prefix and unique
  approved, verified, enabled directory contact. Unknown, ambiguous and unapproved
  senders remain log-only; channel messages, Inbox sending and relay are not included.
  Staged entries are transactional and follow log retention. Database migration 15 to
  16 matches the generated schema and cascades with deleted logs. All 178 unit tests
  and the debug build passed. The new APK SHA-256 is
  `A19D645855A7C8E181680733A4ACE40453288A36FA584844EEC5CB0EE15FB24E`;
  it was installed with permission without clearing data, and the installed hash
  matched. After the operator unlocked the phone and sent a fresh direct message,
  Inbox displayed it under the approved contact's name.
- New source also sends confirmed MeshCore direct messages from Inbox to approved
  contacts. The configured EHN handle is included in the 133-byte ASCII limit;
  submission rechecks the directory and companion inventory and records
  `ACCEPTED_LOCAL`, `FAILED`, or `UNCERTAIN` in Inbox. It does not imply RF delivery.
  42 focused tests and the debug build passed. APK SHA-256:
  `68FD4EEF5978BDD4A10F5A74FEC5155259893AB53BD4750CC3616C3811DD87FA`.
  Installed with permission without clearing data; its installed checksum matched
  and Inbox opened. The operator sent from Inbox and confirmed reception on the
  other node; Inbox recorded `ACCEPTED_LOCAL`. An earlier SMS-origin test was not
  relayed because SMS-to-MeshCore relay was not yet implemented.
- New source automatically relays fresh approved SMS/RCS direct `@contact` messages
  to approved MeshCore contacts, with source and destination rechecked at submission.
  It uses the existing durable duplicate and replay protections; the full sender-
  attributed message must fit 133 ASCII bytes. `RELAY_ACCEPTED_LOCAL` is not proof
  of RF delivery, and failed/uncertain attempts are not retried automatically.
  All 186 unit tests and the debug build passed. APK SHA-256:
  `A7F6D41AB1C32A4A1E50510E4DA21FC12EB2965F3232FB2E772B40A469C7617A`.
  Installed with permission without clearing data; its installed checksum matched
  and the companion reported `VERIFIED`. The operator confirmed reception of a fresh
  SMS-to-MeshCore test; Inbox recorded `RELAY_ACCEPTED_LOCAL` and the MeshCore log
  recorded local acceptance. An existing reconnect notification was skipped as
  expected. Wireless debugging last connected at `192.168.1.175:45941`; the port
  may change.
- New source relays approved direct MeshCore `@sms_contact` requests to approved SMS
  contacts. The operator chose to relay queued requests and suppress duplicate SMS
  by receiving node, full sender key, sender timestamp and text during log retention.
  Missing/zero timestamps block relay; identical messages with reused timestamps can
  be suppressed. Inbox relay attempts are claimed durably, and interrupted/uncertain
  attempts are not retried. Database migration 16 to 17 matches the generated
  schema; pre-upgrade staged messages have no timestamp and cannot trigger SMS.
  All 189 unit tests and the debug build passed. APK SHA-256:
  `A43C9B80DAAC73D165566138A3DCD58915616EE8077A2E3DD88EB18B548F8068`.
  Installed with permission without clearing data; the installed checksum matched
  and the MeshCore foreground service started. The operator confirmed that a fresh
  MeshCore-to-SMS test arrived on the SMS phone. Companion verification status was
  not independently checked after installation.
- MeshCore group support is implemented in source: select a private channel in the
  Settings Default group dropdown (None disables group relay), use `&` in Inbox or SMS/RCS, and receive
  channel messages in Inbox with SMS fan-out to eligible group contacts. The operator
  chose to trust the shared private-channel key and forward queued group messages
  after reconnect; a channel message does not authenticate an individual sender.
  Queued traffic records only the slot, so the operator must not change its meaning
  while messages are queued. Channel messages already drained before a slot is chosen
  stay log-only. Deduplication uses node, slot, sender timestamp and text; missing
  or zero timestamps block SMS fan-out. Interrupted attempts are not retried.
  All 195 unit tests and the debug build passed. APK SHA-256:
  `78DFF369FE8CB2CCB381D75E79195CDBB519EEC5B15EE5A9ED732B91C3504AB2`.
  That earlier numeric-slot build was installed with permission and its checksum
  matched. The operator then chose to use the Default group dropdown, with the
  selected channel's name as the shared alias across gateways. The new source
  excludes built-in Public keys, zero keys, hashtag names, and invalid EHN aliases
  from selection and group relay; it cannot prove an otherwise eligible key is
  private. All 197 unit tests and the debug build passed. Updated APK SHA-256:
  `72E0CD22F5BF8A6AD6A4054B9DD9B0D07A0AA6C9391009F670A3B489941C01AD`.
  Installed with permission without clearing data; its installed checksum matched
  and the MeshCore foreground service started. The operator selected and saved
  `private-test` in the Default group dropdown. The operator confirmed a fresh
  private-channel message appeared in Inbox and arrived by SMS, an SMS group
  message arrived on the MeshCore channel, and an Inbox group send reached both
  the MeshCore channel and SMS contact. Queued and reconnect group behavior have
  not yet been tested on hardware.
- Gateway-originated Inbox group SMS initially used `&handle message` rather than
  `@handle: message`; direct SMS and radio broadcasts keep their existing format.
  Relay messages from other senders are unchanged. All 198 unit tests and the
  debug build passed. APK SHA-256:
  `7684A3090E3139319046EC13B1775D81C41BB9D0B6D9684F535A22AEE92145BE`.
  Installed with permission without clearing data; its installed checksum matched
  and the MeshCore foreground service started. The SMS formatting change has not
  yet been tested on hardware. The operator then preferred `&handle: message`.
  All 198 tests and the debug build passed again. Updated APK SHA-256:
  `FA3B8410ADC2D2E2039115446B751F2B5DDB724641E555C87DAD51DF1382057A`.
  The updated build has not yet been installed or tested on hardware.
- Remaining MeshCore work includes position and configuration controls, and
  hardware/lifecycle qualification. Direct ACKs are not
  yet tracked. A zero-hop advert was accepted locally, but RF reception has not been
  confirmed. Do not claim delivery merely because the node accepted a command.
- Ask before installing a build or conducting live RF tests. Reopening the gateway
  automatically drains queued messages, with possible loss on interruption; opening
  USB can affect control lines and the node may transmit autonomously. The prior
  `adb shell lsusb` action was explicitly denied; do not retry it. Wireless ADB was
  connected previously, but its address may change after a reboot.

## MeshCore registration development: 2026-12-15

- Exact direct `register` messages are durably logged while waiting for a complete
  companion inventory belonging to the receiving node. Only a unique six-byte
  sender-prefix match creates a disabled, unverified pending MeshCore directory
  contact. Unknown, ambiguous and self matches stay waiting; channel messages do not
  register. Existing contacts are unchanged. Verify identity and approve manually.
- Registration creation and log updates are transactional, and inventory changes
  cancel resolution. Requests waiting at startup are retried after inventory load;
  waiting entries follow log retention. No application registration reply is sent.
- 43 focused MeshCore, Meshtastic registration and directory tests and the debug build
  passed. APK SHA-256:
  `2EA1C8192C4F72AA48843B548ED49929D7EF19661BDA781D861CCDE45EFB56A7`.
  Installed with permission without clearing data; the installed checksum matched
  and the companion reported `VERIFIED`. A fresh direct `Register` message appeared
  as `REGISTRATION_PENDING`, and a pending MeshCore contact appeared in Contacts.
  Identity verification and approval are manual; that contact was subsequently
  observed as approved, not by the assistant.

## MeshCore manual sending development

- The operator chose Meshtastic-style directory restrictions: Status direct sends
  require an approved, verified, enabled MeshCore directory contact with a unique
  full key, plus a complete companion inventory and unique six-byte prefix.
  The contact is rechecked at submission. This historical build allowed contacts
  to be linked to a companion node; the picker has since been removed.
  Confirmed channel messages and a manual zero-hop advert remain separate; there
  is no flood-advert option. Channel slots are rechecked before sending without
  displaying or persisting secrets. Messages are ASCII plaintext, at most 133 bytes.
- Commands share the receive scheduler. Outbound attempts are logged before sending;
  a local acceptance is not RF delivery, ACKs are not tracked, and uncertain outcomes
  are not retried automatically. Inbox routing and relay remain unimplemented.
- All 167 unit tests and the debug build passed. The v14-to-v15 contact migration
  SQL matches the generated Room schema and preserves a synthetic existing contact.
  Development APK SHA-256:
  `E643B3FC67FC4E160A7EF5DCD8D58648B67DC4EE6E9F543AA8E26FE10E34EFBB`.
  This directory-restricted build was installed with permission without clearing data;
  its installed checksum matched, the app opened its upgraded database, and the
  companion verified with 213 nodes and two channels. No manual RF transmission has
  been tested; coordinate with the operator before transmitting. The previous manual-send
  build (`C6D5DF690881F636EF2E6B3A21F850B1EC9ADE1F67DE2E14E12F7243E57B93DE`)
  was installed with permission; it verified the companion and loaded 213 contacts
  and two channels, but permitted companion-node direct sends without directory
  approval. Preserve the pre-MeshCore release below.

## MeshCore node inventory development

- The inventory build followed the Meshtastic-style **Status** and **Logs** layout, with
  **Nodes** and **Log** views. It reads the companion's contact inventory after the
  message queue drains and on contact changes; it does not change settings or transmit.
  The returned contact count can differ from the device's total and is marked partial.
  Nodes are not proof of EHN approval or reachability and do not yet resolve senders.
- All 154 unit tests and the debug build passed. APK SHA-256:
  `648F69273FEC1B0E0D6317A9FA37DE4F2D370A82D011EB61EE391E2366DEF9EB`.
  With operator approval the build was installed without clearing data; the operator
  reports a node list appears. Broader inventory and reconnect behavior remain
  unqualified. Preserve the pre-MeshCore release below.

## MeshCore receiving development

- The receiving build automatically retrieved queued MeshCore messages after verification
  and saves each to the MeshCore log before requesting another. Sender identities are
  not verified; Inbox routing, registration, sending and relay were not implemented.
  Unsupported payloads are preserved as hex; the log follows configured retention.
- The companion removes a queued message when requested, before Android can commit it.
  The operator approved automatic receiving with the risk of losing a message on
  disconnect or crash during transfer. Do not claim exactly-once or lossless delivery.
- All 151 unit tests and the debug build passed. Receiving APK SHA-256:
  `1388AC09FDAD13C4208ABD744B302116E656BAB38ABD6AE11E59F8435D62E043`.
- With operator approval, the receiving build was installed without clearing app data.
  The gateway displayed VERIFIED; operator-sent channel 1 and direct test messages
  appeared in its log. The direct sender remained an unresolved key prefix. The
  operator reported difficulty scrolling; a newer build separates status and log into
  tabs and follows new messages near the top. It was installed without clearing data,
  and the operator confirmed messages are visible and scrolling works. No message
  was transmitted by the gateway. Reconnect,
  queue interruption and broader hardware remain unqualified.
  Preserve the pre-MeshCore release below.
- The newer layout build passed all 152 unit tests and the debug build. APK SHA-256:
  `AE0D178B96C936243A6B971A8E4B9CFD3F0CBF853BB14310B51740B70CBE36B4`.

## MeshCore discovery development

- The prior development build added experimental MeshCore USB companion verification,
  separate from the preserved pre-MeshCore release below. The operator selects an
  interface; saved IDs reconnect only on a unique match. The selected gateway alone is
  probed, and prior services are stopped before connecting.
- That discovery build sent app-start and device-information queries only. It did not fetch
  messages, set device time or configuration, send position or request adverts.
  App-start does reset the companion's in-memory contact iterator.
  A successful response is not nonce-correlated or proof of radio settings or delivery.
  Bluetooth PIN, received location and raw frames are not retained or logged.
- All 147 unit tests and the debug build passed. Development APK SHA-256:
  `E9F0DD50EDC7F05A497C0E120559EF20575E464F8C51EB8A9E73BAFABC17DC26`.
- With operator approval, the development build was installed without clearing app
  data. The operator reports that the connected MeshCore device was validated after
  an initial delay in USB discovery; this was not independently observed. Reconnect,
  wrong-protocol and broader hardware behavior remain unqualified.
  USB opening may change control lines and the node may transmit autonomously. Sending, relay,
  positions and node controls remain future phases; only manual zero-hop adverts are
  intended, never flood adverts.

## Pre-MeshCore potential release: 2026-12-14

- Preserve the current source under local tag `pre-meshcore-2026-12-14` and the
  debug-signed APK `dist\EHN-Android-Gateway-0.1.0-alpha1-pre-meshcore-2026-12-14.apk`.
  SHA-256: `F6015DA5655E164434E52E1DA2AEC2FA81949EC13CE351A684320190652756B6`.
  At the baseline checkpoint, the installed phone APK matched; all 140 Android unit
  tests and the debug build passed.
- This is a local potential alpha release, not a published release or prepared tester
  distribution. Preserve the earlier baseline tags and APKs. Review signing, update
  compatibility, installation, privacy and outstanding qualification before sharing.
- Meshtastic reached READY on the RAK after profile verification; RF delivery and
  persistence across a separately confirmed reboot were not independently verified.
  Generic non-KV4P KISS, wrong-firmware and ambiguous-device handling, broader vendor
  compatibility and gateway-switching qualification remain open.
- MeshCore is the next development phase, not included in this checkpoint.

## Meshtastic USB selection development

- The operator chose fresh matching configuration readback rather than requiring a
  changed reboot counter. The firmware revision fills that counter only on ESP32;
  other hardware can report zero indefinitely. Source now accepts zero, verifies
  acknowledged changes and interrupted operations against fresh readbacks, and
  retries connection briefly if the node subsequently restarts. Pending operations
  remain tied to their original node. Readback before a restart does not prove
  persistence across that restart.
- The zero-counter change passed all 140 unit tests and the debug build. With
  operator approval it was installed without clearing app data and tested on the
  RAK; the app reached READY after configuration verification. The node's displayed
  name changed to the saved gateway profile, and the app reported phone GPS was
  submitted; the node may broadcast it. No message was sent. Persistence across a
  separately confirmed reboot and RF delivery were not independently tested.
  Installed development APK SHA-256:
  `F6015DA5655E164434E52E1DA2AEC2FA81949EC13CE351A684320190652756B6`.
- A subsequently connected RAK node exposes a USB interface reporting RAK4631 and
  CDC ACM (`239a:8029`), which was not covered by the earlier app's Android USB-attach
  filter; its Meshtastic firmware reports hardware model 117. Source adds a CDC ACM
  interface filter; this changes chooser eligibility, not firmware verification.
  The updated build was installed without clearing data after operator approval.
  The earlier build reached Meshtastic profile verification, but reported a missing
  or zero reboot count with a profile mismatch and blocked before any repair. The
  attach chooser itself was not observed on reconnection. Earlier APK SHA-256:
  `7F3FC83F4F863FBBDB7D54482149A2393B6B075F3845F640F8C0E03C6F61E376`.
- The operator reports another node worked; no independent RF or identity test was
  recorded. The previous RAK test stopped at the now-superseded reboot-count check
  before repair; no repair was sent.
- Development source requires an operator-selected USB serial interface on first use;
  saved VID/PID enables reconnect only when one matching interface is attached. USB IDs
  are not firmware identity. The selected protocol is probed and Meshtastic packets
  are ignored until the nonce-matched handshake completes.
- Completed intended position settings can follow another verified compatible node.
  Pending operations and legacy backups remain node-specific. Automatic restoration
  remains limited to firmware `2.7.26.54e0d8d`; matching settings can be verified
  on other firmware.
- With operator approval, the development build was installed without clearing app
  data. The connected `303a:1001` interface was selected and the Meshtastic node
  reached READY on firmware `2.7.26.54e0d8d`; a full app restart reconnected to READY
  using the saved selection. Phone GPS was enabled and the app reported a position
  submission; the node may broadcast it. No message was sent in this test.
  Wrong-firmware handling, ambiguous devices and other vendors remain untested on
  hardware. Opening USB probes the node and may alter control lines; restoration can
  change configuration or reboot a node.
- All 137 Android unit tests and the debug build passed. The preceding installed
  development APK has SHA-256
  `9FC45CA9606EC1AEDA59FC044CA573C027B1CFFE57EC388C16DF0A124F8F6B5E`.
- MeshCore implementation remains future work; the configured test node shares the
  same USB interface IDs as the Meshtastic node. Do not infer firmware from those IDs
  or automatically probe multiple protocols.
- The frozen baseline tag and APK below remain unchanged and available for a future
  tester distribution.

## Local checkpoint baseline: 2026-12-14

- Preserve the checkpoint under local tag `baseline-2026-12-14` and
  `dist\EHN-Android-Gateway-0.1.0-alpha1-baseline-2026-12-14.apk`.
  SHA-256: `FBCD6F1E33A936620FA912C9041ED2B63EE6FE75C4F911BC5A832EF4A59B7006`.
  At baseline creation the phone's installed APK matched; all 133 unit tests and the
  debug build passed. The newer development build above is now installed.
- The operator reviewed the installed changes and reports they look good.
  Generic USB KISS, including non-KV4P RF operation, remains untested. Do not
  equate a successful build or visual inspection with generic hardware qualification.
- Continue development from this baseline. If testers are ready before the next
  development work, prepare a shareable tester distribution from this checkpoint:
  review signing/update compatibility, installation instructions, privacy and
  qualification warnings, and package/checksum identity. Nothing is published or
  distributed yet; do not claim the debug APK is a production release.
- The previous `baseline-2026-12-12` tag and APK remain intact for reference.

## Experimental generic KISS: 2026-12-14

- Development source adds a separate generic USB serial KISS profile; it is not in
  the 2026-12-12 baseline APK. The operator selects an attached supported USB serial
  device and serial parameters; detach or process restart requires reselection.
- Generic mode does not issue KV4P radio commands or validate RF settings. Its TX
  preference starts off and is remembered separately from KV4P, per operator
  choice. ACKs, relay and configured beacons can transmit when it is enabled.
- Generic hardware/RF operation and USB reselection have not been tested on a phone
  with a non-KV4P TNC. Android unit tests and the debug build passed; the updated APK
  was installed in place on the operator's phone, but is not qualified for this mode.
- Debug APK: `app\build\outputs\apk\debug\app-debug.apk`; SHA-256
  `FBCD6F1E33A936620FA912C9041ED2B63EE6FE75C4F911BC5A832EF4A59B7006`.
  The installed APK's hash matches; app data was not cleared. The frozen baseline APK
  and tag remain unchanged. No radio or generic KISS hardware test was performed
  for this build.

## Operator testing feedback: 2026-12-14

- The operator reports Meshtastic registration and group and single transmissions
  working well. Broader compatibility and remaining qualification still need their
  own results; this is operator feedback, not a new independent RF test record.
- The operator clarified that switching works when the current gateway is
  unplugged and the new gateway connected before changing and saving the gateway
  setting. Leaving the old gateway connected or connecting none prevented saving
  in their testing. The earlier restart workaround report was corrected; broader
  switching qualification remains open.
- Requested UI changes: remove the duplicate Refresh GPS button from APRS Gateway
  Status while retaining the position display and Beacon now; GPS refresh remains
  in Settings. Add a Send APRS message heading above the APRS transmit form.
- These source changes follow the frozen 2026-12-12 testing baseline. The dated
  baseline APK and tag remain unchanged. Unit tests and the debug build passed;
  the operator has since reviewed the installed changes and reports they look good.

## Resume checkpoint: 2026-12-12

- Historical 2026-12-12 full-testing baseline. Feature additions were paused until the
  operator completes qualification; address confirmed baseline defects first.
  The local source tag is `baseline-2026-12-12`; nothing is pushed or published.
  The dated APK is
  `dist\EHN-Android-Gateway-0.1.0-alpha1-baseline-2026-12-12.apk`, with installation
  instructions and both current/historical APK checksums in `dist`.
- Resume in `D:\Projects\ehn-android-gateway`, not the Basestation repository.
  Read the current README, this resume section, ARCHITECTURE, and USER_GUIDE.
  The user will perform full testing, including repeated APRS/Meshtastic switching
  and different Meshtastic vendors. Do not add features or make live radio changes
  without operator coordination.
- Qualification is still limited: Meshtastic USB selection accepts only `303a:1001`,
  automatic repairs/phone position submission support only `2.7.26.54e0d8d`,
  and stored position settings are node-bound. Other nodes may be refused by these
  guards; do not silently loosen them or overwrite a saved profile for testing.

- Latest installed build: all 128 Android unit tests and the debug build passed.
  APK SHA-256 `F69BF5D9973C96D7A1F8A7AB61083181B01A04D8AE2AC92F0550F872EF0A897E`.
  Installed without clearing data with operator approval. The preceding APK is
  backed up as `C:\Users\steve\.copilot\session-state\4557af70-1f8b-4c7b-9b63-b6833aaa2be0\files\android-gateway-before-channel-controls.apk`.
  Live public 300-second apply displayed a clear 3600-second rejection and remained
  READY without restart. Approved group-channel apply rebooted and returned READY
  after exact fresh readback. Saving the unchanged intended profile and reconnecting
  preserved the group interval. Final state: position broadcasting ON, channel 1
  (current EHN group), precision 10 bits, regular interval 300 seconds, smart ON,
  smart minimum 60 seconds. The completed position record is persisted, not pending;
  expected precisions are 0:0, 1:10, and 2-7:0. Phone GPS was not changed and remains
  enabled; the node may broadcast supplied positions. RF delivery and actual
  broadcast cadence have not been independently verified. No text test was sent.
- Position-control design now implemented and installed: offer only public/default
  or current EHN group channel; disable position sharing on other channels so the
  selected channel is used. Public regular interval minimum 3600 seconds (43200 for
  router/router-late), public smart minimum 300 seconds; group regular and smart
  minimum 60 seconds. Reject smaller explicit intervals, including zero. Persist
  these intended settings, restore differences at startup/reconnect/profile save,
  and require fresh verification before READY; do not silently accept different
  node values. Preserve unrelated channel fields.
  The UI includes explicit position precision and minimum smart interval, and a
  separate observed node readback. Legacy pending records keep their recovery path;
  new completed records persist intended settings for startup/reconnect/profile-save
  restore. New pending mismatches cannot be accepted as replacement settings.
- Future received-position storage and EHN directory distance/movement actions
  must use only the current EHN group channel, requiring matching participant
  channel configuration and credentials. Reports go into a separate position
  store, not Inbox or automatic SMS relay. Public reports must not feed that store
  or those actions; diagnostic summaries may remain in Mesh Log. Reception and
  automation remain future work, not part of the current position-control phase.

### Earlier build history

The following older results describe previous builds, not the current baseline state.

- Before this update, the operator reported a 300-second apply apparently restarting and
  returning READY, then displaying 3600 after saving the intended profile. The
  exact cause of that earlier behavior was not established. The new explicit
  validation, durable intended settings, and startup checks replace that workflow.
- Earlier live interval test: the operator requested 300 seconds. The then-installed
  app was in `CONFIG_BLOCKED`, with a pending journal expecting 300 seconds; the
  post-restart fresh read reports 3600 seconds. Phone GPS sync is ON and waits for
  READY. Live node changes always require coordination: GPS may
  resume and the node may retain and broadcast the phone location.
- Firmware `2.7.26.54e0d8d` enforces a role-dependent interval minimum when the
  first position-sharing channel is a default channel. This likely explains the
  300-to-3600 result; the live role and channel key have not been independently
  confirmed. Source now checks that rule before writes and offers explicit
  acceptance of an observed interval-only mismatch after a fresh node/profile and
  all-channel verification. All 123 Android unit tests and the debug build passed.
  At the operator's request the update was installed without clearing data; its
  SHA-256 is `6FD8B42A9F289B9E92E8E8E8F620CFF951136BEBC0DBE9599FFDC2092393AC7E`.
  Fresh live readback showed the 300/3600 mismatch and the accept button with a
  GPS warning. Acceptance was not selected; the journal remains pending and
  messaging blocked. The prior installed APK is backed up as
  `C:\Users\steve\.copilot\session-state\4557af70-1f8b-4c7b-9b63-b6833aaa2be0\files\android-gateway-before-interval-fix.apk`.
- The Android project previously had no commits and untracked source. The testing
  baseline now records that source in an initial local commit and dated tag. Do not
  discard or reset unrelated work.
- The operator accepted the Meshtastic Config-tab navigation. The installed
  prior debug APK had SHA-256
  `0718E998CD2D316DD941B56B2159ACCB8F3301F01790016AEC6873313C32128E`.
  The prior installed APK (`C1A0E3F0009A88C74005C9ABB4ABEB65105C5A6836D1E7B52D05E7BDCAF761F8`)
  is backed up as `C:\Users\steve\.copilot\session-state\4557af70-1f8b-4c7b-9b63-b6833aaa2be0\files\android-gateway-before-position-test.apk`.
  The APK in `dist` is an older handoff. No new release was made.
- The newer source/build adds phone GPS sync and node position on/off, interval,
  and smart-broadcast controls in Gateway > Config. GPS sync is initially off,
  requires supported READY firmware and fixed position off, and submits fresh
  fixes to the local node. USB completion does not confirm node acceptance or RF.
  Position edits save prior channel precisions in a durable node-bound journal,
  use acknowledged transactions, and require fresh post-restart position and
  all-channel readbacks. Changed channels block unsafe restoration; a conflicting
  completed backup may be discarded explicitly without changing the node.
  All 118 unit tests and the debug build passed. Installed without clearing data;
  the gateway returned to READY and the new UI was inspected. Phone GPS sync
  was off; the node reported broadcasting on, smart broadcasting off, and fixed
  position off; the configured interval was 3600 seconds. The operator approved
  a reversible broadcast off/on test and a real phone GPS sync test. The node may
  retain and broadcast the supplied position. Both broadcast-off and restoration
  rebooted the node and returned to READY after fresh position and channel
  verification. Broadcasting is restored on, smart off, interval 3600, and
  phone GPS sync off; the position journal is clear. The phone GPS test reported
  USB submission. Node acceptance and RF delivery were not independently verified,
  and interval and smart-setting changes were not tested live. No recent fatal or
  Meshtastic process errors were seen.
- Firmware inspection confirmed that a local phone position packet can update
  the node before channel precision is applied to the packet; the node may
  later autonomously transmit that position. Fixed-position mode ignores phone
  coordinate updates. A zero interval means the node default, not off.
  Verify all-channel precision behavior and other autonomous traffic carefully
  before offering a broadcast-off guarantee. Do not send live position data or
  change node settings without coordinating with the operator.
- The source now attempts automatic profile repair using acknowledged admin
  transactions, persistent interrupted-repair tracking, and post-reboot fresh
  verification. This code is limited to firmware `2.7.26.54e0d8d` and has
  been tested on the Heltec V4 for a temporary long-name change and restoration;
  both returned to `READY` automatically after reboot on the final build.
  Frequency and channel correction remain untested on hardware. One earlier
  build required manual USB reconnect, and another profile save timed out during
  overlapping verification; the final build retries the USB reconnect and
  removes the overlapping-sync race. All 107 Android unit tests and the debug
  build passed. The original name and profile were restored.
- The latest update keeps the existing-notification replay-skip diagnostic in the
  SMS log without displaying it as the current SMS status. Other relay failures
  still appear in the status. The debug build and targeted SMS tests passed; the
  update was installed without clearing app data. A live reconnect-skip UI test
  has not yet been performed.
- The phone had wireless ADB access. The connected Heltec V4's local
  admin readback worked; after the operator saved the intended profile, `READY`
  persisted across reconnect and the Config-tab update. Status, Config, and
  Logs navigation was checked. The full 97-test suite passed before the
  navigation-only update. After the later polling and SMS-status changes,
  30 targeted Meshtastic/SMS tests and the debug build passed. The later
  name-only repair test is described above. An RF delivery test for the current
  build has not been performed.
- At the operator's request, periodic Meshtastic configuration polling was
  removed. Startup, reconnect, and profile/settings changes still initiate
  verification; an observed node configuration change blocks sends until
  reconnect. Heartbeats still maintain the local API connection.
- Removed the Inbox group-send explanation. A skipped existing notification is
  recorded in the SMS log rather than shown as the current status. It does not
  prove whether that message was originally forwarded.
- Keep the saved phone profile and existing app data; do not silently replace
  the operator's intended settings with a new node snapshot.

### Current testing priorities

1. Use the full-test checklist in USER_GUIDE with the dated baseline APK. Record
   device/firmware/USB identity, expected and observed outcomes, and local log exports.
2. Repeat APRS -> Meshtastic -> APRS switching, checking service shutdown, preserved
   settings, fresh verification, pending work, and no duplicate relays or stale status.
3. Test different Meshtastic vendors/interfaces/firmwares within the current guards;
   record unsupported combinations separately. Review intended profiles before
   attaching another node, and respect the node-bound position record.
4. Verify actual RF text/position reception, position cadence/movement triggers,
   multi-recipient SMS/group relay, longer-running and locked-screen behavior,
   phone/node restart, permission denial, USB loss, and interrupted repair.
5. No new features until the operator finishes qualification and agrees to resume.

The shared group key is intentionally ordinary app-private configuration, not a
security secret, but avoid putting it in logs. The native Meshtastic app remains
the tool for complex initial node setup; this UI focuses on operational settings
and verifying the approved configuration. Autonomous node transmissions are
outside the app's send gate.

## Historical development notes

All sections below record earlier milestones and proposals. Current behavior and
testing priorities are defined by the resume baseline above and the current user guide.

### Historical: Meshtastic configuration safety

- Agreed to store the intended node profile, restore mismatches, and permit
  EHN-originated Mesh sends only after fresh read-back verifies the profile.
  The shared group-channel key may be stored as ordinary app-private settings.
- Added profile persistence and an initial Gateway > Config profile editor.
  The operator can load fresh node values into the form, but must explicitly
  review and save them. The group name/key must match the Basestation.
- The session gates all EHN Mesh text on correlated owner, LoRa, primary-channel
  and group-channel readbacks, and reports missing, invalid, or mismatched
  profiles. It does not poll periodically; an observed node change blocks sends
  until reconnect, while unreported external changes may not be detected until
  reconnect. Node-autonomous traffic is not controlled.
- The installed build attempts automatic repair as described above.
  Meshtastic phone-position synchronization and node beacon controls remain
  unimplemented. The Android unit suite passed (97 tests) before the Config-tab
  navigation update; later targeted Meshtastic/SMS tests and the debug build
  passed. The current installed APK hash is recorded in the resume checkpoint.
- Live local-admin reads succeeded on the Heltec V4, firmware `2.7.26.54e0d8d`.
  The app initially displayed `CONFIG_BLOCKED` with no profile saved. The
  operator saved the intended profile and the app reached `READY`; a fresh
  reconnect also returned to `READY`. After moving the editor, Status, Config,
  and Logs were checked on the phone and the saved profile remained `READY`.
  No radio setting was changed during that earlier milestone. Subsequent
  name-only repair testing is described above. The prior installed APK was
  backed up in the session's files directory as `android-gateway-before-profile-test.apk`.
- Upstream firmware currently accepts local admin packets with sender zero unless
  the node is managed, and supports edit transactions. Admin getter responses
  include the request ID; use correlated, fresh readbacks and confirm behavior
  against the connected node's firmware before testing writes. Preserve
  uncontrolled settings.

## Historical milestone: phone GPS and APRS settings

- Settings now shows phone location refresh and status for every gateway. A refresh
  requests a current/recent fix and reports permission, failure, age, accuracy, and
  provider. Refresh alone does not transmit a position.
- APRS beacon enablement, interval, maximum age, and sharing confirmation appear
  only when APRS is selected in Settings. Existing preferences and the APRS scheduler
  are preserved. Saving Settings no longer resets the separate APRS transmit switch.
- The full debug suite passed (88 tests); the debug build was installed in place
  without clearing phone data. Installed APK SHA-256:
  `C5F4BA9C631D094E40D336C118FE401081C2D44224522BB06F99C9475071DD31`.
  The `dist` APK is still the older handoff.
- Verified both gateway-specific settings views without saving a gateway change, and
  verified a phone location refresh succeeded without capturing its coordinates.
  APRS RF beaconing was not retested. The Meshtastic foreground service restarted;
  no recent overcurrent appeared in the checked log.
- Next: the agreed Meshtastic UI, including phone-position sync and node position
  settings. There is no separate app-managed Meshtastic beacon schedule.

## Current milestone: default-group relay

- Implemented default-group forwarding in both directions: fresh approved SMS/RCS
  group messages send one Mesh group broadcast and individual SMS messages to other
  eligible SMS group members; approved Mesh group messages fan out to SMS without a
  Mesh rebroadcast. Inbox group sends also target Mesh once and eligible SMS members.
- The full debug unit suite passed (88 tests), and this milestone's debug APK was built and
  installed in place without clearing phone data. Its APK SHA-256:
  `5A683CA8CA8397B9143F4CC28CD4E91C33CDB2BB707219320C1CF1D5A64E56D0`.
  The `dist` APK is still the older handoff.
- The Meshtastic foreground service restarted, the radio remained visible over USB,
  and no recent overcurrent was reported in the checked log. The operator reports
  that two-way group delivery appears to work with the single SMS contact currently
  available. Multi-recipient SMS fan-out and broader live qualification remain untested.
  No group test messages were sent by the assistant.
- Use approved, verified, enabled Group/Both SMS contacts and the configured Mesh
  group channel. Check individual outcomes before retrying partial or uncertain sends.
  The earlier direct-relay and hardware results below are historical.

## Live development: 2026-12-11

- The operator requested direct SMS/RCS <-> Meshtastic gateway forwarding without
  an additional relay-enable switch. Both directions are implemented in the current
  debug build; group forwarding was added afterward. MeshCore is not implemented.
- The operator confirmed Mesh-to-SMS reception. The phone showed the outbound SMS
  as `DELIVERED` and the inbound Mesh message as `RELAY_SMS_SUBMITTED`. The earlier
  SMS-to-Mesh test reached `USB_WRITTEN`, but recipient RF reception has not been
  confirmed for the current build.
- The full debug unit test suite passed before the send-warning UI cleanup; focused
  tests and the debug build passed afterward. The installed test APK is
  `app\build\outputs\apk\debug\app-debug.apk`, SHA-256
  `7F8C7C9750200BD9FAFC009995B5BE9FA73A81378C009905E74252E2D03E7015`.
  The APK in `dist` is the older Dec. 10 handoff, not this test build.
- A phone USB `OVERCURRENT` occurred at 15:26; a changed USB arrangement subsequently
  detected the node with the phone as power sink and USB host, with no recent fault
  seen in the checked log. This is not a full hardware stability qualification.
- The Android repository still has no commits. Do not assume USB writes mean RF
  delivery, and do not automatically replay uncertain messages.

Updated: 2026-12-10

## End-of-day handoff: 2026-12-10 21:33

- Stop here. Tomorrow's order is message delivery first, then Meshtastic node management.
- Resume in `D:\Projects\ehn-android-gateway`, not `ehn-basestation`.
  Read this checkpoint, `ARCHITECTURE.md`, and `USER_GUIDE.md`.
- Current installed/distributable APK: `dist\EHN-Android-Gateway-0.1.0-alpha1.apk`.
  SHA-256: `E17EB91E1BB489C40D323295732DCC772BDCD8E9D31BB8BEBC9D511882E736CD`.
- Completed today: transport-specific contacts and registration; confirmed direct/channel
  sends; removed manual-send cooldown; simplified Status/Logs navigation; Inbox-first
  Mesh reception/manual sending; sender prefixes; transport-specific sender names.
- Operator confirmed both SMS and Mesh sends, including sender-prefix tests, passed.
  The final identity follow-up passed 22 targeted tests and the debug build; its installed
  APK hash and all three Settings identity layouts were verified. No final-update RF
  delivery test was performed by assistant automation.
- Identity decision: APRS uses its station callsign/SSID with no extra EHN handle.
  Meshtastic and MeshCore remember separate EHN handles. Meshtastic short/long node
  names remain radio-owned and belong in the upcoming node-config tab.
- Message-delivery continuation: qualify fresh Inbox reception and delivery outcomes;
  distinguish physical `USB_WRITTEN` from RF receipt. Agree the next delivery scope
  before enabling new forwarding, retries, or acknowledgement tracking.
- Then continue node management/configuration, starting from the existing read-only
  node/channel inventory. Do not conflate node names with EHN sender handles.
- Automatic SMS/mesh relay remains blocked. Group sends are one Mesh broadcast with
  no SMS fan-out; uncertain sends must not replay automatically. MeshCore remains
  non-operational. Full USB reconnect/locked-screen/power qualification is still open.
- Fresh local source/project-metadata/APK backup:
  `D:\Projects\ehn-android-gateway-checkpoint-2026-12-10-2133`.
  Generated build/cache directories are excluded. This is not a phone live-database
  backup. Preserve the Dec. 9 and 20:27 backups as historical snapshots.
- No commit was created. Competing serial-owner apps remain stopped with operator
  approval; do not restart them casually during USB qualification.

## Project-switch handoff: 2026-12-10 20:27

- Resume in `D:\Projects\ehn-android-gateway`, not `ehn-basestation`.
  Read this file, `ARCHITECTURE.md`, and `USER_GUIDE.md` first.
- Installed/distributable APK at this handoff (superseded by the Inbox milestone below):
  `dist\EHN-Android-Gateway-0.1.0-alpha1.apk`.
  SHA-256: `AE9A6E3AE0899B48A29899A2241F31BBE2F89352C7DDC9C12D9AF09914100C81`.
- Completed: transport-specific contacts and pending Mesh registration; confirmed
  direct/channel sends; removed manual-send cooldown; simplified gateway to Status
  with inline Send and Logs with Nodes/Channels/Log secondary tabs.
- Validation: 21 focused session/sender tests passed for cooldown removal; five
  focused routing tests and the debug build passed for the latest layout. The
  latest APK was installed in place, its checksum matched, and phone navigation,
  inventories, log/export controls, and inline send scrolling were checked.
  No RF text was submitted by assistant automation.
- Operator-reported initial RF reception passed for direct and channels 0, 1, and 2.
  Full USB reconnect/locked-screen soak remains open. Do not replay uncertain sends.
- USB isolation found another serial owner, `org.emergencyham.bridge`. It and
  `com.geeksville.mesh` were force-stopped with approval; do not restart them while
  qualifying this gateway's exclusive USB access. Earlier overcurrent/detach events
  remain documented below; the overall hardware/power issue is not declared fixed.
- Wireless ADB last used `192.168.1.175:32851`; rediscover if unavailable.
  ADB: `C:\Users\steve\AppData\Local\Android\Sdk\platform-tools\adb.exe`.
- Local source/APK backup:
  `D:\Projects\ehn-android-gateway-checkpoint-2026-12-10-2027`.
  Generated build output/caches are excluded; the distributable APK is included.
  This is not a backup of the phone's live database. The Dec. 9 backup is preserved.
- The repository remains uncommitted with untracked project files. No commit was
  created. This handoff captured the pause for the operator's other project.
  Development resumed at 20:39 for the Inbox-first message-handling milestone.
  Do not run RF tests or enable automatic relay without operator agreement.

## Current working state

Latest milestone: transport-specific effective sender names. The operator confirmed
both SMS and Mesh sender-prefix tests passed, then clarified the identity model:
APRS uses its station callsign/SSID with no additional EHN handle; Meshtastic and
MeshCore remember separate EHN handles. Inbox messages use the selected gateway's
effective name, including sends to SMS. MeshCore remains a future transport.
The previous shared handle is preserved only for its saved mesh gateway. Settings
shows only the selected gateway's identity field; radio node names are unchanged.
All 22 targeted identity/composer/receiver/relay tests and the debug build passed.
The updated APK was installed in place with a matching checksum; all three Settings
identity layouts were checked without saving, and the phone was returned to Inbox.
No messages were submitted by assistant automation.

Previous milestone: Android Inbox message handling. The operator agreed that the verified
Pi policy is worth retaining: plain decoded broadcasts on the configured EHN group
channel (Pi index 1) and explicit `& body` both classify as local-group traffic.
Explicit user/sink targets take precedence; non-text and other-channel broadcasts
are not implicit group traffic. This target policy is recorded in `ARCHITECTURE.md`;
Inbox promotion for approved Mesh senders and confirmed manual direct/local-group
sends are implemented. Automatic SMS/mesh relay remains blocked.

Settings now includes the EHN Meshtastic group-channel index, default 1 and validated
0-7. Plain and `&` group-channel text is recorded as group traffic; explicit user
targets take precedence, duplicates are suppressed, and other-channel/non-text/
self/unapproved traffic remains diagnostic. Direct registration remains unchanged.
Inbox `&` sends one Mesh group broadcast with confirmation, without SMS fan-out.
Only the default-group alias is mapped; arbitrary named Mesh groups remain blocked.

Latest UI follow-up: Meshtastic now has only Status and Logs as main tabs. Status
continues into Send immediately below Reconnect / refresh, in a single scrollable
page. Logs groups Nodes, Channels, and Log in a second tab row. Existing send
confirmation, USB ownership, inventory/log/export, and no-cooldown behavior remain
unchanged.

Latest change: the app-imposed 30-second wait for manual Meshtastic sends is removed.
Direct and channel sends can be submitted again after the prior USB write completes.
READY/channel/contact/233-byte checks, one-text-write-at-a-time protection, explicit
RF confirmation, durable outcomes, and no automatic retries remain unchanged.
The 30-second local API heartbeat and APRS transmit spacing are unchanged.

Latest qualification: the operator has now reported successful direct and channel
0, 1, and 2 reception. Channel 1 has a saved USB_WRITTEN submission at 18:29:09.
Fresh channel-2 tests at 18:52:40 and 18:53:10 both recorded USB_WRITTEN, with operator
reported reception and no new USB host fault logged during these tests. Initial
RF qualification has progressed, but full USB/reconnect/locked-screen stability
remains outstanding.

Before cooldown removal, an intervening attempt showed the shared 30-second pacing
wait; rejected validation did not submit a packet. An earlier channel-1 attempt
remains delivery-uncertain; do not replay it automatically. All sends correctly
block when the gateway is not READY.

After physical USB reattachment, an explicit reconnect reached READY, but the next
30-second API heartbeat failed with a zero-offset 12-byte USB write error (`rc=-1`).
The official Meshtastic app was force-stopped with operator approval and remained
stopped during this test. An immediate second configuration refresh succeeded, so
the evidence does not establish a secondary-channel encoding problem.

Android's `UsbHostManager` recorded the node attaching at 18:02:20 on 2026-12-10,
then a USB host `STATE=OVERCURRENT` event at 18:02:51. This is evidence of a reported
USB power fault, not proof of which cable, adapter, node, or phone component caused
it. The operator noted that node battery charging may explain a transient event.
A subsequent reconnect without physical reattachment reached READY and remained
READY at the 25-second check, but the 50-second check showed another 12-byte
heartbeat write failure (`rc=-1`), with no new overcurrent event in the USB host
log. The earlier event therefore does not establish an ongoing power fault or
explain every write failure. Continue investigating USB independently of channel
configuration; do not bypass USB protection. No code change or new APK was made
during this diagnosis.

Hub follow-up: the hub arrangement initially reproduced the heartbeat write error
without a new overcurrent event. USB driver logs then identified a second serial
owner: `org.emergencyham.bridge` (not the official Meshtastic app). It opened the
same CDC control/data interfaces while this gateway was connected, before the next
write failed. With operator approval, that bridge app was force-stopped without
uninstalling it or clearing data.

After reconnecting with both competing apps stopped, the gateway remained READY
at the 30- and 60-second checks. The 90-second check instead showed DISCONNECTED.
Android recorded a new `STATE=OVERCURRENT` at 18:24:50 followed by removal of the
node at 18:24:51. No RF text was sent during these checks. Serial contention is an
identified problem, but a full stability pass has not been achieved. The operator
confirmed that the hub had external power and that nothing was unplugged or
changed at the time of the detach. The reported power fault's underlying cause
is still unknown. Both competing apps remain stopped.

Feature follow-up: Gateway > Status > Send separates Direct contact and Channel broadcast.
Direct shows only an approved-contact dropdown and message, using the node's unique
primary channel automatically (visible in confirmation only). Broadcast needs only
a channel and submits one packet, not one per contact. Both require preview and RF
confirmation. The phone's previews for channels 0, 1, and 2 and the direct dropdown
were checked and cancelled without transmitting. Subsequent operator reports
confirmed initial channel RF receipt. Automatic EHN group routing and automatic
relay remain blocked; confirmed manual Mesh Inbox sends are now available.

The operator reported that directed registration, editing, and enabling/approval
appeared to work on the phone. Broadcasts do not register and no automatic app reply
is transmitted.

Transport-specific contacts are implemented and validated on the phone.
SMS remains visible with either radio gateway; APRS and Meshtastic contacts appear only
with their matching gateway. Meshtastic USB receive-only discovery/logging is implemented,
installed, and validated on the test phone for fresh discovery and incoming traffic.
Select Meshtastic under Settings and save to stop APRS and start its separate foreground
service. Automatic group-channel selection, SMS/mesh relay, and
configuration writes are not implemented for Meshtastic yet. See the 2026-12-10
entry below and `USER_GUIDE.md`.

The repository is a buildable native Kotlin/Jetpack Compose Android application. The
connected development phone is a Samsung SM-S908U1 on Android 16/API 36. Development uses
wireless ADB while the phone's USB-C port directly hosts the selected radio node.

Current application package:

```text
org.emergencyham.androidgateway
```

The app builds with Gradle 9.3.1, Android Gradle Plugin 9.1.0, Kotlin 2.2.10, Java 17
targeting, compile/target SDK 36, and minimum SDK 29.

## Development follow-up: 2026-12-07

Implemented after the original checkpoint:

- Settings now offers APRS, MeshCore, and Meshtastic gateway choices. APRS is
  operational; future choices are explicitly marked not implemented and cannot send
  through a missing adapter.
- Approved EHN branding is applied with the local logo and app icon.
- `register` sent by an unknown SMS/RCS or APRS sender creates a disabled,
  `PENDING_REVIEW` contact. Pending contacts appear in Contacts but do not resolve or
  route traffic.
- Contact detail exposes separate Save, Approve, and Delete actions for pending records.
  Approval requires an EHN handle and at least one endpoint, then enables and verifies the
  local contact.
- Contact group eligibility now derives from `GROUP`/`BOTH`; **Enabled** is an independent
  messaging switch rather than a separate group-membership setting.
- Settings includes future APRS/MeshCore/Meshtastic selection, and the app uses approved
  EHN branding/icon.
- A current operator guide with sanitized screen captures is available in `USER_GUIDE.md`.
- Forwarded APRS/SMS/RCS traffic includes the known EHN source handle, for example
  `@sender: message`, while unknown senders remain unrelayed.
- A recent SMS/RCS-to-APRS delivery creates two-hour reply context. A subsequent plain
  APRS response from that callsign can return to the originating SMS contact; explicit
  `@handle` targeting remains preferred.
- KV4P control support decodes SETHARDWARE HELLO, device identity, and recurring
  DeviceState reports. Gateway > Radio appears with the CP2102N profile, captures startup
  state automatically, and persists the last report. Startup TX is blocked until a fresh
  state matches the stored station radio configuration or a complete desired-state write
  is confirmed by its matching applied sequence.
- The KV4P Radio configuration is complete: expected TX/RX frequency, bandwidth, CTCSS,
  squelch, power/filter settings, and KV4P TX permission are editable and persisted. A
  fresh matching DeviceState enables the radio safety state; otherwise EHN applies a
  complete snapshot and requires matching sequence read-back plus field validation.
- APRS writes require both Radio `READY` and the separate **APRS Transmit Enabled**
  operator gate. Stale cached state, timeout, disconnect, write failure, radio error, or
  a read-back mismatch leaves transmission blocked.
- Future gateway selection and pending registration are data/schema-backed and migrated
  without clearing the existing phone database.

## Implemented and verified

### APRS/KV4P

- KV4P CP2102N discovery and permission handling.
- Direct USB qualification at 115200 baud, 8-N-1, no flow control, KISS port 0.
- Receive-only and controlled outbound serial paths.
- Foreground service for screen-lock operation.
- Automatic reconnect/request when the app starts and the USB device is attached.
- KISS framing and malformed/oversized-frame recovery.
- AX.25 UI-frame encoding/decoding.
- APRS callsign, 67-character printable-ASCII message, ACK/reject, and position
  formatting.
- Manual outbound APRS with operator confirmation.
- APRS automatic ACK enabled by default after service startup, with TX spacing controls.
- Direct and group route records use explicit outbound states.

Hardware validation:

- Analog APRS modem to KV4P receive passed.
- KV4P transmit to independent analog receiver passed.
- KV4P-to-KV4P RF decoding is unreliable and remains a KV4P/radio interoperability issue,
  not an Android parser issue.
- A charging/data splitter caused KV4P reset/detach during TX. Direct USB is the validated
  setup.
- The app remained foreground and KV4P remained attached for the 20-minute monitor.

### EHN messaging

- One-box grammar supports `@contact body`, `& body`, `&group body`, and `#sink body`.
- Inbox contains EHN conversation traffic rather than raw transport traffic.
- Raw/unverified transport events belong to SMS Log or Gateway > Log.
- Contacts contain:
  - display/person name;
  - stable local EHN handle;
  - active gateway endpoint;
  - SMS endpoint;
  - RCS observed sender name;
  - preferred route;
  - messaging mode (`DIRECT`, `GROUP`, `BOTH`);
  - default-group membership;
  - local verification/enabled flags.
- Contact opening flow: compact list, add, detail/edit, save, delete.
- Preferred route is SMS or active gateway.
- Direct APRS and SMS route selection works.
- Default-group fan-out routes recipients independently. Base data/parsing also retains
  named-group capability for future UI.

Inbound:

- Known APRS direct `@contact body` can route to SMS.
- Known SMS/RCS direct `@contact body` can route to APRS.
- Unknown or ambiguous senders remain transport-log-only.
- RCS ingress uses Google Messages `MessagingStyle` notifications plus a separate RCS
  observed name because display identity may not expose a phone number.
- Notification access is required while Google Messages remains the Android SMS-role
  holder. Exact number matching takes precedence over RCS display-name matching.

### SMS

- RECEIVE_SMS and SEND_SMS paths.
- Google Messages notification-listener fallback for RCS/name-only ingress.
- SMS Status/Log sub-tabs.
- Multipart send support with Android send result and carrier delivery callbacks.
- Tested end-to-end SMS delivery and inbound RCS/APRS relay.
- SMS-only operator sends no longer require an APRS radio confirmation.

### Position

- Location permission and latest-fix display.
- APRS position formatter and phone GPS position provider.
- Manual Beacon now with stale-fix and privacy checks.
- Manual position TX verified correctly.
- Fixed scheduler configured for 5/10/15/30/60/120/1440 minutes.
- Scheduled beaconing is foreground-service based and disabled until enabled plus
  position-sharing confirmation.
- Adaptive speed/motion SmartBeaconing is intentionally deferred.

### Settings, logs, and persistence

- DataStore station settings; `N2DH-5` is only the initial default, not a constant gateway
  dependency.
- Settings owns station identity, default group, position policy, logging policy, and
  one-time Android setup permissions.
- Gateway starts automatically on app launch when attached.
- SMS Status permission display initializes from actual Android grants.
- Room database with schema migrations and contact, message, group, packet, and delivery
  attempt tables.
- Inbox autoscrolls only when near the newest record.
- Gateway and SMS transport Log tabs.
- Manual last-24-hour CSV export to `Downloads/EHN Gateway Logs`.
- Independent optional daily APRS/SMS snapshots through WorkManager.
- Transport logs display a bounded recent window and non-EHN raw/dedup records are pruned
  by configurable 1/7/30/90-day retention; EHN conversation history is retained.

## Current UI

```text
Inbox | SMS | Gateway | Contacts | Settings
```

- Inbox: one-box EHN compose and conversation events.
- SMS: Status and Log.
- Gateway: Status, APRS, Radio, and Log.
- Contacts: compact list, add, detail/edit, delete.
- Settings: station, position, logging, export, and one-time permissions.

## Important test/operation notes

1. Direct USB is the validated KV4P connection. Do not use the previously tested
   powered charging splitter for live TX until a replacement passes qualification.
2. Configure the stored expected radio values under Gateway > Radio. EHN applies a
   complete snapshot on mismatch and requires matching sequence read-back before TX.
   Generic KISS devices do not expose or verify frequency.
3. Automatic ACK is enabled by default, but the KV4P service must be connected.
4. Google Messages RCS requires:
   - SMS permission; and
   - Notification Access for `EHN SMS ingestion`.
5. The contact must contain the exact RCS observed sender name for name-only RCS routing.
6. SMS-only routes submit without radio confirmation. APRS or mixed routes retain explicit
   TX confirmation.
7. Do not assume TNC submission, RF emission, APRS ACK, and recipient receipt are the
   same outcome.

## Outstanding work to complete/harden

### Critical correctness

1. End-to-end automated tests for APRS-to-SMS and SMS/RCS-to-APRS relay, including:
   unknown sender, ambiguous sender, missing endpoint, wrong messaging mode, stale
   gateway, and 30-second spacing.
2. Inbound reply routing from APRS/SMS through one common router instead of duplicated
   transport-specific logic.
3. Group send summary/conversation event with per-recipient aggregate state.
4. Test group fan-out across a mixture of SMS and APRS members without duplicate sends.
5. Persist and restore automatic ACK state and pending outbound timing across process
   restart. Interrupted serial writes must remain uncertain, never become acknowledged.
6. Store route resolution and relay outcome in a durable event/attempt table suitable for
   diagnostics and retries.

### Identity and contacts

7. Enforce EHN handle uniqueness case-insensitively and validate handle syntax at save.
8. Validate preferred route has a configured endpoint; make independent SMS/gateway
   enable toggles editable.
9. Contact search/filter and RCS-name ambiguity handling.
10. Edit/delete confirmation and protection if a contact is referenced by pending work.
11. Contact/group import/export with versioning and conflict reporting, excluding secrets.

### Transport and gateway

12. Replace KV4P-specific VID/PID selection with saved generic USB Serial KISS profiles.
13. Qualify additional CP210x/FTDI/CH34x/PL2303/CDC devices on real hardware.
14. Improve USB detach/re-attach and radio-reset recovery, including a bounded reconnect
    policy and operator-visible last reset reason.
15. Move DTR/flow-control/device profile choices into the selected gateway profile.
16. Stop, restart, and disconnect controls for the foreground gateway service.
17. Add explicit per-gateway TX policy state instead of UI-local/manual confirmation.

### SMS/RCS

18. Improve Google Messages notification parsing across OEM/app versions and multiline or
    aggregated messages.
19. Add exact diagnostics for number match versus RCS-name match and ambiguous match.
20. Decide how unverified RCS-name observations can be promoted without automatically
    authenticating a sender.
21. Subscription/default-SMS status and sender-number normalization.
22. Retry/duplicate policy for multipart and delivery callback combinations.

### Position and automation

23. Request and maintain current location, rather than depending on last-known location,
    for scheduled beacon accuracy.
24. Foreground-location and battery qualification across lock/screen-off/reboot.
25. Persist last beacon, next due, skip reason, and stale GPS diagnostics.
26. APRS position symbol/comment configuration.
27. SmartBeaconing core and rule engine: speed, motion, heading, distance, dwell, cooldown.
28. Per-contact Automated events UI, dry run, rate limits, and safety/approval boundaries.

### UX

29. Real Inbox conversation/thread view, not a flat event list.
30. Show message sender by contact name/handle consistently, with per-recipient group
    outcomes.
31. SMS/Gateway log empty states, enabled/disabled state, clear/export controls.
32. Manual log snapshot success and local file availability testing.
33. Permission-state refresh on resume and Settings one-time setup completion indicators.
34. Accessibility, screen rotation, keyboard/IME, small-screen, and dark-theme checks.
35. Better user errors for unavailable gateway, invalid route, stale location, and denied
    permissions.

### Release hardening

36. Android API 29-36 device testing and Play/SMS policy review for any store distribution.
37. Backup, database migration, restore, and app-upgrade tests.
38. Data minimization, export privacy review, and secret/PII logging audit.
39. Debug/release signing, ProGuard/R8, dependency license review, and repeatable build.
40. Foreground-service notification and Android background-lifecycle testing.
41. Focused instrumentation tests plus real-radio/SMS soak tests.
42. Create issue/milestone planning and an open-source README/build guide for this repo.

### Critical-correction progress: 2026-12-07

- APRS and SMS/RCS ingress now use one `InboundMessageRouter` for direct/group route
  planning and same-transport loop avoidance.
- Inbound group messages from either SMS/RCS or APRS fan out as separate directed
  deliveries to all other eligible SMS and APRS members. The source contact is excluded;
  APRS uses individual recipient packets rather than a group rebroadcast.
- Outbound SMS and APRS records are persisted as queued before Android/KISS submission,
  so status callbacks and fast ACKs cannot precede their message row.
- Interrupted queued/submitting outbound rows are conservatively changed to `UNCERTAIN`
  on app startup rather than automatically retried or claimed delivered.
- New and edited contacts now enforce valid, unique EHN handles and require an endpoint.
- Route resolution rejects disabled contacts and unavailable future gateways.
- Group sends now create an aggregate delivery summary with recipient, success, failure,
  and uncertain counts. SMS callbacks and APRS ACK/reject control packets refresh the
  summary.
- Added focused EHN grammar tests covering direct, group, sink, and malformed forms.
- Added route-policy tests for disabled contacts and DIRECT/GROUP/BOTH eligibility.
- Added schema-level unique EHN-handle enforcement.
- Group summary rows are correlated by unique group-delivery ID rather than reusable group
  names, preventing later sends from affecting an earlier summary.
- APRS `SUBMITTED_TO_TNC` records become `NO_ACK` after five minutes if no matching ACK or
  reject is received. This scheduler runs while the foreground gateway service is active.
- A persistent **APRS Transmit Enabled** master gate is located under Gateway > APRS and
  defaults off. It blocks manual, relay, group, ACK, and position APRS writes when off.
- Forwarded messages prepend the verified local EHN source handle, for example
  `@steve: arrived safely`, and APRS output is bounded to 67 characters.
- SMS/RCS-to-APRS delivery creates bounded two-hour reply context, allowing a plain APRS
  response from that callsign to return to the originating enabled SMS contact.
- APRS- and SMS-originated groups now fan out as separate directed APRS/SMS deliveries,
  excluding the original sender and tracking each recipient independently.
- EHN contact `Enabled` is the only activation switch; group eligibility is derived from
  `GROUP`/`BOTH` messaging mode.

### Radio configuration completion and validation: 2026-12-09

- Gateway > Radio configuration and startup safety verification are implemented.
- Radio settings are editable and persisted. A fresh DeviceState is checked against the
  saved baseline; a mismatch triggers a complete desired-state write and sequence-matched
  read-back validation before the radio becomes `READY`.
- The operator APRS master switch and KV4P TX permission remain separate safety controls.
- The prior physical-device check confirmed that the stored baseline was applied and
  sequence-confirmed, the radio reached `READY`, and a restart accepted fresh matching
  state without rewriting settings.
- `testDebugUnitTest assembleDebug` completed successfully for the current source.

### Transport architecture separation: 2026-12-09

- Added a protocol-neutral `ByteStreamTransport` contract for ordered byte input, link
  status, and queued writes with completion results.
- `UsbSerialByteStreamTransport` now owns USB permission, serial setup, attach/detach,
  reads, and writes. It has no APRS or KV4P-specific behavior; gateway profiles supply
  device selection and serial settings.
- KV4P identification and serial settings live in `Kv4pUsbProfile`; KISS/APRS processing
  and KV4P radio control live in `Kv4pAprsSession`, which receives the byte transport by
  injection.
- Future BLE KISS and Bluetooth Classic serial transports can provide the same byte-stream
  contract. BLE scanning/GATT/permissions/MTU chunking and Classic pairing/socket
  lifecycle belong in their transports, not in the KV4P session. Bluetooth connection
  support and selectable USB/Bluetooth UI are not implemented yet.
- USB-host and Bluetooth-LE hardware declarations are optional so the app is not
  installation-gated by the current USB-only adapter. The transport-kind contract
  distinguishes BLE and Bluetooth Classic for future connection status.
- Unit tests and the debug build pass after the transport refactor.

### Meshtastic receive-only milestone: 2026-12-10

- COM3 was successfully queried before transferring the node to the phone: Heltec V4,
  firmware `2.7.26.54e0d8d`, node `!f6621918`, with default primary, MESH01 and TEAM01
  enabled. No node configuration changes or text transmissions were requested.
- Added `MeshtasticSession` above generic USB and a Heltec V4 ESP32 native USB profile
  (`303a:1001`, 115200 baud, DTR/RTS asserted). The profile does not select by node ID.
- The new `meshtastic-protocol` module generates protobuf-lite Java types for an
  independently defined v2.7.26 receive-only wire subset. It avoids changing the app's
  Kotlin toolchain and does not expose RF/admin write variants.
- Implemented stream framing, wake preamble, configuration nonce/readiness, heartbeats,
  timeout/reboot recovery, bounded inventories, persistent Mesh Log, and Status/Nodes/
  Channels/Log UI. Non-text/control/config payloads and keys are not retained in logs.
- Settings selects exactly one radio service. Meshtastic selection stops APRS automatic
  ACKs/beacons. SMS relay now reads the actual active gateway; Meshtastic routes fail
  explicitly as receive-only, rather than using an APRS endpoint.
- Generic USB now accepts caller-supplied optional DTR/RTS and prevents old-port reads/
  queued writes from being applied to a replacement connection.
- `testDebugUnitTest assembleDebug` passes: 37 unit tests, including 11 new framing,
  session, and route-gating cases. Synthetic SDK-generated fixtures verify wire decoding.
- `lintDebug` reports two existing SMS manifest errors
  (`PermissionImpliesUnsupportedChromeOsHardware`, missing optional telephony feature);
  these are unrelated to this milestone and were not suppressed or changed.
- Wireless ADB was restored after the operator re-enabled Wireless debugging; pairing
  was still valid. The app was updated in place without clearing its data.
- Physical testing exposed an Android foreground-service startup crash before USB access
  was authorized (including when the saved APRS gateway had no matching USB device).
  Added generic `UsbSerialPermissionGate` preflight: obtain USB permission before starting
  either radio foreground service; missing/ambiguous/denied access is reported explicitly.
  USB attach intents also retry startup through the same gate.
- On the Samsung test phone, Meshtastic reached `READY`, matched node `!f6621918`,
  firmware `2.7.26.54e0d8d`, 250 cached nodes, and all three expected channels. Incoming
  mesh packets and Room-backed Mesh Log entries were observed. Only the Meshtastic
  foreground gateway service was active.
- Full cable detach/re-attach and locked-screen soak testing remain outstanding.

### Transport-specific contacts: 2026-12-10

- SMS contacts remain visible regardless of active radio; APRS and Meshtastic contacts
  appear only with their matching gateway. Inbox suggestions follow the same rule,
  while historical message labels retain access to the full directory.
- Add/edit selects one transport and shows its endpoint only. Meshtastic accepts an
  individual node ID such as `!1234abcd`; IDs normalize to lowercase and reject zero,
  malformed IDs, and broadcast. Changing transport replaces the previous endpoint.
- Room schema 13 adds only a nullable `meshtasticNodeId` column. On the test phone,
  migration from 12 to 13 preserved all three original contacts, with every original
  column compared unchanged before and after the upgrade.
- Direct routing rejects inactive radio contacts; groups skip them. SMS remains
  routable with Meshtastic selected. Mesh contacts still fail explicitly as
  receive-only: no mesh sending, relay, or group fan-out has been enabled.
- Contact edits now persist the Enabled switch. Pending Save retains its review state;
  Approve explicitly enables and verifies. Save, approval, and deletion errors remain
  visible rather than closing the editor on failure.
- `testDebugUnitTest assembleDebug` passes all 41 tests. On-phone checks confirmed
  SMS-visible/APRS-hidden lists under Meshtastic, Mesh contact creation, normalized ID
  persistence across restart, and saving the disabled state. The synthetic contact
  was deleted afterward; no original contacts were edited. Mesh returned to `READY`
  with 250 nodes, three channels, and its own foreground service.

### Meshtastic registration: 2026-12-10

- Decoded text and direct-to-local-node metadata are passed to
  `MeshtasticInboxRepository` without parsing formatted log strings.
- A trimmed, case-insensitive `register` direct message from a valid remote node
  creates a Meshtastic-only `PENDING_REVIEW` contact, disabled and unverified.
  The sender's node ID is retained; the operator supplies the name/handle and approves.
- Lookup, any contact insert, and the diagnostic log are processed inside one Room
  transaction. Repeated requests find pending, approved, and disabled contacts alike,
  without duplicating or overwriting them. No additional database migration is needed.
- Broadcasts, other destinations, local echoes, invalid sender IDs, non-text ports,
  invalid UTF-8, and non-exact commands cannot create contacts. The Mesh Log explains
  ignored registration traffic and records creation/already-known outcomes.
- No RF reply, application ACK, mesh send, or relay was added.
- `testDebugUnitTest assembleDebug` passes all 46 tests, including directed packet
  qualification, pending-contact fields, duplicate preservation, and ignored traffic.
- Installed in place over wireless ADB; installed/distributable APK hashes match.
  The phone returned to `READY` with 250 nodes, three channels, a working Mesh Log,
  existing SMS contacts visible, and APRS contacts hidden. No persistence errors
  appeared. Actual registration from a second radio still needs the operator's test;
  instructions are in `USER_GUIDE.md` under Meshtastic registration test.

### Controlled Meshtastic direct-send panel: 2026-12-10

- Added Gateway > Send with an approved/enabled/verified Individual/Both Mesh contact
  picker, explicit enabled-channel choice, UTF-8 byte counter, full preview, Cancel,
  and Transmit once. There is no default recipient/channel and no automatic RF send.
- `MeshtasticDirectSender` re-reads the selected contact, checks that its endpoint has
  not changed, and records the outbound message durably before calling the session.
  The service checks the active gateway and logging health and serializes submissions.
- The limited ToRadio protobuf now permits a packet, but the public session send API
  only builds validated direct text, never broadcast/admin/configuration writes.
  Session submission checks READY, non-self/unicast destination, enabled channel,
  233 UTF-8 bytes, in-flight state, and 30-second pacing.
- USB completion is `USB_WRITTEN`, not RF delivery. Immediate rejection is `FAILED`;
  physical failure, stale connection, or ten-second completion timeout is `UNCERTAIN`.
  Attempts and outbound Mesh Log records are retained. No app retry/replay or end-to-end
  ACK tracking was added. Inbox mesh routes and all automatic mesh relays remain blocked.
- All 54 unit tests pass with `testDebugUnitTest assembleDebug`. An independent
  installed Python Meshtastic SDK fixture verifies the complete direct-message wire
  shape; tests cover byte limits, unsafe destinations/channels, pacing, persistence
  before USB, rejection, uncertainty, stale completion, and contact eligibility.
- Installed in place over wireless ADB; installed/distributable APK hashes match.
  The phone returned to READY. The operator's approved contact appeared in Send;
  recipient/channel selection, a 15-byte preview, and Cancel were exercised.
  Transmit once was NOT pressed; the first real RF send/receipt is still an operator test.
- User-guide instructions distinguish direct-send qualification from Inbox routing,
  broadcasts, relay, and delivery receipts.

### Separate Direct contact / Channel broadcast modes: 2026-12-10

- The operator reported the first direct message reached the selected node, but found
  the old independent contact/channel radio selectors confusing.
- Gateway > Send now offers Direct contact and Channel broadcast as explicit modes.
  Direct uses an approved-contact dropdown plus a transport channel. Broadcast hides
  the contact picker and needs no directory entry. Mode changes clear recipient/channel
  selections; missing selections are explained beside the disabled Review action.
- `MeshtasticTextSender` replaces the direct-only sender and shares durable queueing,
  attempts, USB outcomes, and logging. Direct still revalidates approval/endpoint.
  Broadcast calls a separate session API with destination `0xffffffff`, on exactly the
  chosen enabled channel, once. There is no per-contact fan-out or new schema migration.
- Both modes share in-flight/30-second pacing, 233 UTF-8 bytes, READY/log-health checks,
  confirmation, and no automatic app retry. Direct API validation still rejects
  broadcast/self/invalid destinations. Automatic EHN group routing/relay remain disabled.
- Channel messages have conversation scope `CHANNEL`, retain their index, and display
  as channel sends in Inbox rather than masquerading as direct contact messages.
- All 58 unit tests pass; the independent SDK fixture confirms the secondary-channel
  broadcast wire shape, and tests verify a contact-free single packet plus shared pacing.
- Updated in place on the phone. Broadcast previews for channels 0, 1, and 2 opened
  without a contact; each showed the correct channel and audience warning and was
  cancelled. The approved-contact dropdown and separate direct preview were likewise
  checked and cancelled. No Transmit once action was pressed during validation.
  Fresh Send state was restored afterward with no recipient/channel/text selected.
- Actual RF channel receipt remains an operator test. Direct send already has an
  operator-reported initial pass; full USB reconnect/locked-screen qualification remains open.

### Hide channel choices in Direct mode: 2026-12-10

- Direct contact now hides the channel selector and resolves the unique PRIMARY channel
  from the fresh node inventory. If it is missing or ambiguous, sending stays disabled
  with an explicit explanation; there is no fallback to another configured channel.
- The confirmation still shows the underlying channel. Broadcast retains its explicit
  channel picker, and Direct never inherits a previous broadcast channel.
- `testDebugUnitTest assembleDebug` passes all 58 existing tests. The change was
  validated on the phone: Direct showed no channel options and opened its preview on
  primary channel 0 after selecting only a contact and message. Broadcast channel 2
  still previewed correctly; switching back to Direct again used primary 0.
- Every preview was cancelled, no RF send was requested, and the fresh Direct panel
  was restored. The installed APK matches the updated distributable.

### Removing manual Meshtastic cooldown: 2026-12-10

- Removed the app-imposed 30-second delay for operator direct/channel text sends.
  The next manual send can proceed once the previous USB write completes.
- One-text-write-at-a-time protection, contact/channel/READY validation, 233 UTF-8
  bytes, RF confirmation, durable outcomes, and no automatic retries remain intact.
  The local API heartbeat and APRS spacing were not changed.
- All 21 focused Meshtastic session/sender tests passed and `assembleDebug` succeeded.
  Regression tests exercise immediate repeated direct sends, channel/direct switching,
  persistence for consecutive sends, and rejection of overlapping writes.
- Installed the updated APK in place over wireless ADB without clearing data.
  The installed APK checksum matches the distributable, and the updated app launched.
  No RF text was submitted by the assistant for this update.

### Simplifying Meshtastic gateway navigation: 2026-12-10

- Reduced the main tabs to Status and Logs. Status includes Send below Reconnect /
  refresh in the same scrollable page; the send form has no nested vertical scroller.
- Logs contains secondary Nodes, Channels, and Log tabs, retaining the existing
  inventory, traffic log, and export controls.
- Updated contact-editor and Inbox routing guidance, with corresponding documentation,
  to use Gateway > Status > Send and Gateway > Logs > Nodes/Log.
- All five focused MessageComposer tests passed and `assembleDebug` succeeded.
  Installed in place, verified the installed/distributable APK hashes, and checked
  the layout on the phone: both main tabs, all three secondary tabs, channel indices
  0/1/2, traffic/export controls, Send below Reconnect, and scroll access to review.
- Direct recipient selection and broadcast channel controls remain available; Direct
  still hides channel choices. No RF text or export was submitted during validation.
  Restored the phone to Status near the top.

### Meshtastic Inbox-first message handling: 2026-12-10

- Added transactional Inbox promotion for valid local direct and configured EHN
  group text from approved, enabled, verified Mesh contacts. Plain text and `& body`
  are group messages on the configured channel; explicit user addressing overrides
  grouping. Repeated sender/packet IDs do not duplicate Inbox entries.
- Other-channel broadcasts, self/non-text traffic, malformed targets, sinks, and
  unapproved senders remain diagnostic. Direct-only `register` remains unchanged.
  Incoming Mesh messages never request SMS or radio output.
- Added a persisted, validated 0-7 EHN group-channel preference, default 1.
- Inbox manual `@handle` uses the unique primary channel; `&` or the configured
  default-group alias sends one channel broadcast, without Mesh per-contact sends
  or SMS fan-out. Other named Mesh groups are explicitly blocked. Both paths use
  RF confirmation and the existing durable sender, with no automatic retry.
- Manual send resolution is separate from the still-blocked automatic Mesh relay
  resolver. Existing SMS/APRS routing and registration behavior is unchanged.
- All 37 focused receiver/session/sender/composer/relay tests passed and the debug
  build succeeded. Installed in place, verified the final APK hash, and checked
  the Inbox group preview on channel 1 and the Settings group-channel field.
  The preview was cancelled and the test draft cleared; no RF text was sent.
- Fresh incoming Inbox reception and Inbox RF delivery still need operator
  qualification. Existing Log traffic is not retroactively promoted.

### Inbox sender attribution and gateway identity: 2026-12-10

- The operator confirmed Inbox SMS and Mesh sends passed but received text lacked
  sender identification. Existing automatic APRS/SMS relay adds the original source
  contact's EHN handle; manual Inbox paths had been passing the body unchanged.
- Added a separate persisted gateway EHN handle in Settings, validated using the
  same identifier characters as contacts. It is blank until configured; missing
  or invalid identity blocks manual Inbox sending with explicit Settings guidance.
- All manual Inbox SMS/APRS/Mesh direct/group output now includes
  `@gateway_handle: body`. RF previews show the actual attributed text, and the
  Mesh 233-byte limit includes the prefix without truncation. Raw radio test
  controls and automatic relay are unchanged.
- APRS callsign/SSID remains separately validated and preserved but is shown only
  for APRS. Meshtastic short/long names remain radio-owned; this change does not
  write node configuration. Node-name editing belongs in the future node-config tab.
- Mesh reception recognizes `@handle: body` as text, not an explicit target.
  The approved source node still determines sender identity; direct/channel
  metadata determines scope. Unknown nodes cannot authenticate via a text label.
- All 40 focused receiver/session/sender/composer/relay tests passed and the debug
  build succeeded. Installed in place and verified the distributable/installed
  hash. Phone Settings showed the new EHN handle and Mesh group channel with the
  APRS callsign hidden. Returned to Inbox without saving Settings or sending text.
- The operator must configure the gateway's own EHN handle and test the new
  received prefix. The 20:27 backup remains the earlier layout-only snapshot.

### Transport-specific effective sender names: 2026-12-10

- Operator confirmed both SMS and Mesh sender-prefix tests passed, then requested
  separate mesh gateway names and clarified that the APRS station is its effective name.
- APRS now uses its validated station callsign/SSID for manual Inbox attribution
  and has no additional EHN handle field. Meshtastic and MeshCore have separately
  stored EHN handles; the selected gateway supplies the name even for SMS output.
  Forwarded messages still use the original sender contact's EHN handle.
- The old shared handle remains readable only for its saved mesh gateway. On the
  next Settings save, it is moved to scoped preferences before changing the saved
  gateway. Switching or clearing one handle cannot overwrite the other.
- Settings shows the selected gateway's identity field and keeps separate unsaved
  mesh drafts during selection changes. Save applies the selected gateway's handle.
  APRS callsign preservation/validation and radio node names are unchanged.
- Added three focused settings tests covering legacy preservation across switches,
  APRS callsign attribution with mesh-name preservation, and clearing one handle.
  All 22 targeted settings/composer/receiver/relay tests and the debug build passed.
- Installed in place and verified the distributable/installed hash. Checked APRS's
  callsign-only field and distinct MeshCore/Meshtastic EHN fields on the phone,
  restored the original selection, and returned to Inbox. No settings were saved
  and no radio/SMS messages or node admin writes were submitted.
- MeshCore remains non-operational. The 20:27 backup is still the earlier
  layout-only snapshot and does not contain these newer milestones.

### Sideload package: 2026-12-10

The latest unit-tested, build-verified debug alpha APK is:

```text
dist/EHN-Android-Gateway-0.1.0-alpha1.apk
```

Updated from the successful current-source debug build. SHA-256:

```text
SHA-256 E17EB91E1BB489C40D323295732DCC772BDCD8E9D31BB8BEBC9D511882E736CD
```

The current transport-specific sender-name update was installed in place on the test
phone, and its installed APK hash matches the distributable. Fresh identity/channels,
incoming traffic, persistent log display, foreground service, and contact migration/UI
were checked; full cable reconnect and locked-screen qualification remain outstanding.
Installation notes are in `dist/INSTALL.md`, and `USER_GUIDE.md` includes the new test flow.

The repository remains an uncommitted development checkpoint. A chat reset should resume
from `CHECKPOINT.md`, `ARCHITECTURE.md`, and `USER_GUIDE.md`; do not infer state from the
older proposal alone.

### Gateway connection contract

Gateway protocol processing is independent of physical connection method. The app now
has a shared byte-stream contract and a generic USB serial implementation; future BLE KISS,
Bluetooth Classic serial, and TCP transports should implement the same contract. Gateway
profiles and protocol adapters remain separate from the physical links.

### Completed KV4P Radio configuration

The Gateway > Radio tab is implemented for a detected supported KV4P device. It captures
fresh startup state, persists the operator's expected radio configuration, validates
frequencies against the reported RF module range, applies complete desired-state
snapshots, and requires sequence-matched DeviceState read-back before reporting
configuration applied. Generic KISS devices and unsupported firmware do not expose these
controls.

For the full state machine and safety invariants, see the **KV4P Radio sub-tab** section
in `ARCHITECTURE.md`; operator steps are in `USER_GUIDE.md`.

