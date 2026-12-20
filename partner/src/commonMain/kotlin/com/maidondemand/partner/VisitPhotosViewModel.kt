package com.maidondemand.partner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.VisitPhoto
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.partner.PartnerApi
import com.maidondemand.partner.camera.CameraShot
import com.maidondemand.partner.camera.VisitCamera
import com.maidondemand.partner.location.PositionFix
import com.maidondemand.partner.location.PositionSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A photo the phone took and is sending, or failed to send ([failed] says why); kept until the server has it. */
class PendingPhoto(val key: String, val kind: PhotoKind, val jpeg: ByteArray, val failed: String? = null)

data class VisitPhotosState(
    /** The photos the server has, the job's own until one is sent or removed here. */
    val photos: VisitPhotos = VisitPhotos.NONE,
    /** Taken and not on the server yet, oldest first. */
    val pending: List<PendingPhoto> = emptyList(),
    /** Photos being removed. */
    val removing: Set<String> = emptySet(),
    /** The camera is open. */
    val taking: Boolean = false,
    val error: String? = null,
    /** Goes up after each photo sent or removed: the visit screen reloads the job. */
    val revision: Int = 0,
) {
    /** Photos of [kind] on the server and on their way, for the step's count. */
    fun count(kind: PhotoKind): Int = photos.of(kind).size + pending.count { it.kind == kind }

    /** Whether another photo of [kind] may be taken now (the server allows [VisitPhotos.maxPerKind]). */
    fun canTake(kind: PhotoKind): Boolean = !taking && count(kind) < photos.maxPerKind
}

/**
 * A visit's before and after photos from the professional's side: take one with the [camera], send it with where the
 * phone is ([positions]) and which phone it is, retry one that didn't go, and remove one for a retake. The visit
 * screen passes the job's photos in ([show]) each time it loads, and gates "Enter start code" and "Finish visit" on
 * [VisitPhotosState.photos].
 *
 * A photo that fails to send stays on the phone, dimmed, until it is sent or dropped, so a weak signal at the door
 * never loses it.
 */
class VisitPhotosViewModel(
    private val api: PartnerApi,
    private val bookingId: String,
    private val camera: VisitCamera = VisitCamera.Unavailable,
    private val positions: PositionSource = PositionSource.Unavailable,
    private val fixWait: Duration = FIX_WAIT,
) : ViewModel() {
    private val _state = MutableStateFlow(VisitPhotosState())
    val state: StateFlow<VisitPhotosState> = _state.asStateFlow()

    /** The visit the photos are for, from the job. */
    private var visitId: String? = null

    /** Where the phone was when each pending photo was taken, sent with it on every try. */
    private val readings = mutableMapOf<String, LocationReading?>()
    private var nextKey = 0

    /** Whether photos can be taken on this phone at all. */
    val cameraAvailable: Boolean get() = camera.available

    /** Debug builds only: the library is offered beside the camera. */
    val canPickFromLibrary: Boolean get() = camera.canPickFromLibrary

    /** The job loaded: [photos] are what the server has for [visit]. */
    fun show(visit: String, photos: VisitPhotos) {
        visitId = visit
        _state.update { it.copy(photos = photos) }
    }

    /** Opens the camera for a [kind] photo, then sends it. */
    fun take(kind: PhotoKind, fromLibrary: Boolean = false) {
        if (!_state.value.canTake(kind) || visitId == null) return
        _state.update { it.copy(taking = true, error = null) }
        viewModelScope.launch {
            val shot = camera.take(fromLibrary)
            _state.update { it.copy(taking = false) }
            when (shot) {
                is CameraShot.Taken -> {
                    val photo = PendingPhoto("local-${nextKey++}", kind, shot.jpeg)
                    readings[photo.key] = withTimeoutOrNull(fixWait) { readingNow() }
                    _state.update { it.copy(pending = it.pending + photo) }
                    send(photo)
                }
                CameraShot.Denied -> _state.update { it.copy(error = CAMERA_DENIED) }
                CameraShot.Failed -> _state.update { it.copy(error = CAMERA_FAILED) }
                CameraShot.Cancelled -> Unit
            }
        }
    }

    /** Sends a photo that failed again. */
    fun retry(key: String) {
        val photo = _state.value.pending.firstOrNull { it.key == key && it.failed != null } ?: return
        val again = PendingPhoto(photo.key, photo.kind, photo.jpeg)
        _state.update { s -> s.copy(pending = s.pending.map { if (it.key == key) again else it }, error = null) }
        viewModelScope.launch { send(again) }
    }

    /** Drops a photo that failed, without sending it. */
    fun discard(key: String) {
        readings -= key
        _state.update { s -> s.copy(pending = s.pending.filterNot { it.key == key && it.failed != null }) }
    }

    /** Removes a photo from the server, for a retake. */
    fun remove(photo: VisitPhoto) {
        val visit = visitId ?: return
        if (photo.id in _state.value.removing) return
        _state.update { it.copy(removing = it.removing + photo.id, error = null) }
        viewModelScope.launch {
            try {
                val left = api.deleteVisitPhoto(bookingId, visit, photo.id)
                _state.update { it.copy(photos = left, revision = it.revision + 1) }
            } catch (e: ApiError.NotFound) {
                // Already gone: show what's true now.
                _state.update { it.copy(photos = it.photos.without(photo.id), revision = it.revision + 1) }
            } catch (e: ApiError) {
                _state.update { it.copy(error = e.partnerMessage()) }
            } finally {
                _state.update { it.copy(removing = it.removing - photo.id) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private suspend fun send(photo: PendingPhoto) {
        val visit = visitId ?: return
        try {
            val now = api.uploadVisitPhoto(bookingId, visit, photo.kind, photo.jpeg, readings[photo.key])
            readings -= photo.key
            _state.update { s ->
                s.copy(photos = now, pending = s.pending.filterNot { it.key == photo.key }, revision = s.revision + 1)
            }
        } catch (e: ApiError) {
            val failed = PendingPhoto(photo.key, photo.kind, photo.jpeg, failed = e.partnerMessage())
            _state.update { s -> s.copy(pending = s.pending.map { if (it.key == photo.key) failed else it }, error = failed.failed) }
        }
    }

    /** Where the phone is now, without asking for access: the photo goes without it when location isn't allowed. */
    private suspend fun readingNow(): LocationReading? {
        if (!positions.available || !positions.allowed()) return null
        return (positions.current() as? PositionFix.Found)?.position?.reading()
    }

    private companion object {
        /** How long a photo waits for the phone's position before it is sent without one. */
        val FIX_WAIT = 5.seconds
        const val CAMERA_DENIED = "Allow camera access in Settings to take the visit's photos."
        const val CAMERA_FAILED = "The camera couldn't open. Try again."
    }
}
