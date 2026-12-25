# Your own PC as the VPN server

VPN mode in Ozvia connects to any WireGuard server. This makes a Windows 11 PC at home one. Your phone then browses through your home connection.

> These steps have not been tested on a real home network yet. If something differs on your PC, trust WireGuard's own documentation.

**Check first**

- Your traffic leaves through your home ISP, so sites that are filtered at home stay filtered.
- Your home needs a public IP address. If your router's WAN address differs from what a "what is my IP" site shows, you are behind CGNAT and phones can't reach the PC. Ask your ISP for a public IP.

**On the PC**

1. Install WireGuard from [wireguard.com/install](https://www.wireguard.com/install/).
2. Add an empty tunnel named `ozvia`. Windows fills in its private key. Add the rest, and note the public key shown above the box:

   ```
   [Interface]
   PrivateKey = (keep the one Windows made)
   ListenPort = 51820
   Address = 10.7.0.1/24

   [Peer]
   PublicKey = (the phone's public key, from step 3)
   AllowedIPs = 10.7.0.2/32
   ```

3. Add a second empty tunnel named `phone`. Don't activate it. It only makes the phone's keys:

   ```
   [Interface]
   PrivateKey = (keep the one Windows made)
   Address = 10.7.0.2/32
   DNS = 1.1.1.1

   [Peer]
   PublicKey = (the public key of the ozvia tunnel)
   Endpoint = YOUR-PUBLIC-IP:51820
   AllowedIPs = 0.0.0.0/0, ::/0
   PersistentKeepalive = 25
   ```

4. Activate `ozvia`, then open PowerShell as administrator:

   ```powershell
   New-NetFirewallRule -DisplayName "Ozvia VPN" -Direction Inbound -Protocol UDP -LocalPort 51820 -Action Allow
   Get-NetIPInterface -AddressFamily IPv4 | Set-NetIPInterface -Forwarding Enabled
   New-NetNat -Name OzviaVpn -InternalIPInterfaceAddressPrefix 10.7.0.0/24
   ```

   If `New-NetNat` says "Invalid class", turn on the Windows feature **Virtual Machine Platform**, restart, and try again.

5. In your router, forward UDP port 51820 to this PC.

**On the phone**

Send the `phone` config to yourself in a private way (it holds a key), then in Ozvia open **VPN > Choose file**. Delete the file and the `phone` tunnel on the PC afterwards. Turn off Wi-Fi to test: Home should say **Connected**.

**Undo:** deactivate and delete the `ozvia` tunnel, remove the router rule, then `Remove-NetNat -Name OzviaVpn` and `Remove-NetFirewallRule -DisplayName "Ozvia VPN"`.
