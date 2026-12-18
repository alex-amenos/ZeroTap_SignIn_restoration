# Local Server Layering Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Split `local-server/` into api / domain / data / webauthn layers with separated models, without changing any HTTP behavior.

**Architecture:** New packages are added next to the old flat files (tasks 2 to 6), so the server compiles and behaves the same after every task. Task 7 rewires `Application.kt` onto the new layers and deletes the old files. Behavior is proven by replaying one scripted HTTP flow before and after and diffing the normalized output.

**Tech Stack:** Kotlin 2.1.0, Ktor 3.0.3 (Netty, ContentNegotiation, StatusPages, CallLogging), kotlinx.serialization, JDK 17, Gradle (`./gradlew`). No new dependencies.

**Spec:** `docs/superpowers/specs/2026-12-18-server-layering-design.md`

## Global Constraints

- Root package stays `dev.zerotap.server`; `mainClass` stays `dev.zerotap.server.ApplicationKt`.
- Single Gradle module, no DI framework, no new dependencies, no test suite.
- Nothing under `domain/`, `data/`, `webauthn/` or `config/` imports `io.ktor.*`. Only `api/` and `Application.kt` do.
- Routes, JSON shapes, status codes, `error` codes, `message` texts and log line texts do not change. `docs/API.md` must stay accurate.
- Error table (code, HTTP status, message), copied verbatim:

| `error` | Status | `message` |
|---|---|---|
| `invalid_request` | 400 | `username and password are required` |
| `bad_credentials` | 401 | `Wrong password` |
| `unauthorized` | 401 | `Missing or invalid Authorization: Bearer <sessionToken>` |
| `invalid_challenge` | 400 | `Challenge unknown, expired or already used` |
| `invalid_type` | 400 | `clientData.type must be webauthn.create` or `clientData.type must be webauthn.get` |
| `unknown_credential` | 401 | `credentialId not registered (was /auth/reset called?)` |
| `unknown_user` | 401 | `User does not exist` |
| `user_mismatch` | 401 | `userHandle does not match the credential's user` |
| `bad_signature` | 401 | `Invalid assertion signature` |
| `invalid_credential_json` | 400 | the messages already in `WebAuthn.kt`, moved verbatim |
| `bad_request` | 400 | Ktor's `BadRequestException` message, fallback `Invalid request` |
| `internal_error` | 500 | the exception message, fallback `Internal error` |

- Order of checks must not change. In `POST /auth/restore-credential` the bearer token is checked **before** the body is parsed; in `POST /auth/restore-login` the body is parsed first.
- Challenge TTL stays 5 minutes, single use. Session tokens stay `sess_` + 32 hex chars. User lookup stays case-insensitive and trimmed.

## Review Focus

Inputs the spec implies but the old code never tested; each is pinned by a step in Task 1's replay script, so the same check runs before and after:

1. Many concurrent first logins for one new username must create exactly one user (`getOrCreate` must stay atomic).
2. `Authorization: bearer <token>` (lowercase scheme) works; `Authorization: Bearer ` (empty token) gives `401 unauthorized`.
3. Username `"  ALICE "` after `"alice"` is the same user (trim + lowercase), with the same password.
4. A registration challenge sent to `/auth/restore-login`, and an authentication challenge sent to `/auth/restore-credential`, both give `invalid_challenge`.
5. A registration challenge issued for user A, submitted with user B's bearer token, gives `invalid_challenge`.

Not covered by replay: challenge expiry after 5 minutes (needs a clock). Check by reading that the challenge code in `RestoreCredentialService` and `InMemoryChallengeRepository` keeps `Duration.ofMinutes(5)` and the `Instant.now().isAfter(expiresAt)` check.

---

### Task 1: Baseline replay script and capture

**Files:**
- Create (outside the repo, do not commit): `/private/tmp/claude-501/s/917614123939/scratchpad/replay_flow.py`
- Create: `/private/tmp/claude-501/s/917614123939/scratchpad/baseline.txt`

**Interfaces:**
- Produces: `python3 replay_flow.py <base_url>` prints one block per request: `METHOD path -> status` then the response body with volatile values replaced by placeholders. Task 7 diffs its output against `baseline.txt`.

