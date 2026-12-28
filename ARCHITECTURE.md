# Android Gateway Architecture

## Alpha qualification

This source accompanies a debug-signed three-gateway alpha build. See
[README.md](README.md) and the checklist in [USER_GUIDE.md](USER_GUIDE.md) for
outstanding RF, gateway-switching, cross-vendor, multi-recipient, and lifecycle
tests. Historical design proposals below do not imply implementation of deferred
features.

## Product boundary

EHN Android Gateway is a native Android application for one phone and one local operator.
The phone combines:

- Android SMS;
- a local contact and group directory;
- APRS messaging through a connected TNC/radio;
- Meshtastic messaging through a supported USB node;
- experimental MeshCore USB companion verification, receive logging and manual sends;
- a persistent local inbox and outbound work queue; and
- a phone-oriented user interface.

The app is complete without cellular internet and without any EHN Basestation. APRS
continues to operate when cellular service is unavailable, subject to radio/TNC
availability. SMS-only delivery still requires cellular service.

## Current constraints

- Kotlin is the primary implementation language.
- APRS and Meshtastic are messaging-capable radio gateways. MeshCore supports manual
  Status sends, approved direct messages and selected-channel group messages in
  Inbox, and direct/group SMS relay.
- Exactly one radio gateway connection is active.
- Data lives in one local Android database.
- All identity matching is against locally stored contacts.
- The app does not contain a network client for the Basestation or Python APRS Gateway.
- A desktop or web UI is not part of the product.
- APRS positions and phone-to-node Meshtastic position controls are implemented.
  Incoming APRS, Meshtastic EHN group-channel and MeshCore participant positions
  are stored with explicit contact consent. Local movement, fixed-location and
  phone-to-contact proximity events and opt-in automatic proximity messages are
  implemented; contact-to-contact proximity and maps remain future work.
- Meshtastic USB selection is operator-driven and cross-vendor support is unqualified.
  Automatic repairs and phone-position submission are limited to firmware
  `2.7.26.54e0d8d`. Completed intended position settings are portable; unfinished
  changes and legacy channel backups remain node-bound.
- MeshCore has its own saved USB interface selection and requires a unique VID/PID
  match. An optional node-bound radio profile is compared before verification;
  mismatches are written serially, journaled and read back before EHN sends resume.
  An uncertain repair blocks retries until the operator reviews it. Radio writes
  preserve client repeat, manual contact settings and channels. Firmware versions
  are recorded per node. These configuration controls have not been tested on hardware.
  After verification it automatically fetches queued messages one at a time,
  saving each locally before requesting another. The node removes a message before
  transfer, so a disconnect or crash can still lose it. Received traffic goes to the
  MeshCore log. Direct text waits for a complete inventory of the same receiving node;
  only a unique prefix and unique approved, verified, enabled directory contact are
  promoted to Inbox. This match is not independent identity verification. Channel
  traffic on the configured group channel is also promoted to Inbox; other channel
  traffic and unknown or unapproved direct senders remain log-only.
  Pending checks follow the log retention period. Unsupported message payloads are
  preserved as hex in the log.
  The companion's read-only contact inventory is refreshed after the message queue
  drains and on contact changes; a count mismatch is shown as a partial inventory.
  Entries are not proof of reachability or EHN approval. An exact direct `register` is saved in the log while
  awaiting a complete inventory for the same local node. A unique six-byte prefix
  match creates a disabled, unverified pending directory contact; unknown or ambiguous
  matches remain waiting. Existing contacts are unchanged and approval is manual.
  The pending creation and log update share a database transaction, and no
  application registration reply is sent. Manual direct sends require an approved, verified, enabled
  MeshCore directory contact, a unique directory key, and a complete companion
  inventory with a unique six-byte key prefix. Inbox direct sends add the configured
  EHN sender handle, require confirmation and use the same submission checks. They
  are recorded in Inbox before transmission; local acceptance does not confirm delivery.
  Fresh SMS/RCS direct requests from approved senders can be relayed automatically
  to approved MeshCore contacts, with source and destination rechecked at submission.
  They share Meshtastic's durable duplicate suppression and no-retry policy.
  Selecting a MeshCore channel under Default group sets its shared group alias and
  enables Inbox group sends and SMS relay in both directions after verifying the
  selected node, slot, name and key against app-private expected settings. An existing
  selected key is imported once only for a node matching the saved radio profile;
  operators can load or enter a replacement Base64 key. Missing or mismatched keys
  block selected-group sends and relay, not direct or other-channel traffic. The
  MeshCore channel is never rewritten by this check. Channel messages have no authenticated sender; the operator
  trusts the private shared channel key. Built-in Public keys, zero keys, hashtag
  names, and names invalid as EHN aliases are ineligible; this does not prove that
  another key is private. Queued messages use the slot selected when
  they are drained, so the operator must not change its meaning while messages are
  queued. Incoming group messages wait durably for channel inventory and reserve a
  hash of node, slot, timestamp and text before SMS fan-out. Missing timestamps
  block fan-out; interrupted attempts are uncertain and are not retried.
  Direct MeshCore messages addressed to approved
  SMS contacts are reserved before SMS submission using a durable hash of receiving
  node, full sender key, sender timestamp and text. A missing or zero timestamp blocks
  relay. Reservations follow log retention; identical requests with reused sender
  timestamps may be suppressed. Pending or interrupted submissions become uncertain
  on restart and are never automatically resent.
  The directory is checked again at submission. Channel sends require a configured slot, rechecked immediately
  before transmission against an in-memory fingerprint. The selected expected key is
  saved in app-private settings and can be displayed in the editor. Every send or
  zero-hop advert requires confirmation. The
  session serializes commands, records outbound attempts locally, and never retries
  uncertain outcomes automatically. Local acceptance does not confirm RF delivery;
  direct ACKs are not yet tracked. No flood-advert command is exposed.
  Manual message commands do not change configuration. Verification
  responses lack a nonce; node location and the Bluetooth PIN are not retained or
  logged. One operator-sent channel and one direct message appeared in the log;
  manual transmission, broader hardware, gateway switching and reconnect remain untested.

