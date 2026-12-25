package id.startapp.presentation.util

import androidx.compose.runtime.Composable

/**
 * Platform-agnostic image picker launcher.
 *
 * On Android: uses ActivityResultContracts for camera (TakePicture)
 * and gallery (GetContent).
 * On iOS: the system photo picker, which needs no permission, and the system camera.
 */
class ImagePickerLauncher(
    private val onLaunchCamera: () -> Unit,
    private val onLaunchGallery: () -> Unit,
) {
    fun launchCamera() = onLaunchCamera()
    fun launchGallery() = onLaunchGallery()
}

/**
 * Remember an image picker launcher that returns raw image bytes
 * via [onImagePicked] when the user captures or selects a photo.
 *
 * Cancelling calls nothing. [onFailed] is called when a photo was asked for and cannot be handed over:
 * it could not be read or downloaded, or (on iOS) there is no camera or its use was refused.
 * Both are called on the main thread.
 *
 * On iOS the bytes are always a JPEG: upright, without the photo's metadata (such as where it was
 * taken), and no longer than 2048 pixels on its longest side. On Android they are the file as it is.
 */
@Composable
expect fun rememberImagePickerLauncher(
    onFailed: () -> Unit = {},
    onImagePicked: (ByteArray) -> Unit,
): ImagePickerLauncher
