package com.maidondemand.app.feature.place

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import com.maidondemand.app.ui.words
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.AddressLabel
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.NavRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.Tone

fun AddressLabel.icon() = when (this) {
    AddressLabel.HOME -> AppIcons.Home
    AddressLabel.WORK -> AppIcons.Work
    AddressLabel.OTHER -> AppIcons.Place
}

/**
 * "Where do you need help?": the phone's location, a new address on the map, and the saved addresses.
 * [onOpenMap] is called when the map page should open.
 */
@Composable
fun AddressSheet(viewModel: PlaceViewModel, state: PlaceUiState, onDismiss: () -> Unit, onOpenMap: () -> Unit) {
    val t = words()
    AppBottomSheet(onDismiss = onDismiss, title = t["place.sheet.title"]) { dismiss ->
        NavRow(
            title = if (state.locating) t["place.locating"] else t["place.useCurrent"],
            onClick = { viewModel.locate(onFound = { dismiss(onOpenMap) }) },
            icon = AppIcons.MyLocation,
            detail = t["place.useCurrent.detail"],
        )
        state.locateProblem?.let { Notice(t["place.problem.title"], t["place.problem.${it}"], Tone.Warning) }
        NavRow(t["place.addNew"], onClick = { dismiss { viewModel.openMap(); onOpenMap() } }, icon = AppIcons.Add)
        val saved = state.saved.valueOrNull.orEmpty()
        if (saved.isNotEmpty()) {
            SectionTitle(t["place.saved"])
            saved.forEach { address ->
                SelectableCard(
                    title = address.title ?: address.label.label,
                    subtitle = address.subtitle ?: address.line(),
                    selected = address.id == state.current?.id,
                    onClick = { dismiss { viewModel.choose(address) } },
                    icon = address.label.icon(),
                    trailing = state.served(address.cityId)?.takeIf { !it }?.let { t["place.notServedTag"] },
                )
            }
        } else if (state.saved is Load.Failed) {
            Caption(t["place.saved.failed"])
        }
    }
}

/**
 * The details of an address: the flat number, a landmark and a name, on top of what the map found. The
 * server checks it and says what's missing under each field.
 */
@Composable
fun AddressFormSheet(viewModel: PlaceViewModel, state: PlaceUiState) {
    val draft = state.draft ?: return
    val t = words()
    val errors = state.fieldErrors
    FormSheet(
        title = if (draft.id.isBlank()) t["place.form.add"] else t["place.form.edit"],
        message = listOf(draft.street, draft.area, listOf(draft.cityName, draft.pincode).filter { it.isNotBlank() }.joinToString(" "))
            .filter { it.isNotBlank() }.joinToString(", ").ifBlank { null },
        confirmLabel = t["place.form.save"],
        onConfirm = viewModel::save,
        onDismiss = viewModel::closeDraft,
        busy = state.saving,
        error = state.draftError ?: errors["city"],
        dismissLabel = t["common.cancel"],
    ) {
        AppTextField(
            draft.house, { v -> viewModel.editDraft("house") { it.copy(house = v.take(80)) } }, t["place.form.house"],
            kind = FieldKind.Address, error = errors["house"],
        )
        AppTextField(
            draft.street, { v -> viewModel.editDraft("street") { it.copy(street = v.take(120)) } }, t["place.form.street"],
            kind = FieldKind.Address, error = errors["street"],
        )
        AppTextField(
            draft.area, { v -> viewModel.editDraft("area") { it.copy(area = v.take(80)) } }, t["place.form.area"],
            kind = FieldKind.Address, error = errors["area"],
        )
        AppTextField(
            draft.landmark, { v -> viewModel.editDraft("landmark") { it.copy(landmark = v.take(80)) } }, t["place.form.landmark"],
            kind = FieldKind.Address, error = errors["landmark"],
        )
        AppTextField(
            draft.pincode, { v -> viewModel.editDraft("pincode") { it.copy(pincode = v.filter(Char::isDigit).take(6)) } }, t["place.form.pincode"],
            kind = FieldKind.Number, imeAction = ImeAction.Done, error = errors["pincode"],
        )
        Caption(t["place.form.saveAs"])
        ChipGroup {
            AddressLabel.entries.forEach { label ->
                ChoiceChip(t["place.label.${label.name}"], draft.label == label, { viewModel.editDraft("label") { it.copy(label = label) } })
            }
        }
    }
}

/** We don't serve this place yet: the server's words, and the offer to tell them when we do. */
@Composable
fun NotServedNotice(
    title: String,
    body: String?,
    action: String?,
    waitlisted: Boolean,
    error: String?,
    onNotify: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = words()
    Notice(
        title = title,
        message = if (waitlisted) t["place.waitlisted"] else body.orEmpty(),
        tone = Tone.Info,
        modifier = modifier,
    ) {
        if (!waitlisted && action != null) AppButton(action, onClick = onNotify, kind = ButtonKind.Secondary)
        error?.let { Caption(it) }
    }
}

/** The one line a list shows for an address: the server's when it has one. */
fun Address.display(): String = subtitle ?: line()