## What can be reused conceptually

The current Python implementations are references for behavior and test vectors:

| Current Python implementation | Android responsibility |
|---|---|
| `ehn_aprs_gateway.protocol` | Port KISS framing, AX.25 UI framing, APRS address normalization, APRS message parsing, message formatting, limits, ACK/reject parsing, and position parsing as pure Kotlin code. |
| `ehn_aprs_gateway.outbound` | Port message numbering, 30-second submission spacing, ACK reconciliation, retry schedule, terminal/uncertain states, auto-ACK generation, and duplicate-ACK suppression. |
| `ehn_basestation.core.message_policy` | Port `@user message` and `&group message` classification and APRS plaintext/ASCII limits where they remain relevant. |
| APRS delivery records and tests | Use the state transitions and edge cases, but not the station claims or distributed-delivery schema. |
| Existing Android SMS gateway | Reuse proven Android SMS permission, receiver, notification, lifecycle, and diagnostics patterns only. Remove its Basestation HTTP polling and token configuration. |

Original Python reference baseline (historical, not the Android testing baseline):

- `ehn-basestation` version `0.1.0a3`;
- Python `>=3.11`;
- SQLite-backed directory and delivery stores;
- a separate Python APRS Gateway owning KISS transport and APRS transmission;
- direct APRS delivery through USB Serial KISS or a Dire Wolf KISS TCP service.

The Android app must port selected behavior, not run Python and not call those services.

## Intentionally not reused

These server-side concerns remain outside the Android data model and routing path:

- authority directory and approval;
- local-to-authority copying and promotion;
- station registration and replication state;
- station registry and health;
- gateway registry and multi-gateway selection;
- station-to-station claims and ownership;
- per-station user presence;
- sinks, the HTTP sink adapter, and sink configuration;
- central retry maintenance across stations;
- Workbench and Authority Console APIs.

## Android modules

1. **`core`**: value types, message classification, APRS validation, and pure state
   transitions.
2. **`data`**: one Room/SQLite database, repositories, migrations, and import/export.
3. **`sms`**: Android SMS receive/send and callbacks.
4. **`aprs`**: connection lifecycle, KISS/AX.25 codec, APRS parser/formatter, ACK
   handling, and outbound scheduling.
5. **`messaging`**: contact resolution, local routing, queue processing, and duplicate
   suppression.
6. **`ui`**: conversations, contacts, gateway status, and settings using Android-native,
   phone-sized screens.

The mobile top-level navigation is:

1. **Inbox**: transport-neutral `@person`, `&group`, and `#sink` messaging.
2. **SMS**: Android SMS permission, service, send/delivery results, routing, and diagnostics.
3. **Gateway**: active gateway lifecycle plus gateway-specific sub-tabs and settings.
4. **Contacts**: the local directory.
5. **Settings**: local EHN app configuration unrelated to one transport.

APRS/KV4P configuration belongs under Gateway > APRS. A later adapter can add its own
gateway sub-tab without moving radio controls into global Settings.

## Group model

The base implementation supports multiple group records. This device initially uses one
implicit default group and bare `& body`; membership is configured with a checkbox on
each contact rather than a separate group screen. The database and parser retain named
`&group body` targets for a future enhancement. A default-group member must be enabled,
marked as a group member, and have `GROUP` or `BOTH` messaging mode. Inbox marks group
messages with `&`; each recipient is routed and tracked independently.

## Inbox versus transport diagnostics

The Inbox is reserved for user-meaningful conversation events. It includes sent and
received message bodies and the visible delivery outcome. Raw KISS/AX.25 packets,
ACK/reject controls, retries, USB state, radio errors, and carrier/service callback logs
belong to Gateway or SMS diagnostic views rather than the conversation list.

SMS follows the same internal navigation as Gateway:

- **Status**: permission, subscription/service state, send/delivery result, test tools.
- **Log**: received/sent transport events, unknown senders, callback errors, and raw
  diagnostics.

Transport logs are local, bounded, and independently configurable for APRS and SMS.
Operators may manually export the currently selected transport log and optionally
enable a daily local snapshot. Snapshot files are written to an app-owned or
user-selected folder, use date-stamped names, redact or exclude secrets, and never
upload automatically. Retention and export format must be explicit before automation
is enabled.

## EHN address grammar

- `@contact body` addresses one local contact.
- `& body` addresses the station/default group.
- `&group body` addresses a named local group.
- `#sink body` addresses a configured sink/device target.

Bare `&` is valid because it means the default group, not because identifier lookup is
optional. If no default group is configured, the route fails explicitly; it is never
guessed. Bare `@` and `#` are invalid. Identifiers allow letters, digits, `-`, `_`,
and `.`.

## Messaging vocabulary

The user-facing messaging model is transport-neutral:

