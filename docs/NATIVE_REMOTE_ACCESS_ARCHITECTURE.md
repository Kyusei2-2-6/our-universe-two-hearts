# Deyandary Native Remote Access

## Product decision

Rebuild Phone Link as a native Android capability inside Deyandary. The previous Termux/Node.js/PM2/Cloudflare/ScreenStream stack is reference material only; it is not a runtime dependency of the new implementation.

The target is one trusted partner account (Melly) accessing two explicitly enrolled owner devices (Black Shark 1 and Infinix Note 8) with three capabilities:
- live screen viewing;
- remote interaction, only after the owner explicitly enables the Android accessibility service and approves the session;
- browsing/transferring user-approved media and documents.

## Native components

### Device agent
- Kotlin Android foreground service with a persistent notification while remote access is available or a session is active.
- Explicit device enrollment, revocation, session approval, and per-capability permissions.
- MediaProjection for screen capture. Android system consent is required for each capture session; the app must not attempt to bypass it.
- AccessibilityService for remote input. The owner must enable it in Android Settings; show clear disclosure and a persistent in-app status.
- MediaStore and Storage Access Framework for file/media access. Avoid broad storage access unless a demonstrated platform requirement makes it necessary.
- Local session state and bounded queues; stop capture/input immediately on revoke, disconnect, or session end.

### Connection layer
- Authenticated signaling and encrypted peer transport.
- Prefer direct peer-to-peer connectivity when possible; use a TURN relay when NAT/firewalls prevent a direct path.
- Do not treat a rotating public tunnel URL or a public Gist as authentication.
- Never expose shell execution, Termux, PM2, arbitrary command APIs, or long-lived admin tokens to the remote partner.
- Bind sessions to enrolled device identities and short-lived, scoped credentials.

### Partner client
- Native Compose dashboard listing the two enrolled devices and their online/permission/session states.
- Separate Live Screen, Control, and Files surfaces.
- Clear active-session indicator and a one-tap disconnect/revoke path.

## Explicit non-goals
- No WebView or browser hand-off for remote sessions.
- No dependency on ScreenStream, Termux, Node.js, PM2, or a separate screen-sharing app.
- No hidden capture, silent control, or bypass of Android permission dialogs.
- No arbitrary remote shell.

## Delivery sequence
1. Replace the old Gist URL opener with a native device-enrollment/status model.
2. Implement device-agent lifecycle, foreground notification, and secure pairing.
3. Implement file/media access and transfer.
4. Implement MediaProjection capture and native viewer.
5. Implement AccessibilityService-based input with owner-controlled enablement.
6. Implement resilient P2P/TURN transport, reconnect, audit trail, and device revocation.
7. Test separately on Black Shark 1 and Infinix Note 8, including Android background restrictions and vendor battery management.

## Legacy audit notes
The existing `NativePhoneLink.kt` only fetches `links.json` from a GitHub Gist every 20 seconds and opens a validated HTTPS endpoint with `ACTION_VIEW`. It does not host a device agent, stream screen content, send input events, or transfer files. This screen is to be replaced rather than extended as the core remote-access implementation.
