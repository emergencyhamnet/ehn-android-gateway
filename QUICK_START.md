# Quick start: install EHN Android Gateway

Get the app from GitHub, install it on an Android phone, and send a first message.
You do not need a GitHub account or any developer tools.

> **This is an alpha test version.** Do not rely on it for emergency or
> safety-critical communication.

## What you need

- An Android phone running **Android 10 or newer**.
- **One** supported radio:

  | Radio network | Hardware |
  |---|---|
  | APRS | KV4P HT (amateur radio license required to transmit) |
  | Meshtastic | USB Meshtastic node, already set up in the Meshtastic app |
  | MeshCore (experimental) | USB MeshCore **companion** node, already set up |

- A USB **data** cable or OTG adapter. Charge-only cables will not work.
- Mobile service with SMS, if you want to exchange messages with ordinary phones.
  Relayed messages are sent from your number, and your carrier's charges apply.

Attach the radio's antenna before powering it on.

## 1. Download the app

1. On the phone, open the
   [Releases page](https://github.com/emergencyhamnet/ehn-android-gateway/releases).
2. Under the newest release, open **Assets**.
3. Tap the file ending in **`.apk`**. You do not need the source code files.

<details>
<summary>Optional: check that the download is genuine</summary>

Download `SHA256SUMS.txt` from the same release. On a computer, run the command for
your system on the APK and compare the result with the value in that file. Upper or
lower case does not matter.

- Windows PowerShell: `Get-FileHash .\EHN-Android-Gateway-0.1.0-alpha1-debug.apk`
- macOS: `shasum -a 256 EHN-Android-Gateway-0.1.0-alpha1-debug.apk`
- Linux: `sha256sum EHN-Android-Gateway-0.1.0-alpha1-debug.apk`

If the values differ, delete the file and download it again.

</details>

## 2. Install it

1. Open the downloaded file from your browser or the **Files** app.
2. If Android asks, allow that app to **install unknown apps**, then go back.
3. Tap **Install**, then **Open**.

Android warns about any app installed from outside the Play Store. If it will not
install, see [Installation problems](#installation-problems).

## 3. Give it permission

In the app, open **Settings** and scroll down to **One-time setup**.

1. Tap **Enable SMS permissions** and allow them. Skip this if you will not use SMS.
2. Optional: tap **Enable SMS/RCS notification access** and turn on
   **EHN SMS ingestion**. This lets the app receive RCS chats from Google Messages.
   Android gives it access to all your notifications, so only turn it on if you need it.

### If Android says "Restricted setting"

Newer Android versions block these permissions at first for apps installed from
outside the Play Store. Try to turn the permission on once, then:

1. Open the phone's **Settings → Apps → EHN Android Gateway**.
2. Tap the **⋮** menu in the top corner and choose **Allow restricted settings**.
3. Return to the EHN app and try the permission again.

Menu names vary a little between phones.

## 4. Connect your radio

Close any other app that uses the radio, such as the Meshtastic app. Only one app can
use the USB connection at a time. Plug the radio directly into the phone, then follow
the steps for your radio. Tap **OK** whenever Android asks for USB access.

**Meshtastic**

1. In **Settings**, select **Meshtastic**, enter an EHN handle (a short name for this
   gateway) and tap **Save settings** at the bottom.
2. Under **Meshtastic USB device**, tap **Refresh USB devices**, select your node and
   save it.
3. In **Gateway → Config**, tap **Load current node values**, review them, then tap
   **Save intended profile**.
4. Wait for **READY** in **Gateway → Status**.

**MeshCore**

1. In **Settings**, select **MeshCore**, enter an EHN handle and tap **Save settings**.
2. Under **MeshCore USB device**, tap **Refresh USB devices**, select your node and
   save it.
3. Wait for **VERIFIED** in **Gateway → Status**.

**APRS with a KV4P HT**

1. In **Settings**, select **APRS**, enter your callsign and SSID, and tap
   **Save settings**.
2. In **Gateway → Radio**, enter the frequency and other settings for your station, tap
   **Save and apply safely**, and wait for **READY**.
3. Transmitting is off by default. Turn on **APRS Transmit Enabled** in
   **Gateway → APRS** only when your settings are correct and you are licensed to
   transmit. The app can then also transmit automatically, for example to acknowledge
   or relay messages.

## 5. Send a first message

1. Open **Contacts → Add contact**.
2. Turn on **Enabled for messaging**. Enter a contact name and an EHN identity such as
   `mary`, and choose **Individual**.
3. Under **Contact transport**, choose SMS or your radio network. Enter the person's
   phone number, APRS callsign, Meshtastic node ID or full MeshCore public key, then
   tap **Save contact**.
4. Open **Inbox** and type `@mary Hello from EHN`.
5. Tap **Send EHN message** and confirm if asked.
6. Ask the other person whether it arrived. For radio messages, a sent status does not
   prove that anyone received it.

To relay between networks, add one radio contact and one SMS contact. Either person can
then message your gateway starting with the other's name, for example `@mary On my way`.

You do not have to type in everyone's address yourself. People can ask to join instead,
as described next.

## 6. Joining your local EHN community

New participants can request registration simply by sending the word `register` directly
to the gateway using their existing radio or cellphone.

EHN automatically creates a provisional contact entry with the relevant network identity.
The gateway operator can then review the request, assign a username and approve messaging
permissions.

This avoids the need to manually enter telephone numbers, mesh node identifiers or lengthy
MeshCore public keys, making it considerably easier to establish and expand a local
messaging community.

**If you want to join**, send only the word `register`:

| Using | Send it to |
|---|---|
| Cellphone | The gateway phone's number, as a text message |
| APRS | The gateway's callsign and SSID, as an APRS message |
| Meshtastic or MeshCore | The gateway's node, as a **direct** message. Requests sent to a channel are ignored. |

**If you run the gateway:**

1. Open **Contacts** and tap the new entry. Its name starts with **Pending:** and it is
   marked **pending review**.
2. Check with the person that the request really came from them.
3. Replace the temporary contact name and EHN identity with their own, such as `mary`.
4. Choose **Individual**, **Group** or **Both**. If they used an RCS chat and the number is
   missing, enter it.
5. Tap **Approve**. Until you do, they cannot send messages through the gateway.
6. Tell them they are approved and what their username is. The app does not do this for you.

Radio requests appear only while that radio network is the active gateway. A MeshCore
request may take a little longer to appear, because the gateway's node must first have the
sender in its own contact list.

## Installation problems

| What you see | What to do |
|---|---|
| Play Protect warning | Check that you downloaded the file from this project's Releases page. If the warning offers **More details → Install anyway**, you can choose it. Some phones and regions block apps that request SMS access without offering this. |
| Installation blocked on a Samsung phone | Check **Settings → Security and privacy → Auto Blocker**. Turn it off to install, then turn it back on. |
| "App not installed" or a package conflict | A version signed with a different key may already be installed. **Uninstalling it deletes its contacts, messages and settings**, so ask for help first if you need them. |
| "There was a problem parsing the package" | Check that the phone runs Android 10 or newer, then download the file again. |
| Radio not found | Try another USB data cable, close other radio apps, then unplug and reconnect the radio. |

## Updating

Download the newer APK and install it over the existing app. Do not uninstall first, or
you will lose your contacts, messages and settings.

## More help

- [Full user guide](docs/EHN_Android_Gateway_Alpha_Documentation_v5/USER_GUIDE.md),
  including group messaging, location features and troubleshooting
- [Report a problem](https://github.com/emergencyhamnet/ehn-android-gateway/issues):
  include your phone model, Android version, radio and app version. Issues are public,
  so remove phone numbers, locations and channel keys from text and screenshots.
