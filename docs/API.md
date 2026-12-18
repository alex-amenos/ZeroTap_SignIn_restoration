# Local server API

Reference for the demo server in `local-server/`. Every response shown below was captured from the running server.

- [Conventions](#conventions)
- [Flow overview](#flow-overview)
- [`GET /`](#get-) Health check
- [`POST /auth/login`](#post-authlogin)
- [`GET /auth/restore-credential/options`](#get-authrestore-credentialoptions)
- [`POST /auth/restore-credential`](#post-authrestore-credential)
- [`GET /auth/restore-login/options`](#get-authrestore-loginoptions)
- [`POST /auth/restore-login`](#post-authrestore-login)
- [`GET /auth/users`](#get-authusers) (debug)
- [`POST /auth/reset`](#post-authreset) (debug)
- [Error format](#error-format)

---

## Conventions

| Item | Value |
|---|---|
| Base URL (emulator) | `http://10.0.2.2:8080` |
| Base URL (physical device over USB) | `http://localhost:8080` after `adb reverse tcp:8080 tcp:8080` |
| Base URL (PC itself) | `http://localhost:8080` |
| Port / RP settings | Environment variables `PORT` (default `8080`), `RP_ID` (default `localhost`), `RP_NAME` (default `ZeroTap Local Demo`), `DEMO_USERS` (default `demo:demo`; format `user:password,user2:password2`; empty means none) |
| Request body | JSON. Send `Content-Type: application/json` on every `POST`. |
| Response body | JSON (`application/json`) |
| Authentication | Only `GET /auth/restore-credential/options` and `POST /auth/restore-credential` need a header: `Authorization: Bearer <sessionToken>`. Everything else is open, including the debug endpoints. |
| Session tokens | Opaque strings like `sess_<32 hex chars>`. They never expire; they live only until `/auth/reset` or a server restart. |
| Challenges | 32 random bytes, base64url without padding. Single use, valid for 5 minutes. |
| Binary values | WebAuthn fields (`clientDataJSON`, `authenticatorData`, `signature`, `userHandle`, `publicKey`, `user.id`) are base64url without padding. |
| Storage | Everything is in memory. Restarting the server wipes users, sessions and credentials. |

The JSON in examples is pretty-printed. The two `/options` endpoints actually return compact, single-line JSON.

---

## Flow overview

```
Manual sign-in            POST /auth/login                        → sessionToken
Save the restore key      GET  /auth/restore-credential/options   (Bearer)  → creation options
                          POST /auth/restore-credential           (Bearer)  → credential stored
   ... new device / reinstall / restore from backup ...
Zero-Tap                  GET  /auth/restore-login/options        → challenge
                          POST /auth/restore-login                → new sessionToken
```

---

## `GET /`

Health check. Handy to confirm the emulator can reach the server.

**Headers:** none  
**Body:** none

**Response `200`**

```json
{
    "service": "zerotap-local-server",
    "status": "ok",
    "rpId": "localhost"
}
```

---

## `POST /auth/login`

Manual sign-in, and also the only way to sign up. **The first login for a username creates the user** with that password; later logins must use the same password. At startup the server pre-creates the users in `DEMO_USERS` (default `demo` / `demo`). Usernames are matched case-insensitively and trimmed. Every call creates a new session.

**Headers**

| Header | Value | Required |
|---|---|---|
| `Content-Type` | `application/json` | yes |

**Body**

| Field | Type | Required | Notes |
|---|---|---|---|
| `username` | string | yes | Must not be blank |
| `password` | string | yes | Must not be blank |

```json
{
    "username": "alice",
    "password": "s3cret"
}
```

**Response `200`**

```json
{
    "userId": "5e4f2486-27af-443a-9ca9-a82ce4cd188d",
    "username": "alice",
    "sessionToken": "sess_bff08e28b0fc490c8342c1714b599c68",
    "verification": null
}
```

`verification` is always `null` here. It is only filled in by `/auth/restore-login`.

**Errors**

| Status | `error` | When |
|---|---|---|
| `400` | `invalid_request` | `username` or `password` is blank |
| `400` | `bad_request` | Body is missing, not valid JSON, or lacks a required field |
| `401` | `bad_credentials` | The user exists and the password is different |

---

## `GET /auth/restore-credential/options`

Returns the WebAuthn **creation options** for the signed-in user. The app passes this JSON, unchanged, as `CreateRestoreCredentialRequest.requestJson`. It also issues a registration challenge tied to this user.

**Headers**

| Header | Value | Required |
|---|---|---|
| `Authorization` | `Bearer <sessionToken>` | yes |

**Body:** none

**Response `200`**

```json
{
    "challenge": "dKQbSgYlGoKc1WnIKm5i93Kr3DlEEjPK3Y0GkPs9EPA",
    "rp": {
        "name": "ZeroTap Local Demo",
        "id": "localhost"
    },
    "user": {
        "id": "NWU0ZjI0ODYtMjdhZi00NDNhLTljYTktYTgyY2U0Y2QxODhk",
        "name": "alice",
        "displayName": "alice"
    },
    "pubKeyCredParams": [
        { "type": "public-key", "alg": -7 }
    ],
    "attestation": "none",
    "excludeCredentials": [],
    "authenticatorSelection": {
        "requireResidentKey": true,
        "residentKey": "required",
        "userVerification": "required"
    }
}
```

- `user.id` is the base64url of the server `userId` (UTF-8 bytes). Here it decodes to `5e4f2486-27af-443a-9ca9-a82ce4cd188d`.
- `alg: -7` is ES256 (P-256).

**Errors**

| Status | `error` | When |
|---|---|---|
| `401` | `unauthorized` | Missing, malformed or unknown bearer token |

---

## `POST /auth/restore-credential`

Registers the credential the device just created. The body is the `CreateRestoreCredentialResponse.responseJson` string, wrapped in an object.

**Headers**

| Header | Value | Required |
|---|---|---|
| `Authorization` | `Bearer <sessionToken>` | yes |
| `Content-Type` | `application/json` | yes |

**Body**

| Field | Type | Required | Notes |
|---|---|---|---|
| `registrationResponseJson` | string | yes | A **JSON string** (the WebAuthn `RegistrationResponseJSON`), not a nested object |

Fields the server reads inside `registrationResponseJson`:

| Path | Required | Used for |
|---|---|---|
| `id` (or `rawId`) | yes | The `credentialId` |
| `response.clientDataJSON` | yes | base64url of `{"type":"webauthn.create","challenge":"…","origin":"…"}`. The `challenge` must be the one issued for this user, and `type` must be `webauthn.create`. |
| `response.publicKey` | no | base64url of the SPKI/DER public key. When present, later assertions are verified against it. |

Everything else (`attestationObject`, `type`, …) is ignored.

```json
{
    "registrationResponseJson": "{\"id\":\"Y3JlZC1pZC1leGFtcGxl\",\"rawId\":\"Y3JlZC1pZC1leGFtcGxl\",\"type\":\"public-key\",\"response\":{\"clientDataJSON\":\"eyJ0eXBlIjoid2ViYXV0aG4uY3JlYXRlIiwi…\",\"attestationObject\":\"o2NmbXRkbm9uZQ\",\"publicKey\":\"MFkwEwYHKoZIzj0CAQYI…\"}}"
}
```

**Response `201`**

```json
{
    "credentialId": "Y3JlZC1pZC1leGFtcGxl",
    "userId": "5e4f2486-27af-443a-9ca9-a82ce4cd188d",
    "publicKeyStored": true
}
```

`publicKeyStored` is `false` when `response.publicKey` was absent; in that case the signature check is skipped on restore.

A challenge works once. Sending the same body again fails with `invalid_challenge`.

**Errors**

| Status | `error` | When |
|---|---|---|
| `401` | `unauthorized` | Missing, malformed or unknown bearer token |
| `400` | `bad_request` | `registrationResponseJson` is missing from the body |
| `400` | `invalid_credential_json` | The inner JSON is invalid or lacks `response`, `id` or `response.clientDataJSON`, or `clientDataJSON` is not base64url |
| `400` | `invalid_challenge` | Challenge unknown, expired (over 5 minutes), already used, or issued for a different user |
| `400` | `invalid_type` | `clientDataJSON.type` is not `webauthn.create` |

---

## `GET /auth/restore-login/options`

Returns a fresh authentication challenge. **No authentication**: this is the call the app makes when it has no session. The app passes this JSON as `GetRestoreCredentialOption(authenticationJson)`.

**Headers:** none  
**Body:** none

**Response `200`**

```json
{
    "challenge": "WErOrV4i1ZEboXrIRLx8F7nJuSGQA40LJJcReWDWG38",
    "allowCredentials": [],
    "rpId": "localhost"
}
```

`allowCredentials` is empty on purpose: the device picks the restore credential by itself.

---

## `POST /auth/restore-login`

Exchanges a signed assertion for a new session. This is the Zero-Tap sign-in. **No authentication header.**

**Headers**

| Header | Value | Required |
|---|---|---|
| `Content-Type` | `application/json` | yes |

**Body**

| Field | Type | Required | Notes |
|---|---|---|---|
| `authenticationResponseJson` | string | yes | A **JSON string** (the `RestoreCredential.authenticationResponseJson` from the device), not a nested object |

Fields the server reads inside `authenticationResponseJson`:

| Path | Required | Used for |
|---|---|---|
| `id` (or `rawId`) | yes | Looked up among registered credentials |
| `response.clientDataJSON` | yes | base64url of `{"type":"webauthn.get","challenge":"…"}`. The challenge must come from `/auth/restore-login/options`, and `type` must be `webauthn.get`. |
| `response.authenticatorData` | yes | base64url. Part of the signed data. |
| `response.signature` | yes | base64url DER ES256 signature |
| `response.userHandle` | no | base64url of the `userId`. If present it must match the credential's user. |

```json
{
    "authenticationResponseJson": "{\"id\":\"Y3JlZC1pZC1leGFtcGxl\",\"response\":{\"clientDataJSON\":\"eyJ0eXBlIjoid2ViYXV0aG4uZ2V0Iiwi…\",\"authenticatorData\":\"eHh4eHh4…\",\"signature\":\"MEUCIQ…\",\"userHandle\":\"NWU0ZjI0ODYtMjdhZi00NDNhLTljYTktYTgyY2U0Y2QxODhk\"}}"
}
```

**Response `200`**

```json
{
    "userId": "5e4f2486-27af-443a-9ca9-a82ce4cd188d",
    "username": "alice",
    "sessionToken": "sess_73a06d6037164cde98d8500827ec5a9e",
    "verification": "SKIPPED_NO_PUBLIC_KEY"
}
```

`verification` says how the credential was checked:

| Value | Meaning |
|---|---|
| `SIGNATURE_VERIFIED` | The ES256 signature was checked against the public key saved at registration |
| `SKIPPED_NO_PUBLIC_KEY` | Registration had no `response.publicKey`, so the signature was **not** verified (demo only) |

**Errors**

| Status | `error` | When |
|---|---|---|
| `400` | `bad_request` | `authenticationResponseJson` is missing from the body |
| `400` | `invalid_credential_json` | Inner JSON is invalid or lacks `response`, `id`, `clientDataJSON`, `authenticatorData` or `signature` |
| `400` | `invalid_challenge` | Challenge unknown, expired, or already used |
| `400` | `invalid_type` | `clientDataJSON.type` is not `webauthn.get` |
| `401` | `unknown_credential` | `id` was never registered (for example after `/auth/reset` or a server restart) |
| `401` | `unknown_user` | The credential's user no longer exists |
| `401` | `user_mismatch` | `userHandle` does not match the credential's user |
| `401` | `bad_signature` | The signature does not verify against the stored public key |

The Android app treats `401` as "the server rejected this credential" and deletes the local Restore Credential.

---

## `GET /auth/users`

**Debug.** Snapshot of the in-memory state. No authentication. Do not expose this outside a local setup.

**Headers:** none  
**Body:** none

**Response `200`**

```json
{
    "users": [
        {
            "userId": "5e4f2486-27af-443a-9ca9-a82ce4cd188d",
            "username": "alice",
            "activeSessions": 2,
            "credentials": [
                {
                    "credentialId": "Y3JlZC1pZC1leGFtcGxl",
                    "createdAt": "2026-12-18T14:44:11.934179Z",
                    "hasPublicKey": false,
                    "lastUsedAt": "2026-12-18T14:44:11.939238Z"
                }
            ]
        }
    ],
    "pendingChallenges": 0
}
```

| Field | Meaning |
|---|---|
| `activeSessions` | Number of live session tokens for the user |
| `credentials[].lastUsedAt` | `null` until the credential is used in `/auth/restore-login` |
| `pendingChallenges` | Issued challenges not yet used or expired |

With no users, `users` is `[]`.

---

## `POST /auth/reset`

**Debug.** Deletes all users, sessions, credentials and challenges. No authentication.

**Headers:** none  
**Body:** none

**Response `200`**

```json
{
    "status": "reset"
}
```

---

## Error format

Every error uses the same shape:

```json
{
    "error": "bad_credentials",
    "message": "Wrong password"
}
```

| Field | Meaning |
|---|---|
| `error` | Stable machine-readable code (the tables above). Match on this. |
| `message` | Human-readable text. May change between versions, so don't match on it. |

Two codes can appear on any endpoint:

| Status | `error` | When |
|---|---|---|
| `400` | `bad_request` | The body could not be parsed (invalid JSON, missing required field) |
| `500` | `internal_error` | Unexpected server failure |
