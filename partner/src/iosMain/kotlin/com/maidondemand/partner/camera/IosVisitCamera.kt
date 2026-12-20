package com.maidondemand.partner.camera

import kotlin.coroutines.resume
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.UIKit.UIApplication
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIViewController
import platform.darwin.NSObject
import platform.posix.memcpy

/**
 * iOS's [VisitCamera]: `UIImagePickerController` with the camera, after the camera permission prompt
 * (NSCameraUsageDescription in the host app's Info.plist). Drawing the photo smaller also stands it upright, since
 * the server ignores the orientation note. [debugBuild] also offers the photo library (NSPhotoLibraryUsageDescription),
 * and uses it when there is no camera, as on the simulator; release builds are camera only, so an old photo can't
 * stand in for today's visit.
 */
@OptIn(ExperimentalForeignApi::class)
class IosVisitCamera(debugBuild: Boolean) : VisitCamera {
    override val canPickFromLibrary = debugBuild
    private var listener: Listener? = null

    private val hasCamera: Boolean
        get() = UIImagePickerController.isSourceTypeAvailable(UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera)

    override val available: Boolean get() = hasCamera || canPickFromLibrary

    override suspend fun take(fromLibrary: Boolean): CameraShot = withContext(Dispatchers.Main) {
        val library = canPickFromLibrary && (fromLibrary || !hasCamera)
        if (!library && !hasCamera) return@withContext CameraShot.Failed
        if (!library && !cameraAllowed()) return@withContext CameraShot.Denied
        val presenter = topController() ?: return@withContext CameraShot.Failed
        val image = suspendCancellableCoroutine<UIImage?> { cont ->
            val picker = UIImagePickerController()
            picker.sourceType = if (library) {
                UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypePhotoLibrary
            } else {
                UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
            }
            val answer = Listener { picked ->
                picker.dismissViewControllerAnimated(true, null)
                listener = null
                if (cont.isActive) cont.resume(picked)
            }
            listener = answer // the picker holds its delegate weakly
            picker.delegate = answer
            presenter.presentViewController(picker, animated = true, completion = null)
        } ?: return@withContext CameraShot.Cancelled
        smaller(image)?.let { CameraShot.Taken(it) } ?: CameraShot.Failed
    }

    /** Granted now, or after the prompt. iOS asks once; after that only the Settings app can change the answer. */
    private suspend fun cameraAllowed(): Boolean = when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
        AVAuthorizationStatusAuthorized -> true
        AVAuthorizationStatusNotDetermined -> suspendCancellableCoroutine { cont ->
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted -> if (cont.isActive) cont.resume(granted) }
        }
        else -> false
    }

    /** The picture drawn upright at most [VisitCamera.LONGEST_SIDE] points on its longest side, as a JPEG. */
    private fun smaller(image: UIImage): ByteArray? {
        val (width, height) = image.size.useContents { width to height }
        if (width <= 0 || height <= 0) return null
        val scale = minOf(1.0, VisitCamera.LONGEST_SIDE / maxOf(width, height))
        val format = UIGraphicsImageRendererFormat.defaultFormat().apply { this.scale = 1.0 }
        val renderer = UIGraphicsImageRenderer(CGSizeMake(width * scale, height * scale), format)
        val drawn = renderer.imageWithActions { _ -> image.drawInRect(CGRectMake(0.0, 0.0, width * scale, height * scale)) }
        val data = UIImageJPEGRepresentation(drawn, VisitCamera.JPEG_QUALITY / 100.0) ?: return null
        val bytes = ByteArray(data.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        return bytes
    }

    /** The screen on top, which presents the camera. */
    private fun topController(): UIViewController? {
        @Suppress("DEPRECATION") // one window in this app; keyWindow is still the simplest way to it
        var top = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (top?.presentedViewController != null) top = top.presentedViewController
        return top
    }

    private class Listener(private val onPicked: (UIImage?) -> Unit) :
        NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
        override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
            onPicked(didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage)
        }

        override fun imagePickerControllerDidCancel(picker: UIImagePickerController) = onPicked(null)
    }
}