- recipients are addressed as local contacts, for example `@steve`;
- conversations and messages store person-level intent separately from the selected
  transport endpoint;
- the active gateway resolves a contact to an endpoint;
- the Inbox and Contacts screens do not require users to think in APRS terms.

APRS remains the only initial adapter. Direct callsign entry is retained as an advanced
path for protocol-qualified operators, but the normal flow is `@contact`. Later gateway
adapters must implement the same local destination contract rather than create a
different messaging UI.

The APRS protocol parser and EHN policy parser should have no Android framework
dependencies so they can be covered by fast unit tests.

## Transport and gateway boundaries

### Meshtastic USB and controlled direct-send milestones

`MeshtasticSession` consumes the generic byte stream. It implements Meshtastic serial
framing (`94 c3`, big-endian length, maximum 512 protobuf bytes), stream wakeup, a fresh
configuration nonce, bounded node/channel inventory, timeout, reboot recovery, and local
API heartbeats. USB profiles supply DTR/RTS settings; USB drivers do not interpret them as
Meshtastic commands. The operator selects an attached supported serial interface and the
app remembers its VID/PID; reconnect requires exactly one match. These IDs do not identify
firmware or a particular node. Only the selected protocol is probed, using a wake sequence
and configuration request; received packets are dropped until a fresh nonce-matched
completion, identity, firmware and channel data verify the Meshtastic protocol.
This is not cryptographic authentication, and a timeout cannot identify other firmware.
Other hardware and serial settings remain unqualified.

The `meshtastic-protocol` Java module generates protobuf-lite types from an independently
defined limited wire subset using the v2.7.26 field numbers/types. The session sends local
admin reads and controlled profile repairs as well as validated direct/channel text.
Uninterpreted config/control fields are not logged or persisted. This keeps protobuf generation independent of
the Android Gradle plugin; published upstream Kotlin models require a newer Kotlin
toolchain than this app. Wire contract references:

- https://github.com/meshtastic/protobufs/blob/v2.7.26/meshtastic/mesh.proto
- https://github.com/meshtastic/protobufs/blob/v2.7.26/meshtastic/channel.proto
- https://meshtastic.org/docs/development/device/client-api/

`MeshtasticService` composes that session with `UsbSerialByteStreamTransport`. Selecting
Meshtastic stops the APRS service. `READY` requires fresh identity, firmware, enabled
channels, matching configuration completion, and correlated admin readbacks matching the
operator-saved owner, LoRa, primary channel, and group channel profile. Missing or
mismatched profiles, failed reads, and settings changes block all app-originated Mesh
text. There is no periodic configuration polling. An observed configuration change
blocks sends until reconnect; unreported changes may not be detected until reconnect.
Node-autonomous traffic is outside this gate. On a mismatch, the session preserves
uncontrolled snapshot fields, journals the node identity, and sends an acknowledged
local-admin edit transaction. Text stays blocked until fresh matching reads are observed.
An interrupted or rejected repair requires fresh verification of the same node; a
remaining mismatch stays blocked for review. The reboot counter is not required:
the node may restart after a save, and its configuration is verified again on reconnect.
Readback before a restart does not prove the settings persisted through that restart.
Name-only repair and automatic reconnection were tested on the Heltec V4; live
frequency and channel repair remain unqualified.
Automatic repair is limited to the inspected firmware revision `2.7.26.54e0d8d`;
other revisions remain blocked on mismatches.
The profile and group key are stored as ordinary app-private preferences; the key is not
included in transport logs. A node snapshot is never adopted without an explicit save.

The Meshtastic gateway has three main tabs: `Status`, `Config`, and `Logs`. Status places
the Send section below Reconnect; Config contains the intended profile and verification
status. Logs contains secondary
`Nodes`, `Channels`, and `Log` tabs with the existing inventories and export.
`Gateway > Status > Send` remains the radio qualification path; Inbox now also supports
confirmed manual Mesh direct/local-group sends. Direct contact mode uses a recipient
dropdown, hides channel choices, and automatically resolves the node's unique primary
channel. If that channel is absent or ambiguous, sending is blocked visibly rather than
falling back to another channel. The confirmation still shows the underlying channel.
Channel broadcast mode uses only an explicitly selected channel.
Both require preview and RF confirmation, and switching modes clears selections.
For direct sends, the service re-reads the contact, rejects changed endpoints and
unapproved/disabled/unverified/group-only contacts. Both modes check the active gateway and
serialize sends independently of screen lifetime. `MeshtasticTextSender` durably records
`SUBMITTING` before any USB write. The session revalidates readiness, non-self/unicast
destination, enabled channel, 233-byte UTF-8 limit, and in-flight state at submission
time. Manual sends have no app-imposed cooldown after USB completion. The separate
channel-text API fixes the destination to broadcast and
submits one packet, independent of directory size. Direct validation still rejects
broadcast destinations. Channel sends use conversation
scope `CHANNEL` and retain the channel index for Inbox labels, without EHN group fan-out.

Physical write completion records `USB_WRITTEN`, never delivered. Immediate queue rejection
records `FAILED`; write failure, stale connection completion, or a ten-second completion
timeout records `UNCERTAIN`. Delivery attempts and the separate outbound Mesh Log are
retained. No automatic app retry, replay, or RF delivery ACK tracking is enabled. Interrupted
`SUBMITTING` records use the existing startup recovery to `UNCERTAIN`.

