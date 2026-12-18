package dev.zerotap.app.data.remote

import dev.zerotap.app.domain.model.AuthError
import dev.zerotap.app.domain.repository.LogRepository
import dev.zerotap.app.domain.repository.d
import dev.zerotap.app.domain.repository.e
import dev.zerotap.app.domain.repository.i
import dev.zerotap.app.domain.repository.w
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import java.io.IOException

@Serializable
data class LoginRequestDto(val username: String, val password: String)

@Serializable
data class SessionDto(val userId: String, val username: String, val sessionToken: String)

@Serializable
data class RegisterRestoreCredentialRequestDto(val registrationResponseJson: String)

@Serializable
data class RestoreLoginRequestDto(val authenticationResponseJson: String)

/** HTTP client for the local server. `baseUrl` is read on every call (the URL is editable in the UI). */
class AuthApi(
    private val client: HttpClient,
    private val logs: LogRepository,
    private val baseUrl: suspend () -> String,
) {
    suspend fun login(request: LoginRequestDto): Result<SessionDto> =
        send("POST /auth/login") { base ->
            client.post("$base/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }.mapCatching { it.body<SessionDto>() }

    suspend fun restoreCreationOptions(sessionToken: String): Result<String> =
        send("GET /auth/restore-credential/options") { base ->
            client.get("$base/auth/restore-credential/options") { bearerAuth(sessionToken) }
        }.mapCatching { it.bodyAsText() }

    suspend fun registerRestoreCredential(
        sessionToken: String,
        request: RegisterRestoreCredentialRequestDto,
    ): Result<Unit> =
        send("POST /auth/restore-credential") { base ->
            client.post("$base/auth/restore-credential") {
                bearerAuth(sessionToken)
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }.map { }

    suspend fun restoreAuthenticationOptions(): Result<String> =
        send("GET /auth/restore-login/options") { base ->
            client.get("$base/auth/restore-login/options")
        }.mapCatching { it.bodyAsText() }

    suspend fun restoreLogin(request: RestoreLoginRequestDto): Result<SessionDto> =
        send("POST /auth/restore-login") { base ->
            client.post("$base/auth/restore-login") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }.mapCatching { it.body<SessionDto>() }

    private suspend fun send(
        label: String,
        block: suspend (base: String) -> HttpResponse,
    ): Result<HttpResponse> {
        val base = baseUrl().trim().trimEnd('/')
        logs.d(TAG, "→ $label  [$base]")
        return try {
            val response = block(base)
            if (response.status.isSuccess()) {
                logs.i(TAG, "← ${response.status.value} $label")
                Result.success(response)
            } else {
                val body = response.bodyAsText()
                logs.w(TAG, "← ${response.status.value} $label: ${body.take(200)}")
                Result.failure(AuthError.Server(response.status.value, body))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            logs.e(TAG, "✗ $label: ${e.message}")
            Result.failure(AuthError.Network(e))
        } catch (e: Exception) {
            logs.e(TAG, "✗ $label: ${e.message}")
            Result.failure(AuthError.Unknown(e))
        }
    }

    private companion object {
        const val TAG = "Server"
    }
}
