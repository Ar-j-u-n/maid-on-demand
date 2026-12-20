package com.maidondemand.partner.camera

/** What opening the camera came to. */
sealed interface CameraShot {
    /** A photo, already made smaller on the phone (longest side [VisitCamera.LONGEST_SIDE], JPEG). */
    class Taken(val jpeg: ByteArray) : CameraShot

    /** The professional closed the camera without taking one. */
    data object Cancelled : CameraShot

    /** Camera access was refused, or taken back in the phone's settings. */
    data object Denied : CameraShot

    /** The camera couldn't be opened, or the photo couldn't be read. */
    data object Failed : CameraShot
}

/**
 * The phone's camera, for a visit's before and after photos. Each platform supplies its own (Android: the system
 * camera through `ActivityResultContracts.TakePicture` and a FileProvider, with the camera permission prompt; iOS:
 * `UIImagePickerController`), built by the activity or view controller like [com.maidondemand.partner.location.PositionSource].
 *
 * Photos come from the camera only. Debug builds may also pick one from the phone's library ([canPickFromLibrary]),
 * to try the flow on a simulator without a camera; release builds never do, so an old photo can't stand in for
 * today's visit.
 */
interface VisitCamera {
    /** False on a platform without a camera (desktop tests): the page says photos can't be taken here. */
    val available: Boolean get() = true

    /** Debug builds only: photos may also come from the library. */
    val canPickFromLibrary: Boolean get() = false

    /** Opens the camera (or, when [fromLibrary] and [canPickFromLibrary], the library) and waits for the photo. */
    suspend fun take(fromLibrary: Boolean = false): CameraShot

    companion object {
        /** The longest side of a photo after the phone makes it smaller, in pixels. */
        const val LONGEST_SIDE = 1600

        /** JPEG quality of the smaller photo, 0 to 100. */
        const val JPEG_QUALITY = 80

        /** For platforms (and tests) without a camera: nothing can be taken. */
        val Unavailable: VisitCamera = object : VisitCamera {
            override val available = false
            override suspend fun take(fromLibrary: Boolean): CameraShot = CameraShot.Failed
        }
    }
}
