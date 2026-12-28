# EHN Android Gateway Alpha User Guide

This technical guide covers the three-gateway alpha build. For the primary
manual, see the [version 5 guide](docs/EHN_Android_Gateway_Alpha_Documentation_v5/USER_GUIDE.md).
This is not a production operations manual. See [README.md](README.md) for the
build and qualification boundaries.

## What the app does

EHN Android Gateway turns one Android phone into a local EHN messaging station. It can:

- receive and send APRS messages through a connected KISS TNC;
- send and receive SMS, and observe Google Messages RCS notifications;
- route messages between APRS and SMS using local contacts;
- send local default-group messages;
- receive APRS, SMS, RCS, or directed Meshtastic/MeshCore registration requests for operator review;
- receive/transmit APRS positions and collect permitted participant positions from
  APRS, Meshtastic or MeshCore;
- schedule position requests for a compatible, consenting MeshCore contact and
  show optional local movement and proximity events; and
- retain a local conversation Inbox and separate transport logs.

The current build also includes Meshtastic USB discovery, a separate Mesh Log, and
operator-confirmed direct and channel text under **Gateway > Status > Send**.
Inbox also supports eligible Mesh direct/group text and confirmed manual sending.
Direct and default-group SMS/RCS and Meshtastic or MeshCore messages can
automatically relay between eligible approved contacts when configured.

The phone is independent of a Python Basestation and requires no main directory.

## Main navigation

```text
Inbox | SMS | Gateway | Contacts | Settings
```

- **Inbox**: EHN user conversations and EHN group messages.
- **SMS**: SMS/RCS permission, service status, and transport log.
- **Gateway**: active radio gateway status, APRS controls, position actions, and log.
- **Contacts**: local contact list, add/edit/delete, and pending registration approval.
- **Settings**: station identity, active gateway, position policy, logs, and one-time
  Android permissions.

### Main screens

**Inbox**

![Empty EHN Inbox with a fictional contact](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/inbox-current.png)

**Gateway status**

See the version 5 guide for the APRS gateway status screen.

**Contacts**

![EHN Contacts with a fictional example record](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/contacts-current.png)

**Settings**

![EHN Settings with a fictional example callsign](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/settings-current.png)

Screenshots are examples and may differ from your device. The inbox, contacts,
settings and newer mesh examples use an isolated emulator and fictional data.
APRS Status, controls and Logs also use an emulator; the KV4P Radio examples show
a connected radio.

### Participant-position quick start

1. Select the radio gateway that will receive the report. Only one radio gateway
   is active at a time.
2. Obtain the participant's agreement and independently verify the contact's
   transport identity. Approve the contact if it is pending.
3. Open **Contacts**, select that contact, turn on **Collect [gateway] positions**
   and save. This does not transmit a request.
