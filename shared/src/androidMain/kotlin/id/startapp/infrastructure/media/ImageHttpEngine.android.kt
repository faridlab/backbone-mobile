package id.startapp.infrastructure.media

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.android.Android

// HttpURLConnection keeps no responses or cookies unless the app installs a cache or cookie handler.
internal actual fun imageHttpEngine(): HttpClientEngine = Android.create()
