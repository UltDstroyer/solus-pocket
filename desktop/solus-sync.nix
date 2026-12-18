# Import this module on the stationary NixOS desktop.
# It deliberately does not hard-code a phone's device ID or pair any unknown device.
{ ... }:
{
  services.syncthing = {
    enable = true;
    user = "your-user"; # Replace with the local desktop account
    dataDir = "/home/your-user/Documents/SolusSync";
    configDir = "/home/your-user/.config/syncthing";
    guiAddress = "127.0.0.1:8384";
    openDefaultPorts = true;
    overrideDevices = false;
    overrideFolders = false;
    settings.options = {
      globalAnnounceEnabled = false;
      localAnnounceEnabled = true;
      relaysEnabled = false;
      natEnabled = false;
      listenAddresses = [ "tcp://0.0.0.0:22000" ];
      urAccepted = -1;
    };
  };
}
