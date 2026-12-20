package com.maidondemand.partner.android

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.maidondemand.partner.camera.CameraShot
import com.maidondemand.partner.camera.VisitCamera
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android's [VisitCamera]: the phone's own camera app through `TakePicture`, writing into a file this app shares
 * through its FileProvider, after the camera permission prompt. The photo is turned upright (the camera only notes
 * its orientation, and the server ignores that note) and made smaller on the phone before it is sent.
 *
 * Built in the activity's onCreate, because the result launchers must be registered before the activity starts.
 * [debugBuild] also offers the photo picker, so an emulator without a camera can go through a visit; release builds
 * are camera only, so an old photo can't stand in for today's visit.
 */
class AndroidVisitCamera(private val activity: ComponentActivity, debugBuild: Boolean) : VisitCamera {
    override val canPickFromLibrary = debugBuild

    private var permissionAnswer: CompletableDeferred<Boolean>? = null
    private var shotAnswer: CompletableDeferred<Boolean>? = null
    private var pickAnswer: CompletableDeferred<Uri?>? = null

    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionAnswer?.complete(granted)
        permissionAnswer = null
    }
    private val camera = activity.registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        shotAnswer?.complete(saved)
        shotAnswer = null
    }
    private val picker = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        pickAnswer?.complete(uri)
        pickAnswer = null
    }

    override val available: Boolean
        get() = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) || canPickFromLibrary

    override suspend fun take(fromLibrary: Boolean): CameraShot = try {
        shoot(fromLibrary)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CameraShot.Failed // no camera app, a full disk, a picture that can't be read
    }

    private suspend fun shoot(fromLibrary: Boolean): CameraShot {
        if (fromLibrary && canPickFromLibrary) return fromPicker()
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            return if (canPickFromLibrary) fromPicker() else CameraShot.Failed
        }
        if (!cameraAllowed()) return CameraShot.Denied
        val file = File(activity.cacheDir, "visit-photos").apply { mkdirs() }.resolve("shot.jpg").apply { delete() }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.photos", file)
        val saved = CompletableDeferred<Boolean>().also { shotAnswer = it }
        camera.launch(uri)
        if (!saved.await() || !file.exists() || file.length() == 0L) return CameraShot.Cancelled
        return try {
            smaller { file.inputStream() }
        } finally {
            file.delete()
        }
    }

    private suspend fun fromPicker(): CameraShot {
        val chosen = CompletableDeferred<Uri?>().also { pickAnswer = it }
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        val uri = chosen.await() ?: return CameraShot.Cancelled
        return smaller { activity.contentResolver.openInputStream(uri) ?: error("unreadable") }
    }

    /** Granted now, or after the prompt. Android answers at once, without a prompt, after "don't ask again". */
    private suspend fun cameraAllowed(): Boolean {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) return true
        val asked = CompletableDeferred<Boolean>().also { permissionAnswer = it }
        permission.launch(Manifest.permission.CAMERA)
        return asked.await()
    }

    /** The picture upright, its longest side at most [VisitCamera.LONGEST_SIDE], as a JPEG. */
    private suspend fun smaller(open: () -> InputStream): CameraShot = withContext(Dispatchers.Default) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext CameraShot.Failed
        // Decode at a power-of-two reduction close to the target first, so a 50-megapixel photo never fills memory.
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= VisitCamera.LONGEST_SIDE) sample *= 2
        val decoded = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: return@withContext CameraShot.Failed
        val turn = open().use { ExifInterface(it).rotationDegrees }
        val scale = minOf(1f, VisitCamera.LONGEST_SIDE.toFloat() / max(decoded.width, decoded.height))
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postRotate(turn.toFloat())
        }
        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        val out = ByteArrayOutputStream()
        upright.compress(Bitmap.CompressFormat.JPEG, VisitCamera.JPEG_QUALITY, out)
        if (upright !== decoded) upright.recycle()
        decoded.recycle()
        CameraShot.Taken(out.toByteArray())
    }
}

/** How far the camera's note says to turn the picture to stand it upright. */
private val ExifInterface.rotationDegrees: Int
    get() = when (getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
        else -> 0
    }