Before starting either radio foreground service, the activity uses generic
`UsbSerialPermissionGate` with the selected profile's device selector. Android requires
USB authorization before `connectedDevice` foreground promotion. Missing/ambiguous
devices and denied access are reported without launching a service; permission grants
and USB attach intents retry startup against the currently saved gateway.

Mesh diagnostics use the existing Room transport-log storage under `MESHTASTIC`, with
`isEhnTraffic=false`, a bounded display window and the existing retention/export mechanism.
Only text-port message bodies and allowlisted metadata are retained; channel keys, raw
configuration, opaque controls, and non-text payloads are excluded. Node/channel inventories
are session-local and can contain cached radio observations; they do not prove reachability.
Log persistence failures are operator-visible. A separate inbound EHN message is
recorded transactionally for valid local direct or configured-group text from an
approved, enabled, verified Mesh contact. Sender/packet-ID duplicate checks suppress
repeated Inbox entries. The diagnostics are still retained. Eligible direct and
default-group messages can be relayed to SMS after the transaction commits; received
group packets are not retransmitted onto Mesh. The node is not configured by relay.

### Meshtastic Inbox message-handling policy

Match the verified Pi Basestation policy: decoded text broadcasts on the configured
EHN group channel (Pi currently uses index 1) may be implicit local-group messages
without a prefix. Explicit `& body` is also supported for the local group. Explicit
`@handle` and `#sink` targets take precedence over implicit channel grouping;
malformed explicit targets do not silently become group messages. Other-channel
broadcasts and non-text packets are not implicitly EHN group messages.

Android stores `meshtasticGroupChannelIndex` in station preferences, defaulting to 1
and validating 0-7. The existing direct-only pending-registration workflow is unchanged.
Inbox manual `@handle` Mesh sends use the unique primary channel and re-read the approved
contact at submission. Inbox `& body` or the configured default-group alias submits
one channel broadcast and individual SMS sends to eligible default-group SMS contacts,
not one direct packet per mesh contact. Other named Mesh groups are explicitly rejected
until channel mapping exists. Both paths use the existing manual confirmation and
durable sender/service.

Fresh, approved SMS/RCS group traffic is reserved durably before one Mesh broadcast
and independent SMS fan-out, excluding the source. Approved Mesh group traffic is
promoted and duplicate-checked transactionally before SMS fan-out, requiring a nonzero
packet ID. Sender attribution comes from the approved contact. Each SMS submission
has its own persisted outcome; partial and uncertain results are not automatically replayed.
Direct relay is also supported in both directions. APRS routing remains separate.

Manual Inbox SMS/APRS/Mesh sends add `@effective_gateway_name: body`.
`gatewayEhnHandle` resolves to the APRS station callsign/SSID when APRS is selected,
or the selected mesh gateway's independently persisted EHN handle. Settings exposes
only the selected gateway's identity field; APRS has no separate EHN handle.
The old shared preference is retained only for its saved mesh gateway and converted
to scoped preferences before the next Settings save changes the active gateway.
Saving one handle preserves the other mesh handle. Missing/invalid identity blocks manual Inbox sending;
there is no inferred identity or truncation of manual text. Mesh size validation
includes the prefix. Automatic relay keeps the original approved source contact's
EHN handle, not the gateway's. Raw gateway radio-test controls remain unchanged.
Incoming Mesh `@handle: body` labels are text rather than routing targets; the
approved source node still supplies identity and the channel/direct metadata
supplies scope. Labels never authenticate unknown senders.

Settings exposes the APRS callsign only for APRS, preserving its value and APRS
validation. Mesh EHN handles are not Meshtastic node names.
Meshtastic short/long names are controlled through the saved node profile.

### Shared physical links

Physical links and gateway protocols are separate layers. The shared `ByteStreamTransport`
contract delivers ordered, arbitrary-size byte chunks, reports link state, and queues
ordered writes with an asynchronous completion result. It does not interpret KISS, APRS,
or radio-control messages.

`UsbSerialByteStreamTransport` owns Android USB permission, serial-port open/close,
serial parameters, byte reads/writes, and attach/detach status. It receives a device
selector and serial settings from its caller; VID/PID matching and device-specific
configuration belong to a gateway profile such as `Kv4pUsbProfile`, not the generic USB
driver. Ambiguous matching devices fail visibly rather than choosing an arbitrary node.

Future Bluetooth LE KISS and Bluetooth Classic serial transports can implement the same
byte-stream contract. The BLE transport owns scanning/connection, GATT service and
notification setup, MTU-aware chunking, ordered writes, permissions, and link
status/reconnect; a Classic transport owns pairing/socket lifecycle and stream I/O. Neither
contains APRS or KV4P radio-configuration logic. Other gateways can use the same physical
link contracts with their own protocol adapters.

`Kv4pAprsSession` is the current protocol/gateway layer. It consumes a
`ByteStreamTransport` and handles KISS/APRS frames. In KV4P mode it also handles vendor
commands and applies the KV4P radio-state safety gate: each new connection starts fresh
validation, and persisted display state cannot make TX ready.

Development source also offers an experimental generic USB serial KISS mode. The
operator selects a specific current USB attachment and serial settings; detachment or
process restart requires a new selection. Generic mode neither sends KV4P configuration
commands nor verifies radio settings. Its separately remembered TX switch starts off;
enabling it allows the existing APRS send, ACK, relay and beacon paths. This mode has
not yet been qualified with a non-KV4P TNC. Bluetooth and TCP transports are follow-up
work.

