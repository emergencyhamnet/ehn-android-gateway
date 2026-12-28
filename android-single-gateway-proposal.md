# Android Single-Gateway Messaging Project: Review Proposal

Status: discussion draft, 2026-11-29. No implementation has been approved.

> Historical proposal only. As of 2026-12-12, the implemented APRS/Meshtastic
> testing baseline is described in [README.md](README.md), [USER_GUIDE.md](USER_GUIDE.md),
> and [ARCHITECTURE.md](ARCHITECTURE.md). Feature work is paused for full testing.
> The original scope and estimates below are not current implementation status.

> Scope update, 2026-12-06: this document remains the original review proposal and
> estimate reference. The current project starts with APRS only, excludes any connection
> to a Basestation or other station, and uses a small local Android database. See
> [ARCHITECTURE.md](ARCHITECTURE.md) for the active project boundary.

## Purpose

Provide an inexpensive, self-contained personal communications system that supplements
cellular coverage using existing radio technologies, while remaining useful when
cellular connectivity is completely unavailable. Favor a simple, practical system
over unnecessary administrative or infrastructure complexity.

Create a standalone Android application that combines a local EHN messaging station,
the phone's SMS capability, and one operator-selected radio gateway. The phone operator
can also participate in direct and group text conversations as a user.

This is a proposed separate fork/product, not a replacement for the existing Python
Basestation on Windows or the Pi. The current Basestation is the reference for EHN
behavior and tests; the earlier Android Meshtastic-to-SMS bridge supplies practical
lessons and potentially reusable code. Completing the current APRS work remains the
next development priority.

## Intended Operation

- Run independently on a modern Android phone with SMS capability and a connected radio
  node. Native radio messaging must remain usable without cellular service, internet
  or a main directory server. Reaching an SMS-only recipient still requires cellular
  service; a radio-capable recipient must be reachable over the selected radio network.
- Configure one active radio gateway type at a time: Meshtastic, MeshCore, or APRS.
  Support for all three is a staged goal, not a claim that each is ready in the new app.
- Relay eligible messages between SMS users and users on the selected radio network,
  including direct and group text messages.
- Allow the phone operator to send and receive SMS and radio messages in the app as a
  participant, not only operate a relay.
- Continue operating as a radio messaging station when cellular service is unavailable.
  Alternative radio delivery of a particular SMS is a separate, deferred feature.
- Provide offline maps and available user positions in a later milestone.

This proposal covers text messages. Whether voice or other types of group calls are
desired is open and is not included in the estimates below.

## Proposed User Interface

Use a phone-oriented interface with top-level navigation for:

1. **Messages:** conversations, composition, transport, and delivery status.
2. **Gateway:** status and controls for the selected radio gateway only.
3. **Contacts:** the local directory and group participation.
4. **Map:** offline regional maps, positions and their age, when implemented.
5. **Settings:** gateway selection, connection details, SMS, routing and global controls.

The existing Workbench can inform design and terminology; it need not be embedded
unchanged. Switching gateway type should make the currently active connection and any
held work clear, rather than silently sending through a different network.

## Simple Local Directory

Start with a locally maintained contact list rather than the Basestation's full
authority, registration and synchronization workflows. A contact would have:

- A local identifier and display name.
- An optional SMS number and, where needed, an RCS display-name mapping.
- An optional address for each supported radio network; only the selected gateway
  is active at a time.
- Direct and/or group participation. Explicit recipient-delivery fallback permission
  is needed if that later feature is enabled.

The original Android bridge's preferred-caller list is a useful starting point for the
operator experience, not a requirement to copy its storage or defaults. Require
unambiguous address matching and explicit authorization; do not treat an observed
radio address as a verified contact automatically.

The list works offline and changes remain local. Main-directory synchronization,
central approval, and automatic identity reconciliation are out of scope initially.
The contacts therefore can diverge from another EHN station.

Provide directory export and import early, as part of the first usable alpha, so
operators can move a group of contacts to another phone. Use a versioned format;
include the contact data and group settings needed to restore the directory, while
excluding secrets by default. Warn that exported files contain personal information.
Validate imports and report conflicts rather than silently overwriting or merging
ambiguous identities.

