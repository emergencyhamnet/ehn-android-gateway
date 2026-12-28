# User Guide Update: Daily Log Snapshots

Under **Settings > Local transport logs**:

- **Save daily log snapshots locally** enables automatic daily exports.
- **Daily SMS snapshot** selects SMS logs for export.
- **Daily gateway snapshot** selects APRS messages, Meshtastic logs and MeshCore
  logs for export, regardless of which gateway is currently selected.

The SMS and gateway switches work independently, and both require daily exports
to be enabled. Snapshots are saved separately in **Downloads/EHN Gateway Logs**.
The automatic APRS snapshot contains the Messages view. These switches control
exports, not log recording or the separate local database retention setting.

On upgrading, the new gateway switch retains the former **Daily APRS snapshot**
setting. If that switch was off, automatic Meshtastic and MeshCore snapshots
will also be off until the gateway switch is enabled.
