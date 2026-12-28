# EmergencyHam Network — Android Gateway
## Alpha user guide

**Early alpha release — documentation revision 5 — 28 December 2026**

This guide describes the current three-gateway development build of the EHN Android Gateway. Some features are still experimental. It is not the manual for the preserved pre-MeshCore APK dated 14 December 2026. This early release of the guide is provided to alpha testers. Use only the current APK and accompanying release notes supplied by the project, and check the feature list for that particular build.

> **Alpha software:** Intended for learning, experimentation and supervised testing. Do not rely on it as your sole means of emergency communication, personnel tracking or safety notification.

## Contents

1. [Introducing the Android Gateway](#1-introducing-the-android-gateway)
2. [Choosing your radio gateway](#2-choosing-your-radio-gateway)
3. [Installing and getting started](#3-installing-and-getting-started)
4. [APRS gateway](#4-aprs-gateway)
5. [Meshtastic gateway](#5-meshtastic-gateway)
6. [MeshCore gateway](#6-meshcore-gateway)
7. [Contacts and the EHN directory](#7-contacts-and-the-ehn-directory)
8. [Personal messaging](#8-personal-messaging)
9. [Group messaging](#9-group-messaging)
10. [Position reporting and collection](#10-position-reporting-and-collection)
11. [Location-based messages](#11-location-based-messages)
12. [Practical applications](#12-practical-applications)
13. [Operating and maintaining the gateway](#13-operating-and-maintaining-the-gateway)
14. [Troubleshooting](#14-troubleshooting)
15. [Alpha limitations and feedback](#15-alpha-limitations-and-feedback)

## 1. Introducing the Android Gateway

The EHN Android Gateway turns an Android smartphone into a self-contained local messaging system. Connect a compatible radio to the phone and use the EHN application to exchange messages between radio users and ordinary mobile phones.

Three alternative radio networks are supported: **APRS, Meshtastic and MeshCore**. You choose one radio gateway at a time. Cellular SMS acts as the second communications path; the phone can also serve as a local messaging console.

Unlike a simple radio-to-SMS bridge, EHN provides a local directory of approved participants, personal and group messaging, registration, delivery status, position collection and configurable location-based messages.

A participant can address another user by name, without needing to know their phone number, APRS callsign or mesh node address.

```text
@mary We have arrived at the campsite.
& Please check in before leaving.
```

An EHN Android Gateway is standalone. It does not require the full Raspberry Pi or Windows EHN Basestation, a central directory, or an Internet server. Local radio traffic can operate without Internet access. SMS requires available cellular service; RCS availability and notification handling depend on the phone's messaging service.

The phone does not connect all three radio networks simultaneously, and this alpha does not provide inter-basestation networking.

![Three radio options are alternatives, not simultaneous active connections.](docs/images/diagram-arch.png)

*Three radio options are alternatives, not simultaneous active connections.*

### What you can do

- Exchange personal messages between approved radio and SMS participants, or relay direct EHN-addressed messages between two contacts on the same active mesh network (new; automated coverage, with limited Meshtastic gateway-log evidence).
- Send a common group message across the selected radio network and eligible SMS contacts.
- Add contacts yourself or approve incoming registration requests.
- Use the phone's location to update or report your gateway position.
- Collect eligible position reports from consenting radio contacts.
- Generate local movement and proximity events, with optional addressed or group messages.
- Review messages, gateway activity and delivery outcomes in the application.

## 2. Choosing your radio gateway

You only need equipment for the network you intend to use. The other radio chapters can be skipped.

| | APRS | Meshtastic | MeshCore |
|---|---|---|---|
| Intended use | Amateur packet radio | Local LoRa mesh | Local LoRa mesh |
| Radio hardware | KV4P HT; experimental generic serial KISS TNC | Compatible USB Meshtastic node | Compatible USB MeshCore companion |
| Personal SMS relay | Both directions | Both directions | Both directions, experimental |
| Direct EHN mesh-to-mesh relay | Not part of this update | Same-network direct contacts; gateway log evidence available, recipient confirmation pending | Same-network direct contacts; live testing pending |
| Default group | Directed APRS messages to individual eligible members | One configured channel broadcast | One verified private channel broadcast |
| Radio contact identity | Callsign/SSID | Individual node ID | Full public key |
| Gateway position | Phone GPS beacon | Phone GPS to node; node controls broadcasting | Phone GPS to node; optional scheduled zero-hop adverts |
| Contact positions | Passive uncompressed APRS reports | Passive eligible group-channel packets | Passive position-bearing adverts; optional supported telemetry requests |
| Radio text limit | 67 characters; forwarded APRS text may be truncated | 233 UTF-8 bytes | 133 ASCII bytes |
| First setup | [APRS](#4-aprs-gateway) | [Meshtastic](#5-meshtastic-gateway) | [MeshCore](#6-meshcore-gateway) |

The EHN sender prefix is included in the transmitted text and consumes part of the radio limit. Use short messages, particularly on APRS and MeshCore.

Use appropriate radio equipment, frequencies and settings for your jurisdiction. For APRS, the licensed station operator must ensure that all transmissions, including automatic acknowledgements, relays and position beacons, are permitted. The application's controls assist the operator but do not constitute a determination of regulatory compliance.

### Equipment

For any gateway:

- Android phone capable of running the supplied APK and operating a USB host connection.
- A compatible radio and its appropriate antenna.
- Suitable USB data cable or OTG connection, as required by the phone and radio.
- A cellular service supporting SMS, if you intend to relay to mobile phones.
- A practical power arrangement for the intended duration of operation.

An older Android phone may make an inexpensive dedicated gateway. Compatibility, continuous charging arrangements and long-running background operation should be tested rather than assumed. A powered splitter caused KV4P reset/detach during testing; direct USB is the validated connection for that radio.

The following radio chapters show the actual development hardware for each option. The pictured powered USB accessories illustrate test arrangements only; use the direct connection for validated KV4P operation.

## 3. Installing and getting started

### Install the application

Obtain the intended APK from the EHN project and follow Android's prompts to install it. The intended alpha distribution is a directly installable APK rather than a production app-store release. The preserved earlier build is debug-signed and carries version 0.1.0-alpha1; a version label alone does not identify its contents. Confirm the filename and checksum against the installation instructions for the actual tester build. Use the three-gateway tester APK supplied by EHN when available; do not assume that an older APK includes these features.

Open EHN Android Gateway.

### Grant the permissions you need

In **Settings → One-time setup**:

1. Enable SMS permissions if you want to send and receive cellular messages.
2. For supported RCS notification ingestion, enable SMS/RCS notification access and select **EHN SMS ingestion**. Grant notification access only if you are comfortable with its scope.
3. Allow USB access when Android asks for permission to connect your radio.
4. For location services, grant precise location access when prompted. Leave position sharing off until you have deliberately configured it.

EHN processes incoming supported RCS notifications from Google Messages. It sends conventional SMS; it does not provide a native outgoing RCS session.

### Explore the five main screens

| Screen | Purpose |
|---|---|
| **Inbox** | Read conversations and compose EHN personal or group messages. |
| **SMS** | Review cellular permissions, service status and SMS/RCS events. |
| **Gateway** | View the selected radio's status, configuration, logs and manual radio controls. |
| **Contacts** | Manage users, registration approval, positions and location rules. |
| **Settings** | Select a radio gateway, configure its identity and group, and manage permissions, GPS and retention. |

![EHN Inbox with a fictional contact](docs/images/inbox-current.png)

*Inbox — the main place to send and receive EHN messages.*

![EHN Settings with a fictional callsign](docs/images/settings-current.png)

*Settings — options depend on the radio gateway currently selected.*

### Select and configure a radio

Connect the intended radio, select **Settings → Active gateway**, choose APRS, Meshtastic or MeshCore, and save. The setup procedure and readiness checks differ by radio; follow the corresponding chapter below.

![APRS selected in Settings](docs/images/aprs-selected.jpg)

*Example of active-gateway selection and the APRS station identity.*

The gateway service starts when EHN opens, subject to device availability and Android permissions. Its persistent notification indicates a foreground service, not guaranteed reception or uninterrupted operation.

### Your first messaging test

After following the radio setup chapter:

1. Add an approved radio contact representing a second, independently operating radio.
2. Add an approved SMS contact representing a separate mobile phone.
3. Verify their actual endpoint addresses and enable **Individual** or **Both** messaging.
4. From Inbox, send a short message to the radio contact using its EHN handle.
5. Confirm reception on the other radio. Send a reply.
6. From the separate phone, send an SMS addressed to the radio contact via the gateway phone. Then send a directed radio message addressed to the SMS contact.
7. Compare the receiving devices with the Inbox and transport logs.

Start with personal messaging. Enable group messaging and automated location services only after the basic paths work. For APRS, review contacts, traffic permissions and the operating configuration before enabling any transmission; eligible automatic relays may then transmit without a separate confirmation.

## 4. APRS gateway

APRS provides access to the established amateur radio packet network, using a callsign and SSID for addressing. EHN can exchange addressed messages, acknowledge supported incoming messages, distribute configured group messages and use APRS position reports.

### Connecting a KV4P HT

![APRS development setup: KV4P HT, antenna and Android gateway phone. The pictured power accessory is not required; direct USB is the validated arrangement.](docs/images/F02-1-APRS-test_hardware.jpg)

*APRS development setup: KV4P HT, antenna and Android gateway phone. The pictured power accessory is not required; direct USB is the validated arrangement.*

1. Configure the physical radio for your intended operating environment and connect an appropriate antenna.
2. Connect the KV4P directly to the phone's USB-C port.
3. In **Settings**, select **APRS** as the active gateway, enter the station callsign/SSID and save.
4. Grant USB access.
5. Open **Gateway → Radio**. Review the radio's reported settings and enter the intended configuration: transmit/receive frequency, bandwidth, CTCSS, squelch, power and KV4P transmit permission.
6. Check that the reported state matches the intended settings and the radio safety state is **READY**.

![KV4P radio status and safety state](docs/images/aprs-kv4p-radio-status.png)

*Radio status — connected hardware and reported settings.*

![KV4P stored radio configuration](docs/images/aprs-kv4p-radio-config.png)

*Intended configuration — verify all values for your station before enabling transmission.*

EHN automatically captures fresh radio state on connection, compares it with the stored configuration and attempts one corrective configuration write if required. A missing or failed verification, mismatch, timeout or disconnect keeps transmission blocked.

### Enabling APRS transmission

Open **Gateway → APRS** and review **APRS Transmit Enabled**. It defaults to off. Only enable it after checking the configuration, station identification and permitted traffic.

Both this operator switch and a verified **READY** KV4P radio state are required for EHN to transmit. This includes automatic ACKs, relays, group fan-out and beacons, not just manually composed messages. A disabled transmission switch does not prevent reception.

![APRS transmit and message controls](docs/images/aprs-controls.png)

*APRS controls — disconnected emulator example. The displayed values are not operating recommendations.*

### First APRS message

![APRS transmit confirmation](docs/images/confirm-aprs-tx.jpg)

*Review and confirm an APRS transmission; the example is a group route. The confirmation is not a delivery receipt.*

Add an approved contact using the exact callsign/SSID of your second APRS station. From Inbox send an addressed EHN message, review it and confirm transmission. Check the receiving station and observe whether an APRS acknowledgement is received. For a return message, address the gateway's callsign/SSID and include the EHN target in the body when relaying to a phone.

Example: `@steve Radio test complete`

APRS uses the configured station callsign/SSID as the gateway's effective sender identity. There is no separate APRS EHN handle.

APRS is public radio traffic: callsigns and position reports can be spoofed, and messages should not contain private or sensitive information. Operator approval is not cryptographic authentication. Only permit cross-network traffic when it is lawful for your station.

### Alternative: generic USB serial KISS (experimental)

For a separate TNC and transceiver, select **Generic USB serial KISS** under **APRS device**. Refresh and select the actual connected USB interface. Set the required baud rate, serial port index, data bits, stop bits and parity, then save and grant USB permission. KISS data port 0 is used without serial flow control.

Verify reception with the independently configured radio/TNC before enabling APRS TX and performing a controlled RF test. EHN cannot read back or verify its RF frequency, power or radio settings. Generic TX permission is stored separately from KV4P and is remembered when enabled; select the USB attachment again after detachment or process restart. Automatic ACKs or relays may then transmit without another confirmation.

Generic USB KISS has not yet been qualified with a non-KV4P TNC. Bluetooth and TCP KISS are not supported in this build. See the [technical reference](TECHNICAL_REFERENCE.md) for the detailed profile behaviour.

![Generic serial KISS setup](docs/images/APRS-General_basestation-status.jpg)

*Generic USB serial KISS selection and interface discovery. This screenshot demonstrates the configuration UI, not qualified RF operation.*

### APRS position options

The phone can generate its own APRS beacons and collect supported position reports from approved, consenting APRS contacts. See [Position reporting and collection](#10-position-reporting-and-collection) for setup and limitations.

## 5. Meshtastic gateway

The Meshtastic gateway connects EHN to an existing local LoRa mesh using a compatible, preconfigured USB node. Personal messages use individual node IDs; the EHN default group uses a selected Meshtastic channel.

### Prepare the node

![Meshtastic development setup: USB LoRa node, antenna and Android phone.](docs/images/F02-3-Meshtastic-test-station.jpg)

*Meshtastic development setup: USB LoRa node, antenna and Android phone.*

Use the native Meshtastic app to establish the intended region, LoRa settings, node identity, operating role and channels. For a private EHN group, configure a matching private channel on the participating nodes. The preferred starting point is a separate group channel rather than the public/default channel. An operator may publish a local community channel name and shared key to invite participation. A published key makes that channel accessible to anyone who has it; do not treat its traffic as confidential.

Disconnect the native app or any other application with USB serial access before using EHN. Background services can compete for the radio even after their screens are closed.

### Connect and verify

1. Disconnect any previous radio and connect the Meshtastic node directly over USB.
2. Select **Settings → Active gateway → Meshtastic** and save.
3. Under **Meshtastic USB device**, refresh, select the correct interface and save. Grant Android USB permission.
4. Open **Gateway → Config** and choose **Load current node values**.
5. Review the intended profile, including node settings, LoRa configuration and group channel name/key. The intended group key must decode to 16 or 32 bytes. Save the profile deliberately.
6. Inspect **Gateway → Status**. Wait for configuration checks to complete and **READY** to appear. If needed, select **Reconnect / refresh**.

Missing, mismatched or timed-out configuration readback blocks EHN-originated mesh text. A correctly verified profile is not proof that another radio is within reach.

Automatic profile repair and phone-GPS submission are currently restricted to firmware **2.7.26.54e0d8d**. For other firmware, correct settings using the native app and reconnect; do not bypass verification. A saved compatible profile may reconfigure or restart a newly attached node. Review the intended settings before changing devices.

![Select the actual Meshtastic USB interface and save the intended settings.](docs/images/meshtastic-setting.jpg)

*Select the actual Meshtastic USB interface and save the intended settings.*

![Meshtastic READY status with node identity, firmware and radio inventory.](docs/images/meshtastic-status.jpg)

*Meshtastic READY status with node identity, firmware and radio inventory.*

![Configuration readback: channel list and key type, not remote membership verification.](docs/images/meshtastic-channel-readback.jpg)

*Configuration readback: channel list and key type, not remote membership verification.*

![Intended profile excerpt: load current node values before reviewing and saving.](docs/images/meshtastic-intended-profile.jpg)

*Intended profile excerpt: load current node values before reviewing and saving.*

![Group channel name, Base64 key and Save intended profile](docs/images/meshtastic-community-channel.jpg)

*Group channel name and Base64 key field. Obtain the complete channel details from the local operator; the displayed example is truncated.*

### First Meshtastic message

Add and approve a second Meshtastic node using its individual node ID, such as `!1234abcd`. Do not use a display name or broadcast address.

- In Settings, set a Meshtastic EHN handle for the gateway.
- From Inbox, enter `@mary Hello from EHN`, review the recipient and confirm **Transmit once**.
- Verify the message on the destination device.
- From that device, send a direct message to the EHN node. To forward to a phone, address the approved SMS contact in the body, e.g. `@steve Hello from the mesh`.

Direct sends use the node's unique primary channel. The complete text, including any EHN sender prefix, must fit within 233 UTF-8 bytes. EHN rejects oversized mesh text rather than truncating it.

### Group channel

Under Settings, select the intended **EHN Meshtastic group channel (0–7)**; the default choice is 1. Ensure it corresponds to the verified radio profile and matching channel on participant devices. Changing the EHN selection by itself does not configure the radio.

Set contacts' messaging mode as described in [Group messaging](#9-group-messaging). EHN sends a single channel broadcast, not a separate mesh packet per group member.

![Meshtastic received channel messages](docs/images/meshtastic-channel-log.png)

*Channel log — emulator example. The channel number is the slot at the time of reception, not proof of its current configuration.*

### Position options

EHN can pass the phone's GPS to a compatible node and configure node position broadcasting, or passively collect eligible reports from approved mesh participants. See chapter 10.

## 6. MeshCore gateway

MeshCore provides another LoRa mesh option, using a USB **companion** node rather than a repeater as the connection to the phone.

The current MeshCore implementation is experimental. It supports personal messaging, private-channel group relay, signed-advertisement position collection, optional telemetry position requests and selected radio configuration controls.

### Prepare and connect the companion

![MeshCore development setup: USB companion node, antenna and Android phone.](docs/images/F02-2-meshcore-test-hardware.jpg)

*MeshCore development setup: USB companion node, antenna and Android phone.*

1. Prepare the companion node with the intended region/network radio settings and any required channels. Use the native MeshCore tools for configuration not offered by EHN.
2. Disconnect any previous gateway and connect the MeshCore USB companion.
3. Select **Settings → Active gateway → MeshCore** and save.
4. Under **MeshCore USB device**, select and save the actual USB interface. Grant USB access.
5. Open **Gateway → Status** and wait for **VERIFIED**.
6. Open **Gateway → Logs → Nodes** and wait for the full companion contact inventory. An incomplete list or ambiguous identity prevents direct messages from being safely routed.
7. Review the reported node values in **Gateway → Config**. If you elect to use the experimental radio profile, choose **Load current node values**, check the settings and save the intended profile. A saved profile must match the readback before EHN sends resume.

When an intended profile is saved, the gateway compares its node-specific configuration with fresh readback and attempts to restore mismatches. An interrupted or unsuccessful update needs operator review and retry; it is not automatically repeated. A different node requires its own profile. The configuration controls have not yet been verified against physical hardware in the source guide.

**VERIFIED** identifies a plausible companion protocol response, not RF delivery or verification of every setting.

![MeshCore USB interface selection](docs/images/meshcore-basestation-settings.jpg)

*Settings showing selected USB interface, EHN handle and private group alias.*

![MeshCore VERIFIED status: firmware, contact inventory, channels and group key match. This does not confirm RF delivery.](docs/images/meshcore-status.jpg)

*MeshCore VERIFIED status: firmware, contact inventory, channels and group key match. This does not confirm RF delivery.*

![MeshCore radio configuration](docs/images/meshcore-config-screen.jpg)

*Reported node radio parameters and Load current node values; the firmware is shown on the preceding status screen.*

### First MeshCore message

Enter a MeshCore-specific EHN handle in Settings. Add a contact using the other node's **full public key**, independently verified against that participant's device. The contact list must resolve the correct key uniquely.

Compose `@mary Hello from EHN` in Inbox, review and confirm the send. EHN adds the gateway sender prefix, which counts toward the **133-byte ASCII** maximum. Verify reception at the second node. To send a message back through EHN to an SMS contact, direct the message to the companion with a body such as `@steve Hello from MeshCore`.

A local acceptance status does not establish radio reception. Direct RF ACKs are not currently tracked. Loaded companion contacts are observations, not proof of current reachability or approved EHN users.

### Set up the private group

1. Under **Settings → Default group**, choose your intended private MeshCore channel. The choice **None** disables MeshCore group relay.
2. Under **Gateway → Config → Private group channel**, load the expected key from the connected node or enter it as Base64. Verify it and save. It must decode to 16 bytes.
3. Confirm that the other participants' channel settings match. Configure eligible SMS contacts as Group or Both.
4. Send a short `&` test and confirm actual reception from independent devices.

![MeshCore private group channel controls](docs/images/meshcore-group-key.png)

*Emulator example — no private channel key is shown.*

Public, hashtag and zero-key channels are excluded from EHN group selection. The app associates the group key with its node, channel slot and name and checks it before sending. It does not reconfigure the channel or verify other nodes' keys.

**Important:** anyone with the private MeshCore group key can potentially trigger group SMS forwarding; channel sender identity cannot independently be verified by the gateway. The operator may intentionally publish a community channel key so others can join. A published key is not an access-control boundary or a guarantee of confidentiality. If the key is public, enable group-to-SMS forwarding only when open participation is intended, and monitor or disable the route if necessary. Keep genuinely restricted channel keys private.

### Position options

The companion can advertise its stored position, optionally updated from the phone. It can also collect position-bearing advertisements and request compatible contacts' location telemetry with permission. See chapter 10.

## 7. Contacts and the EHN directory

The directory connects an EHN identity (a readable handle) to a specific radio or cellular address. It is entirely local to this Android installation. Each contact has one transport and one endpoint, not multiple alternative routes.

![EHN Contacts with a fictional example record](docs/images/contacts-current.png)

*Contacts — local directory records and registration approval.*

### Add a contact

Open **Contacts → Add contact** and enter:

| Field | Meaning |
|---|---|
| Display name | The person's name or descriptive label. |
| EHN identity | The unique local handle, without the `@` prefix, e.g. `mary`. |
| Transport and endpoint | SMS telephone number, APRS callsign/SSID, Meshtastic node ID or full MeshCore public key. |
| Messaging mode | Individual, Group or Both. |
| Enabled | Permits use of the approved contact; disable to withdraw access. |
| RCS sender name | Optional exact notification display name for an SMS contact. |

Check the address independently with the participant. An approved or verified record is an operator-managed trust decision, not proof that the sender cannot be impersonated.

SMS contacts always remain visible. Only contacts for the active radio are displayed; selecting another radio hides the previous radio's contacts without deleting them. Inactive radio contacts are skipped during group routing. Changing a contact's transport replaces its endpoint rather than adding a route.

![New contact form](docs/images/add-new-contact.jpg)

*A blank MeshCore contact form: enter the name, handle, messaging mode and endpoint.*

![Configured MeshCore contact](docs/images/configured-meshcore-contact.jpg)

*Example of a configured contact with position collection enabled.*

### Registration from a remote device

![Registration is reviewed locally before a contact is enabled.](docs/images/diagram-register.png)

*Registration is reviewed locally before a contact is enabled.*

A person can send the following message to the gateway:

```text
register
```

Use a directed radio message or SMS to the gateway, rather than a mesh channel broadcast. On MeshCore the sender must resolve uniquely in the companion inventory. A new pending record is disabled and unverified; it cannot route traffic.

In Contacts, open the pending request. Check the address and identity independently, enter the person's desired EHN name and messaging mode, then select **Approve**. The app enables and verifies the record. Repeated requests do not replace or automatically approve an existing contact. Meshtastic and MeshCore do not transmit registration replies in the current build.

![Pending MeshCore registration](docs/images/pending-registered-meshcore-contact.jpg)

*New registration is disabled pending operator review.*

![Contact controls: movement alerts, position requests and proximity rules. Enable only with appropriate participant consent.](docs/images/contact-editing-position.jpg)

*Contact controls: movement alerts, position requests and proximity rules. Enable only with appropriate participant consent.*

### RCS names

If an incoming Google Messages RCS notification exposes a name instead of a number, enter its exact displayed name in **RCS sender name**. Number matching takes priority. Ambiguous or unknown names remain in the SMS log rather than being forwarded.

## 8. Personal messaging

EHN's Inbox is the normal messaging interface. It uses the same addressing convention on all three gateways.

### Send a personal message

Open Inbox and enter:

```text
@mary Are you coming to the meeting?
```

Select **Send EHN message**. Review and confirm radio transmission when prompted. EHN looks up Mary's approved endpoint and uses the selected, available gateway or SMS path. A disabled contact, unknown destination or incompatible route cannot be used.

The gateway identifies its own messages using the active gateway's effective sender identity: APRS callsign/SSID, Meshtastic handle or MeshCore handle. Configure each mesh handle separately in Settings.

The handle is locally unique (case-insensitive), independent of the display name and radio address. Handles may contain letters, digits, hyphens, underscores and periods. There is no cross-transport fallback if a destination is unavailable.

The receiving participant should see the sender prefix with the message, for example:

```text
@steve: Are you coming to the meeting?
```

### Exchange messages from remote devices

![Both radio and cellular participants address EHN handles.](docs/images/diagram-personal.png)

*Both radio and cellular participants address EHN handles.*

Assume Mary has a radio and Steve has an ordinary mobile phone. Both have approved EHN contacts in the Android gateway.

1. Steve sends an SMS to the gateway phone: `@mary Are you back yet?`
2. EHN routes the message to Mary's radio.
3. Mary sends a directed radio message to the gateway: `@steve Yes, back safely.`
4. EHN forwards it to Steve by SMS.

On APRS, a recent SMS-to-APRS delivery can also establish reply context for an ordinary APRS reply from the known callsign. This expires after two hours and does not authenticate unknown senders. Using the explicit EHN target is the clearest option.

Once an approved route has been configured, eligible incoming relays can occur automatically without a fresh operator confirmation. Observe the APRS transmit enablement and other gateway checks in chapter 4; contact approval is not a substitute for lawful operating arrangements.

![EHN personal message composer](docs/images/basestation-send-message.jpg)

*Address a personal message by handle in the EHN Inbox.*

![Native MeshCore direct conversation with the EHN gateway; the last exchange shows a message addressed to an SMS contact and its reply. An Android volume overlay partly covers older traffic.](docs/images/meshcore-messaging.jpg)

*Native MeshCore direct conversation with the EHN gateway; the last exchange shows a message addressed to an SMS contact and its reply. An Android volume overlay partly covers older traffic.*

![Phone messaging history](docs/images/SMS-Trafic.jpg)

*Test conversation showing SMS and RCS activity and EHN sender labels; RCS involvement does not imply outgoing native RCS capability.*

![Independent APRS client: addressed radio-to-SMS test and returned SMS reply through the gateway.](docs/images/small-aprs-messages.jpg)

*Independent APRS client: addressed radio-to-SMS test and returned SMS reply through the gateway.*

![Native Meshtastic client: direct messages addressed to EHN contacts and a returned SMS reply. Delivery indicators describe the native message path, not the full relay.](docs/images/meshtastic-messages.png)

*Native Meshtastic client: direct messages addressed to EHN contacts and a returned SMS reply. Delivery indicators describe the native message path, not the full relay.*

### Direct messages between two contacts on the same mesh

![A newly implemented direct relay preserves sender attribution on the selected mesh.](docs/images/diagram-mesh.png)

*A newly implemented direct relay preserves sender attribution on the selected mesh.*

The gateway can now relay EHN-addressed direct messages between two approved Meshtastic contacts, or between two approved MeshCore contacts. This is a local relay on the one selected mesh; it does not connect Meshtastic and MeshCore simultaneously. The feature has automated test coverage. A development-device Meshtastic relay is recorded in the gateway Inbox and USB log; independent RF reception is not documented. MeshCore live qualification remains outstanding.

1. Select the appropriate mesh gateway and connect its radio.
2. Ensure sender and recipient are approved, verified, enabled contacts on that mesh, with unambiguous node identities. The recipient must be eligible for direct messaging.
3. From Mary's node, send a **direct message to the gateway node**, addressing the intended recipient in its body:

   ```text
   @nas hello
   ```

4. EHN sends Nas a direct message identifying the original sender:

   ```text
   @mary: hello
   ```

Messages addressed back to their sender, already attributed messages and duplicates are not relayed. Use short messages and include room for the sender prefix.

| | Meshtastic | MeshCore |
|---|---|---|
| Outgoing direct message | Unique primary channel | Both contacts uniquely match the verified companion's complete node inventory |
| Duplicate protection | Incoming packet ID must be nonzero | Incoming sender timestamp must be nonzero |
| Text limit including prefix | 233 UTF-8 bytes | 133 ASCII bytes |
| Local relay outcome | RELAY_USB_WRITTEN | RELAY_ACCEPTED_LOCAL |

MeshCore waits for the node's receive queue to clear before sending; if the node does not become ready, the relay is blocked. Neither local outcome proves recipient delivery. Check the mesh log and Inbox for blocked or uncertain attempts, confirm endpoint identities and direct eligibility, and inspect the receiving device before manually retrying. Uncertain relays are not automatically retried.

![Meshtastic same-network relay: Inbox shows incoming request and attributed outgoing message to @lilygo.](docs/images/mesh-mesh-inbox.jpg)

*Meshtastic same-network relay: Inbox shows incoming request and attributed outgoing message to @lilygo.*

![Matching gateway log: USB write completed; RF delivery is not confirmed. The receiving handheld does not support screenshots.](docs/images/meshtastic-to-mesh-log.jpg)

*Matching gateway log: USB write completed; RF delivery is not confirmed. The receiving handheld does not support screenshots.*

### Manual radio tests versus EHN messages

For MeshCore and Meshtastic, **Gateway → Status → Send** allows reviewed direct or channel text tests. Select the destination/contact or channel, review the raw text and select **Transmit once**. These controls do not perform the same addressing or relay functions as the Inbox composer. A raw Meshtastic manual send may appear in Inbox as an outgoing record.

Channel broadcasts do not use the individual directory contact list. Choose a channel deliberately; everyone able to receive and decode it may read the message.

### Understanding delivery

![MeshCore/SMS exchange in the EHN Inbox: the delivery and relay labels distinguish different transport outcomes.](docs/images/mescore-sms-inbox.jpg)

*MeshCore/SMS exchange in the EHN Inbox: the delivery and relay labels distinguish different transport outcomes.*

![MeshCore radio log: local companion acceptance and SMS submission do not establish destination delivery.](docs/images/mescore-log.jpg)

*MeshCore radio log: local companion acceptance and SMS submission do not establish destination delivery.*

![Matching SMS log: Android delivery callback contrasted with local MeshCore acceptance. Phone numbers are redacted.](docs/images/sms-logs.jpg)

*Matching SMS log: Android delivery callback contrasted with local MeshCore acceptance. Phone numbers are redacted.*

| Status or outcome | What it establishes |
|---|---|
| QUEUED | Accepted locally, awaiting submission. |
| SUBMITTED / SUBMITTED_TO_TNC | Passed to Android SMS or the TNC. Not proof of delivery. |
| USB_WRITTEN / RELAY_USB_WRITTEN (Meshtastic) | USB write completed. Not proof of node acceptance or RF reception. |
| ACCEPTED_LOCAL / RELAY_ACCEPTED_LOCAL (MeshCore) | Companion locally accepted the request. Not proof of RF reception. |
| ACKNOWLEDGED (APRS) | Matching APRS protocol ACK received. |
| DELIVERED (SMS) | Android/carrier delivery callback succeeded. Not proof that the person read it. |
| NO_ACK (APRS) | No matching APRS ACK before timeout. |
| FAILED / REJECTED | Submission failed or was rejected. |
| UNCERTAIN | Final outcome is unknown, such as an interrupted write. Check the receiving device and logs before retrying. |

The exact label depends on the gateway and action. Mesh RF delivery ACK tracking is not implemented here. Duplicate suppression can prevent repeated relays, and uncertain submissions are not silently replayed. Do not assume a message failed to arrive simply because the app has no delivery confirmation.

## 9. Group messaging

Groups let people using the selected radio technology and mobile phones share a conversation without everyone needing identical equipment.

This alpha supports one default EHN group, optionally with a configured alias. Set eligible contacts to **Group** or **Both**, approve and enable them. Select the appropriate radio group configuration in its gateway settings.

Send from Inbox, or from a permitted remote participant:

```text
& Please check in when you arrive.
```

A configured default-group alias (where supported) can also be used, for example `&FIELD Please check in`. Arbitrary named groups are not available in this build.

### How group delivery differs by radio

![APRS is directed per recipient; mesh group traffic uses a selected channel.](docs/images/diagram-group.png)

*APRS is directed per recipient; mesh group traffic uses a selected channel.*

- **APRS:** EHN sends an individually addressed APRS packet, with a distinct message ID and ACK state, to each eligible APRS member and individual SMS to eligible phone members. An incoming APRS group message can fan out to other eligible radio and SMS members, excluding its source; it is not a shared APRS group broadcast.
- **Meshtastic:** EHN sends one broadcast on the configured group channel plus individual SMS to eligible group contacts. An eligible inbound group-channel message is forwarded to SMS, not rebroadcast onto the mesh. Explicit personal addressing takes precedence over group text.
- **MeshCore:** EHN sends one broadcast to the verified private channel plus individual SMS. Incoming messages on that channel can trigger SMS fan-out. Anyone with its key may be able to trigger this behaviour. If the community key is openly published, treat the group as open participation and enable SMS forwarding only if that is intended.

Messages to individual recipients are subject to the relevant permissions and transmit checks. Mesh channel membership determines who can receive a broadcast; the EHN directory cannot prevent another node on the same channel from reading it. On Meshtastic and MeshCore, unapproved or unrelated traffic is normally log-only, subject to the stated MeshCore private-channel trust exception.

One group send may succeed for some recipients and fail for others. Check individual SMS outcomes and radio logs rather than assuming everyone received it or resending the entire group.

![Native MeshCore private-channel conversation, including a group message originating from SMS. Earlier traffic also includes messages from the full EHN system.](docs/images/meshcore-private-group-messages.jpg)

*Native MeshCore private-channel conversation, including a group message originating from SMS. Earlier traffic also includes messages from the full EHN system.*

![Group send review showing independent destination outcomes. The group result does not guarantee delivery to every recipient.](docs/images/Basestation-group-send.jpg)

*Group send review showing independent destination outcomes. The group result does not guarantee delivery to every recipient.*

## 10. Position reporting and collection

EHN distinguishes **the gateway's own position** from **positions received from other participants**. Both are optional and can be used for local location-based services.

### The phone's own position

![Phone GPS, received participant positions, and reporting are distinct functions.](docs/images/diagram-position.png)

*Phone GPS, received participant positions, and reporting are distinct functions.*

Open **Settings → Basestation Settings → Phone GPS**. Grant precise location permission if required and select **Refresh GPS**. Check the displayed position, provider, accuracy and fix age.

A location update does not itself transmit a radio position. The phone requests shared updates approximately once a minute while a relevant service or rule is enabled and running. Android may delay or suspend background location work; reopen the app if necessary.

![Phone GPS settings: location, fix age, accuracy and Refresh GPS. Precise coordinates are obscured.](docs/images/phone-gps-status.jpg)

*Phone GPS settings: location, fix age, accuracy and Refresh GPS. Precise coordinates are obscured.*

### Report the gateway position using APRS

With APRS active:

1. In Settings, enable APRS beaconing only if intended; choose the interval, maximum fix age and confirm position sharing.
2. Refresh the phone fix.
3. Use **Gateway → Status → Beacon now** for a controlled test.
4. Check an independent APRS receiving station.

Scheduled beacons require a sufficiently fresh fix and permitted APRS transmission. SmartBeaconing is not implemented in the APRS gateway.

### Report the gateway position using Meshtastic

With Meshtastic active, open **Gateway → Config**. **Use phone GPS for this node** is off by default. Enable it only after checking the phone position and node profile. The gateway submits fixes no more than two minutes old on supported firmware when READY, position settings are readable and fixed position mode is off.

The node may broadcast the supplied fix according to its own settings. Choose **Position broadcasting**, the public/default channel or the separate verified EHN group channel, precision, regular interval and optional smart-broadcast controls. Review and save/apply the intended position settings, then wait for fresh verification.

| Position channel | Minimum regular interval | Minimum smart interval |
|---|---:|---:|
| Public/default channel 0 | 3600 s (1 hour); 43200 s for router/router-late roles | 300 s (5 minutes) |
| Separate EHN group channel 1–7 | 60 s | 60 s |

These are application-enforced lower bounds, not recommended broadcast rates. Select a sensible interval for channel capacity and privacy. Smart broadcasting depends on movement and node behaviour. The application can change settings and the node may restart. Automatic restoration and GPS sync currently target firmware 2.7.26.54e0d8d.

Turning off phone GPS sync stops new updates; it does not erase the position stored on the node or stop its autonomous broadcasts. Use the position-broadcast controls to disable sharing, and independently verify RF behaviour.

![Phone GPS sync and broadcast channel selection, including the node-reported interval.](docs/images/meshtastic-position-channel.jpg)

*Phone GPS sync and broadcast channel selection, including the node-reported interval.*

![Regular/smart intervals, precision and Save and apply position settings. The node reports these settings are already current.](docs/images/meshtastic-position-intervals.jpg)

*Regular/smart intervals, precision and Save and apply position settings. The node reports these settings are already current.*

### Report the gateway position using MeshCore

With MeshCore active, in **Gateway → Config**, optionally enable **Use phone GPS for this node**. With a verified companion and precise permission, EHN updates the node with a fix no more than two minutes old. After the first update it requires at least five minutes and 100 m movement before another update.

Updating the node's stored position does not itself send an advertisement. Check the node's advert-location setting and use **Review zero-hop advert** to confirm a manual test. You can separately enable **Send scheduled zero-hop adverts** with intervals of 5, 10, 15, 30, 60, 120 or 1440 minutes (default 10). The first scheduled attempt waits one full interval; the feature is off by default.

The schedule uses the node's position, which could come from its own GPS or phone sync. EHN cannot establish the age of the node's internal GPS fix. The node must be verified with advert-location enabled; reconnect to refresh that setting. Adverts may publicly expose coordinates. Disabling phone sync does not erase the node's saved coordinates.

### Collect positions from radio participants

1. Select the participant's radio gateway.
2. Obtain their agreement to location collection and verify their directory endpoint.
3. Open their saved approved/enabled contact, select **Collect [gateway] positions** and save.
4. Arrange for an eligible report to be received. Reopen the contact to view its last reported coordinates and time.

| Gateway | Eligible report |
|---|---|
| APRS | Supported uncompressed position packet from the exact callsign/SSID. Compressed, Mic-E, object and some other formats are not yet supported. |
| Meshtastic | Live eligible RF position packet on the verified separate EHN group channel (1–7), with usable reception time. Public channel 0, MQTT and cached node snapshots are not accepted. |
| MeshCore | Signed raw received advertisement containing coordinates, from the contact's full public key; cached node inventory coordinates are not used. |

![Position display for an actual test contact; coordinates obscured. Last reported position is not proof of present location.](docs/images/meshtastic-settings-position.jpg)

*Position display for an actual test contact; coordinates obscured. Last reported position is not proof of present location.*

Collection is off by default. Position reports do not create new contacts, become Inbox messages or automatically forward to SMS. The latest eligible position is retained locally until replaced or deleted; there is no position history. Disabling collection or changing the endpoint removes saved position data and associated rules as applicable. Previous transmissions, logs or exports may still contain positions.

Receipt time and GPS fix time are not the same. A new packet may contain stale coordinates, and accuracy may be unknown. Never treat a position report as proof of a person's whereabouts.

### Scheduled MeshCore position requests

MeshCore can also request location telemetry from a consenting, compatible contact. This is independent of passive advertisements.

Open the saved approved contact, enable position collection and **Enable position requests**, choose an interval (5, 10, 15, 30, 60, 120 or 1440 minutes) and save. The participant's node must support and permit the required telemetry. The companion inventory must be complete and unambiguous.

![MeshCore contact position request controls](docs/images/meshcore-position-polling.png)

*Example — a fictional contact with the request settings not yet saved.*

The first eligible request may occur immediately. Requests are spaced by at least one minute across the gateway and five minutes per contact. Missed requests are not replayed.

A valid telemetry response without position disables requests for that contact. Check the remote device's telemetry permissions and GPS/firmware support before explicitly re-enabling them. An uncertain interrupted request also pauses requests pending operator review. A timeout is not proof that the node is unreachable or that telemetry is disabled.

Some firmware requires an active GPS sensor for location telemetry even if its adverts contain a fixed position. In such cases, passive adverts may still supply a position. Do not unnecessarily poll nodes; use an appropriate interval and respect participant consent.

## 11. Location-based messages

Location services can generate local events or send ordinary EHN messages when configured conditions occur. Start with local events and test the rule before enabling automatic delivery.

### Movement alerts for a contact

![The movement threshold is evaluated against eligible observations, with cooldown and freshness checks.](docs/images/diagram-movement.png)

*The movement threshold is evaluated against eligible observations, with cooldown and freshness checks.*

Open an approved contact with position collection enabled and turn on **Movement alert**.

- Set a movement threshold: 25–5000 m; the default is 100 m.
- To use automatic messaging, enter an EHN-addressed message, for example `@steve We are on the move`. Existing alerts without a message remain local-only.
- Review the unknown-accuracy and unknown-fix-time options. Both can allow misleading reports; if left off, a position with missing information may not qualify.
- Save the contact and wait for a fresh eligible report to establish its baseline. A subsequent sufficient change produces the movement event.

Only new eligible reports are evaluated. Reports older than one hour, future reports and repeated/older known fixes are excluded. The minimum between alerts is five minutes; after a gap over 24 hours or a rule change, a fresh baseline is required.

![Earlier movement rule settings](docs/images/movement-rule-controls.png)

*Earlier emulator example — the unknown-data controls are off. Use the current controls described above to enter an optional addressed message.*

### Proximity rules: arriving or leaving

![Rules can emit local events and optionally send independent entry and exit messages.](docs/images/diagram-proximity.png)

*Rules can emit local events and optionally send independent entry and exit messages.*

Proximity rules compare a position with a fixed place, or compare a contact with the gateway phone.

| Monitor | Reference |
|---|---|
| Phone/gateway | Fixed location |
| Approved contact | Fixed location |
| Approved contact | Current phone position |

For the phone, go to **Settings → Basestation Settings → Phone GPS → Location messages → Add location rule**.

For a contact, open its saved approved record with position collection enabled, then **Proximity rules → Add proximity rule**.

1. Give the rule a descriptive name.
2. Choose the reference. For a fixed place enter decimal latitude and longitude, separately or as a comma-separated pair.
3. Set radius (25–50,000 m) and maximum position age (default 300 s, allowed 10–86400 s).
4. Enable **Enable location messages** for the phone or **Enable local rule** for the contact and save.
5. Confirm an initial eligible observation has established a baseline. It does not generate an entry/exit message.

![Phone GPS location message settings](docs/images/basestation-location-messages.png)

*Emulator example — location messages disabled, no phone fix.*

An entry occurs when a later eligible position reaches or enters the radius. Exit includes a margin of 10% of the radius (minimum 10 m, maximum 100 m) to reduce boundary oscillation. Where uncertainty is known, the position must be clearly on the appropriate side. In contact-to-phone rules, both positions must be sufficiently fresh.

### Enable automatic entry and exit messages

The **Send** switches for entry and exit are independent and off by default. For example, a rule for a campsite could use:

```text
Entering: @steve We have arrived at the campsite.
Leaving:  & We have left the campsite.
```

Set the minimum message interval (new rule default 60 seconds; 0 means no interval). A transition during this interval appears locally but is not queued for later sending. Save, then test with controlled movement or eligible reports.

An enabled automatic message is queued for up to ten minutes and attempts delivery through eligible contacts and the normal gateway checks. Editing/deleting a rule cancels pending messages; expired items are not newly submitted. The local rule shows its latest event and recipient/action outcome. An uncertain submission is not automatically repeated.

![Proximity rule editor: enable the rule, choose a fixed location or phone reference, and set the radius.](docs/images/proximity-reference.jpg)

*Proximity rule editor: enable the rule, choose a fixed location or phone reference, and set the radius.*

![Independent entering/leaving messages, minimum interval, unknown-fix-time option and Save rule. Empty fields are illustrative, not a completed or tested rule.](docs/images/proximity-message-actions.jpg)

*Independent entering/leaving messages, minimum interval, unknown-fix-time option and Save rule. Empty fields are illustrative, not a completed or tested rule.*

### What location alerts cannot do

These services evaluate observations, not continuous tracking. Sparse reports may miss an entire entry/exit. Position noise, old fixes, clock errors and unknown accuracy may cause inaccurate events. Phone background operation can be interrupted. An unavailable or stale reference may establish a new baseline rather than produce a transition. Map selection, contact-to-contact proximity and continuous tracking are not implemented. Local events are displayed in the application rather than issued as Android system notifications.

### Future development: offline participant mapping

EHN is also investigating an offline map display for the phone and authorized participants' last-known positions. The intention is to install a local map region before deployment, then display names, position freshness and radio sources without an Internet connection. Operators would be able to select a contact and compose a message, with potential future support for visualizing proximity areas.

A separate emulator proof of concept has successfully displayed a limited offline map and simulated positions, but it is **not part of the Android Gateway application described in this guide**. There is no operational Map tab, region manager, or map-based position rule editor in this build. The renderer and package format are still under evaluation. The current contact position views and numerical rule setup remain the supported workflow.

## 12. Practical applications

The following are suggested experiments, not qualified emergency services.

### Club APRS messaging

Set up the KV4P with a licensed amateur station and create a directory of participating operators and appropriately permitted cellular contacts. Exchange approved personal messages, then test directed fan-out to a small club group. Check APRS acknowledgements and destination reception. Experiment with an agreed position rule to notify an event coordinator.

### Community mesh-to-SMS gateway

Use an existing Meshtastic or MeshCore network and an older Android phone with SMS service. Register a few consenting local mesh users and relatives with ordinary phones. Test a personal message and reply, then a default-group announcement. For MeshCore, decide whether the group is restricted or open to anyone with the published community key before enabling SMS forwarding.

### Local activity or search exercise

In a controlled training exercise, consenting participants use the selected mesh network to report positions and check in with a local coordinator. A contact proximity rule can generate a test arrival notification, or a movement alert can report a change to a named operator. Independently verify positions and keep the exercise's normal communications arrangements in place.

### What if Internet access fails?

Test direct local radio messaging without Wi-Fi or mobile data, while retaining any available SMS service. A local radio conversation need not depend on a cloud server, but cellular connectivity, phone power and radio coverage remain dependencies. A failover test is a useful way to understand these boundaries.

## 13. Operating and maintaining the gateway

### Switching radio networks

Disconnect the existing radio, connect the new one, select its gateway in Settings and save. Follow the relevant connection and verification chapter again. The previously selected service should stop; autonomous radio behaviour is independent of the application. Direct USB is the current radio connection approach.

Contacts and settings for the other radio remain stored but inactive. Review the intended profile, identity, sharing settings and transmission controls each time. Selecting saved settings may lead to node reconfiguration or resumed automatic GPS updates. Broader switching and reconnect qualification remains outstanding.

Only one application should own the radio's USB connection. Saved MeshCore/Meshtastic USB vendor/product IDs reconnect only when exactly one matching interface is present; IDs do not prove firmware or device identity. Reselect when necessary. Generic KISS requires selecting the actual attachment again.

### Logs and exports

| Screen | Information |
|---|---|
| Inbox | EHN conversations and local message outcomes |
| SMS → Log | SMS/RCS activity, unknown or skipped senders |
| APRS Gateway → Logs | Full, Position and Messages views |
| Mesh Gateway → Logs | Nodes, Log and Channels |

![APRS log view selector](docs/images/aprs-logs.png)

*APRS log example with no traffic. The views filter different types of activity.*

The mesh Nodes view shows observed/cached contacts rather than live proof of reachability. Gateway logs record app-visible activity, not a complete radio capture. The mesh Log displays the latest 200 events; stored retention is configurable.

Where offered, use **Save last 24 hours** to export the selected log as CSV into `Downloads/EHN Gateway Logs`.

### Automatic daily log snapshots

![Daily SMS and gateway exports are independently selectable; database retention is separate.](docs/images/diagram-logs.png)

*Daily SMS and gateway exports are independently selectable; database retention is separate.*

Open **Settings → Local transport logs**:

- **Save daily log snapshots locally** — enables automatic daily exports.
- **Daily SMS snapshot** — selects SMS logs for export.
- **Daily gateway snapshot** — selects APRS Messages, Meshtastic logs and MeshCore logs, regardless of which radio gateway is currently selected.

The SMS and gateway switches operate independently; both depend on the master daily-export switch. Snapshots are saved separately in `Downloads/EHN Gateway Logs`. The APRS automatic snapshot contains the Messages view.

These controls select exports, not log recording or the separate local database retention setting (1, 7, 30 or 90 days). Exports remain local and are not uploaded automatically.

On upgrading, the gateway snapshot switch inherits the former **Daily APRS snapshot** setting. If it was off, automatic Meshtastic and MeshCore snapshots remain off until the gateway switch is enabled.

![Local transport log controls: independent SMS and gateway snapshot switches, master export switch and retention. Here the master switch is off.](docs/images/daily-log-settings.jpg)

*Local transport log controls: independent SMS and gateway snapshot switches, master export switch and retention. Here the master switch is off.*

### Privacy and operator control

- Approve contacts only after checking their endpoint and intended use.
- Disable or remove contacts that should no longer be eligible.
- Publish only channel keys intentionally designated for community access. Keep restricted keys private; direct addressing does not itself guarantee confidentiality.
- Minimize collection and transmission of location information. Obtain consent and check automatic settings before changing hardware.
- Radio node broadcasts can continue after the EHN app stops; configure the node itself appropriately.
- For licensed amateur operation, review both direction and content of traffic and retain control of automatic transmissions. Turn APRS transmission off when necessary.
- Protect access to the phone and its logs. Do not publish restricted keys, real contact details, private message contents or precise coordinates without permission.

## 14. Troubleshooting

| Symptom | What to check |
|---|---|
| No USB device | Data cable/OTG, USB permission, correct selected protocol and interface; stop competing radio apps and their background services. |
| APRS RX works but TX blocked | Intended vs current radio state, READY status, KV4P permission and APRS Transmit Enabled. |
| APRS submission but no ACK | Check RF independently, callsign/SSID, coverage and logs; no ACK is not proof of non-reception. |
| Meshtastic not READY | Load/check profile, channel and radio settings; reconnect. Correct unsupported firmware in the native app. |
| MeshCore direct message blocked | Complete companion inventory, unique full contact key/prefix match, active compatible profile. |
| Same-mesh direct relay blocked | Check sender and recipient approval, verification, enabled state, unique identities, recipient direct eligibility, nonzero duplicate-protection ID/timestamp and length. MeshCore also needs the receive queue to clear. Consult Inbox and mesh logs before retrying. |
| MeshCore group blocked | Private channel selected, expected key saved, slot/name/key match. Public channels are excluded. |
| Missing daily snapshots | Enable the master daily-export switch and the desired SMS/gateway switch. Check Downloads/EHN Gateway Logs; the gateway switch applies to all three radio logs, not only the selected radio. |
| No incoming cellular message | SMS permissions or supported Google Messages notification access; cellular service and sender mapping. |
| RCS cannot find sender | Verify exact notification name and resolve ambiguity. |
| Contact cannot receive | Approved, verified, enabled, mode Individual/Group/Both, correct endpoint, active gateway and message length. |
| Group partially delivered | Check each SMS outcome, radio channel and relevant logs; avoid blindly resending. |
| Position missing | Consent and collection enabled, correct gateway and compatible report; Meshtastic group/clock, MeshCore advert location/raw notifications. |
| MeshCore polling disabled | Check remote telemetry/GPS support and previous outcome; explicitly re-enable after review. |
| No movement/proximity event | Check enabled rule, freshness, baseline, unknown-data options, actual movement, boundary margin and cooldown. |
| Automatic event but no message | Check the relevant Send switch or movement message, valid destination, enabled route, expiry and outcome. |
| After interruption or restart | Check the connection and logs. Some work remains uncertain and is not automatically repeated. |

If an unexpected hardware or firmware combination remains blocked, record it as an alpha test result rather than bypassing verification or clearing the app's data.

## 15. Alpha limitations and feedback

The current build contains working and experimental functionality; feature existence does not establish that every hardware combination has been tested.

- **APRS:** KV4P direct USB is the primary validated connection. Generic serial KISS is experimental; non-KV4P hardware has not yet been qualified. KV4P-to-KV4P RF decoding was unreliable in testing. Use an independent analog APRS receiver for verification.
- **Meshtastic:** the README reports testing on a Samsung phone with a Heltec V4 and a RAK node using firmware 2.7.26.54e0d8d. Public 300-second rejection, group channel 1 at a 300-second regular interval and 60-second smart minimum, and persistence through profile save/reconnect were verified. Autonomous position cadence, multi-recipient relay, other hardware/firmware and extended reconnect/locked-screen operation require further testing.
- **MeshCore:** the README records operator-confirmed direct registration, direct/public/private-channel sends, direct Inbox reception and sends, and SMS-to-MeshCore direct delivery. Group messages reached Inbox and SMS; SMS group messages reached the private channel; Inbox group sends reached both. A zero-hop advert was accepted locally, but RF reception was not confirmed. An APRS position and a signed MeshCore advertisement position were confirmed; a MeshCore manual location request produced a no-position response in one configuration and a position-bearing response in another. The operator reported scheduled MeshCore polling worked as expected. Reconnect and physical validation of the experimental radio profile remain outstanding.
- **Same-mesh direct relay:** automated tests cover the new Meshtastic-to-Meshtastic and MeshCore-to-MeshCore EHN-addressed relay; the new Meshtastic gateway Inbox and log document an actual USB relay submission, not independent RF reception. Independent endpoint delivery and MeshCore live RF qualification remain outstanding.
- **Position events:** movement, fixed-location and phone-to-contact proximity rules passed simulated tests according to the README. Live APRS phone-to-contact entry/exit tests were reported by the operator, but individual delivery outcomes were not independently inspected. Automatic movement messaging has not yet been qualified on live radio or SMS. A received Meshtastic position packet was confirmed over serial; autonomous over-the-air beaconing is not verified.
- **General:** only one radio gateway is active at a time. Arbitrary named groups, sensor sink delivery, inter-basestation operation, offline maps, contact-to-contact proximity, Bluetooth and TCP KISS are outside the current guide's supported functionality. RCS ingestion depends on notification behaviour.

### Help us improve EHN

We welcome trials by amateur radio clubs, mesh users and individual experimenters.

Start with a phone, a supported USB radio and a small set of consenting local participants. Test:

- Personal messages in each direction.
- Same-mesh direct relay between two separate contacts for each mesh gateway; confirm reception and duplicate protection.
- Default group messages and partial delivery outcomes.
- Daily SMS and all-gateway log exports, including gateway switching and upgrade from the old APRS snapshot control.
- Registration and contact permissions.
- Position reports and optional location rules.
- Reconnection, power interruptions and locked-screen operation.

Report what you expected, what happened, which radio/firmware and Android version you used, the APK build identifier, and reproducible steps. Redact private data from screenshots and logs.

The companion [alpha testing checklist](ALPHA_TESTING.md) contains specific qualification procedures. The [technical reference](TECHNICAL_REFERENCE.md) preserves detailed implementation notes from the original guide for advanced troubleshooting and development.

Learn more about the project at [emergencyham.net](https://emergencyham.net).

---

*Screenshot note: This guide includes development-device captures and earlier emulator examples. Long configuration screens are shown as focused excerpts. Community channel keys may be intentionally shared by their operators; restricted keys and personal information should not be disclosed without permission. Example frequencies and channel choices are not operating recommendations.*
