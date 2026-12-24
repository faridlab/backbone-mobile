package id.startapp.presentation.ui.components.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import id.startapp.infrastructure.media.RemoteImageCache
import id.startapp.presentation.words.LocalWords

/**
 * A picture from an http or https address, cached in memory and on disk.
 *
 * It shows a plain surface while loading, and a quiet icon when there is no picture to show. It has
 * no size of its own, so give [modifier] one (a size, or a width with an aspect ratio): the picture
 * is decoded at about that size, and nothing moves when it arrives.
 *
 * The request carries no session, and signing out deletes what was cached.
 *
 * The cache goes by the address and ignores the server's cache headers, so a picture that changes
 * needs a new address.
 *
 * @param url the address; null or blank shows the unavailable state without a request
 * @param contentDescription what the picture shows, for screen readers; null when it only decorates
 * @param colorFilter applied to the picture, not to the surface or the unavailable icon
 */
@Composable
fun RemoteImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    colorFilter: ColorFilter? = null,
) {
    val loader = RemoteImageCache.loader(LocalPlatformContext.current)
    RemoteImage(url, contentDescription, loader, modifier, contentScale, colorFilter)
}

@Composable
internal fun RemoteImage(
    url: String?,
    contentDescription: String?,
    loader: ImageLoader,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    colorFilter: ColorFilter? = null,
) {
    val address = url?.takeIf { it.isNotBlank() }
    var failed by remember(address, loader) { mutableStateOf(address == null) }
    var loaded by remember(address, loader) { mutableStateOf(false) }
    val unavailable = LocalWords.current("common.image_unavailable")
    val described = if (contentDescription == null) {
        Modifier
    } else {
        Modifier.semantics(mergeDescendants = true) {
            this.contentDescription = contentDescription
            role = Role.Image
            if (failed) stateDescription = unavailable
        }
    }
    val surface = if (loaded) Modifier else Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
    Box(modifier.clipToBounds().then(surface).then(described), contentAlignment = Alignment.Center) {
        if (address != null) {
            AsyncImage(
                model = address,
                // The box describes the picture in every state.
                contentDescription = null,
                imageLoader = loader,
                modifier = Modifier.matchParentSize(),
                contentScale = contentScale,
                colorFilter = colorFilter,
                onState = { state ->
                    loaded = state is AsyncImagePainter.State.Success
                    failed = state is AsyncImagePainter.State.Error
                },
            )
        }
        if (failed) {
            Icon(
                imageVector = Icons.Outlined.BrokenImage,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