- [ ] **Step 1: Write `replay_flow.py`** (standard library only: `urllib`, `json`, `base64`, `re`, `threading`). It must issue, in this order, against a freshly reset server: `GET /`; `POST /auth/reset`; login blank / wrong password / non-JSON body; login `alice`; second login of `alice` with `"  ALICE "` and same password (Review Focus 3); `GET /auth/restore-credential/options` with no header, with `Authorization: Bearer ` (empty), with lowercase `bearer <token>` (Review Focus 2); register success without `response.publicKey`; register replay (`invalid_challenge`); register with `{}` (`invalid_credential_json`); register with `clientDataJSON.type = webauthn.get` and a valid challenge (`invalid_type`); register with `response.publicKey = ""` for a second credential (leads to `bad_signature` later); `GET /auth/restore-login/options` then restore-login success (`SKIPPED_NO_PUBLIC_KEY`); replay of that body (`invalid_challenge`); restore-login with unknown credential id; restore-login with wrong `userHandle` (`user_mismatch`); restore-login for the `publicKey=""` credential (`bad_signature`); registration challenge sent to restore-login and authentication challenge sent to register (Review Focus 4); registration challenge issued to `alice` submitted with `bob`'s bearer token (Review Focus 5); 20 concurrent first logins for `carol` followed by a check that `/auth/users` lists exactly one `carol` (Review Focus 1); `GET /auth/users`; `POST /auth/reset`. Build `clientDataJSON` as base64url (no padding) of `{"type":...,"challenge":...}`; `authenticatorData` = 37 bytes of `x`, `signature` = `b"sig"`, `userHandle` = base64url of the user's `userId`.
  Normalization before printing: UUIDs → `<uuid>`, `sess_[0-9a-f]{32}` → `<token>`, the `challenge` value in options JSON → `<challenge>`, ISO-8601 timestamps → `<ts>`, the base64url `user.id` in creation options → `<b64>`. The concurrent-login step prints only `carol users: <count>`.

- [ ] **Step 2: Start the current server and capture the baseline**

Run: `cd local-server && (PORT=18080 nohup ./gradlew run > /private/tmp/claude-501/s/917614123939/scratchpad/server.log 2>&1 &)`, wait until `curl -sf localhost:18080/` succeeds, then `python3 /private/tmp/claude-501/s/917614123939/scratchpad/replay_flow.py http://localhost:18080 > /private/tmp/claude-501/s/917614123939/scratchpad/baseline.txt`.
Expected: the file holds every block above; status codes match the Error table; `carol users: 1`.

- [ ] **Step 3: Stop only the server you started**

Run: `kill $(lsof -ti tcp:18080 -sTCP:LISTEN)`; then `lsof -ti tcp:18080 -sTCP:LISTEN || echo free`.
Expected: `free`.

- [ ] **Step 4: Check the baseline is stable.** Rerun Step 2 into a second file and `diff` it against `baseline.txt`.

Expected: no diff. A diff means a value is still volatile; extend the normalization until two runs on the same code are identical. No commit (nothing in the repo changed).

---

### Task 2: Config, domain models, domain errors, repository interfaces

**Files:**
- Create: `local-server/src/main/kotlin/dev/zerotap/server/config/ServerConfig.kt`
- Create: `.../domain/model/User.kt`, `StoredCredential.kt`, `IssuedChallenge.kt` (holds `ChallengePurpose` too), `StateSnapshot.kt`
- Create: `.../domain/DomainError.kt`
- Create: `.../domain/repository/UserRepository.kt`, `SessionRepository.kt`, `CredentialRepository.kt`, `ChallengeRepository.kt`

