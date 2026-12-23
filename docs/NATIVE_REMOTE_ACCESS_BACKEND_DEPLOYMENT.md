# Native Remote Access — backend deployment

This repository contains the backend for the native Deyandary device-link flow.

## TURN credential service

Deploy the Edge Function and migration:

```sh
supabase db push
supabase functions deploy native-device-ice-config
supabase secrets set TURN_URLS="turn:turn.example.net:3478?transport=udp,turns:turn.example.net:5349?transport=tcp"
supabase secrets set TURN_SHARED_SECRET="<coturn-static-auth-secret>"
supabase secrets set TURN_TTL_SECONDS="600"
```

The TURN service itself must be provisioned separately (for example, coturn with TURN REST API / shared-secret authentication). The function does not host a TURN relay. Never put the shared secret in the Android app, GitHub repository, or client configuration.

The function requires a valid Supabase user JWT, an active device pair, both devices still enrolled, and both users still belonging to the same Universe. It issues a per-device username with a bounded expiry and an HMAC-SHA1 credential compatible with TURN REST API. Credential issuance is rate-limited and audited in `remote_device_ice_leases`.

## Important deployment boundary

Merging this repository does not deploy SQL or Edge Functions to the production Supabase project. Apply migrations and deploy functions explicitly. Do not deploy until a TURN server and its shared secret are configured. The Android client must call this function only after a verified active pairing and must refresh credentials before expiry.

## Current capability boundary

The signaling function exchanges SDP/ICE metadata. The TURN function only issues temporary relay credentials. Neither function captures a screen, transfers files, nor provides remote input. Those require native Android components and owner-granted permissions.
