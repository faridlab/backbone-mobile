package id.startapp.presentation.util

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File

@Composable
actual fun rememberImagePickerLauncher(
    onFailed: () -> Unit,
    onImagePicked: (ByteArray) -> Unit,
): ImagePickerLauncher {
    val context = LocalContext.current

    // A photo kept in the cloud only may fail to open while offline.
    fun deliver(uri: Uri) {
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        if (bytes != null) onImagePicked(bytes) else onFailed()
    }

    // Hold a reference to the temp file URI so the callback can read from it
    val cameraImageUri = remember { mutableStateOf<Uri?>(null) }
    val cameraImageFile = remember { mutableStateOf<File?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        if (success) {
            val uri = cameraImageUri.value
            if (uri != null) deliver(uri)
        }
        // Clean up the temp file
        cameraImageFile.value?.delete()
        cameraImageUri.value = null
        cameraImageFile.value = null
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) deliver(uri)
    }

    return remember {
        ImagePickerLauncher(
            onLaunchCamera = {
                val tempFile = File.createTempFile(
                    "camera_photo_",
                    ".jpg",
                    context.cacheDir
                )
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    tempFile
                )
                cameraImageFile.value = tempFile
                cameraImageUri.value = uri
                // The phone's own camera app takes the photo, so this app needs no camera permission.
                try {
                    cameraLauncher.launch(uri)
                } catch (_: ActivityNotFoundException) {
                    tempFile.delete()
                    onFailed()
                }
            },
            onLaunchGallery = { galleryLauncher.launch("image/*") }
        )
    }
}