Gateway protocol processing shall also remain independent of physical connection method.
Where practical, gateways may support direct USB serial, Bluetooth LE, Bluetooth Classic,
or TCP. Connection settings such as serial parameters or Bluetooth device selection belong
to the transport profile; KISS/APRS parsing, routing, ACK, retry, position, and delivery
policy belong above the physical transport.

## KV4P Radio sub-tab

When a supported KV4P gateway is connected, Gateway exposes an additional **Radio** tab.
Firmware-specific controls remain pending/unsupported until a valid vendor HELLO and
complete DeviceState are captured. The current app detects the KV4P profile through USB;
a future BLE profile must use the same KV4P protocol adapter and safety checks.

The Radio tab separates read-only hardware state from operator configuration:

### Status

- device identity/short name and stable chip ID;
- KV4P protocol and firmware version;
- RF module type and reported usable frequency range;
- applied TX and RX frequency;
- bandwidth, squelch, TX/RX CTCSS;
- radio mode/module status;
- TX active/PTT state;
- squelched state;
- latest RSSI;
- last desired-state sequence and acknowledged applied sequence;
- last protocol error and state freshness.

### Configuration

- transmit and receive frequency;
- bandwidth;
- TX/RX CTCSS;
- squelch;
- operator-selected high-power/filter controls when advertised by firmware;
- persisted **KV4P TX allowed** safety control;
- apply/read-back action.

Configuration requirements:

1. Validate a KV4P protocol HELLO and advertised feature set first.
2. Validate all frequencies against the firmware-reported RF module range.
3. Keep the app's **APRS Transmit Enabled** and the firmware's persisted **KV4P TX
   allowed** as distinct controls; both must be enabled before APRS transmission.
4. Send complete desired-state snapshots with increasing sequence numbers.
5. Show `SUBMITTED`, `APPLYING`, `APPLIED`, or `FAILED` from matching DeviceState
   `appliedSequence`, not from serial write success alone.
6. Preserve unsupported/unknown firmware as read-only and direct operators to the
   official KV4P app.
7. Do not infer frequency from APRS-IS, GPS, or a user-entered label.

The firmware does not define a mutation-free “query radio state” command. Startup TX
safety therefore uses the recurring DeviceState report:

1. Start in `WAITING_FOR_STATE` with runtime APRS TX blocked.
2. Accept only DeviceState received after the serial connection opened; persisted display
   data is not treated as fresh validation.
3. If the fresh state matches the stored station radio configuration, transition to
   `READY`.
4. After a bounded wait, or on the first mismatch, write one complete stored desired-state
   snapshot and transition to `VERIFYING`.
5. Require the returned `appliedSequence` to match the submitted sequence and then
   validate every configured field again.
6. Transition to `BLOCKED` on write failure, timeout, disconnect, radio error, or a
   mismatch in the sequence-matched response.

The operator-controlled **APRS Transmit Enabled** preference and Radio `READY` state are
independent gates; both are required for any APRS write. Transport connection state is
not radio readiness. On every new link, the gateway session captures fresh HELLO and
DeviceState and repeats validation before enabling TX.

During the first hardware qualification, a powered USB-C charging/data splitter caused
the KV4P to reset or detach during transmission. Direct USB-C OTG worked: the 49-byte
KISS frame reached the TNC and the receiving test station validated RF output. Keep direct
connection as the required qualification setup until a specific powered hub is proven
under simultaneous charge and transmit load.

APRS-IS and Dire Wolf are not required for the first phone build. They may be used as
desktop test references, but the phone must not require a PC or server to route RF
messages.

The connection owner must provide:

- connection state and reconnect reason;
- received KISS bytes and parsed events;
- write acceptance/error;
- device detach/restart recovery;
- an explicit transmission safety gate; and
- one active owner of the radio interface.

Submission to the TNC, transmission by the radio, APRS ACK, and recipient reading are
four distinct outcomes.

## Local database

The initial schema should stay small. Likely entities are:

### Contact

- local ID;
- display name;
- normalized SMS number, optional;
- normalized APRS callsign/SSID, optional;
- messaging mode: direct, group, or both;
- messaging scope determines default-group eligibility;
- one local enabled/disabled flag and verification state;
- creation and update timestamps.

### Participant position and local rules

Room schema 28 keeps one last-known participant position per contact, with endpoint,
transport, receipt time, optional acquisition time and provenance. Position
collection requires an eligible unique contact and explicit consent. Disabling
collection or changing the endpoint clears the position and its movement rule.
There is no participant-position history in that store. The separate APRS traffic
log retains decoded position frames under the configured log retention policy.

An optional per-contact movement rule persists its configuration, baseline,
last eligible observation and latest local event. Updates are evaluated within
the position-save transaction. Rules start with a new baseline, use a 25–5,000 m
threshold (100 m default), and impose a five-minute local-event cooldown. The
rule rejects future, stale, duplicate and out-of-order observations; a 24-hour
eligible-observation gap, configuration change or detected duplicate contact
causes re-baselining. Unknown fix time and actual accuracy each require explicit
opt-in. Reported Meshtastic coordinate precision is not a GPS accuracy estimate.
Events appear in Contacts and do not generate Android notifications. New alerts
include an EHN message and use the shared expiring delivery queue; migrated
message-free rules remain local-only. The rules have simulated tests, not live
movement-message qualification.