**Interfaces:**
- Produces (package `dev.zerotap.server.config`): `data class ServerConfig(val rpId: String, val rpName: String)` with `companion object { fun fromEnv(): ServerConfig }`, same env vars and defaults as today (`RP_ID` → `localhost`, `RP_NAME` → `ZeroTap Local Demo`).
- Produces (package `dev.zerotap.server.domain.model`): `data class User(val userId: String, val username: String, val passwordSha256: String)`; `class StoredCredential(...)` and `enum class ChallengePurpose { REGISTRATION, AUTHENTICATION }` and `data class IssuedChallenge(...)` with the exact fields of the current `Store.kt`; `data class StateSnapshot(val users: List<UserSnapshot>, val pendingChallenges: Int)` and `data class UserSnapshot(val user: User, val activeSessions: Int, val credentials: List<StoredCredential>)`.
- Produces (package `dev.zerotap.server.domain`): `sealed class DomainError(val code: String, override val message: String) : RuntimeException(message)` with `class BadRequest(code: String, message: String) : DomainError(code, message)` and `class Unauthorized(code: String, message: String) : DomainError(code, message)`.
- Produces (package `dev.zerotap.server.domain.repository`):
  - `interface UserRepository { fun getOrCreate(username: String, passwordSha256: String): User; fun findById(userId: String): User?; fun all(): List<User>; fun clear() }`. `getOrCreate` is atomic, keys on `username.trim().lowercase()`, stores `username.trim()`, and returns the existing user unchanged when one exists.
  - `interface SessionRepository { fun create(userId: String): String; fun userIdFor(token: String): String?; fun countFor(userId: String): Int; fun clear() }`
  - `interface CredentialRepository { fun save(credential: StoredCredential); fun find(credentialId: String): StoredCredential?; fun findByUser(userId: String): List<StoredCredential>; fun clear() }`. `findByUser` is sorted by `createdAt`.
  - `interface ChallengeRepository { fun save(challenge: IssuedChallenge); fun consume(value: String, purpose: ChallengePurpose): IssuedChallenge?; fun pendingCount(): Int; fun clear() }`. `consume` removes the entry and returns `null` when the purpose differs or it expired.

- [ ] **Step 1: Create the files above** by moving the declarations out of the old `Models.kt` / `Store.kt` into the new packages (copy, leave the old ones in place until Task 7). Add a one-line KDoc to each interface method that is not obvious.

- [ ] **Step 2: Compile**

Run: `cd local-server && ./gradlew compileKotlin`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit**

