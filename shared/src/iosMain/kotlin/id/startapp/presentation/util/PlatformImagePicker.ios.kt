package id.startapp.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * iOS image picker — NOT YET IMPLEMENTED.
 *
 * Returns a launcher whose camera/gallery actions are no-ops so iOS screens
 * compile and render; [onImagePicked] never fires on iOS.
 *
 * TODO(iOS): implement via UIImagePickerController / PHPickerViewController
 * presented from the active UIViewController, converting the result to bytes.
 */
@Composable
actual fun rememberImagePickerLauncher(
    onImagePicked: (ByteArray) -> Unit
): ImagePickerLauncher = remember {
    ImagePickerLauncher(onLaunchCamera = {}, onLaunchGallery = {})
}
