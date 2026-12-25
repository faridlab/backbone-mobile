package id.startapp.presentation.util

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.useContents
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFURLRef
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSItemProvider
import platform.Foundation.NSItemProviderRepresentationVisibilityAll
import platform.Foundation.NSRunLoop
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.Foundation.writeToURL
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithURL
import platform.ImageIO.CGImageDestinationFinalize
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateWithURL
import platform.ImageIO.kCGImagePropertyGPSDictionary
import platform.ImageIO.kCGImagePropertyOrientation
import platform.UIKit.UIColor
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIRectFill
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the pickers hand over, made from files written here. */
@OptIn(ExperimentalForeignApi::class)
class PickedPictureTest {

    @Test
    fun `a large turned photo arrives upright and smaller and without its location`() {
        // Stored 4000 wide, with a note that it is to be shown turned a quarter.
        val file = photo("public.jpeg", width = 4000, height = 3000, orientation = 6)
        assertTrue("{GPS}" in properties(file))

        val picture = assertNotNull(pickedJpeg(file))

        assertContentEquals(JPEG, picture.copyOf(JPEG.size))
        assertEquals(1536 to 2048, size(picture))
        val properties = properties(write(picture))
        assertFalse("{GPS}" in properties)
        assertTrue(properties["Orientation"].let { it == null || it.toString() == "1" })
    }

    @Test
    fun `a HEIC photo arrives as a JPEG of its own size`() {
        val picture = assertNotNull(pickedJpeg(photo("public.heic", width = 800, height = 600)))

        assertContentEquals(JPEG, picture.copyOf(JPEG.size))
        assertEquals(800 to 600, size(picture))
    }

    @Test
    fun `a caller can ask for a shorter side`() {
        val file = photo("public.jpeg", width = 4000, height = 3000, orientation = 6)

        val picture = assertNotNull(pickedJpeg(assertNotNull(NSData.dataWithContentsOfURL(file)), side = 1600))

        assertEquals(1200 to 1600, size(picture))
    }

    @Test
    fun `a file that is not a picture gives nothing`() {
        assertNull(pickedJpeg(write("not a picture".encodeToByteArray())))
    }

    @Test
    fun `a picked file is handed over on the main thread`() {
        var picture: ByteArray? = null
        var onMain = false
        loadPickedPicture(
            provider("public.image", photo("public.heic", width = 800, height = 600)),
            onImagePicked = {
                picture = it
                onMain = NSThread.isMainThread
            },
            onFailed = {},
        )

        waitFor { picture != null }

        assertTrue(onMain)
        assertEquals(800 to 600, size(assertNotNull(picture)))
    }

    @Test
    fun `a choice that holds no picture is reported on the main thread`() {
        var failedOnMain: Boolean? = null
        loadPickedPicture(
            NSItemProvider(),
            onImagePicked = {},
            onFailed = { failedOnMain = NSThread.isMainThread },
        )

        waitFor { failedOnMain != null }

        assertEquals(true, failedOnMain)
    }

    /** A picture offered the way the photo picker offers one: by its type, read through a file. */
    private fun provider(type: String, file: NSURL) = NSItemProvider().apply {
        val contents = assertNotNull(NSData.dataWithContentsOfURL(file))
        registerDataRepresentationForTypeIdentifier(type, NSItemProviderRepresentationVisibilityAll) { handOver ->
            handOver?.invoke(contents, null)
            null
        }
    }

    private fun waitFor(done: () -> Boolean) {
        repeat(200) {
            if (done()) return
            NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
        }
    }

    // The extension is what an item provider reads the file's type from.
    private fun temporaryFile(extension: String): NSURL =
        NSURL.fileURLWithPath(NSTemporaryDirectory() + NSUUID().UUIDString() + "." + extension)

    private fun write(bytes: ByteArray): NSURL {
        val file = temporaryFile("jpg")
        bytes.toData().writeToURL(file, atomically = true)
        return file
    }

    private fun photo(type: String, width: Int, height: Int, orientation: Int = 1): NSURL {
        val format = UIGraphicsImageRendererFormat().apply { scale = 1.0 }
        val image: UIImage = UIGraphicsImageRenderer(CGSizeMake(width.toDouble(), height.toDouble()), format)
            .imageWithActions { _ ->
                UIColor.redColor.setFill()
                UIRectFill(CGRectMake(0.0, 0.0, width / 2.0, height.toDouble()))
            }
        val file = temporaryFile(type.substringAfter('.'))
        @Suppress("UNCHECKED_CAST")
        val url = CFBridgingRetain(file) as CFURLRef
        @Suppress("UNCHECKED_CAST")
        val kind = CFBridgingRetain(type) as CFStringRef
        val destination = assertNotNull(CGImageDestinationCreateWithURL(url, kind, 1u, null))
        @Suppress("UNCHECKED_CAST")
        val properties = CFBridgingRetain(
            mapOf(
                key(kCGImagePropertyOrientation) to orientation,
                key(kCGImagePropertyGPSDictionary) to mapOf("Latitude" to 6.2, "LatitudeRef" to "S"),
            ),
        ) as platform.CoreFoundation.CFDictionaryRef
        CGImageDestinationAddImage(destination, image.CGImage, properties)
        assertTrue(CGImageDestinationFinalize(destination))
        listOf(properties, destination, kind, url).forEach { CFRelease(it) }
        return file
    }

    private fun key(constant: CFStringRef?): Any? = CFBridgingRelease(platform.CoreFoundation.CFRetain(constant))

    private fun properties(file: NSURL): Map<Any?, *> {
        @Suppress("UNCHECKED_CAST")
        val url = CFBridgingRetain(file) as CFURLRef
        val source = assertNotNull(CGImageSourceCreateWithURL(url, null))
        val properties = CFBridgingRelease(CGImageSourceCopyPropertiesAtIndex(source, 0u, null)) as Map<Any?, *>
        CFRelease(source)
        CFRelease(url)
        return properties
    }

    private fun size(bytes: ByteArray): Pair<Int, Int> {
        val image = UIImage(data = assertNotNull(NSData.dataWithContentsOfURL(write(bytes))))
        return image.size.useContents { width.toInt() to height.toInt() }
    }

    private fun ByteArray.toData(): NSData =
        usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

    private companion object {
        val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    }
}
