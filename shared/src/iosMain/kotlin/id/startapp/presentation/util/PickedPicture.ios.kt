package id.startapp.presentation.util

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFURLRef
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSItemProvider
import platform.Foundation.NSMutableData
import platform.Foundation.NSURL
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.CGImageSourceCreateWithURL
import platform.ImageIO.CGImageSourceRef
import platform.ImageIO.kCGImageDestinationLossyCompressionQuality
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

internal const val MAX_PICKED_SIDE = 2048
private const val PICKED_QUALITY = 0.9

/**
 * Reads the picture [provider] offers, downloading it first when it is only in the cloud, and hands it
 * to [onImagePicked] as [pickedJpeg] makes it; [onFailed] when there is no picture to be had.
 * Both are called on the main thread.
 */
internal fun loadPickedPicture(provider: NSItemProvider, onImagePicked: (ByteArray) -> Unit, onFailed: () -> Unit) {
    // The file is deleted when this block returns, so it is read here, off the main thread.
    provider.loadFileRepresentationForTypeIdentifier("public.image") { url, _ ->
        val picture = url?.let(::pickedJpeg)
        dispatch_async(dispatch_get_main_queue()) {
            if (picture != null) onImagePicked(picture) else onFailed()
        }
    }
}

/** The picture in the file at [url] as [toJpeg] makes it; null when it is not a picture. */
@OptIn(ExperimentalForeignApi::class)
internal fun pickedJpeg(url: NSURL): ByteArray? {
    @Suppress("UNCHECKED_CAST")
    val file = CFBridgingRetain(url) as CFURLRef
    return CGImageSourceCreateWithURL(file, null).also { CFRelease(file) }?.toJpeg(MAX_PICKED_SIDE, PICKED_QUALITY)
}

/**
 * The picture in [data] as [toJpeg] makes it; null when it is not a picture. A caller that has to send
 * something smaller than what the picker hands over says how long its [side] may be.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun pickedJpeg(data: NSData, side: Int = MAX_PICKED_SIDE, quality: Double = PICKED_QUALITY): ByteArray? {
    @Suppress("UNCHECKED_CAST")
    val bytes = CFBridgingRetain(data) as CFDataRef
    return CGImageSourceCreateWithData(bytes, null).also { CFRelease(bytes) }?.toJpeg(side, quality)
}

/**
 * A JPEG of the first picture, upright, at most [side] pixels long, and with none of the original's
 * metadata. A smaller picture keeps its size. ImageIO scales while it decodes, so a large photo is never held whole in memory.
 */
@OptIn(ExperimentalForeignApi::class)
private fun CGImageSourceRef.toJpeg(side: Int, quality: Double): ByteArray? {
    val image = withOptions(
        kCGImageSourceCreateThumbnailFromImageAlways to true,
        kCGImageSourceCreateThumbnailWithTransform to true,
        kCGImageSourceThumbnailMaxPixelSize to side,
    ) { CGImageSourceCreateThumbnailAtIndex(this, 0u, it) }
    CFRelease(this)
    if (image == null) return null

    val output = NSMutableData()
    @Suppress("UNCHECKED_CAST")
    val sink = CFBridgingRetain(output) as platform.CoreFoundation.CFMutableDataRef
    @Suppress("UNCHECKED_CAST")
    val type = CFBridgingRetain("public.jpeg") as CFStringRef
    val destination = CGImageDestinationCreateWithData(sink, type, 1u, null)
    val written = destination != null && withOptions(
        kCGImageDestinationLossyCompressionQuality to quality,
    ) {
        CGImageDestinationAddImage(destination, image, it)
        CGImageDestinationFinalize(destination)
    }
    destination?.let { CFRelease(it) }
    CFRelease(type)
    CFRelease(sink)
    CFRelease(image)
    return if (written) output.toByteArray() else null
}

/** Runs [block] with [options] as the dictionary ImageIO takes. */
@OptIn(ExperimentalForeignApi::class)
private fun <T> withOptions(vararg options: Pair<CFStringRef?, Any>, block: (CFDictionaryRef) -> T): T {
    val keys = options.associate { (key, value) ->
        // The key constants are kept by ImageIO, so bridging one takes nothing over.
        CFBridgingRelease(platform.CoreFoundation.CFRetain(key)) to value
    }
    @Suppress("UNCHECKED_CAST")
    val dictionary = CFBridgingRetain(keys) as CFDictionaryRef
    return try {
        block(dictionary)
    } finally {
        CFRelease(dictionary)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}
