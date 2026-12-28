# User Guide Update: Direct Mesh Relay

The gateway can relay a direct message between two Meshtastic contacts, or
between two MeshCore contacts, using EHN handles.

## Send a message

1. Select the appropriate gateway and connect its radio.
2. Ensure the sender and recipient are approved, verified, enabled contacts with
   the appropriate mesh transport. The recipient must be eligible for direct
   messages.
3. From the sender's node, send a **direct message to the gateway node**, for
   example:

   ```text
   @nas hello
   ```

4. The gateway sends the recipient a direct message identifying the sender:

   ```text
   @mary: hello
   ```

The sender's and recipient's node identities must be unambiguous. Messages
addressed back to the sender, already attributed messages, and duplicates are
not relayed.

## Meshtastic

The gateway uses the node's unique primary channel for the outgoing direct
message. The incoming packet needs a nonzero packet ID for duplicate protection.
The outgoing text, including the sender prefix, is limited to 233 UTF-8 bytes.

`RELAY_USB_WRITTEN` means the USB write completed; it does not confirm that the
recipient received the message.

## MeshCore

Both contacts must uniquely match the verified companion's complete node
inventory. The incoming message needs a nonzero sender timestamp for duplicate
protection. The outgoing text, including the sender prefix, must be ASCII and
no more than 133 bytes.

The gateway waits for the node's receive queue to clear before sending. If the
node does not become ready, the relay is blocked. `RELAY_ACCEPTED_LOCAL` means
the companion accepted the request; it does not confirm recipient delivery.

## Troubleshooting

Check the mesh log and Inbox for blocked or uncertain relay status. Confirm
contact approval, verification, node identity and direct-message eligibility.
The gateway does not automatically retry uncertain relay attempts; inspect the
status before sending again.

This feature has automated tests but still requires live radio testing.
