package id.startapp.infrastructure.di

import app.cash.sqldelight.db.SqlDriver
import id.startapp.application.demo.TodoService
import id.startapp.application.usecases.auth.ChangePasswordUseCase
import id.startapp.application.usecases.auth.CompleteMfaLoginUseCase
import id.startapp.application.usecases.auth.EnrolAtSignInUseCase
import id.startapp.application.usecases.auth.GetCurrentUserUseCase
import id.startapp.application.usecases.auth.LoginUseCase
import id.startapp.application.usecases.auth.LogoutUseCase
import id.startapp.application.usecases.auth.RefreshTokenUseCase
import id.startapp.application.usecases.auth.RegisterUseCase
import id.startapp.application.usecases.auth.RequestPasswordResetUseCase
import id.startapp.application.usecases.auth.ResendVerificationUseCase
import id.startapp.application.usecases.auth.ResetPasswordUseCase
import id.startapp.application.usecases.auth.VerifyEmailUseCase
import id.startapp.core.usecase.toUseCases
import id.startapp.domain.auth.repository.AuthRepository
import id.startapp.domain.demo.repository.TodoRepository
import id.startapp.domain.notification.NotificationInbox
import id.startapp.infrastructure.auth.BiometricAuthManager
import id.startapp.infrastructure.crypto.CryptoProvider
import id.startapp.infrastructure.crypto.RecordCipher
import id.startapp.infrastructure.database.dao.CacheDao
import id.startapp.infrastructure.database.dao.ConflictDao
import id.startapp.infrastructure.database.dao.MediaCacheDao
import id.startapp.infrastructure.database.dao.OutboxDao
import id.startapp.infrastructure.database.dao.SyncHistoryDao
import id.startapp.infrastructure.database.dao.TodoDao
import id.startapp.infrastructure.events.AppEventBus
import id.startapp.infrastructure.featureflags.FeatureFlagManager
import id.startapp.infrastructure.featureflags.NoOpRemoteConfigProvider
import id.startapp.infrastructure.featureflags.RemoteConfigProvider
import id.startapp.infrastructure.media.MediaCacheManager
import id.startapp.infrastructure.media.RemoteImageCache
import id.startapp.infrastructure.network.BuildConfig
import id.startapp.infrastructure.network.DefaultTokenRefreshProvider
import id.startapp.infrastructure.network.HttpClientFactory
import id.startapp.infrastructure.network.InMemoryCache
import id.startapp.infrastructure.network.TokenRefreshProvider
import id.startapp.infrastructure.network.api.AuthApi
import id.startapp.infrastructure.network.api.AuthApiClient
import id.startapp.infrastructure.network.api.NotificationInboxApiClient
import id.startapp.infrastructure.push.PushTokenApiClient
import id.startapp.infrastructure.repository.AuthRepositoryImpl
import id.startapp.infrastructure.repository.TodoCrudRepository
import id.startapp.infrastructure.repository.TodoRepositoryImpl
import id.startapp.infrastructure.repository.UserProfileCache
import id.startapp.infrastructure.sync.LocalUserData
import id.startapp.infrastructure.sync.OutboxManager
import id.startapp.infrastructure.sync.SyncEngine
import id.startapp.infrastructure.sync.SyncEntityRegistry
import id.startapp.infrastructure.sync.SyncStateHolder
import id.startapp.infrastructure.sync.SyncWorker
import id.startapp.infrastructure.sync.VersionTracker
import id.startapp.presentation.appearance.Appearance
import id.startapp.presentation.resource.ResourceRegistry
import id.startapp.presentation.resource.toHomeResources
import id.startapp.presentation.resource.todoResource
import id.startapp.presentation.shell.AppShell
import id.startapp.product.productModule
import id.startapp.presentation.words.Words
import io.ktor.client.HttpClient
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.qualifier.named
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * Koin entry point. Platform-specific bits (SqlDriver, DataStore) come from [platformModule].
 */
fun initKoin(config: KoinAppDeclaration = {}) {
    startKoin {
        config()
        modules(appModules(platformModule))
    }
}

expect val platformModule: Module

val storageModule = module {
    single<RemoteConfigProvider> { NoOpRemoteConfigProvider() }
    single { FeatureFlagManager(storage = get(), remoteConfigProvider = get(), isDebug = BuildConfig.IS_DEBUG) }
}