Fixed-coordinate proximity rules are separately persisted and can monitor the phone
or an eligible participant. Independent rules have their own baseline, hysteresis,
freshness, entry/exit text and latest local event. Participant updates are evaluated
with their position save; phone updates use existing acquisition paths. Entry and exit
automatic sends are independently enabled and default off, including for migrated
rules. Saving a rule clears its last event and establishes a new baseline from
fresh, eligible cached positions when available, without generating an action;
otherwise it waits for suitable observations.
Contact rules can instead use the phone as a moving reference. Each side must be
fresh and is evaluated when either changes; the phone reference is held only in
process memory and cleared when location permission is unavailable. Restart or
loss of valid source data requires a new baseline. Phone updates recheck contact
eligibility and unique endpoint identity before comparing a stored observation.

Enabled transitions create persistent ten-minute actions and per-recipient plans
using existing EHN addressing, permissions and transport controls. A process-local
runner serializes processing; WorkManager retries in the background on a best-effort
basis. Interrupted or uncertain submissions are not blindly retried, and local
submission does not establish delivery. APRS links its Inbox record before the TNC
write. The shared minimum message interval suppresses automatic sends, not local
events; suppressed messages are not queued later. It is not an evaluation interval.
The behavior has simulated coverage but has not been qualified with live RF or SMS.

MeshCore scheduled requests are opt-in per contact, with an immediate first
eligible request and a selectable interval. Existing manual-request permission
does not enable the schedule. Attempts and cooldowns persist separately. The USB
session owns command serialization and correlation; request permission and
eligibility are rechecked before a response changes contact state. A valid
no-position telemetry response or an uncertain/interrupted attempt disables
further requests for that contact until re-enabled. Requests run only while the
MeshCore service is active; missed intervals are not replayed.

### Conversation

- local ID;
- contact or group ID;
- display title;
- latest activity timestamp.

### Message

- stable ID;
- conversation ID;
- source transport and endpoint;
- destination transport and endpoint;
- direction and body;
- received/sent timestamps;
- local protocol message ID when applicable;
- visible state: queued, submitted, failed, uncertain, acknowledged.

### Delivery attempt

- message ID;
- transport;
- attempt number;
- attempted timestamp;
- result;
- transport/provider reference;
- error detail.

### Gateway state

- selected gateway type (`APRS` only initially);
- connection settings;
- station callsign;
- transmit-enabled/safety state;
- persisted retry/counter state where restart cannot safely reset it.

### Protocol receipt/observation cache

- bounded deduplication key;
- source callsign/address;
- protocol message ID;
- receipt timestamp.

There is no user/identity replication, station ownership, authority promotion, or
delivery-claim table.

## Initial routing rules

1. An inbound APRS message is durable only after it is parsed and written locally.
2. Contact matching is exact after APRS address normalization. Unknown or ambiguous
   senders are shown as unverified and do not gain authority automatically.
3. `@name` addresses one local contact. `&group` addresses configured group members.
4. Each outbound recipient gets an independent delivery record and result.
5. APRS formatting and 67-character/ASCII constraints are enforced before queueing.
6. APRS sends wait at least 30 seconds between transmissions and follow the current
   ACK/retry timing unless hardware testing proves a change is necessary.
7. Android SMS send and carrier-delivery callbacks are recorded separately.
8. Recipient-delivery fallback is not implemented in the first milestone.
9. Restart recovery may mark an interrupted send uncertain; it must never claim
   confirmed delivery.
10. Inbound group traffic fans out as separate recipient deliveries. The original sender
    is excluded, while other eligible APRS and SMS recipients receive independently.
    APRS recipients receive directed packets, not a rebroadcast group frame.

Inbound APRS `@handle body` traffic from a uniquely known local sender may relay to
that contact's selected SMS endpoint. Unknown senders remain transport-log-only.
SMS-only operator routes submit directly; radio routes and mixed groups retain explicit
transmission confirmation.

## Position and beaconing

The intended shared position-beaconing design is not APRS-only. The target core
would own:

- phone GPS position acquisition and permission state;
- position timestamp, source, accuracy, and stale/unknown state;
- operator-enabled beacon transmission;
- selectable fixed intervals;
- per-gateway enablement and privacy confirmation;
- latest-position display; bounded position history is later work;
- operator confirmation that the position may be transmitted;
- clear separation between a locally acquired fix, submission to a gateway, RF
  transmission, and remote reception.

In that design, each gateway adapter would format and submit its native position
packet. APRS uses the phone's selected station address and a position comment
configuration. The intended shared Position/Beacon configuration includes GPS,
privacy, interval, stale-fix, and later adaptive-motion policy. Gateway shows runtime
status, the latest fix, scheduled/last submission, and an explicit “beacon now” action.
Gateway > APRS hosts APRS-specific symbol, comment, and qualification details.

Current implementation: Settings shows phone position refresh and status for every
gateway, while APRS beacon enablement, interval, maximum age, and sharing confirmation
appear with APRS selected. The existing APRS preference keys and scheduler are unchanged.
One foreground phone-position service supplies a shared in-memory fix and evaluates
phone proximity rules approximately every 60 seconds when an enabled rule or active
gateway setting needs it. It can run without a connected gateway. Settings, APRS and
the optional mesh phone-sync consumers use the same fix; each consumer retains its
own freshness and transmission rules. Android may stop the service or restrict
background location startup; opening the app resumes eligible monitoring.
Meshtastic Config selects only channel 0 or the current separate EHN group channel,
plus precision, enablement, regular interval, smart enablement and minimum smart
interval. Public regular intervals must be >=3600 seconds (43200 for router roles),
public smart intervals >=300 seconds, and both group intervals >=60 seconds. Zero
is rejected. Selected precision is set only on the selected channel when enabled;
all other channel precisions are zero. Unrelated channel/config fields are preserved.

