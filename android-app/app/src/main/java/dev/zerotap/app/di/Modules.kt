package dev.zerotap.app.di

import androidx.credentials.CredentialManager
import dev.zerotap.app.data.credential.RestoreCredentialManager
import dev.zerotap.app.data.local.SessionRepositoryImpl
import dev.zerotap.app.data.remote.AuthApi
import dev.zerotap.app.data.repository.AuthRepositoryImpl
import dev.zerotap.app.data.repository.InMemoryLogRepository
import dev.zerotap.app.domain.repository.AuthRepository
import dev.zerotap.app.domain.repository.LogRepository
import dev.zerotap.app.domain.repository.RestoreCredentialStore
import dev.zerotap.app.domain.repository.SessionRepository
import dev.zerotap.app.domain.usecase.LogoutUseCase
import dev.zerotap.app.domain.usecase.SignInUseCase
import dev.zerotap.app.domain.usecase.SimulateSessionLossUseCase
import dev.zerotap.app.domain.usecase.ZeroTapSignInUseCase
import dev.zerotap.app.ui.auth.AuthViewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Ktor client + remote API. The base URL is read from DataStore on every call. */
val networkModule = module {
    single {
        HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
            }
            // Ktor 3: without an explicit HttpTimeout it uses the OkHttp engine's (10 s).
        }
    }
    single {
        val sessions = get<SessionRepository>()
        AuthApi(client = get(), logs = get(), baseUrl = { sessions.serverUrl() })
    }
}

/** Repositories and persistence. */
val dataModule = module {
    single<LogRepository> { InMemoryLogRepository() }
    single<SessionRepository> { SessionRepositoryImpl(androidContext()) }
    single<AuthRepository> { AuthRepositoryImpl(get()) }
}

/** androidx.credentials (Credential Manager + Restore Credentials). */
val credentialModule = module {
    single { CredentialManager.create(androidContext()) }
    single<RestoreCredentialStore> { RestoreCredentialManager(androidContext(), get(), get()) }
}

/** Use cases. */
val domainModule = module {
    factory { SignInUseCase(get(), get(), get(), get()) }
    factory { ZeroTapSignInUseCase(get(), get(), get(), get()) }
    factory { LogoutUseCase(get(), get(), get()) }
    factory { SimulateSessionLossUseCase(get(), get()) }
}

val viewModelModule = module {
    viewModel { AuthViewModel(get(), get(), get(), get(), get(), get()) }
}

val appModules = listOf(networkModule, dataModule, credentialModule, domainModule, viewModelModule)
