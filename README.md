# EHN Android Gateway

Standalone Android application for local EHN messaging through SMS/RCS and one
active radio gateway: APRS, Meshtastic, or experimental MeshCore. The phone does not depend on a Python
Basestation, an authority directory, or another gateway process.

**New here?** Follow the [quick start guide](QUICK_START.md) to download and install the app.

This source snapshot accompanies the first three-gateway alpha test build. It is
not a production release. See the [version 5 user manual](docs/EHN_Android_Gateway_Alpha_Documentation_v5/USER_GUIDE.md)
for setup, operation, and safety limitations.

The accompanying APK is debug-signed. Its checksum and installation notes are
provided separately with the APK. All 261 Android unit tests and the debug build
passed for this snapshot; physical-device and RF qualification remains limited.

## Included behavior

- Local contacts, groups, pending registration review, Inbox, and transport logs.
- SMS receive/send and Google Messages RCS notification ingestion.
- APRS KISS/AX.25 messaging, SMS relay, positions, and radio-state transmit gating.
- Experimental generic USB serial KISS mode, without radio configuration validation;
  non-KV4P hardware and RF behavior remain untested.
- Meshtastic direct/group messaging and direct Meshtastic or SMS/RCS relay through eligible contacts.
- Saved Meshtastic node-profile verification and supported-firmware repair.
- Phone-to-node GPS updates and saved Meshtastic public/group position-channel,
  precision, regular interval, and smart-broadcast settings.
- Experimental MeshCore USB verification, receive logging, pending direct registration,
  read-only node and channel inventories, confirmed manual directory-contact/channel
  sends and zero-hop adverts.
  Incoming direct messages from uniquely matched approved contacts can appear in Inbox,
  which also supports confirmed direct sends to approved contacts. Approved SMS/RCS
  senders and MeshCore contacts can relay direct messages to one another, and MeshCore
  contacts can relay direct messages to other eligible MeshCore contacts. A selected
  private MeshCore channel also supports Inbox group messages and SMS group relay
  when its saved expected key matches.
  Participant position collection and opt-in scheduled per-contact requests are supported.
  An experimental node-bound radio profile restores and verifies mismatches; it has
  not yet been tested on physical hardware.
- Opt-in last-known participant positions from APRS, the Meshtastic EHN group
  channel, and MeshCore advertisements or permitted scheduled telemetry requests.
  Opt-in movement, fixed-location and phone-to-contact proximity events use new eligible
  observations. Movement messages and proximity entry and exit messages use the
  existing delivery controls; existing local-only rules remain local-only. No position
  request is scheduled.
- Durable local state and explicit failure/uncertain outcomes.

The app allows one active radio gateway at a time. Gateway switching is implemented
but repeated APRS/Meshtastic switching remains part of baseline qualification.

## Qualification boundary

Meshtastic testing has used a Samsung phone, Heltec V4 and a RAK node with firmware
`2.7.26.54e0d8d`. USB interfaces are selected by the operator and verified using the
Meshtastic protocol; cross-vendor hardware qualification remains limited.
Automatic configuration repair and phone-position submission are firmware-gated.
Completed intended position settings can follow another verified compatible node;
unfinished changes and legacy backups remain node-bound.

Live position-control tests verified rejection of public 300 seconds, group
channel 1 at 300 seconds with a 60-second smart minimum, and persistence through
profile save/reconnect. Autonomous Meshtastic position cadence, multi-recipient relay,
repeated gateway switching, cross-vendor compatibility, generic KISS hardware, and
longer-running/locked-screen operation still require full testing.
Operator-sent MeshCore channel and direct messages appeared in the receive log; the
operator reports the node inventory displays. A direct registration produced a pending
contact, and the operator confirmed direct, public-channel and private-channel sends.
A fresh direct message from the approved MeshCore contact appeared in Inbox, and the
operator confirmed a direct Inbox send reached the other node.
The operator also confirmed a fresh SMS-to-MeshCore direct relay reached the node.
The operator confirmed MeshCore group messages reached Inbox and SMS, SMS group
messages reached the private MeshCore channel, and Inbox group sends reached both.
A zero-hop advert was accepted locally but RF reception has not been confirmed.
Reconnect remains untested. Opening USB may change control lines and the device may
transmit autonomously.

An APRS position and a signed MeshCore position advertisement were received and
confirmed. One Meshtastic position packet submitted over serial was received;
autonomous beaconing is not verified. A MeshCore manual request produced a
no-position response in one configuration and a position-bearing response in another.
The operator reported that scheduled MeshCore polling works as expected.
Local movement, fixed-location and phone-to-contact proximity rules have passed simulated tests.
The operator reported that a live APRS phone-to-contact test with manually selected positions
seemed to work and later reported that entering and leaving tests passed; individual
delivery outcomes were not independently inspected. Movement messaging remains
unverified on live radio or SMS.
These results do not qualify every device or establish fix freshness.

## Documentation and testing

- [USER_GUIDE.md](USER_GUIDE.md): operation, baseline test checklist, and limitations.
- [ARCHITECTURE.md](ARCHITECTURE.md): ownership, verification, and persistence rules.
- [CHECKPOINT.md](CHECKPOINT.md): exact baseline state and historical development notes.
- [POSITION_DEVELOPMENT_PROPOSAL.md](POSITION_DEVELOPMENT_PROPOSAL.md): position
  capabilities, staged rules and outstanding work.
- [MAP_DEVELOPMENT_PROPOSAL.md](MAP_DEVELOPMENT_PROPOSAL.md): future offline maps.
- [UI_STYLE.md](UI_STYLE.md): UI conventions.

The [original proposal](android-single-gateway-proposal.md) and
[CHECKPOINT.md](CHECKPOINT.md) contain historical development notes, not the
release's current status.

## Build and unit tests

With an Android SDK and Java 17 available, run from the project directory on Windows:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

The build output is `app\build\outputs\apk\debug\app-debug.apk`.

## License

Released under the [MIT License](LICENSE). Third-party components, including the
Gradle wrapper and library dependencies, remain under their own licenses.