A durable position record persists completed intended settings across compatible
verified nodes; pending changes and legacy channel backups stay bound to the original
node. Startup, reconnect and profile-save verification first
validate/restore the profile, then read position, role, LoRa and all eight channels,
restore differing controlled position fields only on supported firmware and require fresh exact
readback before READY. The node may reboot; reconnect triggers another verification.
Failed/interrupted transactions remain blocked until verified; observed
updates to owned fields also block until reconnect. No periodic polling is added.
Older records retain their fail-closed backup recovery; only legacy interval-only
mismatches offer explicit acceptance after a fresh full verification. New intended
settings cannot be silently replaced. These controls do not block unrelated
autonomous node traffic.

An initially disabled phone GPS switch enables shared phone-position acquisition and
local-node position submissions; the node manages its own broadcasts. The session
requires supported firmware, READY, non-fixed position, and a valid fresh fix. USB
completion is not node or RF confirmation. Turning the switch off does not clear the
node's position. APRS beacon controls do not operate the Meshtastic node. A Heltec V4
completed a broadcast-off/on verification cycle, and phone GPS USB submission was
observed. Group-channel selection, regular interval 300 seconds, and smart minimum
60 seconds were subsequently verified by fresh post-reboot readback and survived
profile save/reconnect. Public 300 seconds was rejected without a restart. Node
position acceptance, RF delivery, and actual broadcast cadence remain unverified.

Meshtastic participant-position storage and movement rules accept position reports
only from the currently configured EHN group channel.
Participants must broadcast using its matching channel configuration and credentials;
public-channel observations must not enter the EHN position store or trigger these
actions. Position reports belong in a separate structured position store, not Inbox
or automatic SMS relay. Diagnostic packet summaries may remain in Mesh Log.
Passive APRS, Meshtastic and MeshCore positions and MeshCore manual telemetry
responses can update the common last-position store. Movement, fixed-location and
phone-to-contact proximity rules record local events and may optionally queue
automatic messages. Contact-to-contact proximity is not implemented. Meshtastic
autonomous beaconing, live movement and automatic proximity delivery remain unverified.

MeshCore phone-GPS sync is separately opt-in. The MeshCore USB owner serializes
coordinate updates with its other commands. It journals an attempt before writing,
waits for node acceptance, and blocks automatic retries after an uncertain result.
Accepted coordinates and attempt time are retained locally to enforce the
five-minute and 100 m limits across restarts. Timing uses wall-clock time, so
clock changes can delay updates or shorten the real elapsed interval. The feature
sends no adverts; the companion may retain coordinates and include them in later
adverts according to its own settings. Firmware compatibility and interaction with
node GPS remain unverified on hardware.

MeshCore scheduled position reporting is separately opt-in and uses the existing
zero-hop advert command and outbound log. Its interval uses the APRS interval
choices and starts after one full interval whenever the foreground service or
schedule restarts. At each tick it rechecks the active gateway, schedule, verified
session and last-reported advert-location policy. It does not depend on phone GPS,
and cannot establish the age or validity of the node's position. Missed attempts
are not replayed; a later tick is a new scheduled advert, not an immediate retry.

## Contact and gateway identity model

A local contact has separate fields:

- **display/person name**: shown to the operator;
- **EHN identity handle**: the `@handle` used in EHN message syntax;
- exactly one transport endpoint on a newly saved or edited contact: SMS number,
  APRS callsign/SSID, individual Meshtastic node ID, or MeshCore public key;
- optional `RCS observed sender name`, used only to map Google Messages notification
  ingress to an already locally registered contact;
- existing preferred-route and enable fields retained for compatibility, populated
  consistently with the contact's single transport;
- messaging mode:
  - `DIRECT`: eligible for individual direct messages only;
  - `GROUP`: eligible for group scope only;
  - `BOTH`: eligible for direct and group scopes;
- one enabled/disabled flag and local verification state.

Default-group membership derives from messaging mode: `GROUP` and `BOTH` contacts are
included; `DIRECT` contacts are not. There is no separate default-group membership
setting. Disabled contacts remain directory records but cannot send or receive, and
pending registrations start disabled.

The EHN handle, not the person name or radio address, is the user-facing message
identity. It must satisfy the EHN identifier rules, be locally unique
case-insensitively, and remain stable if the contact's real name or gateway endpoint
changes.

In the future, every contact detail screen could expose an **Automated events** action. It would open the
rule set scoped to that contact, for future scheduled/triggered messages and position
notifications. Contact-scoped rules inherit the contact's EHN handle, preferred route,
enabled endpoints, verification, and messaging mode. A rule cannot make a `DIRECT`-only
contact a group recipient or bypass an unavailable/disabled transport.

Settings selects the active gateway. Contacts and Inbox suggestions include SMS plus
only the matching radio transport. The editor offers SMS and the current supported
gateway, with one endpoint field. `ContactTransport` helpers centralize transport
classification, visibility, endpoint replacement, and validation; changing transport
clears the other endpoint fields. Room migration 12 to 13 only adds a nullable
`meshtasticNodeId` column and preserves existing contact records. Direct routing rejects
inactive radio contacts; group resolution skips them. There is no cross-transport
fallback. Meshtastic IDs normalize to `!` plus eight lowercase hex digits, excluding
zero and broadcast. Creating a Mesh contact does not submit RF text or enable relay:
Manual Inbox Mesh sends have a separate resolver so automatic relay cannot acquire a
Mesh route merely by enabling manual sending. Historical
message labels continue to use the full directory, including hidden contacts.

