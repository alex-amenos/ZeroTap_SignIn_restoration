# Zero-Tap Sign-In Restoration (Restore Credentials API)

Proyecto educativo para aprender e implementar **Zero-Tap Sign-In** en Android con la
**Restore Credentials API** (`androidx.credentials`), con un **servidor local en Kotlin (Ktor)**
para probar el flujo completo de extremo a extremo.

```
ZeroTap_SignIn_restoration/
├── README.md
├── local-server/   → Ktor (Netty) · http://0.0.0.0:8080 · almacenamiento en memoria
└── android-app/    → Kotlin · Jetpack Compose · Material 3 · MVI · Koin · Ktor Client · DataStore
```

> **Estado de verificación:** el código se escribió contra la documentación oficial de
> Android (*Implement / Test Restore Credentials*) y la guía de referencia, pero **no se ha
> compilado ni ejecutado** (el entorno donde se generó no tenía acceso a Maven/Gradle).
> Mira la sección [Puntos a verificar](#puntos-a-verificar) antes de nada.

---

## 1. Cómo funciona

```
 Primer login (dispositivo A)                         Dispositivo nuevo / reinstalación (B)
 ─────────────────────────────                        ──────────────────────────────────────
 app ─ POST /auth/login ───────────────▶ servidor     Android restaura datos de la app
 app ◀─ userId, sessionToken ───────────                   └▶ BackupAgent.onRestoreFinished()  (Tier 1, 2º plano)
 app ─ GET  /auth/restore-credential/options ▶              o  AuthViewModel al abrir la app    (Tier 2, 1º plano)
 app ◀─ opciones WebAuthn (challenge, user…)          app ─ GET  /auth/restore-login/options ─▶ servidor
 CredentialManager.createCredential(                  app ◀─ challenge
   CreateRestoreCredentialRequest(requestJson))       CredentialManager.getCredential(
   └▶ Play services crea una clave ES256 y la             GetRestoreCredentialOption(authJson))
      respalda cifrada (E2EE) con el backup de Android    └▶ RestoreCredential.authenticationResponseJson
 app ─ POST /auth/restore-credential ──▶ guarda       app ─ POST /auth/restore-login ──────────▶ valida challenge,
        { registrationResponseJson }     credencial          { authenticationResponseJson }       credentialId, firma
                                                      app ◀─ userId, username, sessionToken  → Home (ZERO_TAP_RESTORED)
```

La Restore Credential es una clave WebAuthn-compatible (ES256 / P-256). La **sesión no viaja
en el backup**: `DataStore` está excluido (`data_extraction_rules.xml` / `backup_rules.xml`);
lo único que viaja es la clave, y es el servidor quien emite una sesión nueva tras verificarla.

---

## 2. Requisitos

| Qué | Versión |
|---|---|
| JDK | 17+ |
| Android Studio | Otter (2025.2.1) o superior (recomendado por la doc para probar backup/restore) |
| `androidx.credentials` + `credentials-play-services-auth` | **≥ 1.5.0** (catálogo: `1.5.0`; la doc oficial muestra `1.7.0-alpha03`; usa la última estable) |
| `minSdk` | **28** (Android 9) — requisito de Restore Credentials |
| Google Play services | **≥ 24.22** (`242200000`) |
| Emulador / dispositivo | Imagen **Google Play** (no AOSP ni "Google APIs"), cuenta Google, **bloqueo de pantalla** (PIN/patrón/contraseña) |
| App | Build **debug** (debuggable) |

Sin cuenta Google + bloqueo de pantalla, `createCredential` con backup en la nube lanza
`E2eeUnavailableException`; la app reintenta con `isCloudBackupEnabled = false`
(solo restauración device-to-device).

---

## 3. Servidor local

```bash
cd local-server
./gradlew run                 # escucha en 0.0.0.0:8080
# opcional: RP_ID=mi.dominio.test PORT=8080 ./gradlew run
```

Desde el emulador es `http://10.0.2.2:8080`. Cada petición se imprime en consola
(`→` entrada, `←` respuesta, `✗` error).

| Método | Ruta | Descripción |
|---|---|---|
| POST | `/auth/login` | `{username, password}` → `{userId, username, sessionToken}`. El primer login crea el usuario; los siguientes exigen la misma contraseña. |
| GET | `/auth/restore-credential/options` | *(Bearer)* Opciones WebAuthn de creación → `CreateRestoreCredentialRequest.requestJson`. **Añadido** (necesario: el cliente no puede inventar el challenge). |
| POST | `/auth/restore-credential` | *(Bearer)* `{registrationResponseJson}` → guarda la credencial del usuario. |
| GET | `/auth/restore-login/options` | Sin auth. Opciones de autenticación `{challenge, allowCredentials:[], rpId}` → `GetRestoreCredentialOption`. **Añadido.** |
| POST | `/auth/restore-login` | `{authenticationResponseJson}` → valida y devuelve sesión nueva (`verification` indica cómo). |
| GET | `/auth/users` | Debug: usuarios, sesiones activas y credenciales. |
| POST | `/auth/reset` | Vacía todo el estado en memoria. |

**Qué valida `restore-login`:** challenge emitido por el servidor (un solo uso, 5 min),
`clientData.type`, `credentialId` registrado, `userHandle` coherente y **firma ES256** si el
registro incluyó `response.publicKey` (SPKI); si no, responde `verification:
"SKIPPED_NO_PUBLIC_KEY"`. **No** valida origin/rpIdHash, signCount ni attestation: para
producción usa una librería WebAuthn de servidor.

Prueba rápida sin app:

```bash
curl -s -X POST localhost:8080/auth/login -H 'Content-Type: application/json' \
     -d '{"username":"demo","password":"demo123"}'
curl -s localhost:8080/auth/restore-login/options
curl -s localhost:8080/auth/users
curl -s -X POST localhost:8080/auth/reset
```

---

## 4. App Android

```bash
cd android-app
./gradlew :app:assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug         # instala en el dispositivo/emulador conectado
```

(o abre `android-app/` en Android Studio y pulsa *Run*).

**URL del servidor** (campo editable en la pantalla de Login, se guarda en DataStore):

| Entorno | URL |
|---|---|
| Emulador | `http://10.0.2.2:8080` (por defecto) |
| Dispositivo físico por USB | `adb reverse tcp:8080 tcp:8080` y usa `http://localhost:8080` |
| Dispositivo físico por Wi-Fi | `http://<IP-del-PC>:8080` **y** añade esa IP a `res/xml/network_security_config.xml` |

La configuración de red solo permite *cleartext* para `10.0.2.2`, `localhost` y `127.0.0.1`.

### Arquitectura

```
ui/      Compose + MVI   AuthContract (State · Intent · Effect), AuthViewModel (onIntent → reduce),
                         LoginRoute/LoginScreen y HomeRoute/HomeScreen (Route = stateful, Screen = stateless)
domain/  modelos, interfaces de repositorio y casos de uso (SignIn, ZeroTapSignIn, Logout, SimulateSessionLoss)
data/    AuthApi (Ktor Client) · SessionRepositoryImpl (DataStore) · RestoreCredentialManager (androidx.credentials)
di/      networkModule · dataModule · credentialModule · domainModule · viewModelModule (Koin)
backup/  ZeroTapBackupAgent  → restauración en segundo plano (Tier 1)
```

### Pantallas

- **Login / Restauración:** al abrir sin sesión local se lanza `AuthIntent.AppStarted` →
  Zero-Tap automático. Botón *Sign In* (login manual + creación y registro de la Restore
  Credential), botón *Reintentar Zero-Tap* y panel de logs en vivo.
- **Home:** `username`, `userId`, `sessionToken`, método (`MANUAL_LOGIN` / `ZERO_TAP_RESTORED`),
  logs en vivo, **Simular pérdida de sesión local** (borra DataStore, conserva la credencial)
  y **Cerrar sesión (Logout completo)** (borra sesión **y** Restore Credential con
  `TYPE_CLEAR_RESTORE_CREDENTIAL`).

Los logs también salen por Logcat con el tag `ZeroTap`.

---

## 5. Probar el flujo

### Prueba A — rápida (mismo dispositivo, sin backup)

1. Arranca el servidor y abre la app. Haz **Sign In** → Home (`MANUAL_LOGIN`). Los logs deben
   mostrar `Restore Credential creada y registrada en el servidor ✔`.
2. Comprueba el servidor: `curl -s localhost:8080/auth/users` → el usuario tiene 1 credencial.
3. Pulsa **Simular pérdida de sesión local**, cierra la app del todo (deslizar en recientes
   o `adb shell am force-stop dev.zerotap.app`) y ábrela de nuevo.
4. Debe entrar sola a Home con método `ZERO_TAP_RESTORED` y un `sessionToken` distinto.

### Prueba B — Backup & Restore real con `adb`

Requisitos: emulador Google Play con cuenta Google y PIN, app debug instalada.

```bash
# 0) Play services ≥ 242200000
adb shell dumpsys package com.google.android.gms | grep -E "versionCode|versionName"

# 1) Habilitar backup y comprobar transporte
adb shell bmgr enable true
adb shell bmgr list transports

# 2) En la app: Sign In (se crea la Restore Credential). Luego fuerza el backup:
adb shell bmgr backupnow dev.zerotap.app

# 3) Simula "dispositivo nuevo": desinstala e instala de nuevo (SIN abrir la app)
adb uninstall dev.zerotap.app
adb install app/build/outputs/apk/debug/app-debug.apk

# 4) Restaura los datos de la app (dispara onRestoreFinished)
adb shell bmgr list sets                       # anota el <token> más reciente
adb shell bmgr restore <token> dev.zerotap.app

# 5) Observa el resultado
adb logcat -s ZeroTap
```

En Logcat debes ver `onRestoreFinished() → intentando Zero-Tap en segundo plano` y
`Zero-Tap en segundo plano OK para demo`. Al abrir la app por primera vez ya estarás en Home
con `ZERO_TAP_RESTORED`. Si el Tier 1 no se ejecuta, al abrir la app el Tier 2 (intento en
primer plano) hace lo mismo y lo verás en el panel de logs.

> Si `bmgr restore` no restaura nada, prueba a ejecutar `adb shell bmgr backupnow dev.zerotap.app`
> dos veces o usa la prueba C.

### Prueba C — Android Studio (recomendada por la doc)

1. Ejecuta la app en el emulador y haz Sign In.
2. Barra del emulador → **Backup App Data** → *Cloud* (necesita `allowBackup="true"`) o
   *Device to Device*.
3. `adb uninstall dev.zerotap.app` + reinstala. Antes: *Run > Edit Configurations > Launch
   Options > Launch = **Nothing*** para que no se abra la app y puedas ver el restore en segundo plano.
4. **Restore App Data** y elige el backup. Mira Logcat (`ZeroTap`).

### Checklist de verificación

- [ ] Cloud restore: cuenta Google + backup activado + bloqueo de pantalla.
- [ ] Fallback E2EE: quita el bloqueo de pantalla → `E2eeUnavailableException` → reintento con `isCloudBackupEnabled=false` (logs `WARN`).
- [ ] Tier 2: activa modo avión durante el restore, desactívalo y abre la app → restaura en primer plano.
- [ ] Logout: tras *Logout completo* y backup/reinstalación/restore, la app arranca **sin** sesión (`NoRestoreCredential`).
- [ ] `POST /auth/reset` y reabrir: el servidor responde 401 `unknown_credential` y la app borra la credencial local.

---

## 6. Notas de API / versión (también comentadas en el código)

- `CreateRestoreCredentialRequest(requestJson, isCloudBackupEnabled = true)`: `requestJson` es un
  `PublicKeyCredentialCreationOptionsJSON`. `user.id` debe ser base64url de 1–64 bytes
  (el servidor usa los bytes UTF-8 del `userId`).
- `GetRestoreCredentialOption(authenticationJson)` **no se puede combinar** con otras opciones
  en el mismo `GetCredentialRequest` (`IllegalArgumentException`).
- El resultado es `RestoreCredential.authenticationResponseJson`.
- Borrado: `ClearCredentialStateRequest(ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL)`.
- Excepciones tratadas: `NoCredentialException`, `E2eeUnavailableException`,
  `Create/GetCredentialProviderConfigurationException` (sin Play services adecuado → login manual).
- `android:allowBackup="true"` + `android:fullBackupOnly="true"` (BackupAgent nuevo) + reglas
  que excluyen el DataStore. El marcador `has_synced_restore_credential` va en `noBackupFilesDir`.

---

## Puntos a verificar

1. **Compilación:** no se ha compilado. Versiones del catálogo (AGP 8.7.3, Kotlin 2.1.0, Compose
   BOM 2024.12.01, Koin 4.0.0, Ktor 3.0.3…) son valores conocidos, no necesariamente las últimas.
2. **`androidx.credentials`:** catálogo en `1.5.0` (mínimo exigido). Sube a la última estable.
3. **Manifest:** `PROPERTY_USE_RESTRICTED_BACKUP_MODE` se declara como `<property>`; la guía de
   referencia lo llama *meta-data flag*. Confirma el formato en la doc oficial actual.
4. **Koin:** `viewModel { }` se importa de `org.koin.core.module.dsl.viewModel` (Koin 4.x).
5. **Servidor:** la firma solo se verifica si la respuesta de registro trae `response.publicKey`;
   no se parsea `attestationObject` (CBOR). `rpId` por defecto = `localhost` (configurable con `RP_ID`);
   si Play services rechazase ese valor, cámbialo.
6. **`backup_anchor.txt`:** fichero inofensivo que crea la app para que el backup nunca quede
   vacío al excluir DataStore; es una precaución de la demo, no un requisito documentado.
7. **BackupAgent / `bmgr`:** su comportamiento depende del transporte de backup del emulador;
   usa la prueba C si la B no restaura.
