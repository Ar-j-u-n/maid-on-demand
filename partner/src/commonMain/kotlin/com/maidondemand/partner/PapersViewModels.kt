package com.maidondemand.partner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.partner.IdPhotos
import com.maidondemand.core.partner.MAX_REFERENCES
import com.maidondemand.core.partner.PartnerApi
import com.maidondemand.core.partner.PartnerReference
import com.maidondemand.core.partner.ReviewPapers
import com.maidondemand.core.partner.UpiIds
import com.maidondemand.core.partner.referencesProblem
import com.maidondemand.core.ui.Load
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Papers for review

/**
 * A sample picture the demo picker offers in place of the camera or gallery. [path] is under the partner app's
 * compose resources (`files/...`). The pictures say "sample" on their face: they are not documents.
 */
data class SamplePhoto(val label: String, val path: String)

/** The samples shipped with the app for the demo picker. */
val DEMO_ID_PHOTOS = listOf(
    SamplePhoto("Sample ID card", "files/demo_id_card.png"),
    SamplePhoto("Sample licence", "files/demo_id_licence.png"),
)

enum class PapersSheet { PHOTO, REFERENCES }

/** A reference as typed into the sheet. */
data class ReferenceDraft(val name: String = "", val mobile: String = "") {
    val blank: Boolean get() = name.isBlank() && mobile.isBlank()
}

data class PapersState(
    val papers: Load<ReviewPapers> = Load.Loading,
    val sheet: PapersSheet? = null,
    /** The sample chosen in the photo sheet. */
    val picked: SamplePhoto? = null,
    val drafts: List<ReferenceDraft> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
) {
    /** Room for another reference, up to the server's limit. */
    val canAddReference: Boolean get() = drafts.size < (papers.valueOrNull?.maxReferences ?: MAX_REFERENCES)
}

/**
 * The ID photo and references sent with an application, while it waits for review or after it was turned down.
 * The photo comes from the demo picker ([samples]), read by [readSample]; the server checks its type and size again.
 */
class PapersViewModel(
    private val api: PartnerApi,
    private val ownMobile: () -> String?,
    private val readSample: suspend (String) -> ByteArray,
    val samples: List<SamplePhoto> = DEMO_ID_PHOTOS,
) : ViewModel() {
    private val _state = MutableStateFlow(PapersState())
    val state: StateFlow<PapersState> = _state.asStateFlow()

    // Not loaded at creation: there is nothing to load until the application is sent. [PapersCard] loads it.

    fun load() {
        viewModelScope.launch {
            val result = try {
                Load.Ready(api.papers())
            } catch (e: ApiError) {
                _state.value.papers.takeIf { it is Load.Ready } ?: Load.Failed(e)
            }
            _state.update { it.copy(papers = result) }
        }
    }

    fun openPhoto() = _state.update { it.copy(sheet = PapersSheet.PHOTO, picked = null, error = null, message = null) }

    fun pick(sample: SamplePhoto) = _state.update { it.copy(picked = sample, error = null) }

    fun uploadPicked() {
        val sample = _state.value.picked ?: return _state.update { it.copy(error = "Choose a photo of your ID.") }
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val bytes = readSample(sample.path)
                IdPhotos.problem(bytes)?.let { throw ApiError.Invalid("photo", it) }
                val papers = api.uploadIdPhoto(bytes, IdPhotos.typeOf(bytes)!!)
                _state.update { it.copy(papers = Load.Ready(papers), busy = false, sheet = null, message = "Your ID photo is in. Only our review team can see it.") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                _state.update { it.copy(busy = false, error = e.partnerMessage()) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = "That photo can't be read. Choose another.") }
            }
        }
    }

    fun openReferences() {
        val current = _state.value.papers.valueOrNull?.references.orEmpty().map { ReferenceDraft(it.name, it.mobile) }
        _state.update { it.copy(sheet = PapersSheet.REFERENCES, drafts = current.ifEmpty { listOf(ReferenceDraft()) }, error = null, message = null) }
    }

    fun setName(index: Int, name: String) = editDraft(index) { it.copy(name = name.take(60)) }
    fun setMobile(index: Int, mobile: String) = editDraft(index) { it.copy(mobile = mobile.take(16)) }

    fun addReference() {
        if (_state.value.canAddReference) _state.update { it.copy(drafts = it.drafts + ReferenceDraft(), error = null) }
    }

    fun removeReference(index: Int) =
        _state.update { s -> s.copy(drafts = s.drafts.filterIndexed { i, _ -> i != index }.ifEmpty { listOf(ReferenceDraft()) }, error = null) }

    fun saveReferences() {
        if (_state.value.busy) return
        val references = _state.value.drafts.filterNot { it.blank }.map { PartnerReference(it.name, it.mobile) }
        if (references.isEmpty()) return _state.update { it.copy(error = "Add at least one reference.") }
        referencesProblem(references, ownMobile())?.let { problem -> return _state.update { it.copy(error = problem) } }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val papers = api.setReferences(references.map { it.cleaned() })
                _state.update { it.copy(papers = Load.Ready(papers), busy = false, sheet = null, message = "Saved. We may call them before approving you.") }
            } catch (e: ApiError) {
                _state.update { it.copy(busy = false, error = e.partnerMessage()) }
            }
        }
    }

    fun closeSheet() {
        if (!_state.value.busy) _state.update { it.copy(sheet = null, error = null) }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    private fun editDraft(index: Int, change: (ReferenceDraft) -> ReferenceDraft) = _state.update { s ->
        s.copy(drafts = s.drafts.mapIndexed { i, d -> if (i == index) change(d) else d }, error = null)
    }
}

// ---------------------------------------------------------------- UPI ID

data class UpiState(
    val upiId: Load<String?> = Load.Loading,
    val editing: Boolean = false,
    val draft: String = "",
    val saving: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

/** Where payouts go. Withdrawing is refused until there is one. */
class UpiViewModel(private val api: PartnerApi, private val maidId: String) : ViewModel() {
    private val _state = MutableStateFlow(UpiState())
    val state: StateFlow<UpiState> = _state.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            val result = try {
                Load.Ready(api.upiId(maidId))
            } catch (e: ApiError) {
                _state.value.upiId.takeIf { it is Load.Ready } ?: Load.Failed(e)
            }
            _state.update { it.copy(upiId = result) }
        }
    }

    fun open() = _state.update { it.copy(editing = true, draft = it.upiId.valueOrNull.orEmpty(), error = null, message = null) }

    fun setDraft(text: String) = _state.update { it.copy(draft = text.filterNot { c -> c.isWhitespace() }.take(96), error = null) }

    fun close() {
        if (!_state.value.saving) _state.update { it.copy(editing = false, error = null) }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun save() {
        if (_state.value.saving) return
        val draft = _state.value.draft
        UpiIds.problem(draft)?.let { problem -> return _state.update { it.copy(error = problem) } }
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                val saved = api.setUpiId(maidId, draft)
                _state.update { it.copy(upiId = Load.Ready(saved), saving = false, editing = false, message = "Payouts now go to $saved.") }
            } catch (e: ApiError) {
                _state.update { it.copy(saving = false, error = e.partnerMessage()) }
            }
        }
    }
}
