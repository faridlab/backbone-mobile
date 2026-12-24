package id.startapp.infrastructure.media

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.serviceLoaderEnabled
import coil3.network.ktor3.KtorNetworkFetcherFactory
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import okio.FileSystem

/** The platform's engine, set up to keep no responses and no cookies of its own. */
internal expect fun imageHttpEngine(): HttpClientEngine

/**
 * The one loader and cache of pictures fetched from an address.
 *
 * Pictures are fetched with a client of their own, which has no session: an address can point at
 * any host, so the access token must never go with it. A picture that needs permission has to be
 * allowed by its address, such as a signed one.
 *
 * Such an address can show something private, and the cache cannot tell, so [clear] deletes every
 * picture. It is part of deleting the signed-in user's data.
 */
internal object RemoteImageCache {

    // Made without the loader, so that signing out also deletes what an earlier run stored. The
    // temporary directory is the app's cache directory on both platforms.
    private val disk: DiskCache by lazy {
        DiskCache.Builder()
            .directory(FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "remote_images")
            .build()
    }

    private var loader: ImageLoader? = null

    /** The app's loader. Call from the main thread. */
    fun loader(context: PlatformContext): ImageLoader =
        loader ?: newLoader(context, imageHttpEngine()).also { loader = it }

    fun newLoader(context: PlatformContext, engine: HttpClientEngine): ImageLoader =
        ImageLoader.Builder(context)
            // Only what is listed here may load: a fetcher found on the class path would bring its
            // own client.
            .serviceLoaderEnabled(false)
            .components { add(KtorNetworkFetcherFactory(httpClient = { imageHttpClient(engine) })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context).build() }
            .diskCache { disk }
            .build()

    fun clear() {
        loader?.memoryCache?.clear()
        disk.clear()
    }
}

/** A client with nothing installed: no session, no default headers, no log. */
internal fun imageHttpClient(engine: HttpClientEngine): HttpClient = HttpClient(engine)