### Meshtastic pending registration

Decoded UTF-8 text packets retain their structured text separately from the formatted
Mesh Log. The session identifies direct packets to its known local node from a valid,
different sender; broadcasts, other destinations, zero/broadcast senders, and local
echoes are not registration candidates. `MeshtasticInboxRepository` recognizes only
the trimmed, case-insensitive `register` command on these directed text events.

The service records each event in a Room transaction, including endpoint lookup and any
pending-contact insertion. Existing contacts are matched by exact normalized node ID
regardless of approval or enabled state and are never overwritten by registration.
New contacts are Meshtastic-only, disabled, unverified, and pending manual review. Logs
explain accepted, already-known, and ignored registration requests. This is local receive
policy only: no app-generated RF reply, acknowledgement, relay, or text send is added.

RCS name matching is evidence for local routing, not authentication. An unmatched or
ambiguous notification stays SMS-log-only and unverified. If a contact has a known
phone number, exact number matching takes precedence over RCS display-name matching.

### Intended shared fixed interval behavior

- Disabled by default.
- GPS permission and a current usable fix are required.
- Reuse only a fix whose age is below a configurable stale threshold.
- Supported operator intervals begin at practical values already used by APRS, such as
  5, 10, 15, 30, 60, 120, and 1440 minutes.
- Manual “beacon now” remains a separately confirmed action.
- Position configuration belongs under Settings > Position; Gateway only exposes current
  state and operator-triggered actions.
- A successful gateway write is recorded as `SUBMITTED_TO_GATEWAY`, not proof of RF
  transmission or remote receipt.
- Location transmission remains blocked while the app, gateway, or explicit beacon
  safety state is disabled.
- If GPS is unavailable, the scheduled beacon is skipped and shown as failed/unknown;
  stale coordinates are never silently retransmitted.

### Adaptive beaconing later

Motion/speed-adaptive beaconing is a later core feature, often called SmartBeaconing:

- Minimum and maximum interval.
- Distance/heading change threshold.
- Speed-triggered shorter intervals.
- Corner/turn threshold.
- Stationary slow interval or complete idle suppression.
- Hysteresis and dwell time to avoid bursts during start/stop traffic.
- Battery and background-location limits.
- Android activity/location permission constraints.

Adaptive logic will produce a `beacon_due` decision. The active gateway adapter remains
responsible only for serialization and transmission. Every adapter receives the same
due event, so future MeshCore, Meshtastic, or another transport can support phone
positions without duplicating GPS or motion policy.

## Automation and event rules

Beyond the local movement and opt-in proximity actions described above, additional
automated position and message actions remain future work. They should be modeled
as user-visible, testable rules rather than hard-coded gateway behavior.

### Rule structure

1. **Trigger**
   - location updated;
   - speed/heading threshold crossed;
   - schedule/time interval;
   - app/device state changed;
   - gateway connected/disconnected;
   - approved external event or future sensor input.
2. **Conditions**
   - gateway connected and selected;
   - permission and operator safety confirmation present;
   - recipient/contact/group eligibility;
   - minimum elapsed time since last action;
   - location age/accuracy;
   - battery and connectivity state.
3. **Action**
   - submit a position beacon;
   - compose/send an EHN message;
   - show a local notification;
   - write an audit/event record without transmitting.
4. **Controls**
   - enabled/disabled per rule;
   - last run and next eligible time;
   - rate/cooldown limits;
   - maximum actions per period;
   - dry-run mode;
   - explicit destination route;
   - runtime approval for sensitive actions when configured.

Rule examples for later implementation:

- Every 10 minutes, submit a position when GPS fix age is under 30 minutes.
- When speed exceeds a configured threshold, use a shorter position interval.
- If the gateway reconnects, send one approved status message to the default group.
- At a scheduled time, send an EHN message to `@steve`.

Automations must reuse the same permission, safety, contact, delivery-state, and
gateway-adapter boundaries as manual actions. They must never bypass per-contact
messaging mode, route enablement, TX confirmation, or transport-specific limits.

The Settings UI should eventually provide:

- rule list with enabled state;
- create/edit wizard;
- trigger selection;
- condition builder;
- action and destination selection;
- dry-run/test action;
- recent rule activity and suppression reason;
- export/import of non-secret rule definitions.

## Alpha acceptance

The first usable alpha must prove:

- direct SMS-to-APRS and APRS-to-SMS paths;
- phone-originated conversations;
- exact contact matching and explicit unknown-sender handling;
- APRS reception and transmission with cellular service and internet unavailable;
- durable receipt and outbound queue recovery across app/process restart;
- safe USB/TNC disconnect and reconnect;
- APRS ACK, reject, no-ACK, retry, and duplicate behavior;
- honest SMS submission/delivery states;
- import/export without silently resolving contact conflicts; and
- real-device battery, background operation, and permission behavior.

## First implementation milestones

1. Pure Kotlin APRS and EHN policy port with Python-derived test vectors.
2. Local Room database and contact/message repositories.
3. Phone-only message UI.
4. Android SMS ingress and egress.
5. APRS USB KISS connection and message transport.
6. Durable queue, ACK/retry, duplicate suppression, and restart recovery.
7. One-radio hardware test and alpha refinement.
