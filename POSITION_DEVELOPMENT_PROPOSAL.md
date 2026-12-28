# Proposed Development: Participant Positions and Actions

Status: **Architecture and staged approach approved in principle.** Passive APRS
participant collection and display have been tested on hardware. Passive
Meshtastic group-channel collection was tested with one position packet submitted
to a LilyGO over serial; autonomous position beaconing remains unverified.
Passive MeshCore advertisement collection and manual per-contact requests have
been tested on hardware. Opt-in scheduled MeshCore requests replace the manual
button; the operator reported that polling works as expected. Local movement, fixed-location and phone-to-contact proximity rules
and opt-in movement and proximity messages are implemented and have passed simulated tests. The operator reported that a live
APRS phone-to-contact test with manually selected positions seemed to work; its
events were not independently inspected. The operator later reported that entry and
exit tests passed; the individual delivery outcomes were not independently inspected.
Movement messaging has not been tested live. Contact-to-contact proximity remains proposed.
See the [operating guide](USER_GUIDE.md#aprs-participant-positions) for current
controls and limitations.

The revised proximity definition below is the long-term design. The initial local
increment supports fixed-coordinate rules for the phone and consenting contacts,
and contact-to-phone rules, not contact-to-contact references. It evaluates existing location
updates, uses a configurable 10–86,400-second freshness limit (default 300) and fixed 10% hysteresis (10–100 m),
and can queue independently enabled entry/exit messages for ten minutes. Existing
rules remain local-only. Enabled phone-related rules can start shared phone location monitoring.
The current minimum reporting interval limits automatic messages, not evaluation:
suppressed transitions still appear locally and are not queued later.

## 1. Purpose

Add a common position capability to the standalone EHN Android Gateway so an operator
can, with a participant's agreement:

- receive and display the participant's last known position;
- tag a contact for a position action;
- generate a message when that participant moves, enters or leaves a geofence, or
  comes near a configured area; and
- optionally request a position from a compatible MeshCore or Meshtastic
  node. MeshCore scheduled requests are implemented;
  Meshtastic requests remain proposed.

Position collection and action evaluation should share one core across APRS,
Meshtastic, and MeshCore. The app must remain usable without a Basestation, cloud
service, or internet connection. Position actions are advisory and must not be relied
on as a sole safety or emergency alerting system.

The companion [offline mapping proposal](MAP_DEVELOPMENT_PROPOSAL.md) describes
how a later map could display this data without owning position collection or rules.

## 2. Scope and existing state

The Android app currently has phone-GPS acquisition, APRS position beaconing, and
Meshtastic phone-GPS and position-broadcast controls. Those features concern the
gateway's own position and are separate from collecting participant positions. They
must keep their existing behavior and safety controls.

Passive APRS and Meshtastic participant-position storage and display are implemented.
MeshCore passive advertisements and scheduled telemetry requests are implemented.
An opt-in per-contact movement rule, fixed-coordinate proximity rules, and
contact-to-phone rules record their latest local event and can optionally queue
automatic messages; contact-to-contact proximity is not yet implemented.
Meshtastic collection requires a verified group channel and usable node reception
time; see the operating guide for its safeguards and limitations. The existing
[Contacts guide](USER_GUIDE.md#contacts) describes the
current directory; it does not currently offer the tagging and rules proposed here.
At present, a saved contact has one transport endpoint, not a merged collection of
radio identities. Do not merge contacts or infer that different endpoints belong to
one person merely because their names or positions are similar.

Only one radio gateway is active at a time. Reports from the selected gateway can be
received while it is connected; switching gateways does not imply simultaneous
reception. Existing contact visibility and routing behavior must be preserved.

## 3. Shared core and gateway adapters

```text
APRS position report -----------\
Meshtastic position packet ------> Common position core ---> Local position store
MeshCore advert / telemetry ----/           |               Contacts and status
                                            |               Position rules
                                            +--------------> Message actions

Directed position request ------------------> Supported gateway adapter
```

Each adapter decodes its own protocol and supplies a normalized observation. The
common core validates it, associates it with an approved contact, applies position
permissions, stores eligible data, and supplies eligible observations to the rules.
The core must not need radio-specific parsing to evaluate a rule.

| Transport | Participant position input | Active participant request |
| --- | --- | --- |
| APRS | Passive position reports heard by the active APRS gateway | None |
| Meshtastic | Passive position packets on the configured EHN group channel | Manual, where supported and validated |
| MeshCore | Passive advertisements and responses to permitted requests | Scheduled, when supported and explicitly enabled |

The common gateway interface must express whether directed requests are supported,
unsupported, or not yet known for the active gateway, firmware, and participant.
Capability is not evidence that a participant permits requests or will answer.
Unknown capability must not silently be treated as supported. Passive reception
must not depend on request support.

Scheduled MeshCore requests require explicit per-contact approval and an eligible
connected gateway. Meshtastic requests remain proposed.
Existing gateway configuration verification, gateway-owned position sharing, and
node autonomous behavior are not controlled by this collection policy.

### Common directed request contract

- Require an approved participant, explicit position and request permission,
  active gateway support, the applicable transmit safety controls, and an
  operator-initiated request. Show unsupported or unknown capabilities clearly;
  do not transmit merely to discover support.
- Apply per-participant and gateway-wide rate limits, bounded timeouts and backoff
  after timeouts or failures. Keep practical safe defaults and make more detailed
  controls advanced options. Preserve limits across reconnects and restarts so
  these cannot trigger request bursts.
- Report local submission, response, timeout, rejection, and uncertain submission
  separately. Match responses where the protocol permits; a position report that
  cannot be correlated must not be presented as a confirmed request response.
  Submission or a response does not establish a fresh GPS fix.
- Do not automatically retry an uncertain submission. Recheck permissions and
  safety controls before every request. The MeshCore scheduler requires explicit
  per-participant opt-in and does not infer consent from a prior manual request.
- Use the existing gateway connection and command scheduling so position requests
  cannot indefinitely block normal messaging. Surface failures to the operator.

### APRS adapter

- Parse supported received APRS position frames separately from message handling.
  Match an approved, verified, enabled contact by normalized callsign and SSID.
- APRS reports are generally public and their callsigns are not cryptographic proof
  of the sender. Explain this before enabling actions.
- The initial Android implementation accepts uncompressed `!`, `=`, `/` and `@`
  reports, rejects ambiguous coordinates, and retains but does not resolve valid
  APRS timestamps. Unsupported or malformed reports must not produce invented
  coordinates. The Basestation's
  [existing parser](https://github.com/emergencyhamnet/ehn-basestation/blob/main/src/ehn_aprs_gateway/protocol.py) is useful
  prior art, not proof that every APRS format is supported.
- APRS timestamps may be absent or incomplete; only interpret them as acquisition
  times when their meaning and date can be established reliably.

### Meshtastic adapter

- Decode incoming position packets using the correct fields and units for the
  supported protocol versions; distinguish live packets from node-database snapshots.
- Preserve the existing rule in [Position and beacons](USER_GUIDE.md#position-and-beacons):
  only packets received on the currently configured EHN group channel may enter the
  participant-position store or trigger these actions. Public-channel positions do
  not qualify.
- Participants configure their own compatible node or native client to send positions
  on the matching group channel. Their phone GPS, hardware GPS, or fixed location may
  be the source. Position precision and reporting interval affect action reliability.
- In the directed-request increment, investigate and validate requests on supported
  devices, including whether the request transmits the gateway's own position,
  response correlation, timeouts and the remote device's settings. A response
  must satisfy the existing EHN group-channel position policy before storage or
  actions; do not bypass it for directed responses. If channel provenance or
  compatibility cannot be established, report the limitation rather than relaxing
  that policy.

### MeshCore adapter

- Associate advertisements with a uniquely matched, approved full public-key identity.
  Handle prefix ambiguity without choosing a contact arbitrarily.
- A contact refresh can contain cached coordinates. It is not by itself a new received
  position or a fresh GPS fix. Record provenance and known times honestly.
- The passive receive path checks the signature and position flag in raw received
  advertisement packets, rather than treating a contact inventory as a new
  position. This is independent of the companion's own replay filtering. Sender
  timestamps are checked against the last stored position, but can be incorrect;
  signatures and receipt times do not guarantee a current fix or prevent replay.
- Standard participant devices may not regularly advertise their position. Scheduled
  requests are therefore important, but must not be assumed to work on every device.
- A telemetry request must go through the existing USB session owner and its
  command scheduler. Do not open a second connection or block message processing
  indefinitely.
- Show request submitted, response received, no response, position unavailable, and
  uncertain submission distinctly. Acceptance by the local node is not a response.
  Do not automatically retry an uncertain submission.
- Compatibility depends on participant firmware, location source and permissions.
  Reference firmware requires appropriate base and location telemetry permissions;
  verify the actual device/client settings before providing exact menu instructions.
  A response can contain an old fix or no acquisition time; a request does not
  guarantee that the node wakes its GPS or obtains a new fix.
- Scheduled requests require separately saved participant permission and operator
  confirmation of compatible telemetry. Attempts are limited to one per minute
  gateway-wide and one per five minutes per participant, persistently across
  restarts. A valid response with telemetry but no coordinates disables further
  requests for that contact and displays a status until the operator re-enables it;
  uncertain or interrupted requests also pause the schedule.
  Timeouts and malformed responses are reported separately.
- Advertised coordinates may be publicly observable. A private MeshCore messaging
  channel does not make advertisements private.

## 4. Position data and storage

The normalized record should include:

- contact ID, transport and exact endpoint identity;
- latitude and longitude in decimal degrees;
- gateway receipt time and, separately, acquisition time when reliably known;
- origin and provenance, such as live report, advertisement, cached contact, or
  telemetry response;
- optional altitude, speed, heading, accuracy/precision and fix quality when present;
- transport-specific metadata needed for identity, deduplication and diagnosis.

Do not treat absent fields as zero. Validate coordinate ranges and interpret
protocol-specific missing/sentinel values in the adapter; legitimate zero latitude or
longitude is not generally invalid. Preserve timestamp uncertainty rather than
inventing a fix time.

Distinguish at least these freshness/provenance cases in the model and display:

1. **Known acquisition time:** show fix age and receipt time independently;
   validate the acquisition time rather than assuming it is correct.
2. **Live RF report, acquisition time unknown:** show when it was received and
   **fix age unknown**. Many APRS reports fall into this category. A recent receipt
   is not evidence that the underlying fix was freshly acquired.
3. **Cached position, reception and/or acquisition history uncertain:** label it
   cached and show only known times. Reading a cache or refreshing contacts must not
   assign a new RF reception time or acquisition time. It cannot trigger actions
   as a new observation.

Initially retain a last-known observation per contact/endpoint, with its source and
times. A bounded history is a possible later option, not a prerequisite for rules.
Existing directory/profile coordinates and the phone's own position must not be
overwritten by received participant positions. With multiple observations, display
the latest received and its provenance; do not imply that it is the newest actual
fix when acquisition time is unknown.

Use the existing Room database and a tested non-destructive migration. Store rule
state and the minimum prior position needed for movement evaluation separately from
messages. Clear position and rule state when required by the chosen deletion and
revocation policy. Handle duplicates, old/out-of-order reports and reconnects without
creating duplicate events; repeated identical coordinates in a genuinely later
report are not automatically the same packet.

## 5. Operator configuration and use

The labels below are proposed, not final UI names.

Keep the normal workflow simple: approve the participant, select a position mode,
choose an action and, if needed, an area. Offer sensible, documented defaults;
place detailed freshness, precision, hysteresis, cooldown, request-rate and
backoff controls in **Advanced**. Exact default values require validation before
implementation. Defaults must not turn on collection, transmit requests, run rules,
or send messages without the relevant explicit consent.

### Step 1: Configure the participant

1. Add or approve the contact and confirm the exact radio endpoint.
2. Obtain the participant's agreement to the intended collection, retention and
   actions. Registration alone does not grant location permission.
3. In the contact's proposed **Position** section, select:
   - **Off**: do not retain new participant positions or run position rules.
   - **Passive**: accept authorized positions from that contact.
   - **Passive + manual request**: additionally allow an operator-initiated
     MeshCore or Meshtastic request when the active endpoint supports it.
4. The participant enables position sharing on their own device as appropriate:
   APRS beaconing, Meshtastic group-channel position broadcasting, or supported
   MeshCore advertisement/telemetry permissions.
5. View last known position, source, receipt time, fix time or **unknown**, and
   available precision. A missing or stale report is not evidence that the person
   has stopped moving or left an area.

The proposed **Request position** button is available only for an eligible
MeshCore or Meshtastic contact with established request capability and a connected,
transmit-enabled gateway. Explain that it sends RF traffic and may share the
gateway's position if the transport requires it; verify that behavior before
enabling the affected transport. It is a manual request, not a promise of a
current fix. APRS remains passive in this proposal.

### Steps 2 and 3: Configure proximity rules

Use one rule-processing mechanism for proximity and geographic areas. Each named,
independently enabled rule monitors the **basestation's own position** or one
registered contact against a reference:

- fixed geographic coordinates, optionally with a location name;
- the basestation's position; or
- another registered contact's position.

The same dynamic position source cannot be both monitored and reference. Multiple
named rules can monitor the same contact or basestation. Rules are independently
configured and retain independent state; contacts are not implicitly grouped or
matched by name. Both contacts must authorize the intended collection and use
when a rule compares two participants.

Each proximity rule specifies its radius, hysteresis, freshness requirements,
minimum reporting interval and message expiration. It has **separate entering and
leaving action modes and complete EHN messages**, sharing one inside/outside state.
Either action can be disabled independently. The destination can be a different
contact or an eligible group, not necessarily either monitored participant.

Fixed references accept decimal-degree latitude and longitude separately or as a
pasted coordinate pair, with validation and clear error feedback. A future map may
optionally select the reference but is never required. Fixed coordinates do not
expire; both dynamic positions must independently pass their applicable validity,
consent and freshness checks. For example, two named rules can compare `@field1`
against Operations base at 500 m and 2 km, producing distinct boundary events.
Their text must describe reported observations, not claim proof of presence.

Movement and periodic reporting are separate proposed rule types. The complete
message, including `@contact` or `&` destination, is entered in one field. Static
message text does not automatically include coordinates or create a position
report; a coordinate-bearing message requires a separately specified, consented
format.

### Step 4: Choose what happens

Action modes (review remains proposed):

1. **Local notification / event**: show a message to the operator without RF or SMS.
2. **Prepare an EHN message**: create a reviewable message for the operator to send.
3. **Automatically send an EHN message**: explicitly enable each transition and use
   an eligible contact or group through existing routing and safety controls. It is
   off by default and does not add a per-send confirmation.

Automatic messages must use the existing message, destination and gateway safety
policies, not a new bypass. Do not silently substitute another transport or relay a
private position to SMS/radio. Show the configured destination, route, last action,
submission/delivery status and errors. A local submission is not proof of receipt.
Do not include coordinates by default; include them only through an explicit
message-template choice and with the participant's agreement.

## 6. Position-action semantics and safeguards

Rules operate on valid, authorized observations, not on assumed continuous tracking.
Each rule maintains its own persistent state.

- **Movement:** establish a baseline on the first eligible observation without
  sending a movement message. Persist this reference per rule/contact and compare
  later eligible positions against it, not merely against the preceding report.
  Normally advance the reference to the position associated with a recorded
  movement event; do not advance it for every report or for an event suppressed
  by cooldown. Thus many small steps can cumulatively cross the threshold. GPS drift
  or reduced precision must not routinely generate movement messages.
- **Proximity and geographic areas:** use the same distance and transition
  processor, regardless of whether the reference is fixed or dynamic. The first
  eligible pair establishes inside/outside state without an event. Thereafter,
  evaluate when either dynamic source changes, subject to the configured
  evaluation interval; a fixed reference needs no updates. Report the observed
  crossing between reports, not an exact crossing time. Multiple radii are
  separate named rules, each with its own state.
- **Boundary stability:** use a configurable or otherwise documented hysteresis
  margin and, where appropriate, dwell/confirmation. An uncertainty range overlapping
  a boundary is indeterminate, not a definite transition. Do not infer dwell from a
  single stale observation. The proposed initial margin is 10% of radius, bounded
  to 10–100 m: enter at or below the radius and leave at or above radius plus the
  margin. Treat the absence of actual accuracy separately from coordinate resolution.
- **Freshness:** stale, future-dated, implausible, cached-as-new, duplicate and
  out-of-order data must not trigger actions. By default, a position with unknown
  acquisition time can be displayed but cannot trigger an action. If an operator
  explicitly allows a recent live report with unknown fix time for a particular
  rule/source, clearly warn that the fix may still be old; use receipt age only as
  a limit, never as proof of freshness or acquisition order. Where acquisition
  order cannot be established, report transitions as observations, not proof of
  when the participant moved.
- **Rearming:** apply cooldown and rate limits per rule/contact, persist enough
  state to prevent duplicates after restart, and do not replay old transitions or
  send a burst after reconnect. Preserve a still-valid movement reference through
  an ordinary restart or reconnect. After a stale gap, permission change, rule edit,
  or uncertain state, re-establish a baseline rather than inventing a crossing.
- **Delivery:** record an action once before dispatch through the existing send
  pipeline. Treat interrupted or uncertain submission explicitly; do not blindly
  resend an SMS or RF message that may already have been transmitted. Surface
  failures and suppressed actions to the operator. Validate the message and
  destination on save and revalidate eligibility, permissions and transmit controls
  before submission. A position-action expiry is based on the event or fix, not a
  later retry; never submit an expired action. A newer unsent current-position
  report may supersede an older one for the same rule and destination, but
  distinct entry and exit events must not be indiscriminately superseded.
- **Safety:** rules and automatic sending are disabled by default. Stop processing
  new actions when a contact, position permission, rule, or required gateway
  permission is disabled. Document what happens to already queued actions and
  require a safe cancellation/revalidation policy before implementation.

APRS reports can be spoofed; approved identity matching is not authentication.
MeshCore advertisements and reported coordinates likewise do not prove physical
presence. Channel membership and telemetry permission are not proof that GPS data
is accurate. Messages should reflect these limitations.

## 7. Privacy, reliability and operational limits

- Provide local deletion of a participant's positions and action state and a clear
  retention policy. Decide whether disabling collection also deletes existing data;
  do not imply that disabling can retract already transmitted data.
- Review current diagnostic packet logs, Android backups, exports and notifications
  for location exposure. Disabling position storage alone may not remove coordinates
  already present elsewhere. Minimize new raw-position logging and explain deletion
  limits.
- Restrict visibility and destinations for position-derived messages. Sharing a
  location by public APRS or MeshCore advert can expose it beyond EHN. Messaging
  registration or possession of a channel key is not blanket consent to tracking.
- Messages depend on the app and operating system running, the active gateway and
  destination being available, and radio/cellular coverage. Android background
  restrictions, radio duty cycle, power, signal loss and sparse participant
  broadcasts can delay or prevent events.
- Rules cannot detect movement or a boundary crossing that occurs entirely between
  reports. Precision, missing timestamps, incorrect node clocks, stale fixes and
  changes between active gateways limit confidence.

## 8. Staged development sequence

This sequence is a planning target, not authorization to change existing rules or
enable automatic transmissions. Earlier increments have already progressed as
described in the status and operating guide.

1. **Common foundation:** define normalized observations, provenance, capability
   and permission contracts; implement identity checks, the position store and
   non-destructive Room migration, retention/deletion and shared core tests. Do
   not introduce position requests or automatic messages.
2. **Passive collection and display:** implement and validate APRS, Meshtastic
   and MeshCore reception separately, with last-known position display. Preserve
   the Meshtastic group-channel restriction and distinguish cached observations
   from live reports. No position polling.
3. **Rules and local actions:** validate the implemented fixed-coordinate and
   phone-to-participant proximity rules and preservation of existing movement
   settings before considering participant-to-participant references. Retain shared transition semantics,
   freshness/precision safeguards, local events and restart-safe state.
4. **Message actions:** explicitly enabled automatic sends through existing routing
   and safety controls are implemented and simulated; live qualification remains.
   Operator-reviewed messages remain proposed.
5. **Directed manual requests:** implement and validate supported MeshCore and
   Meshtastic requests through the existing connections, including capabilities,
   rate limits, timeouts, backoff, response correlation and participant/device
   configuration. APRS remains passive. Do not schedule requests in this increment.
6. **Separately approved later work:** scheduled requests for selected consenting
   participants, bounded history, offline maps, richer rules, and a compatible
   Basestation implementation or optional synchronization.

Complete and validate each increment, including regression checks for existing
messaging, gateway ownership and safety behavior, before introducing the next.
Hardware-dependent claims require the corresponding approved hardware tests; report
any unverified behavior rather than treating a passing unit test as RF validation.

These are development increments, not a promise that a released build has the
features. The Basestation is a separate Python application: it can share the
position model and policy concepts, but the Android Kotlin core is not directly
reusable there and neither app should require the other.
Basestation APRS settings already retain fixed-coordinate position rule definitions,
but their execution is explicitly disabled. Review their semantics and preserve
existing saved rules before any migration; do not automatically enable them or
assume they already implement dynamic proximity.

## 9. Cross-platform behavioral contract

The Android and Python implementations may use different databases, APIs and
languages. When the Basestation adopts this capability, it should implement the
same externally meaningful behavior without assuming shared source code or a
network connection between the products:

- **Observations:** preserve contact and endpoint identity, transport, coordinates,
  known acquisition and receipt times, provenance, and optional precision without
  turning missing values into zeros.
- **Freshness:** distinguish known fix time, newly received live report with
  unknown fix time, and uncertain cached position. Never turn a cache read into
  a fresh RF observation or infer fix freshness from receipt time alone.
- **Capabilities and consent:** represent request support as supported, unsupported
  or unknown; enforce participant collection/request permissions and applicable
  gateway transmit and channel restrictions independently.
- **Rules:** evaluate eligible observations using persistent per-rule movement
  references and shared fixed/dynamic proximity transition semantics, including
  first-observation, uncertainty, stale-gap and cooldown safeguards.
- **Message actions:** generate a single recorded action for an eligible event;
  enforce destination, privacy, consent and transport safety controls, and
  distinguish submission, confirmed delivery, failure and uncertain outcomes.

### Shared behavioral test cases

Use controlled clocks and explicit rule settings on both platforms. For the
distance examples, use valid, sufficiently precise synthetic observations, no
hysteresis or dwell, and a 100 m movement threshold unless otherwise stated.

| Input and setup | Required result |
| --- | --- |
| First eligible position, then positions 40 m and 80 m from it | Establish the initial reference; no movement event and no reference reset. |
| A later eligible position 110 m from that same reference | Exactly one movement event; its position becomes the new reference. |
| Restart after that event, then replay the same report | Preserve the valid reference; no second event. |
| Cross the threshold during cooldown | No event and no reference advance; a later eligible observation can trigger after cooldown if the state remains valid. |
| Position with known acquisition time older than the configured maximum | Display with its true age; do not trigger a rule. |
| Newly received live report with unknown fix time | Display receipt time and unknown fix age; no action unless the operator explicitly allows that source/rule, the receipt is within the configured limit, and all other safeguards pass. |
| Read the same cached position again, even when received now from the local cache | Do not assign a new RF reception or fix time and do not trigger an action. |
| First eligible report outside an area, then one inside its near boundary and later one inside the geofence | Establish outside state; emit one near event and then one distinct entry event. |
| A valid basestation position changes while the contact position remains unchanged, crossing the configured proximity boundary | Evaluate the new pair and generate the corresponding transition once. The same applies when only the contact moves. |
| A contact-to-contact rule has a stale or unauthorized reference, or selects the same source twice | Do not generate an event; reject the same-source configuration and surface invalid reference state. |
| A fixed reference is configured from a valid pasted coordinate pair | Use the coordinates without requiring a map or expiring the fixed reference. |
| Entry and exit have different messages, and the monitored position crosses each boundary | Each transition uses its own configured action and message while sharing the rule's proximity state. |
| A dynamic update arrives during the evaluation interval | Preserve the latest eligible update for later evaluation; do not create an event from stale or invalid data or silently lose the final state. |
| Disable the participant's position permission before processing an observation | Do not retain it as an authorized participant position or generate an action. |
| Unsupported or unknown request capability, or an uncertain submission | Do not transmit for unsupported/unknown capability; report uncertainty and do not automatically retry an uncertain submission. |

These are behavioral examples, not claims that a feature or a particular device is
already implemented or tested. Tests should additionally exercise real-world
precision, boundary hysteresis, stale gaps, timeouts and transport-specific data.

## 10. Validation and open decisions

Before release, cover at least:

- per-transport decoding, valid zero coordinates, malformed/unsupported packets,
  timestamp uncertainty, identity ambiguity and permission rejection;
- Meshtastic group versus public channel, APRS supported formats, and MeshCore
  cached contact refresh versus genuinely received reports;
- database migration, retention/deletion, duplicate and out-of-order packets;
- first observation, cumulative gradual movement against a persistent reference,
  movement noise, boundary uncertainty, near/enter/leave, cooldown, stale gaps,
  restart and reconnect without duplicate actions;
- both mesh transports' capability detection, request rate limiting, timeouts,
  backoff, response matching and uncertain submissions, without scheduled polling;
- local-only, review and automatic message modes, recipient routing, opt-out,
  disconnected gateways, failures and uncertain submissions;
- representative hardware/firmware, participant permissions, background behavior,
  phone GPS and real RF reception. Live RF, SMS or location tests require explicit
  operator approval because reconnects and nodes can transmit autonomously.

Decisions to confirm before implementation include default retention and freshness,
the exact precision and hysteresis policy, action destinations and approval UX,
handling already queued actions on revocation, and which APRS formats/devices to
support initially. In particular, reconcile the proposed 30-second evaluation
interval, 60-second minimum reporting interval and five-minute participant
freshness with today's on-report evaluation, five-minute local movement cooldown
and one-hour eligibility limit. Specify how shared rate limits affect separate
entry and exit actions, how to rebaseline after a loss of validity, and how
Android background scheduling affects evaluation; timers do not guarantee new
GPS fixes or participant radio reports. Exact device-side request controls, channel behavior and
interoperability must be verified rather than assumed.