val databaseModule = module {
    single { TodoDao() }
    single { CryptoProvider() }
    single { RecordCipher(get<CryptoProvider>()) }
    single { CacheDao(cipher = get()) }
    single { OutboxDao(cipher = get()) }
    single { ConflictDao(cipher = get()) }
    single { SyncHistoryDao() }
    single { MediaCacheDao() }
    single { SyncStateHolder(connectivityMonitor = get(), outboxDao = get(), conflictDao = get()) }
    single { OutboxManager(outboxDao = get(), connectivityMonitor = get(), keyValueStorage = get(), appEventBus = get(), syncStateHolder = get()) }
    single { SyncEntityRegistry() }
    single { SyncEngine(outboxManager = get(), conflictDao = get(), syncHistoryDao = get(), entityRegistry = get(), keyValueStorage = get(), syncStateHolder = get(), appEventBus = get()) }
    single {
        LocalUserData(
            syncEngine = get(),
            entityRegistry = get(),
            keyValueStorage = get(),
            syncStateHolder = get(),
            clearImages = RemoteImageCache::clear,
        )
    }
    single {
        val koin = this
        SyncWorker(cacheDao = get(), syncEngine = get()) { koin.get<AuthRepository>().isAuthenticated() }
    }
    single { VersionTracker(cacheDao = get()) }
    single { BiometricAuthManager() }
    single { MediaCacheManager(mediaCacheDao = get(), keyValueStorage = get()) }
}

val networkModule = module {
    single { HttpClientFactory }
    single { InMemoryCache() }
    single { AppEventBus() }

    single<HttpClient>(named("unauthenticated")) { HttpClientFactory.create() }

    single<AuthApiClient>(named("refreshClient")) {
        AuthApiClient(httpClient = get(named("unauthenticated")))
    }
    single<TokenRefreshProvider> {
        DefaultTokenRefreshProvider(
            refreshApiClient = get<AuthApiClient>(named("refreshClient")),
            tokenStorage = get(),
        )
    }

    single<HttpClient>(named("authenticated")) {
        HttpClientFactory.create(
            tokenStorage = get(),
            tokenRefreshProvider = get(),
            appEventBus = get(),
        )
    }

    single { AuthApiClient(httpClient = get(named("authenticated"))) } bind AuthApi::class
    single<NotificationInbox> { NotificationInboxApiClient(httpClient = get(named("authenticated"))) }
    single { PushTokenApiClient(httpClient = get(named("authenticated")), baseUrl = BuildConfig.API_BASE_URL) }
}

val repositoryModule = module {
    single { UserProfileCache(storage = get(), cipher = get()) }

    single<AuthRepository> {
        AuthRepositoryImpl(
            authApiClient = get<AuthApi>(),
            tokenStorage = get(),
            tokenRefreshProvider = get(),
            profileCache = get(),
            clearLocalUserData = { get<LocalUserData>().clear() },
            ownerStorage = get(),
        )
    }

    single<TodoRepository> { TodoRepositoryImpl(todoDao = get()) }
}

val useCaseModule = module {
    // Written out: factoryOf would also ask Koin for the rate limiter, which has a default.
    factory { LoginUseCase(authRepository = get()) }
    factoryOf(::CompleteMfaLoginUseCase)
    factoryOf(::EnrolAtSignInUseCase)
    factoryOf(::LogoutUseCase)
    factoryOf(::ChangePasswordUseCase)
    factoryOf(::RefreshTokenUseCase)
    factoryOf(::GetCurrentUserUseCase)
    factory { RegisterUseCase(authRepository = get()) }
    factoryOf(::VerifyEmailUseCase)
    factoryOf(::ResendVerificationUseCase)
    factoryOf(::RequestPasswordResetUseCase)
    factoryOf(::ResetPasswordUseCase)
}

/** The records the CRUD screens offer. Register an app's own resources here or from its own module. */
val resourceModule = module {
    single {
        // The todo tables need the database, which a platform opens when its driver is first asked for.
        get<SqlDriver>()
        ResourceRegistry().apply {
            register(todoResource(TodoService(TodoCrudRepository(get()).toUseCases())))
        }
    }
}

val presentationModule = module {
    // Home offers every registered resource the user may read.
    single { get<ResourceRegistry>().toHomeResources() }
    // The skeleton's own layout; a product's module replaces this definition.
    single { AppShell() }
    single { Words(storage = get()) }
    single { Appearance(storage = get()) }
}

/** Everything the app registers itself, on every platform. */
internal val sharedModules = listOf(
    storageModule,
    databaseModule,
    networkModule,
    repositoryModule,
    useCaseModule,
    resourceModule,
    presentationModule,
)

/** Every module of the app, in loading order: a later definition replaces an earlier one. */
internal fun appModules(platform: Module, product: Module = productModule): List<Module> =
    sharedModules + platform + product
