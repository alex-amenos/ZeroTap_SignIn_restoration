# Flow diagrams

Two sets of flowcharts, written in [Mermaid](https://mermaid.js.org/) (GitHub renders them in place):

1. [How every server endpoint works](#1-server-endpoints): what each request checks, in what order, and which status it ends with.
2. [How Zero-Tap Sign-In Restoration works](#2-zero-tap-sign-in-restoration): from the first sign-in that saves the key, to the moment a new device signs in by itself.

For the exact request and response bodies see [API.md](API.md). For how the code is organized see [ARCHITECTURE.md](ARCHITECTURE.md).

How to read the charts: rounded boxes are start and end points, diamonds are decisions, and red boxes are error responses.

---

## 1. Server endpoints

### 1.1 Overview

Every endpoint, and what it touches. Errors from any endpoint end up in the same place: a `DomainError` is turned into `{error, message}` with status 400 or 401.

```mermaid
flowchart LR
    Client(["Client<br/>app or curl"])

    subgraph open["No token needed"]
        Health["GET /"]
        Login["POST /auth/login"]
        AuthOpts["GET /auth/restore-login/options"]
        RLogin["POST /auth/restore-login"]
        Users["GET /auth/users<br/>debug"]
        Reset["POST /auth/reset<br/>debug"]
    end

    subgraph bearer["Needs Authorization: Bearer sessionToken"]
        CreateOpts["GET /auth/restore-credential/options"]
        Register["POST /auth/restore-credential"]
    end

    subgraph svc["Services"]
        AuthS["AuthService"]
        RestoreS["RestoreCredentialService"]
        DebugS["DebugService"]
    end

    subgraph mem["In-memory data"]
        U[("users")]
        S[("sessions")]
        C[("credentials")]
        Ch[("challenges<br/>single use, 5 min")]
    end

    Err["ErrorHandling<br/>DomainError to 400 or 401<br/>unexpected to 500"]

    Client --> open
    Client --> bearer

    Health -->|"200 status ok"| Client
    Login --> AuthS
    CreateOpts --> AuthS
    Register --> AuthS
    CreateOpts --> RestoreS
    Register --> RestoreS
    AuthOpts --> RestoreS
    RLogin --> RestoreS
    Users --> DebugS
    Reset --> DebugS

    AuthS --> U
    AuthS --> S
    RestoreS --> Ch
    RestoreS --> C
    RestoreS --> U
    RestoreS --> S
    DebugS --> U
    DebugS --> S
    DebugS --> C
    DebugS --> Ch

    AuthS -. "throws" .-> Err
    RestoreS -. "throws" .-> Err
```

### 1.2 `POST /auth/login`

The only way to sign up too: the first login for a username creates the user with that password.

```mermaid
flowchart TD
    A(["POST /auth/login<br/>username, password"]) --> B{"Body is valid JSON<br/>with both fields?"}
    B -- no --> E1["400 bad_request"]
    B -- yes --> C{"username or password<br/>blank?"}
    C -- yes --> E2["400 invalid_request"]
    C -- no --> D{"User exists?<br/>name is trimmed and<br/>case-insensitive"}
    D -- no --> F["Create the user<br/>with this password hash"]
    D -- yes --> G{"Password hash<br/>matches?"}
    G -- no --> E3["401 bad_credentials"]
    G -- yes --> H["Create a new session"]
    F --> H
    H --> OK(["200<br/>userId, username, sessionToken"])

    classDef err fill:#fde8e8,stroke:#c0392b,color:#7b1d1d
    class E1,E2,E3 err
```

### 1.3 `GET /auth/restore-credential/options`

Gives the app the WebAuthn creation options it needs for `CreateRestoreCredentialRequest`.

```mermaid
flowchart TD
    A(["GET /auth/restore-credential/options<br/>Authorization: Bearer token"]) --> B{"Token belongs to<br/>a known session?"}
    B -- no --> E1["401 unauthorized"]
    B -- yes --> C["Issue a REGISTRATION challenge<br/>tied to this user, valid 5 minutes"]
    C --> D["Build the creation options<br/>rp, user.id, ES256 only,<br/>resident key and user verification required"]
    D --> OK(["200 options JSON"])

    classDef err fill:#fde8e8,stroke:#c0392b,color:#7b1d1d
    class E1 err
```

### 1.4 `POST /auth/restore-credential`

Stores the key the device just created.

```mermaid
flowchart TD
    A(["POST /auth/restore-credential<br/>Bearer token<br/>registrationResponseJson"]) --> B{"Token belongs to<br/>a known session?"}
    B -- no --> E1["401 unauthorized"]
    B -- yes --> C{"JSON parses and has<br/>id and response.clientDataJSON?"}
    C -- no --> E2["400 invalid_credential_json"]
    C -- yes --> D{"Challenge is known, unused,<br/>not expired, REGISTRATION,<br/>issued to this user?"}
    D -- no --> E3["400 invalid_challenge"]
    D -- yes --> E{"clientData.type is<br/>webauthn.create?"}
    E -- no --> E4["400 invalid_type"]
    E -- yes --> F["Save the credential<br/>id, userId, public key if the<br/>response included one"]
    F --> OK(["201<br/>credentialId, userId, publicKeyStored"])

    classDef err fill:#fde8e8,stroke:#c0392b,color:#7b1d1d
    class E1,E2,E3,E4 err
```

The challenge is consumed in step D even if a later check fails, so a failed attempt needs a fresh `options` call.

### 1.5 `GET /auth/restore-login/options`

No token: this is called when the user is signed out.

```mermaid
flowchart TD
    A(["GET /auth/restore-login/options"]) --> B["Issue an AUTHENTICATION challenge<br/>not tied to any user, valid 5 minutes"]
    B --> OK(["200<br/>challenge, allowCredentials empty, rpId"])
```

`allowCredentials` is empty on purpose: the device picks whichever restore key it holds for this app.

### 1.6 `POST /auth/restore-login`

The Zero-Tap exchange: a signed assertion in, a fresh session out.

```mermaid
flowchart TD
    A(["POST /auth/restore-login<br/>authenticationResponseJson"]) --> B{"JSON parses and has id,<br/>clientDataJSON, authenticatorData<br/>and signature?"}
    B -- no --> E1["400 invalid_credential_json"]
    B -- yes --> C{"Challenge is known, unused,<br/>not expired, AUTHENTICATION?"}
    C -- no --> E2["400 invalid_challenge"]
    C -- yes --> D{"clientData.type is<br/>webauthn.get?"}
    D -- no --> E3["400 invalid_type"]
    D -- yes --> F{"credentialId<br/>is registered?"}
    F -- no --> E4["401 unknown_credential<br/>for example after /auth/reset"]
    F -- yes --> G{"The credential's<br/>user still exists?"}
    G -- no --> E5["401 unknown_user"]
    G -- yes --> H{"userHandle present and<br/>different from the credential's user?"}
    H -- yes --> E6["401 user_mismatch"]
    H -- no --> I{"Public key stored<br/>at registration?"}
    I -- yes --> J{"ES256 signature<br/>is valid?"}
    J -- no --> E7["401 bad_signature"]
    J -- yes --> K["verification =<br/>SIGNATURE_VERIFIED"]
    I -- no --> L["verification =<br/>SKIPPED_NO_PUBLIC_KEY<br/>demo only"]
    K --> M["Record lastUsedAt<br/>and create a new session"]
    L --> M
    M --> OK(["200<br/>userId, username, sessionToken"])

    classDef err fill:#fde8e8,stroke:#c0392b,color:#7b1d1d
    class E1,E2,E3,E4,E5,E6,E7 err
```

### 1.7 Debug endpoints and health check

```mermaid
flowchart LR
    H(["GET /"]) --> H1(["200<br/>service, status ok, rpId"])
    U(["GET /auth/users"]) --> U1["Collect users, active session counts,<br/>credentials and pending challenges"] --> U2(["200 snapshot"])
    R(["POST /auth/reset"]) --> R1["Clear users, sessions,<br/>credentials and challenges"] --> R2(["200 status reset"])
```

Neither debug endpoint needs a token. Keep the server on your own machine.

### 1.8 Error responses

All errors have the same body: `{"error": "<code>", "message": "<text>"}`.

| Status | Codes | Where it comes from |
|---|---|---|
| 400 | `bad_request` | Body is not valid JSON for the endpoint (framework) |
| 400 | `invalid_request`, `invalid_credential_json`, `invalid_challenge`, `invalid_type` | `DomainError.BadRequest` |
| 401 | `unauthorized`, `bad_credentials`, `unknown_credential`, `unknown_user`, `user_mismatch`, `bad_signature` | `DomainError.Unauthorized` |
| 500 | `internal_error` | Anything unexpected |

---

## 2. Zero-Tap Sign-In Restoration

The idea in one sentence: after a normal sign-in the app saves a **restore key** that Android backs up with the app; on a new device the app uses that key to prove who the user is and gets a new session, with no taps.

### 2.1 Part one: saving the restore key (after a manual sign-in)

```mermaid
flowchart TD
    A(["User taps Sign In"]) --> B["POST /auth/login"]
    B --> C{"Login OK?"}
    C -- no --> X1["Show the error<br/>stay on the Login screen"]
    C -- yes --> D["Save the session in DataStore<br/>login is valid from here on"]
    D --> E["GET /auth/restore-credential/options"]
    E --> F{"Got the options?"}
    F -- no --> W["Log a warning<br/>user is signed in but has no restore key"]
    F -- yes --> G["createCredential<br/>CreateRestoreCredentialRequest<br/>cloud backup on"]
    G --> H{"E2eeUnavailableException?<br/>no Google account backup<br/>or no screen lock"}
    H -- yes --> I["Retry with<br/>isCloudBackupEnabled = false<br/>device-to-device only"]
    H -- no --> J{"Key created?"}
    I --> J
    J -- no --> W
    J -- yes --> K["POST /auth/restore-credential<br/>registrationResponseJson"]
    K --> L{"201 Created?"}
    L -- no --> W
    L -- yes --> M["Write the sync marker<br/>in noBackupFilesDir"]
    M --> N(["Android backs the key up<br/>together with the app backup"])

    classDef err fill:#fde8e8,stroke:#c0392b,color:#7b1d1d
    classDef warn fill:#fff4d6,stroke:#b9770e,color:#6e4b00
    class X1 err
    class W warn
```

What does **not** get backed up: the session token and the server URL. The DataStore folder is excluded in `data_extraction_rules.xml` and `backup_rules.xml`, so a restored app always has to earn a new session.

### 2.2 Part two: restoring on a new device

There are two moments when the restore runs. The first one happens in the background before the user ever opens the app. The second one is the fallback when the app is opened.

```mermaid
flowchart TD
    subgraph t1["Tier 1: background"]
        R1(["Android finishes restoring<br/>the app's data"]) --> R2["ZeroTapBackupAgent<br/>onRestoreFinished()"]
        R2 --> R3["Run ZeroTapSignInUseCase<br/>blocking, 30 second timeout"]
    end

    subgraph t2["Tier 2: foreground fallback"]
        O1(["User opens the app"]) --> O2["LoginRoute sends<br/>AppStarted once"]
        O2 --> O3{"Local session<br/>in DataStore?"}
        O3 -- yes --> Home1(["Home screen<br/>session kept"])
        O3 -- no --> O4["Run ZeroTapSignInUseCase<br/>Login screen shows a progress bar"]
    end

    R3 --> Z
    O4 --> Z

    subgraph uc["ZeroTapSignInUseCase"]
        Z["GET /auth/restore-login/options"] --> Z1{"Got a challenge?"}
        Z1 -- "no: network or server error" --> F1
        Z1 -- yes --> Z2["getCredential<br/>GetRestoreCredentialOption only"]
        Z2 --> Z3{"Result"}
        Z3 -- "NoCredentialException<br/>no key on this device" --> F2
        Z3 -- "ProviderConfigurationException<br/>Play services too old" --> F3
        Z3 -- "any other error" --> F4
        Z3 -- "RestoreCredential" --> Z4["POST /auth/restore-login<br/>authenticationResponseJson"]
        Z4 --> Z5{"Server answer"}
        Z5 -- "200" --> OK["Save the new session<br/>method = ZERO_TAP_RESTORED"]
        Z5 -- "401" --> Z6["Delete the local restore key<br/>clearCredentialState"]
        Z5 -- "other or network error" --> F1
        Z6 --> F5
    end

    OK --> Done(["Home screen<br/>no taps needed"])

    F1["Login screen<br/>note: could not reach the server"]
    F2["Login screen<br/>note: no restore key here"]
    F3["Login screen<br/>note: Zero-Tap unavailable"]
    F4["Login screen<br/>note: Zero-Tap failed"]
    F5["Login screen<br/>note: server rejected the key"]
    F1 --> Manual
    F2 --> Manual
    F3 --> Manual
    F4 --> Manual
    F5 --> Manual
    Manual(["User signs in manually<br/>or taps Retry Zero-Tap<br/>part one runs again"])

    classDef fail fill:#fff4d6,stroke:#b9770e,color:#6e4b00
    class F1,F2,F3,F4,F5 fail
```

If Tier 1 already restored the session, Tier 2 finds it in DataStore and goes straight to Home. If Tier 1 didn't run (for example the emulator's backup transport didn't call it), Tier 2 does the same work when the user opens the app.

### 2.3 What the server does with the key

This is the same logic as [1.6](#16-post-authrestore-login), seen from the key's point of view.

```mermaid
flowchart LR
    subgraph reg["At registration"]
        R1["Device creates an ES256 key pair<br/>private key stays with Google Play services"] --> R2["Server stores credentialId,<br/>userId and the public key"]
    end

    subgraph res["At restore"]
        S1["Server sends a fresh<br/>random challenge"] --> S2["Device signs the challenge<br/>with the private key"]
        S2 --> S3["Server checks: challenge,<br/>credentialId, user, signature"]
        S3 --> S4["New session for the same user"]
    end

    reg -. "backed up, end-to-end encrypted,<br/>with the app backup" .-> res
```

### 2.4 Logout and "simulate session loss"

These two buttons on the Home screen decide whether the next launch can restore the session, which is what makes them useful for testing.

```mermaid
flowchart TD
    H(["Home screen"]) --> S{"Which button?"}
    S -- "Simulate local session loss" --> S1["Delete the session in DataStore"]
    S1 --> S2["Restore key is kept"]
    S2 --> S3(["Next launch or Retry Zero-Tap:<br/>signs in again with no taps"])
    S -- "Log out, full" --> L1["Delete the restore key<br/>TYPE_CLEAR_RESTORE_CREDENTIAL"]
    L1 --> L2["Delete the session in DataStore"]
    L2 --> L3(["Next launch: no key,<br/>Login screen asks for a manual sign-in"])
```