## Messaging and Addressing

The selected gateway and SMS are separate transports. The operator's own messages and
relayed messages should have distinguishable origin, destination and route information.
Use the existing Basestation's behavior and tests as a reference, but explicitly define
any differences introduced by the simpler directory.

Address **people rather than devices**, while retaining EHN messaging conventions:

| Message | Intended action |
|---|---|
| `@mary Arrived safely` | Personal message to Mary, resolved through the local directory |
| `& Meeting at the campsite` | Distribution to the configured group, subject to eligibility |
| Native radio message | Normal communication using the selected radio network |

The interface may offer contact selection and conversation views as well as these
conventions. Exact transport availability and the selected route should remain visible.

- Persist messages and relevant work states locally so app or phone restart does not
  silently erase accepted work. Define retry and recovery behavior for each transport.
- Apply contact eligibility and group membership independently per recipient. Avoid
  forwarding loops and duplicate copies when messages are retried or bridged.
- Display honest outcomes: queued, submitted, failed, and confirmed only where a
  transport actually provides that confirmation. Submission is not proof of receipt
  or that a person read a message.
- Group sends need per-recipient outcomes and must not accidentally expose private
  content on a shared radio channel. Radio privacy and amateur-radio rules vary by
  network and configuration.

## Two Different Fallback Requirements

**Gateway connectivity fallback is fundamental:** the application continues to send
and receive native radio messages when cellular service is unavailable. This is part
of the first usable alpha, not dependent on SMS failure detection or recipient-delivery
fallback. It cannot deliver an SMS to an SMS-only recipient while cellular service is
unavailable, and radio delivery still depends on the network and recipient being
reachable.

**Recipient delivery fallback is deferred:** a message intended for an SMS recipient
may instead be delivered by radio when that person has a suitable radio endpoint and
has granted permission. Never silently move a private SMS onto radio. This feature
requires explicit routing and privacy rules, clear handling of failures versus unknown
outcomes, and safeguards against duplicate delivery.

SMS status must distinguish local submission from an Android send result and, if
available, a carrier delivery report. Delayed or missing reports can leave the outcome
unknown. The earlier Android bridge submits SMS without a send-result callback; it
should not be assumed to provide reliable failure detection as-is. The exact fallback
trigger, approval prompt, retry limits and group behavior need review before the
deferred feature is implemented.

## Positions and Map

Offline mapping is a required later milestone, not a dependency for the first
messaging alpha. It must provide:

- Downloadable regional maps usable without internet after download.
- The phone's GPS position, subject to location permission and an available fix.
- Last reported radio participant positions, with locally registered names where
  reliably matched.
- Position source, age and stale/unknown indicators.
- Configurable gateway position reporting, subject to gateway capabilities and
  operator privacy choices.

Position observations are distinct from verified identities and must not imply a
person is currently at their last reported position. Define who can see positions
and how reporting is enabled. Choose map data and download methods that permit the
intended offline use, with appropriate storage, attribution and licensing. Navigation,
route planning and sophisticated movement tracking are not initial requirements.

## Open-Source Development and Distribution

Design for open development from the beginning:

- Maintain a public source-code repository with public issue tracking and a documented
  process for contributions.
- Choose an open-source license for the new project and review dependencies, map data,
  assets and any reused code for compatibility before distribution.
- Provide direct APK downloads without membership requirements, along with release
  identification and verification information.
- Document repeatable build instructions, including required tools and dependency
  versions; work toward reproducible builds and verify before claiming reproducibility.
- Investigate eventual F-Droid distribution if practical; eligibility, dependency
  policy and build requirements must be assessed rather than assumed.

Keep signing keys, credentials and personal data out of the public repository and
release artifacts. Store-policy review, including SMS permission restrictions, is
separate from direct APK distribution.

## Technical Approach

- Build a native Kotlin Android application, using Android SMS, storage, lifecycle and
  USB/device APIs. Running the Python Basestation on the phone is not the proposed
  primary approach.
- Use the Python Basestation as a behavioral specification: port the selected rules and
  test cases, and define shared message, identity and gateway contracts to detect
  divergence between implementations.
