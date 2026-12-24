package id.startapp.infrastructure.media

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin

// The system's URL cache is a second store on disk that signing out would not empty.
internal actual fun imageHttpEngine(): HttpClientEngine = Darwin.create {
    configureSession {
        setURLCache(null)
        setHTTPCookieStorage(null)
    }
}