```bash
git add local-server/src/main/kotlin/dev/zerotap/server/config local-server/src/main/kotlin/dev/zerotap/server/domain
git commit -m "Add domain models, errors and repository interfaces to the local server"
```
(End the message with the attribution line required by the session's commit rules.)

---

### Task 3: Data layer (in-memory repositories)

**Files:**
- Create: `.../data/InMemoryUserRepository.kt`, `InMemorySessionRepository.kt`, `InMemoryCredentialRepository.kt`, `InMemoryChallengeRepository.kt`

**Interfaces:**
- Consumes: the four repository interfaces and models from Task 2.
- Produces: `class InMemoryUserRepository : UserRepository`, `class InMemorySessionRepository : SessionRepository`, `class InMemoryCredentialRepository : CredentialRepository`, `class InMemoryChallengeRepository : ChallengeRepository`, each with a public no-arg constructor.

- [ ] **Step 1: Implement the four classes** with `ConcurrentHashMap`s taken from the old `InMemoryStore`. `InMemoryUserRepository` keeps two maps (id → `User`, normalized name → id) and does `getOrCreate` with `computeIfAbsent` exactly like `loginOrCreate` did, using `UUID.randomUUID().toString()` for ids. `InMemorySessionRepository.create` returns `"sess_" + UUID.randomUUID().toString().replace("-", "")`. `InMemoryChallengeRepository.save` first purges expired entries (`now.isAfter(expiresAt)`), then stores; `pendingCount` is the raw map size.

- [ ] **Step 2: Compile**

Run: `cd local-server && ./gradlew compileKotlin`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit** `Add in-memory repositories to the local server`.

---

### Task 4: `webauthn` package

**Files:**
- Create: `.../webauthn/WebAuthn.kt` (copy of the current `WebAuthn.kt`, package `dev.zerotap.server.webauthn`)

**Interfaces:**
- Consumes: `DomainError.BadRequest` from Task 2.
- Produces: `object WebAuthn` with the same public members as today (`b64`, `unb64`, `randomChallenge`, `ClientData`, `ParsedRegistration`, `ParsedAssertion`, `parseRegistration(responseJson: String)`, `parseAssertion(responseJson: String)`, `verifyAssertionSignature(spki: ByteArray, a: ParsedAssertion): Boolean`). The private `bad(message)` now throws `DomainError.BadRequest("invalid_credential_json", message)`. Remove the `io.ktor.http.HttpStatusCode` import.

- [ ] **Step 1: Create the file** with the change above; keep the class-level KDoc and all message texts verbatim.

- [ ] **Step 2: Compile** with `cd local-server && ./gradlew compileKotlin`. Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 3: Commit** `Move WebAuthn helpers into their own package`.

---

### Task 5: Domain services

**Files:**
- Create: `.../domain/service/AuthService.kt`, `RestoreCredentialService.kt`, `DebugService.kt`

**Interfaces:**
- Consumes: Task 2 interfaces and models, `WebAuthn` from Task 4, `ServerConfig`.
- Produces:
  - `class AuthService(private val users: UserRepository, private val sessions: SessionRepository)` with `fun login(username: String, password: String): LoginResult` and `fun requireUser(token: String?): User`; `data class LoginResult(val user: User, val sessionToken: String)`.
    - `login`: blank username or password → `BadRequest("invalid_request", …)`; else `users.getOrCreate(username, sha256(password))`, wrong hash → `Unauthorized("bad_credentials", …)`; then `sessions.create(user.userId)`. `sha256` is the same lowercase-hex helper as the old store.
    - `requireUser`: `null`/unknown token → `Unauthorized("unauthorized", …)`.
  - `class RestoreCredentialService(users: UserRepository, sessions: SessionRepository, credentials: CredentialRepository, challenges: ChallengeRepository, config: ServerConfig)` with:
    - `fun creationOptions(user: User): JsonObject` and `fun authenticationOptions(): JsonObject`: same fields, same key order and same values as the current routes; the challenge is `WebAuthn.randomChallenge()` saved as `IssuedChallenge(value, purpose, userId?, Instant.now().plus(Duration.ofMinutes(5)))` (`REGISTRATION` with the user's id, `AUTHENTICATION` with `null`).
    - `fun register(user: User, registrationResponseJson: String): Registration`; `data class Registration(val credentialId: String, val userId: String, val publicKeyStored: Boolean, val origin: String?)`.
    - `fun restoreLogin(authenticationResponseJson: String): RestoreResult`; `data class RestoreResult(val user: User, val sessionToken: String, val verification: Verification)`; `enum class Verification { SIGNATURE_VERIFIED, SKIPPED_NO_PUBLIC_KEY }`.
    - Both methods follow the check order in Global Constraints. The old `check(issued.purpose == AUTHENTICATION)` is dropped (`consume` already filters by purpose). `restoreLogin` sets `credential.lastUsedAt = Instant.now()` before creating the session.
  - `class DebugService(users, sessions, credentials, challenges)` with `fun snapshot(): StateSnapshot` (users sorted by `username`) and `fun reset()` (clears all four repositories).

- [ ] **Step 1: Implement the three services** per the signatures above, taking logic and messages from the current `Routes.kt` / `Store.kt`.

- [ ] **Step 2: Compile** with `cd local-server && ./gradlew compileKotlin`. Expected: `BUILD SUCCESSFUL`, and `grep -rn "io.ktor" local-server/src/main/kotlin/dev/zerotap/server/{domain,data,webauthn,config}` prints nothing.

- [ ] **Step 3: Commit** `Add domain services to the local server`.

---

### Task 6: API layer

**Files:**
- Create: `.../api/dto/AuthDtos.kt`, `DebugDtos.kt`, `ErrorResponse.kt`
- Create: `.../api/RouteSupport.kt`, `AuthRoutes.kt`, `DebugRoutes.kt`, `ErrorHandling.kt`

**Interfaces:**
- Consumes: services and models from Tasks 2 and 5.
- Produces (package `dev.zerotap.server.api.dto`, `@Serializable`, field names and order identical to the old `Models.kt`): `LoginRequest`, `SessionResponse`, `RegisterRestoreCredentialRequest`, `RegisterRestoreCredentialResponse`, `RestoreLoginRequest`, `ErrorResponse`, `DebugCredential`, `DebugUser`, `DebugSnapshot`; plus mapping functions `fun LoginResult.toDto(): SessionResponse`, `fun RestoreResult.toDto(): SessionResponse` (`verification = verification.name`), `fun Registration.toDto(): RegisterRestoreCredentialResponse`, `fun StateSnapshot.toDto(): DebugSnapshot` (timestamps via `Instant.toString()`, `hasPublicKey = publicKeySpki != null`).
- Produces (package `dev.zerotap.server.api`): `fun Route.authRoutes(auth: AuthService, restore: RestoreCredentialService)`, `fun Route.debugRoutes(debug: DebugService)` (both register under `route("/auth")`), and `fun Application.installErrorHandling()`.
  - `RouteSupport.kt` holds the `internal` helpers `ApplicationCall.say`, `ApplicationCall.bearerToken`, `mask`, `preview`, `respondLogged`, `JsonObject.asString()` moved verbatim from `Routes.kt`.
  - Routes keep every `say(...)` log line with the same text and order. Lines that need service data use the returned values: `origin` and `publicKeyStored` from `Registration`; the `! no publicKey registered…` line when `verification == SKIPPED_NO_PUBLIC_KEY`, logged before the final `· user=…` line.
  - `installErrorHandling` installs `StatusPages` with three handlers: `DomainError` (`BadRequest` → 400, `Unauthorized` → 401, body `ErrorResponse(code, message)`, log `✗ <status> <code>: <message>` as today), `BadRequestException`, and `Throwable`, with the same fallbacks and log lines as the current `Application.kt`.

- [ ] **Step 1: Create the files**, with routes only parsing input, calling one service method and responding.

- [ ] **Step 2: Compile** with `cd local-server && ./gradlew compileKotlin`. Expected: `BUILD SUCCESSFUL` (old and new code coexist; nothing is wired yet).

- [ ] **Step 3: Commit** `Add HTTP layer (DTOs, routes, error handling) to the local server`.

---

### Task 7: Cut over, delete old files, verify, document

**Files:**
- Modify: `local-server/src/main/kotlin/dev/zerotap/server/Application.kt`
- Delete: `Models.kt`, `Routes.kt`, `Store.kt`, `WebAuthn.kt` in `dev/zerotap/server/`
- Modify: `README.md` (add a short "Server code layout" block next to the existing Server API section)

**Interfaces:**
- Consumes: everything above.
- Produces: `fun Application.module()` builds `ServerConfig.fromEnv()`, the four `InMemory*Repository`, the three services, calls `installErrorHandling()`, installs `ContentNegotiation` and `CallLogging` as today, and registers `get("/")` (same JSON) plus `authRoutes(...)` and `debugRoutes(...)`. `main()` and the startup log line are unchanged.

- [ ] **Step 1: Rewire `Application.kt` and delete the four old files.**

- [ ] **Step 2: Compile and confirm no leftovers**

Run: `cd local-server && ./gradlew compileKotlin`, then `ls src/main/kotlin/dev/zerotap/server`.
Expected: `BUILD SUCCESSFUL`; only `Application.kt` and the directories `api config data domain webauthn`.

- [ ] **Step 3: Replay and diff**

Run the Task 1 Step 2 commands with output to `after.txt`, stop the server (Task 1 Step 3), then `diff baseline.txt after.txt` (both in the scratchpad).
Expected: empty diff. Any difference is a behavior change: fix the code, not the baseline.

- [ ] **Step 4: Compare log lines.** Start the server again, run the replay once, and check `server.log` still contains the same line shapes (`→ login`, `← 200 creation options`, `· origin=… publicKey=yes|no`, `! no publicKey registered…`, `· store cleared`, `✗ <status> <code>: …`). Stop the server.

- [ ] **Step 5: Add the README block** (a tree like the one in the design doc, one line per package) and confirm `docs/API.md` needs no edit.

- [ ] **Step 6: Commit**

```bash
git add -A local-server README.md
git commit -m "Wire the local server onto the new layers and remove the flat files"
```