- Put each radio behind a common application-facing gateway interface. Only the
  selected adapter owns its connection. Determine per device whether to use a direct
  Android connection or an existing supported integration; verify permissions,
  reconnect behavior and resource ownership on actual hardware.
- Keep the service, database and phone UI separate enough that the operator can see
  gateway health and work status without making UI visibility a requirement for routing.
- Define secure local storage, backup, update and recovery behavior. Do not rely on
  a workbench endpoint exposed to an untrusted network.

The existing Android bridge has been run for days and demonstrates relevant USB,
SMS and foreground-service operation. It does not by itself prove the new combined
app's behavior across Android versions and hardware. In particular, apps targeting
Android 15 or later face a six-hour background limit for `dataSync` foreground services;
select and test an appropriate permitted service design rather than assuming the
existing service type can run indefinitely.

## Phases and Indicative Effort

These are rough hands-on estimates for one developer working with AI assistance, not
commitments. Device availability, test results, and decisions about the directory,
fallback and map can change them substantially. Calendar time will also include
waiting for and observing real-device tests.

| Phase | Deliverable | Indicative effort |
|---|---|---:|
| 1 | Android foundation, simple directory with import/export, EHN routing, SMS, phone inbox and one radio gateway; independent offline radio operation; tested usable alpha | 85–200 hours |
| 2 | Two additional radio gateway adapters, introduced and qualified individually | 30–70 hours |
| 3 | Offline regional maps, positions and configurable gateway reporting | 30–65 hours |
| 4 | Deferred, explicit recipient-delivery fallback from SMS to radio | 15–30 hours |
| 5 | Public release preparation, build and contribution documentation | 10–25 hours |
| 6 | Combined testing, recovery and refinement across supported devices | 25–45 hours |
| | **Broader three-gateway version** | **195–435 hours** |

The estimates assume one selected radio at a time, local contact management, and group
text messaging. They do not include voice calls, full authority-directory sync,
production certification, or public-store approval. The ranges are revised planning
judgments, not measured estimates: they include early contact import/export, defined
offline mapping and public release preparation. Open-source planning begins in phase 1;
the release-preparation phase covers additional packaging and documentation work.

## Acceptance and Risks

Before calling a phase usable, test on the intended phone and radio with real recipient
receipt, not just local submission:

- Direct and group paths in both directions, plus phone-originated conversations.
- Native radio messaging with cellular and internet unavailable; SMS failure and
  uncertain outcomes; and, when implemented, permitted recipient fallback and
  duplicate prevention.
- USB/device disconnect and reconnect, app restart, phone reboot, no internet and
  carrier loss. Verify Android permissions and whether operator intervention is needed.
- Sustained operation, battery and power, foreground-service behavior, and visible
  failure/status reporting.
- Contact ambiguity, unauthorized senders, privacy boundaries, and directory
  export/import on another phone, including conflict handling.
- For the map, downloaded regional maps with internet unavailable, GPS permission
  and fix state, position reporting configuration, and stale positions.
- For release, verify build instructions, public source and license information,
  and the direct APK's identity and integrity.

Existing radio support on Android and the earlier bridge reduce hardware risk, but each
new adapter and the combined application still need integration testing. SMS permission
use may require Google Play policy review if public-store distribution is desired.
RCS ingress in the earlier bridge is notification-based; outbound SMS is not a
guarantee of native RCS support.

## Decisions for Review

1. Which radio gateway should be first, and how should it connect to the phone?
2. Which users may relay traffic, and how are group membership and channel privacy set?
3. When the deferred recipient fallback is added, what triggers it and should the
   operator confirm each fallback?
4. How should imported contact conflicts be resolved, and what group data is included?
5. Which map source permits regional downloads, and how should position sharing be
   enabled and controlled?
6. Which open-source license and release-signing/verification process should be used?
7. Is F-Droid distribution practical for the chosen dependencies and features?
8. Does “group calls” mean group text only, or is voice desired?

## Relationship to Current Work

Finish current APRS messaging development first. The previously discussed staged Pi
migration remains planned separately. This proposal does not authorize either an
Android fork or changes to the running station.
