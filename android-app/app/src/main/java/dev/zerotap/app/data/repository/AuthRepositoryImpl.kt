package dev.zerotap.app.data.repository

import dev.zerotap.app.data.remote.AuthApi
import dev.zerotap.app.data.remote.LoginRequestDto
import dev.zerotap.app.data.remote.RegisterRestoreCredentialRequestDto
import dev.zerotap.app.data.remote.RestoreLoginRequestDto
import dev.zerotap.app.data.remote.SessionDto
import dev.zerotap.app.domain.model.AuthMethod
import dev.zerotap.app.domain.model.Session
import dev.zerotap.app.domain.repository.AuthRepository

class AuthRepositoryImpl(private val api: AuthApi) : AuthRepository {

    override suspend fun login(username: String, password: String): Result<Session> =
        api.login(LoginRequestDto(username, password)).map { it.toSession(AuthMethod.MANUAL_LOGIN) }

    override suspend fun getRestoreCreationOptions(sessionToken: String): Result<String> =
        api.restoreCreationOptions(sessionToken)

    override suspend fun registerRestoreCredential(
        sessionToken: String,
        registrationResponseJson: String,
    ): Result<Unit> =
        api.registerRestoreCredential(sessionToken, RegisterRestoreCredentialRequestDto(registrationResponseJson))

    override suspend fun getRestoreAuthenticationOptions(): Result<String> =
        api.restoreAuthenticationOptions()

    override suspend fun restoreLogin(authenticationResponseJson: String): Result<Session> =
        api.restoreLogin(RestoreLoginRequestDto(authenticationResponseJson))
            .map { it.toSession(AuthMethod.ZERO_TAP_RESTORED) }

    private fun SessionDto.toSession(method: AuthMethod) = Session(userId, username, sessionToken, method)
}
