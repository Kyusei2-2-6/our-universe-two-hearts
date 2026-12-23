# Deyandary Native Remote Access

## Product decision

Phone Link is being rebuilt as a native Android capability inside Deyandary. The previous Termux/Node.js/PM2/Cloudflare/ScreenStream stack and rotating Gist endpoint are historical reference material only; they are not runtime dependencies of the new remote-access data plane.

The target is one trusted partner account accessing two explicitly enrolled owner devices (Black Shark 1 and Infinix Note 8) with three capabilities:
- live screen viewing;
- remote interaction, only after the owner enables Android AccessibilityService and grants per-session consent;
- browsing/transferring files inside a folder explicitly approved by the owner.

## Implemented native components

### Device identity and trust
- Android Keystore-backed P-256 device identity; private key is non-exportable.
- Device enrollment and revocation records scoped to the shared Universe.
- Five-minute, server-verified pairing with two-sided signatures and ephemeral key exchange.
- Pairing state and ephemeral secrets are protected at rest by Android Keystore.
- Active pairing and current Universe membership are re-checked by backend functions.

### Connection and transport
- Authenticated Supabase Edge Function signaling for SDP/ICE only.
- Native WebRTC PeerConnection with an ordered, reliable DataChannel.
- Encrypted session frames using directional AES-256-GCM keys derived from the verified pairing transcript.
- Short-lived TURN REST credentials with per-device issuance limits and audit records.
- DataChannel send buffering is bounded; unsent secure frames roll back their sequence so retries do not create gaps.
- The foreground agent keeps the session alive when the Phone Link screen is not visible.

### File access and transfer
- Android Storage Access Framework folder grant; no broad storage permission.
- Remote directory listing, download, and upload over the encrypted P2P DataChannel.
- Downloaded files are written to a Received folder inside the approved tree.
- Chunked transfer uses bounded 128 KiB chunks, sequence checks, a 100 MiB per-file limit, and cleanup of incomplete files.

### Live screen
- MediaProjection capture after explicit Android system consent.
- Foreground service declares and activates the mediaProjection type only for the screen-sharing session.
- Frames are scaled and JPEG encoded, then sent through the encrypted P2P DataChannel; they are not stored or relayed through Supabase.
- Capture stops when the owner stops sharing, Android revokes projection, or the remote agent disconnects.

### Remote control
- AccessibilityService must be enabled manually by the device owner in Android Settings.
- A second in-app per-session consent switch is available only while screen sharing is active.
- Supports normalized tap/swipe gestures, Back/Home/Recents, and focused text entry.
- Incoming commands are rate-limited and accepted only while the encrypted pair, screen share, local consent, and AccessibilityService are all active.
- No remote shell, arbitrary command execution, hidden accessibility activation, or silent control.

## Production deployment boundary

Merging Android and backend code does not deploy SQL migrations or Edge Functions to the active Supabase project. The required migrations and functions must be applied/deployed separately. The TURN credential function does not host a TURN relay; a coturn-compatible service and its shared secret must be provisioned independently.

Until the production Supabase migrations/functions and TURN service are configured, direct P2P may work on favorable networks, but connections behind restrictive NAT/firewalls are not guaranteed. The repository build passing is not a substitute for real two-device testing.

## Remaining validation

1. Apply all native remote-device, pairing, signaling, TURN lease, and atomic rate-limit migrations to Supabase.
2. Deploy native-device-pairing, native-device-signaling, and native-device-ice-config.
3. Provision coturn and configure TURN_URLS, TURN_SHARED_SECRET, and optional TURN_TTL_SECONDS.
4. Test enrollment, pairing, revocation, and reconnect on both target phones.
5. Test folder browsing, file upload/download, interrupted transfers, and large files.
6. Test MediaProjection consent, notification stop, app backgrounding, and rotation.
7. Test AccessibilityService enablement, per-session consent, tap/swipe/navigation/text input, and immediate stop when consent is revoked.
8. Test direct P2P on the same Wi-Fi and TURN relay across different networks, including vendor battery restrictions.

## Legacy audit note

The old Phone Link web implementation and native Gist opener only published/fetched rotating endpoint URLs and opened an HTTPS endpoint. They did not implement a device agent, screen capture, input events, or file transfer. They are not used as the new native remote-access data plane.
