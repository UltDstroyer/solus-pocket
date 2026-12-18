# Solus Pocket privacy policy (draft; complete before publication)

Publisher: [publisher/legal name]
Privacy contact: [public contact address]
Effective date: [date of publication]

Solus Pocket is an offline-first Android app for personal notes, voice memos and reminders. It has no Internet permission, account system, ad network, telemetry or analytics in this release. It does not transmit user data to Solus servers.

When you explicitly record, Solus uses the microphone and stores the recording; it stops capture when the app is backgrounded. Text, audio, timestamps and generated summaries are retained as password-encrypted files in the directory you select. Optional imported language/speech models run on your device and receive only the input needed for the requested operation. Models, device-local settings, drafts and a pending queue use app-private storage. Custom Memory shortcut prompts and derived per-day memory-index shards (compact excerpts, tokens, tags and source metadata) are encrypted with the vault key in app-private storage. Index shards are excluded from Android backup and not synced into the selected folder. Dates and file sizes remain visible to the local filesystem. The latest answer and source excerpts remain in memory until replaced or the vault locks; the configurable inactivity/away lock defaults to ten minutes. No chat-response cache is saved to disk (explicitly requested daily/weekly summaries retain their existing encrypted cache).

Optional location reminders use Wi-Fi network names and connection state, which Android treats as location-sensitive. If enabled, Android location and background-location permission may be required; Solus does not obtain GPS coordinates or store physical addresses. Notification, boot and scheduling permissions support reminders. Screenshot protection is enabled by default, and Android may restrict overlays.

The selected folder may be accessible to other apps, file providers or synchronization tools you configure. Solus does not control independent third-party storage, keyboard or sync practices. No personal data is sold or shared by Solus itself. File contents in the selected Solus vault are encrypted. File names, dates, sizes, reminder settings and Wi-Fi identifiers remain visible to their respective storage systems. Optional strong fingerprint unlock uses the Android Keystore and biometric prompt; Solus does not receive fingerprints. A device-local preference remembers the last successful unlock method for each vault so the fingerprint prompt can open automatically on a later lock screen. Pending recording and processing files may temporarily exist unencrypted in Android-private storage. The publisher cannot reset a lost vault password. Deletion does not erase third-party copies.

You may change permissions in Android Settings, remove a dated note (original audio remains), or remove notes, audio and generated summaries in your file manager. Clear app storage to discard private settings, models, queues and pending work; back up wanted files first. Uninstalling does not delete the selected folder. Third-party copies must be managed separately.

Contact the publisher using the address above regarding privacy questions. This draft requires publisher/contact completion and validation against the eventual release, dependencies and applicable law before being used publicly.
