# Private Solus Pocket → NixOS sync

Solus writes Daily/, Audio/, and Summaries/ into the local folder you selected.
It has **no INTERNET permission**. The separately installed Syncthing-Fork does
the network work, only after you explicitly pair devices and configure it.
The in-app Settings > Desktop sync button opens the companion when installed and
shows Solus's own home-Wi-Fi match, not a claim of completed sync.

## Desktop (NixOS)
1. Review `solus-sync.nix`. Replace the example account and home paths with your local user and dedicated sync directory. If you
   already run Syncthing, merge the chosen settings rather than creating a
   second instance. It opens default Syncthing peer/discovery firewall ports;
   use only on your trusted stationary home LAN. For multiple interfaces or
   public networks, restrict the firewall to the trusted LAN interface.
2. Copy the module into /etc/nixos and add `./solus-sync.nix` to imports in
   configuration.nix. Create the destination: `mkdir -p ~/Documents/SolusSync/Notes`.
   If your flake tracks a Git repo, add the module to Git before rebuilding.
3. Run `sudo nixos-rebuild switch --flake /etc/nixos`.
4. Open http://127.0.0.1:8384/ on the desktop (the GUI listens only on loopback).
   Use the Actions menu to show your device ID. Pair only your own phone ID;
   verify IDs on both devices. Disable or remove any unwanted default folder.
5. Confirm global discovery, relaying, and NAT traversal are disabled.
   If local discovery does not work, set the paired device address to its
   private LAN IP (tcp://LAN_IP:22000). A DHCP reservation helps.

## Pixel (GrapheneOS)
1. Install the open-source [Syncthing-Fork](https://f-droid.org/packages/com.github.catfriend1.syncthingfork/)
   from a trusted source. Allow network and necessary folder access to that
   companion, not to Solus. Follow Android's Wi-Fi/nearby permission prompts
   for SSID matching. See https://github.com/researchxxl/syncthing-android.
2. Open the companion and pair the desktop device ID. On both devices verify
   that you accepted only the intended counterpart.
3. In Syncthing-Fork, add your exact existing local Solus directory, e.g.
   Internal storage/Documents/Solus. Share it with the desktop using one
   folder ID. Avoid adding your entire Documents or study-material directory.
4. Set phone folder type **Send Only** and desktop folder type **Receive Only**,
   with desktop path /home/your-user/Documents/SolusSync/Notes. This protects
   phone notes from automated desktop edits; the desktop has a read-only mirror of the encrypted vault. Enable file versioning on the desktop for historical copies.
5. Restrict the companion's run conditions to Wi-Fi and your allowed home
   SSIDs. Disallow cellular use. Disable global discovery, relays, NAT traversal
   and telemetry on the phone companion as well. Solus's home-location
   configuration is separate: mirror those same SSIDs in the companion.
6. At home, create a small test note, let the sync finish and verify it appears
   in Daily/ on NixOS. Disconnect from home Wi-Fi and confirm the companion
   pauses. Inspect the Syncthing UI for sync status, not merely the Solus label.

Syncthing uses peer authentication and encrypted transport, but the synchronized
0.2.3 vault contents remain ciphertext on the receiving desktop; legacy 0.2.2 copies may still contain plaintext. Keep the vault header with encrypted backups, and do not rename ciphertext files or edit them with older tools. Use
device encryption and restricted local access. Sync is not an independent
backup: deletions can propagate, so keep versioned or offline backups.
Do not sync the app-private model directory, signing key, passwords, or private
app settings. This setup is a personal one-way mirror. Change to send/receive
only if you actually want desktop edits synchronized back, after considering
conflicts and backups.

Docs: https://wiki.nixos.org/wiki/Syncthing
and https://docs.syncthing.net/users/config.html and
https://docs.syncthing.net/users/foldertypes.html.

The module is provided for you to review/apply; it was not applied to your
desktop or tested with your actual phone and Wi-Fi devices.
