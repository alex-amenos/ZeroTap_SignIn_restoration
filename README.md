# Zero-Tap Sign-In Restoration

A small, hands-on project that shows how to restore a user's sign-in **without any taps** when they move to a new phone or reinstall your app, using Android's **Restore Credentials API** (part of `androidx.credentials`).

It has two parts, so you can test the whole flow end to end on your own machine:

| Folder | What it is |
|---|---|
| [`android-app/`](android-app) | Kotlin, Jetpack Compose, Material 3, MVI, Koin, Ktor Client, DataStore |
| [`local-server/`](local-server) | A tiny Ktor server that plays the role of your auth backend (in-memory, verbose logs) |

> **Heads up:** this code was written against the official Android docs but has **not been compiled or run yet**. See [Known gaps](#known-gaps) before you start.

---

## How it works

1. The user signs in the normal way.
2. The app asks the server for a challenge, then asks Google Play services to create a **restore key** (a WebAuthn-style ES256 key pair). Android backs it up, end-to-end encrypted, together with the app's backup.
3. The app sends the key's registration to the server, which remembers it.
4. On a new device (or after a reinstall), Android restores the app's data and the restore key. The app asks the server for a fresh challenge, signs it with the restore key, and the server answers with a **new session**.

The session token itself never travels in the backup. Only the key does, and the server decides whether to trust it.

Step-by-step flowcharts are in [docs/FLOWS.md](docs/FLOWS.md#2-zero-tap-sign-in-restoration).

```
 First sign-in (device A)                        New device / reinstall (device B)
 ────────────────────────                        ─────────────────────────────────
 POST /auth/login                                Android restores app data
 GET  /auth/restore-credential/options             └─ BackupAgent.onRestoreFinished()   (background)
 createCredential(CreateRestoreCredentialRequest)     or the app on first launch         (foreground fallback)
 POST /auth/restore-credential                   GET  /auth/restore-login/options
                                                 getCredential(GetRestoreCredentialOption)
                                                 POST /auth/restore-login  →  new session
```

---

## Quick start

### Requirements

- JDK 17+
- Android Studio (a recent version; the official testing guide asks for Otter 2025.2.1 or newer)
- An emulator or device with a **Google Play** system image (not AOSP, not "Google APIs"), **Android 9+ (API 28)**, a Google account, and a **screen lock** (PIN, pattern or password)
- Google Play services **24.22 or newer**

Without a Google account and a screen lock, cloud-backed keys can't be created. The app handles this by retrying with `isCloudBackupEnabled = false`, which only supports device-to-device restore.

### 1. Start the server

```bash
cd local-server
./gradlew run
```

It listens on `0.0.0.0:8080` and prints every request and response. Optional environment variables: `PORT`, `RP_ID`, `RP_NAME`, `DEMO_USERS`.

**Users.** There is no separate sign-up step: the first sign-in with a new username creates the account, and later sign-ins need the same password. The server also creates a demo user at startup, so you can sign in right away with `demo` / `demo`. Set `DEMO_USERS="alice:pw1,bob:pw2"` to seed other users, or `DEMO_USERS=""` to seed none. Users live in memory only, so a restart or `POST /auth/reset` removes them (signing in again re-creates the account).

### 2. Run the app

```bash
cd android-app
./gradlew :app:installDebug
```

Or open `android-app/` in Android Studio and press Run. Use a **debug** build; the official testing guide requires a debuggable app.

The server URL is editable on the login screen:

| Where you run the app | Server URL |
|---|---|
| Emulator | `http://10.0.2.2:8080` (default) |
| Physical device over USB | Run `adb reverse tcp:8080 tcp:8080`, then use `http://localhost:8080` |
| Physical device over Wi-Fi | `http://<your-pc-ip>:8080`, and add that IP to `res/xml/network_security_config.xml` |

Cleartext HTTP is only allowed for `10.0.2.2`, `localhost` and `127.0.0.1`.

---

## Try it

### Test A: quick check on one device (no backup needed)

1. Open the app and tap **Sign In**. The logs should end with `Restore Credential creada y registrada en el servidor ✔`.
2. Check the server: `curl -s localhost:8080/auth/users` shows one credential for your user.
3. Tap **Simulate local session loss**, then fully close the app: `adb shell am force-stop dev.zerotap.app`.
4. Reopen it. You should land on the Home screen as `ZERO_TAP_RESTORED`, with a new session token.

### Test B: real backup and restore with `adb`

```bash
# Check Play services is 242200000 or newer
adb shell dumpsys package com.google.android.gms | grep -E "versionCode|versionName"

adb shell bmgr enable true
adb shell bmgr list transports

# Sign in on the app first, then force a backup
adb shell bmgr backupnow dev.zerotap.app

# Pretend this is a new phone: reinstall WITHOUT opening the app
adb uninstall dev.zerotap.app
adb install android-app/app/build/outputs/apk/debug/app-debug.apk

# Restore the app's data (this triggers onRestoreFinished)
adb shell bmgr list sets            # copy the newest <token>
adb shell bmgr restore <token> dev.zerotap.app

adb logcat -s ZeroTap
```

In Logcat you should see `onRestoreFinished() → intentando Zero-Tap en segundo plano`, followed by a success line. When you open the app it is already signed in. If the background restore doesn't run, opening the app triggers the same attempt in the foreground, and you will see it in the in-app log panel.

### Test C: Android Studio's backup tools (recommended by the docs)

1. Run the app and sign in.
2. In the emulator toolbar choose **Backup App Data** (*Cloud* needs `allowBackup="true"`, which is set; *Device to Device* also works).
3. Set *Run > Edit Configurations > Launch Options > Launch* to **Nothing**, uninstall and reinstall the app.
4. Choose **Restore App Data** and watch Logcat for the `ZeroTap` tag.

If `bmgr` doesn't restore anything on your emulator, use this one. The behavior depends on the emulator's backup transport.

### Things worth checking

- **Logout works:** after **Sign out (full logout)**, backup, reinstall and restore, the app starts signed out.
- **Server forgets the key:** `curl -X POST localhost:8080/auth/reset`, then restore. The server answers 401 and the app deletes its local restore key.
- **No screen lock:** you should see a warning about E2EE being unavailable and a retry with `isCloudBackupEnabled=false`.

---

## What's in the app

**Login screen.** On first composition the app tries Zero-Tap automatically if there's no local session. You can also sign in manually (which creates and registers a restore key), retry Zero-Tap by hand, and edit the server URL.

**Home screen.** Shows `username`, `userId`, the current `sessionToken` and the auth method (`MANUAL_LOGIN` or `ZERO_TAP_RESTORED`). Two buttons help with testing:

- **Simulate local session loss** clears the saved session but keeps the restore key.
- **Sign out (full logout)** clears the session and deletes the restore key.

> The app's UI text and log lines are currently in Spanish, so the quoted strings above are Spanish too.

Both screens have a live log panel. The same lines go to Logcat under the tag `ZeroTap`.

### Code layout

```
android-app/app/src/main/java/dev/zerotap/app/
├── ui/        MVI contract (State, Intent, Effect), AuthViewModel, Compose screens
│              (each screen is a stateful Route plus a stateless Screen)
├── domain/    models, repository interfaces, use cases
├── data/      Ktor API client, DataStore session, RestoreCredentialManager
├── di/        Koin modules: network, data, credential, domain, viewModel
└── backup/    ZeroTapBackupAgent (background restore)
```

Diagrams of the app and the server: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

Flowcharts of every endpoint and of the Zero-Tap restore: [docs/FLOWS.md](docs/FLOWS.md).

### Server code layout

The server (`local-server/src/main/kotlin/dev/zerotap/server/`) is split into layers. Inner layers never import Ktor.

```
Application.kt   entry point: builds the repositories and services, installs plugins, mounts routes
├── api/         HTTP layer: routes, DTOs (api/dto), error handling (DomainError → status + JSON)
├── domain/      model/ (User, StoredCredential, ...), repository/ (interfaces), service/, DomainError
├── data/        in-memory repository implementations
├── webauthn/    WebAuthn JSON parsing and ES256 signature verification
└── config/      ServerConfig (RP_ID, RP_NAME)
```

---

## Server API

| Method | Path | Purpose |
|---|---|---|
| POST | `/auth/login` | `{username, password}` returns `{userId, username, sessionToken}`. The first login creates the user. |
| GET | `/auth/restore-credential/options` | Needs `Authorization: Bearer <token>`. Returns the WebAuthn creation options used as `CreateRestoreCredentialRequest.requestJson`. |
| POST | `/auth/restore-credential` | Needs a bearer token. Body: `{registrationResponseJson}`. Stores the credential for that user. |
| GET | `/auth/restore-login/options` | No auth. Returns `{challenge, allowCredentials, rpId}` for `GetRestoreCredentialOption`. |
| POST | `/auth/restore-login` | Body: `{authenticationResponseJson}`. Returns a new session. |
| GET | `/auth/users` | Debug: users, sessions and credentials. |
| POST | `/auth/reset` | Debug: wipe the in-memory state. |

Full request and response details (headers, body fields, example responses and error codes) are in [docs/API.md](docs/API.md).

The two `/options` endpoints go beyond the minimum: the app can't invent a challenge by itself, so the server has to provide one.

**What the server checks on restore-login:** the challenge (single use, 5 minutes), the `clientData` type, that the credential ID is known, that the `userHandle` matches the credential's user, and the ES256 signature when the registration included `response.publicKey`.

**What it does not check:** origin, `rpIdHash`, `signCount`, user-presence flags or attestation. Use a proper server-side WebAuthn library in production.

---

## Version and API notes

- `androidx.credentials` and `credentials-play-services-auth` must be **1.5.0 or newer**. The catalog pins `1.5.0`; the official docs currently show a newer alpha, so bump to the latest stable.
- `minSdk` is **28**. Older devices, or devices with outdated Play services, get a `*ProviderConfigurationException`, and the app falls back to manual sign-in.
- `GetRestoreCredentialOption` must be the **only** option in its `GetCredentialRequest`.
- `user.id` in the creation options must be base64url, 1 to 64 bytes.
- To delete a key, use `ClearCredentialStateRequest(ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL)`.
- The manifest sets `allowBackup="true"` and `fullBackupOnly="true"`, and the backup rules exclude the DataStore folder so the session token is never backed up.
- The "already synced" marker file lives in `noBackupFilesDir` on purpose, so it is not restored onto a new device.

---

## Known gaps

- **Not compiled or run.** The environment that produced this code had no access to Maven, so expect to fix small build errors. Library versions in `gradle/libs.versions.toml` are known-good values, not necessarily the latest.
- **Manifest property.** `PROPERTY_USE_RESTRICTED_BACKUP_MODE` is declared as a `<property>`. A reference article calls it a `<meta-data>` flag. Check the current official docs.
- **Koin import.** `viewModel { }` comes from `org.koin.core.module.dsl.viewModel` (Koin 4.x).
- **Signature checks are partial.** The server can only verify signatures if the registration response includes the public key. Otherwise it logs `SKIPPED_NO_PUBLIC_KEY` and still issues a session. That is fine for a demo, not for production.
- **`rpId` defaults to `localhost`.** If Play services rejects it, set `RP_ID` to something else.
- **`backup_anchor.txt`.** The app writes a harmless file so the backup is never empty (the DataStore is excluded). This is a precaution of this demo, not a documented requirement.

---

## References

- [Restore Credentials overview](https://developer.android.com/identity/sign-in/restore-credentials)
- [Implement Restore Credentials](https://developer.android.com/identity/sign-in/restore-credentials-implementation)
- [Test Restore Credentials](https://developer.android.com/identity/sign-in/test-restore-credentials)
- [Zero-Tap Sign-In Restoration: a complete guide for Android developers](https://medium.com/@ys.yogendra22/zero-tap-sign-in-restoration-a-complete-guide-for-android-developers-c9cdd7ad6739)
