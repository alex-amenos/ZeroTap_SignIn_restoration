# Architecture

Two diagrams: the Android app and the local server. They are written in [Mermaid](https://mermaid.js.org/), which GitHub renders in place.

How to read them: solid arrows are calls ("uses"), dotted arrows are "implements". In both projects the dependencies point inward: UI or HTTP on the outside, domain in the middle, and the implementations (data) plug into the domain interfaces.

---

## 1. Android app (`android-app/`)

```mermaid
flowchart TB
    subgraph entry["Entry points"]
        App["ZeroTapApp<br/>starts Koin"]
        Main["MainActivity<br/>ZeroTapTheme"]
        Backup["ZeroTapBackupAgent<br/>onRestoreFinished (Tier 1)"]
    end

    subgraph ui["ui: Compose + MVI"]
        Root["AppRoot<br/>picks screen from state.session"]
        Login["LoginRoute / LoginScreen"]
        Home["HomeRoute / HomeScreen"]
        Logs["LogPanel"]
        VM["AuthViewModel<br/>AuthState / AuthIntent / AuthEffect"]
    end

    subgraph domain["domain: no Android UI, no Ktor"]
        UC["Use cases<br/>SignIn / ZeroTapSignIn<br/>Logout / SimulateSessionLoss"]
        Ifaces["Interfaces<br/>AuthRepository<br/>SessionRepository<br/>RestoreCredentialStore<br/>LogRepository"]
        Models["Models<br/>Session, SignInOutcome,<br/>LogEntry, AuthError"]
    end

    subgraph data["data: implementations"]
        AuthRepo["AuthRepositoryImpl"]
        Api["AuthApi<br/>Ktor client + DTOs"]
        SessRepo["SessionRepositoryImpl<br/>DataStore"]
        RCM["RestoreCredentialManager<br/>androidx.credentials"]
        LogRepo["InMemoryLogRepository<br/>300 lines + Logcat"]
    end

    subgraph ext["Outside the app"]
        Server[("Local server<br/>:8080")]
        Cred[["Credential Manager<br/>+ Play services"]]
        Store[("DataStore file<br/>excluded from backup")]
        Marker[("noBackupFilesDir<br/>sync marker")]
    end

    DI{{"Koin modules<br/>network, data, credential,<br/>domain, viewModel"}}

    App --> DI
    Main --> Root
    Root --> Login
    Root --> Home
    Home --> Logs
    Login --> VM
    Home --> VM
    Root --> VM

    VM --> UC
    VM --> Ifaces
    UC --> Ifaces
    UC --> Models
    Backup -->|"ZeroTapSignInUseCase"| UC

    AuthRepo -.-> Ifaces
    SessRepo -.-> Ifaces
    RCM -.-> Ifaces
    LogRepo -.-> Ifaces

    AuthRepo --> Api
    Api -->|"HTTP + JSON"| Server
    SessRepo --> Store
    RCM --> Cred
    RCM --> Marker

    DI -. "wires" .-> VM
    DI -. "wires" .-> UC
    DI -. "wires" .-> data
```

**Zero-Tap path in the diagram:** `ZeroTapBackupAgent` (right after a restore, before the user opens the app) or `AuthViewModel` (when the app opens, as a fallback) calls `ZeroTapSignInUseCase`. It asks `AuthRepository` for a challenge, `RestoreCredentialStore` for the key, sends the answer through `AuthApi`, and saves the new session with `SessionRepository`.

**Things worth knowing**

- `AuthViewModel` is the only ViewModel. `AppRoot`, `LoginRoute` and `HomeRoute` all get the same instance because they share the Activity as owner.
- The UI never calls a repository or the API directly. It sends an `AuthIntent` and renders `AuthState`.
- `DataStore` (session token, server URL) is excluded from backup on purpose; `noBackupFilesDir` holds the "already synced" marker for the same reason.

---

## 2. Local server (`local-server/`)

```mermaid
flowchart TB
    Client(["Android app<br/>or curl"])

    subgraph app["Application.kt: wiring only"]
        Wire["builds repositories and services,<br/>installs plugins, mounts routes"]
    end

    subgraph api["api: HTTP layer, the only place that imports Ktor"]
        AuthRoutes["AuthRoutes<br/>login, options, register, restore-login"]
        DebugRoutes["DebugRoutes<br/>users, reset"]
        Err["ErrorHandling<br/>DomainError to status + JSON"]
        Dto["dto/<br/>request and response DTOs,<br/>ErrorResponse, Mappers"]
    end

    subgraph domain["domain: no Ktor"]
        Auth["AuthService<br/>login, requireUser"]
        Restore["RestoreCredentialService<br/>options, register, restoreLogin"]
        Debug["DebugService<br/>snapshot, reset"]
        Repos["repository/ interfaces<br/>User, Session,<br/>Credential, Challenge"]
        Model["model/<br/>User, StoredCredential,<br/>IssuedChallenge, StateSnapshot"]
        DErr["DomainError<br/>BadRequest / Unauthorized"]
    end

    subgraph data["data: in-memory implementations"]
        Mem["InMemoryUserRepository<br/>InMemorySessionRepository<br/>InMemoryCredentialRepository<br/>InMemoryChallengeRepository"]
    end

    subgraph wa["webauthn"]
        W["WebAuthn<br/>parse JSON, ES256 verify,<br/>random challenge"]
    end

    Cfg["config/ServerConfig<br/>RP_ID, RP_NAME"]

    Client -->|"HTTP + JSON"| AuthRoutes
    Client --> DebugRoutes

    AuthRoutes --> Auth
    AuthRoutes --> Restore
    AuthRoutes --> Dto
    DebugRoutes --> Debug
    DebugRoutes --> Dto

    Auth --> Repos
    Restore --> Repos
    Debug --> Repos
    Restore --> W
    Restore --> Cfg
    Auth --> DErr
    Restore --> DErr
    W --> DErr
    Repos --> Model

    Mem -.-> Repos
    Err --> DErr

    Wire --> AuthRoutes
    Wire --> DebugRoutes
    Wire --> Err
    Wire --> Mem
    Wire --> Cfg
```

**Request path, for example `POST /auth/restore-login`:** `AuthRoutes` parses the body into a DTO and calls `RestoreCredentialService.restoreLogin`. The service uses `WebAuthn` to parse the JSON and verify the signature, reads and writes through the repository interfaces, and returns a domain result. The route maps it to a `SessionResponse`. If anything fails, the service throws a `DomainError` and `ErrorHandling` turns it into the `{error, message}` body with status 400 or 401.

**Rules the layout enforces**

- Only `api/` and `Application.kt` import `io.ktor.*`.
- Services depend on repository interfaces, never on the in-memory classes. Swapping the storage means writing new `data/` classes and changing one line in `Application.kt`.
- Domain errors carry a stable `code`; the HTTP status is decided in `api/ErrorHandling.kt`.

See [API.md](API.md) for the endpoints themselves and [FLOWS.md](FLOWS.md) for how each endpoint and the Zero-Tap restore behave step by step.