4. Arrange for an eligible position report as described under
   [Position and beacons](#position-and-beacons). Reopen the contact to see the
   last coordinates and receipt time. The receipt time may not be the fix time.
5. To use the optional local movement event, reopen the contact and configure
   [Local movement alerts](#local-movement-alerts). Separate opt-ins are required
   to use reports with unknown fix time or accuracy.

APRS and Meshtastic participant collection is passive. A compatible MeshCore
contact can separately permit scheduled requests; see
[Scheduled MeshCore position requests](#scheduled-meshcore-position-requests).
Position history is not retained. Automatic position-triggered messages require
separate opt-in; see [Proximity rules](#proximity-rules).

## One-time setup

The following steps describe KV4P/APRS setup. For Meshtastic or MeshCore,
use the corresponding USB discovery section below instead of connecting KV4P.
Grant SMS/RCS permissions only if those functions are needed.

1. Open **Settings → One-time setup**.
2. Enable **SMS permissions**.
3. Enable **SMS/RCS notification access** and select **EHN SMS ingestion**.
4. Set the APRS station callsign/SSID and save. It is APRS's effective sender name.
5. Leave **APRS** selected as the active gateway.
6. Connect the KV4P directly to the phone USB-C port.
7. Open EHN and allow it to access the USB TNC.
8. Configure the expected radio values under **Gateway → Radio**.

Direct USB is the validated connection. A powered charging/data splitter has caused
KV4P reset/detach during testing and should not be used for live TX until separately
qualified.

The gateway service starts automatically when the app opens. Its persistent Android
notification indicates that locked-screen radio operation is active.

Whenever KV4P is attached, EHN automatically opens the serial connection and captures the
firmware's startup HELLO/DeviceState report. Open **Gateway → Radio** to view and maintain
the stored gateway radio configuration: TX/RX frequency, bandwidth, CTCSS, squelch, power,
and KV4P TX permission. The last captured radio state is retained across EHN restarts.
No manual capture or replug procedure is required.

Example KV4P Radio status and stored-configuration screens. Values and readiness
depend on the connected radio and settings; `READY` does not prove RF delivery.

![KV4P radio status and safety state](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/aprs-kv4p-radio-status.png)

![KV4P stored radio configuration](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/aprs-kv4p-radio-config.png)

APRS transmission is blocked during startup. EHN waits up to about two seconds for a
fresh DeviceState frame, then compares it with the stored configuration. If it matches,
the Radio safety state becomes `READY`. If it differs, or no fresh report arrives, EHN
automatically writes one complete stored configuration snapshot. It waits for the
matching applied sequence and validates all fields again before permitting TX. A timeout,
error, disconnect, or mismatch after application leaves TX blocked.

Before any RF output, configure the expected values under **Gateway → Radio**, then open
**Gateway → APRS** and enable **APRS Transmit Enabled**. Both the operator switch and
Radio safety state `READY` must be true. This protects manual messages, SMS/RCS-to-APRS
relays, automatic ACKs, group APRS fan-out, and position beacons. The operator switch
defaults off for safe installation.

![APRS transmit and message controls on a disconnected emulator](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/aprs-controls.png)

### Experimental generic USB serial KISS

This mode is for an independently configured KISS TNC and radio. It is not a KV4P
validation profile: the app does not set or verify frequency, TX/RX, radio power,
KISS mode, or compliance with local operating requirements. The operator is
responsible for those settings and for using a suitable independent receiving
station to verify RF. Successful USB submission does not prove RF delivery.

1. Connect the TNC by USB, select APRS in Settings, and choose **Generic USB serial
   KISS** under **APRS device**.
2. Select **Refresh USB devices**, then choose the TNC by its name, VID/PID and
   Android device path. Unplug/replug and refresh if needed to identify it. USB IDs
   are not proof of device identity; only devices recognized by the app's USB
   serial drivers are listed.
3. Enter the TNC's serial baud, USB serial port index, data bits, stop bits, and
   parity, then select **Save APRS device** and allow Android USB access.
   The KISS data port is 0, with no serial flow control.
4. Verify receive activity before enabling **Gateway → APRS → APRS Transmit
   Enabled** and performing a controlled RF test. Generic TX defaults off and
   its setting is stored separately from KV4P. Once enabled it is remembered,
   including after reselecting a device. Automatic ACKs, relays and enabled
   scheduled beacons can transmit without another manual confirmation.

The selected USB attachment is not persisted: select it again after detachment or
process restart. This avoids silently choosing a different device with the same USB
IDs. Other devices, USB drivers, serial handshake requirements and RF behavior
remain untested. Bluetooth and TCP KISS are not supported.

## Station settings

Under **Settings**, configure:

- station callsign/SSID;
- default group label;
- active gateway:
  - APRS is operational;
  - Meshtastic supports USB discovery, logging, pending registration, direct/group
    messaging, SMS/RCS relay, and supported-firmware profile/position controls;
  - MeshCore has experimental USB verification, receive logging, pending registration,
    approved direct-message Inbox receiving and sending, direct SMS relay in both directions,
    and manual Status sends;
- expected KV4P radio configuration under **Gateway → Radio**;
- phone location refresh and status, regardless of the active gateway;
- with APRS selected, APRS beacon enablement, interval, maximum accepted position
  age, and explicit position-sharing confirmation;
- transport-log retention and daily exports.

Save after changing settings.

## MeshCore USB discovery (development build)

Disconnect the previous gateway and connect the configured MeshCore USB companion
node. Select **MeshCore** under **Settings > Active gateway** and save.
Under **MeshCore USB device**, select and save the interface, then allow USB access.
Open **Gateway > Status** to see verification status. `VERIFIED` means that the node returned
valid-looking companion responses, not that its channels or RF operation were checked.
USB IDs identify an interface, not firmware, and the saved IDs reconnect only when one
matching device is attached. Wrong-protocol or unresponsive devices should time out.

After verification, the app automatically retrieves queued messages into the
**Gateway > Logs > Log**, saving each before requesting the next. The node removes each
message when requested: a disconnect or app crash during transfer can lose it.
The log uses the configured retention period and can be exported. Direct messages from
approved, verified, enabled contacts also appear in Inbox when the sender prefix
uniquely matches the complete companion inventory and the directory. Messages received
while the inventory loads wait for that check. Unknown, ambiguous or unapproved
senders remain log-only. This association is not independent proof of identity.
Messages on the selected MeshCore group channel also appear in Inbox and can be
relayed to SMS group contacts. Other channel messages remain log-only.
Unsupported message payloads are saved as hex in the log.

**Gateway > Logs > Nodes** shows the companion's read-only contact inventory, loaded
after queued messages are drained and refreshed after contact changes. A partial-list
warning means the returned count differed from the device's reported total. Entries
are not proof of reachability or EHN approval.
**Gateway > Logs > Channels** shows retained received channel messages grouped
by channel number. Sender identity is not verified. **Gateway > Config** lists
the currently configured channels; the separately saved group key is shown in its
editor. Channel
numbers in older messages do not prove the same channel is still configured.

To create a MeshCore directory contact, select **Contacts > Add contact**, choose
MeshCore and enter a name, EHN handle and full node public key. Alternatively, the
other node can send a direct `register` request for review. Independently verify the
public key and EHN identity before saving or approving. Contacts use one transport each.

To send a direct MeshCore message from **Inbox**, set the MeshCore EHN handle in
Settings, enter `@contact message`, and review the contact, key and text before
confirming. The app adds `@yourhandle: ` to the message; this prefix counts toward
the 133-byte ASCII limit. The Inbox shows `ACCEPTED_LOCAL` when the companion accepts
the request, not when the other node receives it. Use `& message` in Inbox to send
to the configured MeshCore group channel and eligible SMS group contacts.

Under **Gateway > Status > Send**, select an approved, verified, enabled MeshCore
directory contact or a configured channel, enter up to 133 bytes of ASCII plaintext,
and review before transmitting once. Direct sends also require a unique directory key,
a complete companion inventory and a unique key prefix. Channel sends recheck the
slot immediately before sending; reconnect if it changed. The selected private group
also requires its saved expected key to match; other nodes' keys cannot be checked
this way. Status sends are raw radio
messages, not Inbox or relay messages. The log shows `ACCEPTED_LOCAL` when the node accepts a request; this
does not prove radio delivery, and direct ACKs are not currently tracked. A timeout or
disconnect after transmission is uncertain and is never retried automatically.

**Review zero-hop advert** sends one advert only after confirmation; it may include
the node's configured name and position. There is no flood-advert control.

App-start resets the companion's in-memory contact iterator. The saved radio profile
can restore mismatched settings, phone-GPS updates are optional, and scheduled
zero-hop adverts are separately opt-in. Opening USB can affect control lines
and the node may transmit autonomously. Operator-sent channel and direct tests
appeared in the log; the operator also confirmed gateway direct, public-channel and
private-channel sends. Reconnect and gateway switching remain unqualified.

## Meshtastic USB discovery test

1. Disconnect the APRS device and connect the preconfigured Meshtastic node directly to
   the phone by USB OTG.
2. Select **Settings > Active gateway > Meshtastic**, then save. This stops the APRS
   service, including its automatic ACKs and scheduled beacons. Until a device is
   selected, a connection error is expected.
3. Under **Meshtastic USB device**, refresh the device list, select the connected node
   and save. Allow Android USB access when prompted.
4. Open **Gateway > Status**. After `SYNCING`, the gateway reads the node configuration.
   A missing profile or mismatch blocks EHN Mesh sends. `READY` means the saved profile
   matched the readback; it does not confirm RF reachability.
5. Open **Gateway > Logs**. **Nodes** includes cached observations, not just
   currently reachable nodes; **Log** shows node API traffic; and **Channels**
   groups retained received broadcast text by zero-based channel index. This is
   not a complete RF capture. The current channel inventory is under **Config**.
6. If configuration download times out, select **Reconnect / refresh**. Detaching and
   reattaching the USB cable also starts a fresh session.

![Meshtastic received channel messages grouped by channel](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/meshtastic-channel-log.png)

*Isolated emulator example with fictional node and message data. The channel number
identifies the slot at reception and does not prove it has the same configuration now.*

Only one app should own the node's USB serial connection. Stop other serial/radio
apps, including the separate EHN Bridge app if installed; leaving their screens is
not enough if their background services keep running. A competing app can reopen
the same interfaces after this gateway reaches READY and disrupt later writes.

The app remembers the selected USB vendor and product IDs and reconnects only when
exactly one matching interface is present. If multiple devices share those IDs,
disconnect the others; selecting a different interface requires a new selection.
If Android offers another app when a device is attached, dismiss that chooser and
open EHN manually to select the interface. Stop the other app's background service
so it cannot compete for the serial connection. EHN can also appear in Android's
attach chooser for CDC ACM serial interfaces, but this does not establish that the
device runs Meshtastic.
USB IDs identify an interface, not its firmware or an individual node. The app probes
only the selected gateway protocol and requires a matching Meshtastic configuration
handshake before processing received packets. A timeout does not identify which
firmware is installed. This is protocol verification, not cryptographic authentication.
The probe writes a wake sequence and configuration request and opening the port may
change its DTR/RTS lines. Other Meshtastic hardware and USB serial settings remain
unqualified.

Before selecting another node, check that it is configured for this gateway: saved
profile and completed position settings may be applied to a compatible node and
cause a reboot, and enabled phone GPS updates may resume.

In addition to explicitly confirmed direct/channel text and automatic direct and group
relay, the gateway requests configuration, corrects saved profile mismatches, and sends
local API heartbeats. Phone GPS updates are initially off; when enabled, they submit
location to the local node, which may broadcast it. The node can still transmit
autonomously. The configured group key is shown in the profile editor and saved
as ordinary app-private settings; it is not included in Mesh Log exports.
Firmware 2.7.26 is the initial protocol target. Fresh discovery, incoming packets, Mesh Log
display, and foreground service operation were verified on the Samsung test phone with
the Heltec V4. Full reconnect and locked-screen soak qualification remain outstanding.

The app obtains USB permission before starting its radio foreground service. If the
selected gateway's device is absent or access is denied, it reports the connection issue
without closing the app. Select the matching gateway or reconnect the expected device.

To return to APRS, disconnect the Meshtastic node and connect the KV4P first, then
select APRS in Settings and save. Its existing fresh radio-state verification and
APRS transmit switch still apply. The operator reports that connecting the new
gateway before changing the setting works, while leaving the old gateway connected
or having no gateway connected prevents the change from being saved. Broader
switching qualification remains open.

### Meshtastic configuration safety test

Configure the node with the native Meshtastic app first. Under **Gateway > Config**,
use **Load current node values** to populate the intended profile, review every value,
and verify the group channel name and Base64 key against the Basestation before saving.
Loading alone does not save or approve the profile. Channel indexes start at zero;
the group index is shared with Settings. A private group key must decode to 16 or 32 bytes.
If the node has no valid private group channel to import, enter the intended values manually.

On connection and after profile changes, the gateway requests fresh local owner, LoRa,
primary-channel and group-channel readbacks. It does not poll configuration while READY.
Missing settings, a rejected or timed-out read, and a mismatch block all EHN-originated
Mesh text, including SMS-to-Mesh relay. Reception and SMS fan-out remain independent.
When a saved profile differs, the gateway attempts to correct the controlled fields and
requires fresh matching readback before allowing Mesh text. The node may restart after
the change; the gateway verifies again when it reconnects. A rejected or interrupted
repair requires reconnecting the same node for verification; a remaining mismatch
is blocked for operator review. A reboot counter is not required, and a readback before
restart does not prove that settings will survive it. Automatic repair is currently limited
to firmware `2.7.26.54e0d8d`. A name-only correction and automatic reconnection were
tested on the Heltec V4; frequency and channel repairs still need live qualification.
Correct other firmware versions in the native app. The gate cannot stop autonomous node transmissions. If
the gateway observes a node configuration change, it blocks sends until reconnect; an
unreported external change may not be detected until reconnect.

### Controlled Meshtastic direct-send test

1. Approve and enable the destination's Meshtastic contact, with messaging mode
   **Individual** or **Both**. Wait for the gateway to be `READY`.
2. Open **Gateway > Status**, scroll to **Send** below **Reconnect / refresh**,
   choose **Direct contact**, and select the recipient from
   the **Select contact** dropdown. Direct mode hides channel choices and automatically
   uses the node's primary channel; the underlying channel is shown in the preview.
   If no unique primary channel is available, sending is blocked with an explanation.
3. Enter text (maximum **233 UTF-8 bytes**, not 233 characters), then select
   **Review direct send**. Check the recipient node ID, channel, and complete text.
4. **Cancel** sends nothing. **Transmit once** submits one direct text packet.
5. Inspect the receiving radio to confirm reception. The outgoing message appears in
   Inbox, and **Gateway > Logs > Log** records the channel, packet ID, and local outcome.

`USB_WRITTEN` means only that the USB write completed; it does not prove node acceptance,
RF transmission, or recipient delivery. Delivery ACK tracking is not implemented.
An immediate queue rejection is `FAILED`; an interrupted/timed-out write is `UNCERTAIN`.
Do not blindly retry an uncertain send: it may already have reached the recipient.
The app never retries or replays these sends automatically. There is no app-imposed
delay between manual sends after the previous USB write completes; overlapping
text writes are still blocked. Node firmware's own RF behavior remains independent.

Direct addressing does not guarantee confidentiality; that depends on the nodes' encryption
and channel configuration. This panel does not change configuration or keys. Incoming
plain mesh replies from approved, enabled, verified Mesh contacts can appear in Inbox.
Automatic registration replies remain blocked.

### SMS/RCS and Meshtastic direct relay

1. Select Meshtastic and wait for **Gateway > Status** to show `READY`.
2. Approve, verify, and enable both the SMS/RCS sender and the Meshtastic direct
   recipient in Contacts. The sender needs a valid EHN handle.
3. Send the gateway phone an SMS or Google Messages RCS notification such as
   `@recipient hello`. The app sends `@sender: hello` to the recipient on the
   node's primary channel.
4. To relay in the other direction, send a direct Meshtastic message to the gateway
   node such as `@sms_contact hello`. The app submits `@mesh_sender: hello` as SMS.

A unique primary channel and a healthy, READY gateway are required for SMS-to-Mesh.
The complete prefixed Mesh text is limited to 233 UTF-8 bytes. Identical SMS messages
from the same sender within 60 seconds, duplicate events, and notifications older
than 60 seconds are blocked. Existing notifications are not relayed when the
notification listener reconnects. An applicable skipped notification is recorded in
the SMS log, not the current SMS status; the log does not establish whether it was
forwarded when it originally arrived.
Mesh-to-SMS requires a nonzero packet ID so duplicates can be suppressed.
Relay attempts are recorded in the SMS and Mesh logs;
`USB_WRITTEN` does not confirm RF delivery, and submission to Android does not
confirm SMS delivery. Failed or uncertain attempts are not automatically retried.
RCS reception depends on Google Messages notifications.

### Meshtastic to Meshtastic direct relay

An approved Meshtastic contact can send a direct message to the gateway node,
such as `@recipient hello`, addressed to another approved, verified, enabled
Meshtastic direct contact. The gateway sends `@sender: hello` to that contact on
the primary channel. Both node IDs must identify unique contacts; messages back
to the sender, missing packet IDs, duplicate packets and already-attributed
messages are not relayed. The 233-byte limit includes the sender prefix.
`RELAY_USB_WRITTEN` means the USB write completed, not that RF delivery succeeded.

### SMS/RCS to MeshCore direct relay

Select MeshCore and wait for a verified companion with a complete node inventory.
Approve, verify and enable the SMS/RCS sender and the MeshCore direct contact.
A fresh SMS or Google Messages RCS notification such as `@recipient hello` is
automatically relayed as `@sender: hello`; no additional transmit confirmation is
shown. The complete text, including the sender prefix, must be ASCII and no longer
than 133 bytes. The destination key must uniquely match the companion inventory.

Identical messages within 60 seconds, duplicate events, stale notifications and
notifications already present when the listener reconnects are blocked as with
Meshtastic. `RELAY_ACCEPTED_LOCAL` means only that the companion accepted the
request, not that the other node received it. Inspect the SMS and MeshCore logs
before retrying an uncertain attempt.

### MeshCore to SMS direct relay

From an approved MeshCore contact, send a direct message such as `@sms_contact hello`
to the gateway. The gateway submits `@mesh_sender: hello` as SMS to the approved,
verified, enabled SMS contact, without a separate confirmation. The sender must
uniquely match the complete companion inventory. Queued requests are also relayed
after reconnection.

To suppress duplicates, the gateway remembers the receiving node, full sender key,
sender timestamp and text for the configured log-retention period. A missing or zero
timestamp blocks relay. If a node reuses a timestamp for identical text, a legitimate
repeat may be suppressed. `RELAY_SMS_SUBMITTED` means Android accepted the SMS request,
not that the recipient received it. Interrupted or uncertain attempts are never
automatically retried; inspect the logs before retrying.

### MeshCore to MeshCore direct relay

An approved MeshCore contact can send `@recipient hello` directly to the gateway.
For another approved, verified, enabled MeshCore direct contact, the gateway sends
`@sender: hello`. Both contacts must uniquely match the verified companion's complete
inventory. Messages back to the sender, missing timestamps, duplicate messages and
already-attributed messages are not relayed. The prefixed text must be ASCII and
at most 133 bytes. `RELAY_ACCEPTED_LOCAL` does not confirm RF delivery.
Interrupted or uncertain attempts are not automatically retried.

### MeshCore and SMS/RCS default group relay

Connect MeshCore, then choose your private channel under **Settings > Default group**.
Its name becomes the shared default-group alias; choose **None** to disable MeshCore
group relay. The built-in Public channel, hashtag channels, zero-key channels, and
names unusable as EHN aliases are excluded. Mark eligible SMS contacts as Group or
Both. Contacts must be approved, verified, and enabled.

Under **Gateway > Config > Private group channel**, the expected key can be entered
as Base64 or loaded from the connected node and then saved. It must decode to
16 bytes. On the first connection after upgrading, an existing selected channel's
key is saved automatically only when the connected node matches the saved MeshCore
profile. Otherwise, load and save it after checking the node. The saved key is
associated with the node, channel slot, and name; selecting a different channel
requires saving its expected key. It is stored as ordinary app-private settings and
shown in the editor, like the Meshtastic profile key; keep it private.

![MeshCore private group channel key controls](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/meshcore-group-key.png)

*Disconnected emulator example; no key or private channel is shown.*

The gateway compares the selected channel with the saved key on connection and
rechecks the channel immediately before sending. A missing, invalid, or mismatched
key blocks group sends and group relay, but not direct messages or other channels.
The gateway does not change the MeshCore channel or its key. To use a deliberately
changed key, review it and save the new expected value. Key matching cannot prove
that other nodes use the same key.

- A message on that channel appears in Inbox and is sent individually to eligible
  SMS group contacts when the channel key is verified. Messages queued while
  disconnected are also forwarded when the check succeeds.
- An approved SMS/RCS sender can send `& message` to broadcast on the MeshCore
  group channel and send SMS to the other eligible group contacts.
- An Inbox `& message` sends one channel broadcast and SMS to eligible group contacts.
  The configured default-group alias is also accepted.
- A group SMS sent from the gateway's Inbox identifies the gateway as `&handle: message`;
  a direct SMS uses `@handle: message`.

The channel key is the trust boundary: the gateway cannot independently identify the
sender of a channel message or prove a key has been kept private. Anyone with the key
can trigger group SMS. Keep the channel private and do not change its slot while
messages may be queued. Messages already drained before a group channel is selected
remain log-only.

Duplicate suppression uses the receiving node, channel slot, sender timestamp and
message text during log retention. A missing or zero timestamp prevents SMS relay,
and identical messages with reused timestamps can be suppressed. Group sends can
partially succeed; inspect the logs before retrying. Node acceptance and SMS
submission do not prove delivery.

### SMS/RCS and Meshtastic default group relay

Set the EHN Meshtastic group channel in Settings, and mark eligible SMS contacts
as Group or Both. Contacts must be approved, verified, and enabled.

- An approved SMS/RCS sender can send `& message` to the gateway. The app submits
  one broadcast on the configured Mesh group channel and individual SMS messages
  to the other eligible SMS group members.
- A group-channel message from an approved Mesh contact is sent individually to
  eligible SMS group members. It is not rebroadcast onto Mesh.
- A configured default-group alias, such as `&FIELD message`, is also accepted.
  Other named Mesh groups are not mapped. Sender labels are derived from the
  approved contact, not trusted from message text.

Group sends can partially succeed. Check the SMS and Mesh logs and individual SMS
statuses before retrying; attempts are not automatically replayed.

### Meshtastic channel broadcast

1. Open **Gateway > Status**, scroll to **Send** below **Reconnect / refresh**, and
   select **Channel broadcast**.
2. Select the configured channel (for example 0, 1, or 2), then enter the message.
   No contact is required or used in this mode.
3. Select **Review channel broadcast**. Verify the channel name/index, encryption
   description, and message. Every node able to receive/decrypt that channel may read it.
4. **Cancel** sends nothing; **Transmit once** submits one broadcast packet on that
   channel, not separate packets for each contact.

Switching modes clears the recipient/broadcast-channel selections so there is no hidden direct
destination or default broadcast channel. Direct mode always resolves the current primary
channel, never the previously selected broadcast channel. Picking a channel does not enable, disable,
or reconfigure it on the radio. Both modes share the byte limit, confirmation,
one-text-write-at-a-time protection, local outcome logging, and no-automatic-retry
behavior described above. Manual sends have no app-imposed cooldown, including
when switching channels or switching between direct and broadcast mode.

### Meshtastic Inbox messaging

1. Select Meshtastic as the active gateway and keep the sender's contact approved,
   enabled, verified, and gateway-enabled.
2. In Settings, set **EHN Meshtastic group channel (0-7)** to the intended radio
   channel; the default is **1**. This selects app policy, not radio configuration.
3. Local direct text appears in Inbox. On the configured group channel, plain text
   and `& body` are both group messages. Explicit `@handle body` takes precedence
   and appears as direct-scope text; malformed targets and sinks remain log-only.
4. Other-channel broadcasts, self traffic, non-text packets, and unapproved senders
   remain in Mesh Log. Repeated sender/packet IDs do not duplicate Inbox entries.
   Registration still requires direct `register` and separate manual approval.
5. To send from Inbox, enter `@mesh_handle body` or `& body` and press
   **Send EHN message**. Review the destination/channel and text, then explicitly
   select **Transmit once**. **Cancel** sends nothing.

Direct Mesh sends use the unique primary channel and require an approved, enabled
Individual/Both contact. `&` (or the configured default-group alias) sends exactly
one broadcast on the configured EHN group channel and individual SMS messages to
eligible SMS group members, without per-contact Mesh sends. Other named Mesh groups
are not mapped to channels yet.
Explicit direct `@contact` messages to the gateway relay to eligible SMS or
Meshtastic contacts, subject to the relay checks described above.

## Contacts

Open **Contacts** to add a local record. SMS contacts are always shown. Radio contacts
are shown only when their APRS, Meshtastic or MeshCore gateway is selected.
Switching gateways hides other radio contacts without deleting them.

Each contact has one transport and one endpoint:

- person/display name;
- EHN identity, entered as a handle without `@`;
- contact transport: SMS or the selected radio gateway;
- messaging mode:
  - **Individual**: direct only;
  - **Group**: group only;
  - **Both**: direct and group;
- enabled state;
- SMS number, APRS callsign/SSID, Meshtastic node ID, or MeshCore public key;
- optional RCS sender name for SMS contacts only.

For Meshtastic, enter the individual node ID shown under **Gateway > Logs > Nodes**, such as
`!1234abcd`, not a display name or broadcast address. Controlled Meshtastic direct text
uses approved contacts under **Gateway > Status > Send**; channel broadcasts do not use contacts.
For MeshCore, independently verify and enter the contact's full public key. Saving a
contact with a different transport replaces its previous endpoint; it does not add another route.

`GROUP` and `BOTH` contacts are included in the default group for their available
transport. Inactive radio contacts are skipped when resolving groups. `DIRECT` contacts
are not included. Disabled contacts remain directory records but cannot send or receive.

### RCS names

Google Messages/RCS notifications may expose a display name rather than a phone number.
Enter the exact name shown by Google Messages in **RCS sender name**. Number matching
takes precedence; an unmatched or ambiguous name stays transport-log-only.

## Registration requests

An unknown sender can send:

```text
register
```

The app creates a disabled, unverified contact:

- SMS/RCS requests default to SMS;
- APRS requests default to the active gateway;
- Meshtastic direct requests retain the sender's node ID as a Meshtastic endpoint;
- MeshCore direct requests use a uniquely matched companion-node public key;
- the observed sender endpoint/name is retained;
- the contact is marked pending review.

Open Contacts, select the pending record, complete:

- display name;
- EHN handle;
- messaging mode;
- contact transport;
- its endpoint;

Then select **Approve**. Approval enables and verifies the contact. A pending contact
cannot route traffic before approval.

### Meshtastic registration test

1. Select the Meshtastic gateway and wait for **Gateway > Status** to show `READY`.
2. From another Meshtastic node, send a **direct message** to the USB gateway node
   containing only `register`. Case and surrounding whitespace do not matter. Use
   the gateway's own node ID as the destination.
3. Open **Contacts**. A new **Pending: !senderid** Meshtastic contact should appear,
   disabled and pending review. Its endpoint is the sending node, not the gateway node.
4. Open it, enter the desired contact name and EHN handle, choose the messaging mode,
   and select **Approve**.

Channel broadcasts do not register contacts; the Mesh Log explains that a direct message
is required. Repeated requests from the same node do not duplicate contacts or change an
existing contact's name, handle, approval, or enabled state. **Gateway > Logs > Log** records the
request and whether it created a pending contact.

No registration reply is transmitted by the app. A radio delivery indicator is not
confirmation of approval. After approval, an enabled Individual/Both contact can be
selected for the controlled direct-send test and direct SMS relay.

### MeshCore registration test

1. Select MeshCore and wait for the gateway to verify and load its companion contacts.
2. From another MeshCore node, send a **direct message** containing only `register`
   to the gateway node. Channel messages do not register contacts.
3. Open **Contacts** and select the new pending MeshCore record. Independently verify
   the sender's identity and key, enter a name and EHN handle, then select **Approve**.

The request is recorded in **Gateway > Logs > Log**. If the companion inventory is
incomplete or the six-byte sender prefix is unknown or ambiguous, the request remains
waiting rather than guessing a key. The app retries matching after a complete contact
refresh; existing directory contacts are not changed. Waiting entries follow log
retention. The app sends no registration reply.

## Sending messages

Use the one-box composer in Inbox.

Set the selected gateway's sender name in **Settings** first. APRS uses its station
callsign/SSID; Meshtastic and MeshCore each remember their own EHN handle (without
`@`). There is no separate APRS EHN handle. Manual Inbox sends include that gateway's
effective name, for example `@burner: arrived safely` for Meshtastic or
`@N0CALL-5: arrived safely` when APRS is selected, including messages sent to SMS.
Missing mesh identity blocks sending with guidance to Settings. The prefix
counts toward radio text limits; Mesh messages exceeding 233 UTF-8 bytes are
rejected, not truncated. Gateway > Status > Send remains a raw radio test tool.

Settings shows only the selected gateway's identity field. Saving one mesh handle
does not change the other; the APRS callsign is preserved when another gateway is
selected. Your previously shared EHN handle is retained for the mesh gateway that
was selected when it was saved, not copied to other gateways. MeshCore manual Status
sends do not enable Inbox routing.
Meshtastic short/long names are separate from its EHN handle. The intended names can be
saved in the Meshtastic profile and restored on supported firmware as described under
[Meshtastic configuration safety test](#meshtastic-configuration-safety-test).

```text
@handle message
& message
&group-name message
#sink-id message
```

Examples:

```text
@steve arrived safely
& meeting at the command post
```

Rules:

- `@contact` resolves one local contact.
- Bare `&` selects the default group.
- `&name` is retained for future named groups.
- `#sink` is parsed now; sink delivery is not yet implemented.
- Messaging mode and enabled state are enforced.
- One route is selected from the contact's preference and available endpoints.

SMS-only sends submit without an APRS confirmation. APRS sends and mixed groups show
a radio-transmission confirmation.

For APRS group recipients, the EHN group is not transmitted as a shared radio packet.
The app creates one directed APRS message for each eligible APRS member, with a distinct
message ID and independent ACK/no-ACK state. Other eligible SMS members receive
individual SMS deliveries. The source contact is excluded.

## Receiving and relaying

Known incoming messages can route onward:

- APRS `@handle text` can relay to an SMS contact.
- SMS/RCS `@handle text` can relay to an APRS contact.
- SMS/RCS group text can route to eligible SMS and APRS members.
- APRS group text fans out as separate directed messages to other eligible APRS members
  and eligible SMS members. The original sender is excluded, preventing an echo.

Forwarded text includes the known source EHN identity:

```text
@steve: arrived safely
```

This applies to APRS-to-SMS, SMS/RCS-to-APRS, and group fan-out. Unknown/unapproved
senders are not relayed, so the prefix cannot be fabricated from an unverified identity.
The APRS version is truncated as needed to remain within the APRS 67-character text
limit.

Unknown or ambiguous senders remain in the relevant transport log. They do not become
trusted merely because a message arrived.

APRS messages normally use an explicit EHN target token, for example:

```text
@steve your message was received
```

If a recent SMS-to-APRS delivery established reply context, an ordinary APRS response
from that callsign can return to the originating SMS contact. Reply context expires
after two hours, requires a known enabled contact with an SMS endpoint, and never
authenticates an unknown radio sender. Without valid context, the APRS response remains
transport-log-only.

## Delivery outcomes

Treat outcomes honestly:

- `QUEUED`: durably accepted locally, submission pending.
- `SUBMITTED`: handed to Android SMS or the TNC, not proof of recipient receipt.
- `ACKNOWLEDGED`: APRS control ACK matched the outbound message.
- `DELIVERED`: Android/carrier delivery callback succeeded for SMS.
- `FAILED` or `REJECTED`: terminal transport failure/rejection.
- `UNCERTAIN`: process interruption or unknown final outcome; not automatically resent.
- `NO_ACK`: APRS ACK was not received within the configured timeout.

## Position and beacons

Phone GPS status is under **Settings → Basestation Settings → Phone GPS**, regardless of
the selected gateway. **Refresh GPS** requests a current or recent phone location;
Android may ask for precise location permission. The display shows the fix, provider,
age, accuracy and whether automatic updates are active. A shared location service
requests a fix approximately every 60 seconds while the base is running and an
enabled phone proximity rule, APRS beacon, Meshtastic phone sync or MeshCore phone
sync needs it. Phone proximity can monitor without a connected gateway. Android
shows a location-service notification and may delay or stop background work; open
the app to resume it. If a refresh fails, the last displayed fix remains visible
with its age. A location update alone does not transmit a position; enabled gateway
sharing can separately update the radio.

For APRS, select APRS in Settings to configure its beacon enablement, interval,
maximum fix age, and position-sharing confirmation. Save the settings. **Gateway →
Status** provides **Beacon now** for an APRS manual test using the current phone fix;
refresh the fix in Settings first when needed.

APRS scheduled beaconing uses the shared phone position, interval and stale-fix
settings. It does not transmit stale coordinates. A manual or scheduled submission
remains only TNC submission until RF receipt is independently observed.

With MeshCore selected, **Gateway → Config** shows the node's radio settings,
transmit power and client-repeat status as reported at connection when available.
To create a profile, select **Load current node values**, review the node name,
frequency, bandwidth, spreading factor, coding rate, advert location and telemetry
permissions, then select **Save intended profile**. Transmit power and client
repeat are read-only; channel names and keys are not changed.

The profile belongs to that node. On connection the app compares the reported
settings with it and restores mismatches before allowing EHN MeshCore sends.
The app reads the node again to verify changes. If an update is interrupted or
cannot be verified, check the node and use **Review and retry configuration**;
the app does not automatically repeat an uncertain update. A different node
requires loading and saving its values. Firmware versions are recorded per node
and changes are shown under **Gateway → Status**. A firmware version match does
not mean the settings match. Configuration controls are experimental and have
not yet been verified against a physical node.

**Gateway → Config → Use phone GPS for this node** is off
by default. When enabled with precise phone-location permission and a verified
companion, the gateway sends a fix no more than two minutes old to the node. After
the first update it waits at least five minutes and 100 m of movement before
updating again. It stores the last accepted coordinates and update time locally
for this limit. The limit uses the phone's clock: moving it backward can delay an
update, while moving it forward can shorten the actual interval. Android may
require opening the app to resume location access.

The node stores the coordinates; they can overwrite its own GPS position and
turning sync off does not erase them. Updating coordinates does not itself send
an advert. Whether an advert includes a position depends on the node's
advert-location setting, shown as last reported at connection under **Config**;
configure it on the node. Advert positions may be publicly observable. Acceptance
by the node does not prove that a later advert contains the fix or is received.

**Gateway → Config → Send scheduled zero-hop adverts** is independently off by
default. Set the reporting interval to 5, 10, 15, 30, 60, 120 or 1440 minutes
(10 by default), and save it. After enabling or restarting the service, the first
scheduled attempt waits a full interval; subsequent attempts continue while the
MeshCore service runs, even without movement. The app skips an attempt if the node
is not verified or its last-reported advert-location setting is not on; reconnect
to refresh that setting. Attempts may be delayed or skipped while disconnected or
busy. There is no immediate retry after an uncertain result.

Scheduled adverts use the node's own position, whether supplied by its GPS or by
phone sync; phone sync is not required. The app cannot verify the age or validity
of a node GPS fix, so an advert may contain an old position or none at all.
Scheduled sends are recorded in the MeshCore log. Local node acceptance does not
confirm RF reception. The schedule sends zero-hop adverts, not flood adverts.

If a coordinate update is interrupted or its result is uncertain, it is not
retried automatically. Check the node before turning sync off and back on to
acknowledge the uncertainty; the five-minute limit still applies. Companion
The operator reported that phone GPS and a manual advert worked on the test node;
firmware compatibility and interaction with a node's own GPS remain unqualified.

With Meshtastic selected, **Gateway → Config** offers **Use phone GPS for this
node**, initially off. When enabled, the gateway uses the shared phone position
and submits fixes no more than two minutes old to the local node.
Precise location permission is required. Sync waits for `READY`, readable node
position settings, fixed position to be off, and supported firmware
`2.7.26.54e0d8d`. The status reports errors or USB submission, not confirmed node
acceptance or RF delivery. Android may require opening the app to resume foreground
location access.

The node may broadcast a supplied position according to its own settings. Turning
phone GPS sync off stops new updates but does not erase the node's last position or
turn off its broadcasts. **Gateway → Config** also provides position broadcasting
on/off, a choice of **Public / default (channel 0)** or the currently configured
**EHN group channel**, position precision, regular interval, and smart-broadcast
controls. The group must be a separate channel (1-7), with its name and key matching
the saved intended profile and recipients.

- Public regular interval: at least **3600 seconds** (one hour), or **43200 seconds**
  for router/router-late roles.
- Public minimum smart interval: at least **300 seconds** (five minutes).
- Group regular and minimum smart intervals: at least **60 seconds** (one minute).
- Smaller values, including zero, are rejected with an explanation. Both interval
  settings must be valid even when broadcasting or smart broadcasting is off.

Smart broadcasts require sufficient movement; neither smart nor regular intervals
guarantee RF delivery or exact timing. The fixed-position setting is displayed but
must be changed in Meshtastic. Precision is an explicit 1-32 bit setting; the form
uses existing precision where available. Review it before sharing position.

**Save and apply position settings** persists the intended channel, precision,
enablement, regular interval, smart enablement, and minimum smart interval. It reads
all eight channels, enables position sharing only on the selected channel, and
preserves unrelated fields. Turning broadcasting off disables position sharing on
all channels; turning it on uses the saved selection and precision.

Startup, reconnect, and **Save intended profile** check the saved position settings
after checking the profile, restore differences using acknowledged transactions,
and require fresh position and all-channel verification before READY.
The node may restart after a change; verification is repeated on reconnect.
No repeated configuration polling is performed. Messaging and phone GPS updates
wait while verification is incomplete. The displayed node readback is separate from
the editable intended settings; saving the node profile does not replace the saved
position settings.

Completed intended position settings follow a different verified compatible node,
and may cause supported firmware to be reconfigured and restarted. If settings
already match, unsupported firmware can be verified without applying changes;
automatic restoration of mismatches requires firmware `2.7.26.54e0d8d`.
An unfinished change and legacy channel backups remain tied to their original node.

An interrupted or mismatched change remains blocked: reconnect the same node for
verification; if verification still fails, correct the settings in Meshtastic and
reconnect. For an older pending change made before channel selection was added,
if only the interval differs and the saved profile, smart setting, and
all channel identities and precisions match, Config offers an explicit choice to
accept the interval actually reported by the node. It rereads and verifies the node
before resuming; if phone GPS is enabled, updates may then resume automatically.
Accepting does not apply the originally requested interval. New saved position
settings must match exactly and cannot be silently replaced by observed values.
The position control does not prevent other autonomous node traffic.
APRS beacon settings do not control the Meshtastic node. On a Heltec V4, the
broadcast-off/on transaction returned to READY after verification, and a phone GPS
fix was submitted over USB. Node acceptance of the fix, RF delivery, and live
RF broadcast timing have not been independently verified. A later group-channel
test verified channel 1, regular interval 300 seconds, and smart minimum 60 seconds
after reboot; these settings remained intact after profile save and reconnect.
Public 300 seconds was visibly rejected without restarting the node.

### APRS participant positions

With APRS selected, add or approve a contact with its exact callsign and SSID.
Obtain the participant's agreement, reopen the saved contact, enable **Collect APRS
positions**, and save. Collection is off by default. When an eligible report is
received, the contact shows the last reported coordinates and receipt time. This
is passive: it does not request a position or transmit a packet. Positions do not
appear in Inbox or automatically relay to SMS.

The first increment accepts uncompressed APRS position reports on KISS port 0
beginning with `!`, `=`, `/`, or `@`, including valid APRS timestamp syntax. Compressed,
ambiguous, Mic-E, object and other formats are not yet supported. Coordinates and
timestamps may be incomplete or incorrect: receipt time is not GPS fix time,
and even a recently received position may describe an old fix. The original APRS
timestamp, when present, is retained but is not yet resolved to a fix time.
APRS traffic is public and a callsign can be spoofed; the report is not proof of
a person's identity or present location. Do not rely on it as the sole source
for an emergency or safety decision.

Only a unique, approved, verified, enabled contact with collection enabled can
have a position stored. No contact is created from a position report. Disabling
collection and saving removes its stored position; changing the APRS callsign
also clears it and turns collection off. Deleting the contact removes the stored
position. A disabled contact does not collect new reports. The last observation
is kept locally without an automatic expiry until it is replaced or deleted.
The existing Gateway status may show the most recent raw packet independently of
this setting; removing a saved position does not retract already transmitted
information or necessarily remove information from other logs or exports.
Contacts for an inactive radio gateway remain hidden as before, and their saved
positions are available when APRS is selected again.

### Meshtastic participant positions

With Meshtastic selected, approve a contact with its exact node ID, obtain the
participant's agreement, reopen the saved contact, enable **Collect Meshtastic
positions**, and save. Collection is off by default. The participant must send
positions on the matching EHN group channel. The gateway must have a verified
intended profile and a separate group channel (1–7); public channel 0 is not
accepted. Collection does not request or transmit positions.

The app stores only the latest eligible group broadcast with complete, valid
coordinates and a usable node reception timestamp later than consent. Packets
marked delayed, marked as received via MQTT or another non-radio transport, or
without a usable reception time are not collected. Node-database snapshots are
not live packets and are not collected. Check the node clock if expected reports
are missing. Reception time comes from the receiving node's clock, which can be
wrong; firmware may assign a time later if its clock was initially unavailable.
A valid reported GPS fix timestamp is displayed separately when available;
neither timestamp proves the participant's present location. Coordinates are
displayed to six decimal places, but reported position precision may be
deliberately reduced and does not establish GPS accuracy. Node IDs and group
membership are not independent proof of identity.

See the version 5 guide for the Meshtastic contact position display.

The same consent, unique-contact, local-storage and deletion rules described for
APRS positions apply. No position history is kept.

### MeshCore participant positions

With MeshCore selected, approve a contact with its independently verified full
public key, obtain the participant's agreement, reopen the saved contact, enable
**Collect MeshCore positions**, and save. Collection is off by default. The
participant must transmit advertisements containing coordinates, and the connected
companion must provide raw received-packet notifications. Collection is passive:
it does not request a position or transmit a packet.

The app checks the advertisement's signature and reads coordinates from the
received packet, not the companion's cached contact coordinates. An advertisement
without coordinates does not change the stored position or its receipt time.
The app retains only the latest consenting observation and rejects an advert
whose sender timestamp is not newer than the stored one. A sender's clock can be
wrong or move backwards, causing later positions to be skipped. The phone's
receipt time is not the time of the GPS fix; the position may already be old.
Signed advertisements can be replayed and publicly observed; a signature does
not prove present location or prevent replay after stored data is cleared. Do not
rely on a position as the sole source for an emergency or safety decision.

The same consent, unique-contact, local-storage and deletion rules described for
APRS positions apply. Changing the MeshCore public key clears the position and
turns collection off. No position history is kept.

#### Scheduled MeshCore position requests

Only enable **Enable position requests** on a saved, approved contact when
the participant has agreed to requests and their device supports and permits
location telemetry. Enable position collection, choose a request interval of 5,
10, 15, 30, 60, 120 or 1440 minutes, and save. Requests are off by default,
including for contacts that previously permitted manual requests. The first
request is made as soon as the contact is eligible; later requests follow the
selected interval while the MeshCore service runs. The gateway must be connected
and have a complete, unambiguous node inventory. Missed requests are not replayed.

![MeshCore contact position request controls](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/meshcore-position-polling.png)

*Fictional contact in a disconnected emulator; the request setting is not yet saved.*

The contact displays submission, response, timeout, rejection or uncertain
outcome. Local submission is not confirmation of a response. If a valid telemetry
response contains other information but no position, requests for that contact
are disabled and a message is shown. Check the participant's telemetry settings
and location availability; after the issue is addressed, reopen the contact,
re-enable the request permission and save. Unsupported or malformed responses are reported
separately. A timeout does not establish whether location is disabled; the next
request may occur at the normal interval. An uncertain or interrupted request
pauses scheduled requests for that contact until the operator checks the outcome,
re-enables requests and saves. A rejected or busy attempt is recorded and the
next attempt waits for the selected interval.

To limit radio traffic, attempts are separated by at least one minute across the
gateway and five minutes for each contact, including failed attempts. Limits
persist across reconnects and restarts. Request records contain the endpoint,
time and outcome, not the returned coordinates; records older than one day are
removed when a later request is made. A wrong phone clock can delay requests.
Compatible firmware may require both base and location telemetry permission.
Some firmware omits location telemetry whenever its GPS sensor is inactive,
even when the node has a fixed position configured and advertises it. In that
case, passive position-bearing advertisements can still update the contact;
enabling a nonexistent GPS sensor is not a remedy.
The response can contain an old fix or no fix time, and it does not prove a
participant's current location.

#### Local movement alerts

For an approved contact with position collection enabled, turn on **Movement
alert**, enter an EHN message such as `@steve We are on the move`, and save.
Choose a threshold from 25 to 5,000 metres (100 m by default). The first eligible
new report establishes a baseline; later reports are compared with it, so small
movements can accumulate. The message uses the same ten-minute queue, destination
permissions and transmission controls as proximity messages. Existing movement
alerts without a message remain local-only until a message is added.

The latest alert appears in Contacts and the contact entry. It does not create an
Android system notification. Local submission is not confirmation of delivery.

![Earlier local movement alert settings with a 100 metre threshold](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/movement-rule-controls.png)

*Example from the same fictional contact. The two unknown-data options are off;
enabling the alert alone will not make reports with unknown accuracy eligible.*

The current reports do not establish actual position accuracy. To use them for
movement alerts, explicitly enable **Allow reports with unknown accuracy**.
Reports with no fix time also require the separate unknown-fix-time permission:
their receipt time does not prove when the fix was obtained. Both options can
produce misleading alerts. Reduced Meshtastic coordinate precision is accounted
for when available, but is not a measure of GPS accuracy.

Only newly received eligible reports are evaluated. Reports older than one hour,
future reports and repeated or older known fixes do not trigger alerts. There is
a five-minute minimum between alerts; an alert suppressed by the cooldown does
not move the baseline. After 24 hours without an eligible report, or when the
rule is changed, a new baseline is required. Disabling position collection or
changing the endpoint removes the rule and its last alert. Position alerts are
advisory and must not be relied on as the sole safety or emergency alerting system.

#### Proximity rules

For the phone's own position, open **Settings > Basestation Settings > Phone GPS**
and choose **Add location rule** under **Location messages**. For a participant,
open its saved, approved and verified contact with position collection enabled,
then choose **Add proximity rule** under **Proximity rules**. Enter a
name and select a reference: a fixed location, or, for a contact, the phone's
position. For a fixed location enter decimal latitude and longitude separately or
as a comma-separated pair. Set a radius from 25 to 50,000 metres. Multiple rules can use different
locations or radii. New rules are disabled until **Enable location messages** for
the phone, or **Enable local rule** for a contact, is selected and the rule is saved.
These switches enable local evaluation; automatic messages require the separate
entering or leaving **Send** switches.

![Phone GPS location message settings](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/basestation-location-messages.png)

*Emulator example with location messages disabled and no phone fix.*

Optional entering and leaving messages use normal EHN addressing, for example
`@steve We are on the move` or `& Arrived`. The two **Send** switches are independent
and off by default. With a switch off, that transition produces only a local event.
Existing rules remain local-only until explicitly changed. Saving checks syntax;
recipient availability and transport permissions are checked when sending.

The minimum message interval applies across both transitions. A new rule defaults
to 60 seconds; enter 0 for no interval. A transition inside the interval is shown
locally but its automatic message is not queued later. Existing rules retain their
previous behavior with a zero interval after migration.

An enabled automatic message is queued for up to ten minutes. The app attempts
delivery using the configured gateway, eligible contacts, SMS permissions and
existing transmission controls. It retries unavailable routes while the app runs;
Android background scheduling is best effort and may delay retries. A message
past its expiry is not newly submitted. Editing or deleting a rule cancels its
pending messages. A group can have separate outcomes for individual recipients.
The rule shows the latest automatic action and recipient status; the Inbox has
transport records. **Submitted** means accepted locally, not confirmed delivered.
An uncertain or interrupted submission is not automatically repeated.

The first eligible observation establishes whether the position is inside or
outside, without an event. Later observations generate a local entry at or below
the radius or a local exit at or above the radius plus 10% (at least 10 m and at
most 100 m). Where uncertainty is known, the position must be clearly on one side
of the boundary. Only the latest event is retained and displayed in the rule; it
is not an Android notification. Saving a rule clears its latest event and establishes
a new baseline from existing positions when they are fresh and eligible. Otherwise
it waits for suitable positions. Establishing a baseline does not send a message.
Changing a contact endpoint or revoking position collection removes its proximity
rules.

Set the maximum position age from 10 to 86,400 seconds (24 hours); the default is
300 seconds (5 minutes). Longer limits can help when waiting for a participant to
leave, but an older report may no longer reflect their actual position. For participant reports
without a known fix time, **Allow unknown fix time** is off by default. If enabled,
receipt time is only an estimated freshness indicator: the fix may still be old.
Current participant adapters do not establish actual accuracy, so false events are
possible even when a report is recent. Fixed-location rules re-establish a baseline
after a gap over 24 hours. Rules evaluate new received observations, not scheduled polls.

For a contact-to-phone rule, **both** positions must satisfy the rule's maximum
age. A new eligible report from either side can produce a transition. After a
source becomes unavailable or too old, a fresh pair establishes a new baseline
without an event. Phone location permission must remain enabled. The last phone
position used by these rules is held in memory only; after the app process
restarts, a new phone update and a fresh, eligible contact position establish a baseline.
Participant-to-participant proximity is not implemented.

Enabled phone rules request shared phone-position updates approximately once per
minute while the base is running, even without a connected gateway. Reports may be
intermittent and crossings can be missed; this is advisory, not a safety or
continuous tracking system. Map selection is future work.

### Future EHN position reports and actions

Participant-to-participant proximity and scheduled APRS or Meshtastic position
polling are not implemented.
The [participant position development proposal](POSITION_DEVELOPMENT_PROPOSAL.md)
describes the later increments.
The companion [offline mapping proposal](MAP_DEVELOPMENT_PROPOSAL.md) describes
a possible future map; mapping controls are not yet available.

## Logs and export

- **SMS → Log**: SMS/RCS transport and unknown-sender events.
- **Gateway → Logs**: APRS **Full**, **Position**, and **Messages** views.
  Full shows decoded received frames and recorded outbound traffic; Position
  filters supported position frames; Messages retains the previous directed-message
  log, including non-EHN messages. Logs show app-visible data, not a complete RF
  capture. Position-frame history is distinct from the consent-based last-position
  store and does not by itself enable position rules.
- **Gateway > Logs**: Meshtastic and MeshCore offer **Nodes**, **Log**, and
  **Channels**. Channels groups retained received channel messages; Meshtastic
  shows received broadcast text exposed by its node API. The general Meshtastic
  Log can be exported using **Save last 24 hours**.

The APRS example below has no traffic; choose Full, Position, or Messages to
view the corresponding log.

![APRS log view selector on an isolated emulator](docs/EHN_Android_Gateway_Alpha_Documentation_v5/docs/images/aprs-logs.png)

Mesh Log records API-visible text, packet metadata, non-text packet summaries, discovery,
session transitions, and errors. It is not a complete RF capture. It shows the latest
200 events and uses the configured local database retention. Eligible Mesh text is
also recorded separately in Inbox; eligible direct messages can relay to SMS.

Select **Save last 24 hours** to export the selected log as CSV into:

```text
Downloads/EHN Gateway Logs
```

Settings can enable daily snapshots and select 1/7/30/90-day local database retention.
SMS/APRS snapshot switches are independent; the automatic APRS snapshot retains the
Messages view. Mesh Log is always recorded and included when daily snapshots are
enabled. Exports remain local and are not uploaded automatically.

## Known limitations

- Meshtastic supports direct same-network and bidirectional direct/default-group
  SMS relay, Inbox direct/local-group messaging, and manual channel qualification. Arbitrary
  named-group channel mapping is not implemented.
  USB discovery/logging is verified on the Samsung/Heltec V4 setup;
  broader hardware, reconnect, and locked-screen qualification remain outstanding.
- MeshCore Inbox direct/group messaging and direct same-network and SMS relay are
  experimental and depend on the verified inventory and approved contacts; group
  traffic also depends on the selected private group channel.
- Same-network mesh relay has automated tests but still requires live RF testing.
- TCP-hosted KISS is not implemented yet.
- Generic USB serial KISS is experimental and has not been tested with a non-KV4P
  TNC. It does not verify radio settings or RF transmission and supports KISS port 0.
- SmartBeaconing and participant-to-participant proximity are not implemented.
  The operator reported passing entry and exit tests; delivery outcomes were not
  independently inspected. Movement messaging has not yet been tested live.
- Sink delivery is not implemented.
- Sink/group route summaries are still alpha.
- KV4P-to-KV4P RF decoding has been unreliable; use an independent analog APRS station
  for qualification.
- RCS notification ingestion depends on Google Messages notification behavior.

## Baseline full-test checklist

Keep this baseline unchanged while testing. Record the APK checksum, phone/Android
version, radio vendor/model, USB VID/PID, firmware, node role, test time, expected
result, observed result, and relevant local log export. Do not include channel keys,
contact numbers, message contents, or coordinates in reports unless intentionally
shared. A failure is a finding, not permission to overwrite profiles or clear app data.

### APRS / Meshtastic switching

- Start with APRS: confirm fresh radio-state verification and the APRS transmit
  switch, then check approved direct/group messaging, relay, and position behavior.
- Disconnect APRS, connect the Meshtastic USB node, then select Meshtastic in Settings
  and save; grant USB access when prompted.
  Verify the APRS service, automatic ACKs, and scheduled app beacons stop, and Mesh
  sends wait for profile/position verification and READY.
- Disconnect the Meshtastic node, connect APRS, and switch back to APRS in Settings.
  Confirm the Mesh service and phone
  GPS submissions stop; APRS settings, contacts, logs, and transmit switch are
  preserved, with fresh radio verification before transmission.
- Repeat both directions, including disconnected USB, denied permission, pending
  work, a locked screen, and an app restart. Check for competing serial owners,
  duplicate relay, inappropriate retries, stale gateway status, and lost settings.
- Stopping the phone's service does not stop autonomous node transmissions or erase
  its last position. Coordinate hardware and location sharing before each test.

### Different Meshtastic vendors and nodes

- Configure each node using the native Meshtastic app first; verify group name/key,
  channel indexes, role, region, and radio settings before attaching it.
- Select a recognized USB serial interface and record its VID/PID. Selection requires
  exactly one attached device with those IDs; recognition does not verify firmware.
  Other interfaces and vendors need separate qualification. Bluetooth is not supported.
- Confirm protocol identity and exact firmware, not merely USB recognition.
  Automatic repair and phone GPS submission support only `2.7.26.54e0d8d`; do not
  interpret a guarded refusal on another firmware as successful configuration.
- The saved intended profile can correct a newly attached supported node. Review it
  before connection; do not unintentionally copy another device's names/settings.
  Completed position settings may also be applied to a different verified compatible
  node. Pending changes and legacy backups remain node-bound and may block another
  node. Do not bypass that protection or erase data merely to make a test pass.
- Test discovery, receive, confirmed direct/group send, relay, supported configuration
  readback, reconnect, and position controls where allowed. Record unsupported
  combinations separately from failures of a supported combination.

### Messaging, positions, and lifecycle

- Verify actual RF reception in both directions using an independent receiving
  station. `USB_WRITTEN` and READY do not prove RF delivery.
- Test multi-recipient SMS/group fan-out, mixed recipient eligibility/failure,
  duplicate suppression, and reconnect without replaying old notifications.
- Verify public regular interval >=3600 seconds (43200 for router roles), public
  smart minimum >=300 seconds, and group regular/smart intervals >=60 seconds.
  Check rejection at the boundaries, all-channel precision selection, broadcasting
  off/on, and saved settings after profile save, reconnect, app restart, and node reboot.
- Measure real position cadence and movement-triggered broadcasts independently.
  Phone GPS updates, node acceptance, and RF broadcast are different outcomes.
- Exercise longer-running operation, screen lock, phone restart, denied/revoked
  permissions, USB loss, node reboot, interrupted configuration, and return to READY.
  Confirm failed or uncertain work stays visible without silent resend.

Public 300-second rejection and group channel 1 / 300-second regular / 60-second
smart-minimum readback after reboot/profile save/reconnect have already been checked
on the Samsung/Heltec V4 setup. The broader checklist above is still outstanding.

## Troubleshooting

- **No incoming SMS/RCS:** re-enable SMS permissions and EHN SMS ingestion Notification
  Access in Settings.
- **Inbound RCS remains unverified:** verify the RCS sender name exactly matches a
  contact.
- **APRS unavailable:** verify direct USB, the KV4P USB permission, service
  notification, and Radio safety state. Correct any reported configuration mismatch under
  **Gateway → Radio**; TX remains blocked until the state is `READY`.
- **APRS not acknowledged:** `SUBMITTED_TO_TNC` is not proof of RF reception.
- **Contact cannot receive:** confirm enabled state, messaging mode, selected route,
  and endpoint.
- **No participant position:** check that collection is enabled for the saved,
  approved contact and that the correct gateway is active. For Meshtastic, check
  the EHN group channel and node clock; for MeshCore, check whether the advert
  contains coordinates.
- **MeshCore requests disabled:** a valid response without coordinates disables
  requests for that contact. Check its firmware, telemetry permissions and
  location source, then reopen the contact and explicitly re-enable requests.
  Do not assume a timeout or missing position means the node is unreachable.
- **No movement event:** check the rule and both unknown-data opt-ins, then wait
  for a new eligible baseline and a later sufficiently different report. Stale
  or uncertain reports, coarse precision, and the five-minute cooldown can
  suppress an event. This is not a continuous tracking or safety system.
- **After restart:** queued/submitted work that cannot be proven remains uncertain and
  is not silently replayed.

