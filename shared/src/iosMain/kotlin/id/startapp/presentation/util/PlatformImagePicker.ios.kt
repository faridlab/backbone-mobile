package id.startapp.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCurrent
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIViewController
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue

/**
 * The system photo picker (PHPickerViewController), which shows the library without asking for access
 * to it, and the system camera. Picked and taken photos are handed over as [pickedJpeg] makes them.
 */
@Composable
actual fun rememberImagePickerLauncher(
    onFailed: () -> Unit,
    onImagePicked: (ByteArray) -> Unit,
): ImagePickerLauncher {
    val picked by rememberUpdatedState(onImagePicked)
    val failed by rememberUpdatedState(onFailed)
    return remember {
        val answers = PickerAnswers({ picked(it) }, { failed() })
        ImagePickerLauncher(
            onLaunchCamera = { openCamera(answers) },
            onLaunchGallery = { openGallery(answers) },
        )
    }
}

// UIKit holds its delegates weakly, so the one of the picker last opened is kept here.
private var openDelegate: NSObject? = null

private class PickerAnswers(val picked: (ByteArray) -> Unit, val failed: () -> Unit)

private fun openGallery(answers: PickerAnswers) {
    val presenter = presenter() ?: return
    val configuration = PHPickerConfiguration().apply {
        filter = PHPickerFilter.imagesFilter
        selectionLimit = 1
        // The file as it is stored; it is converted here, once.
        preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
    }
    val delegate = GalleryDelegate(answers)
    openDelegate = delegate
    val picker = PHPickerViewController(configuration = configuration)
    picker.delegate = delegate
    presenter.presentViewController(picker, animated = true, completion = null)
}

private fun openCamera(answers: PickerAnswers) {
    val presenter = presenter() ?: return
    val camera = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
    val access = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
    // Without these checks a missing camera stops the app, and a refused one opens as a black screen.
    if (!UIImagePickerController.isSourceTypeAvailable(camera) ||
        access == AVAuthorizationStatusDenied ||
        access == AVAuthorizationStatusRestricted
    ) {
        answers.failed()
        return
    }
    val delegate = CameraDelegate(answers)
    openDelegate = delegate
    val picker = UIImagePickerController()
    picker.sourceType = camera
    picker.delegate = delegate
    presenter.presentViewController(picker, animated = true, completion = null)
}

/** Where to present a picker; null while one is already up, so that a second tap opens nothing. */
private fun presenter(): UIViewController? =
    topViewController()?.takeUnless { it is PHPickerViewController || it is UIImagePickerController }

private class GalleryDelegate(private val answers: PickerAnswers) : NSObject(), PHPickerViewControllerDelegateProtocol {

    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        // An empty list is a cancel.
        val result = didFinishPicking.firstOrNull() as? PHPickerResult ?: return
        loadPickedPicture(result.itemProvider, answers.picked, answers.failed)
    }
}

private class CameraDelegate(private val answers: PickerAnswers) :
    NSObject(),
    UIImagePickerControllerDelegateProtocol,
    UINavigationControllerDelegateProtocol {

    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val photo = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
            // The camera's turn is written into the file, then applied to the pixels by pickedJpeg.
            val picture = photo?.let { UIImageJPEGRepresentation(it, 1.0) }?.let(::pickedJpeg)
            dispatch_async(dispatch_get_main_queue()) {
                if (picture != null) answers.picked(picture) else answers.failed()
            }
        }
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true, completion = null)
    }
}
