package id.startapp.presentation.util

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.posix.memcpy

/**
 * iOS image compressor — binary-searches JPEG quality (mirrors the Android
 * Bitmap.compress approach) to find the highest quality whose output fits in
 * [MAX_SIZE_BYTES]. Returns the input unchanged when it's already small enough
 * or can't be decoded.
 */
@OptIn(ExperimentalForeignApi::class)
actual object ImageCompressor {

    actual val MAX_SIZE_BYTES: Int = 100 * 1024

    actual suspend fun compress(imageBytes: ByteArray): ByteArray {
        if (imageBytes.size <= MAX_SIZE_BYTES) return imageBytes
        val image = UIImage(data = imageBytes.toNSData()) ?: return imageBytes

        var low = 0.0
        var high = 1.0
        var best = imageBytes
        // 8 iterations of binary search ≈ 1/256 quality resolution.
        repeat(8) {
            val mid = (low + high) / 2.0
            val candidate = UIImageJPEGRepresentation(image, mid)?.toByteArray()
            if (candidate != null && candidate.size <= MAX_SIZE_BYTES) {
                best = candidate
                low = mid
            } else {
                high = mid
            }
        }
        return best
    }

    private fun ByteArray.toNSData(): NSData {
        if (isEmpty()) return NSData()
        return usePinned {
            NSData.create(bytes = it.addressOf(0), length = size.toULong())
        }
    }

    private fun NSData.toByteArray(): ByteArray {
        val len = length.toInt()
        if (len == 0) return ByteArray(0)
        val out = ByteArray(len)
        out.usePinned { memcpy(it.addressOf(0), bytes, length) }
        return out
    }
}
