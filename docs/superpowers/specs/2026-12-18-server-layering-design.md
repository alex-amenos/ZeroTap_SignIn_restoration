# Local server layering: design

Status: approved by the project owner (2026-12-18).

## Intent and why

`local-server/` is 586 lines in five files, all in one package, with no tests.
`Routes.kt` mixes HTTP handling with business logic (login, challenge checks,
signature verification, building WebAuthn options). `Models.kt` mixes HTTP DTOs
with `ApiException` and `ServerConfig`. `Store.kt` mixes entities with storage.
`ApiException` depends on Ktor's `HttpStatusCode`, so domain logic knows about
the HTTP framework. The owner wants layers and separated models, in the same
spirit as the Android app (data / domain / ui).

## Goals

- Separate the HTTP layer, the domain (models, repository interfaces, services)
  and the data layer (in-memory repositories).
- Split models by role: DTOs, domain models, errors, config.
- Thin routes: parse the request, call a service, respond.
- Domain code does not import Ktor.

## Non-goals and anti-goals

- No behavior change. Routes, JSON shapes, status codes, error codes and error
  messages stay identical, so `docs/API.md` stays valid.
- No new Gradle modules, no DI framework, no new dependencies.
- No new features. Adding a test suite is out of scope unless asked.
- Anti-goal: an abstraction-heavy result that is harder to read than the 586
  lines it replaces.

## Constraints

- Kotlin 2.1, Ktor 3.0.3, single Gradle module, JDK 17.
- Package root stays `dev.zerotap.server`; `mainClass` stays
  `dev.zerotap.server.ApplicationKt`.

## Approaches considered

1. **Packages inside one module, manual wiring (chosen).** Matches the size of
   the project and mirrors the Android app's layering.
2. Separate Gradle modules (`api`, `domain`, `data`). Rejected: build overhead
   with no benefit at ~600 lines.
3. Full ports-and-adapters with a DI framework (Koin). Rejected: more
   machinery than the code needs; the server wires five objects by hand.

## Design

```
dev.zerotap.server
├── Application.kt        entry point, module(), manual wiring
├── config/               ServerConfig
├── api/                  HTTP layer
│   ├── dto/              request/response DTOs, debug DTOs, ErrorResponse
│   ├── AuthRoutes.kt, DebugRoutes.kt
│   └── ErrorHandling.kt  maps DomainError to HTTP status + ErrorResponse
├── domain/
│   ├── model/            User, StoredCredential, IssuedChallenge, ChallengePurpose
│   ├── repository/       UserRepository, SessionRepository,
│   │                     CredentialRepository, ChallengeRepository (interfaces)
│   ├── service/          AuthService (login, sessions),
│   │                     RestoreCredentialService (options, register, restore-login)
│   └── DomainError.kt    typed errors carrying a code and a message, no Ktor types
├── data/                 InMemory*Repository implementations
└── webauthn/             parsing and ES256 signature verification
```

- Domain errors carry the same `error` code and `message` as today. A single
  mapping in `api/ErrorHandling.kt` turns them into the same HTTP statuses.
- Services return domain models; routes convert them to DTOs.
- WebAuthn creation/authentication options stay as raw JSON built in the
  service layer (they are WebAuthn-spec JSON, not app DTOs) so the byte-level
  output does not change.
- The `/auth/users` and `/auth/reset` debug routes get their own file and use
  a small debug service/snapshot function, not the auth services.

## Verification

Before moving code, capture a baseline: run the server and replay the full flow
with `curl` (login, options, register, restore-login, users, reset, plus the
error cases). After the refactor, replay the same flow and compare responses,
ignoring generated ids, tokens, challenges and timestamps. The project must
compile and `./gradlew run` must start.

## Left to the builder

File-level naming inside each package, which small helpers (`mask`, `preview`,
base64url) live where, and the exact shape of the service method signatures,
as long as the layering rules above hold.
