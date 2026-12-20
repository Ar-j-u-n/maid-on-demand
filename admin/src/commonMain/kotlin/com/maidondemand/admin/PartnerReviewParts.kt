package com.maidondemand.admin

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.DocumentPhoto
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.ScrollingRow
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TextAction
import com.maidondemand.design.components.ToggleRow
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing
import kotlinx.datetime.DayOfWeek

/** The ID photo (on request), references and UPI ID, next to the approve and reject buttons. */
@Composable
internal fun PapersCard(model: PapersModel) {
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val photo by model.photo.collectAsState()
    SurfaceCard {
        SectionTitle("ID and references")
        when (val loaded = data) {
            Load.Loading -> LoadingState()
            is Load.Failed -> Caption("Can't load them. ${loaded.message}")
            is Load.Ready -> {
                val papers = loaded.value
                val id = papers.idPhoto
                if (id == null) {
                    InfoRow("ID photo", "Not added yet", labelWidth = WIDE_LABEL)
                } else {
                    InfoRow(
                        "ID photo",
                        (if (id.contentType == "image/png") "PNG" else "JPEG") + ", ${kilobytes(id.sizeBytes)}, added " + Labels.dateTime(id.uploadedAt),
                        labelWidth = WIDE_LABEL,
                    )
                    when (val shown = photo) {
                        null -> SmallButton("Show ID photo", onClick = model::showPhoto)
                        Load.Loading -> DocumentPhoto(null, contentDescription = "Their ID photo, loading")
                        is Load.Failed -> Notice("Can't show the photo", shown.message, Tone.Warning) {
                            TextAction("Try again", onClick = { model.hidePhoto(); model.showPhoto() })
                        }
                        is Load.Ready -> {
                            DocumentPhoto(shown.value, contentDescription = "Their ID photo")
                            Caption("Opening it is recorded in the activity log. It has no web address and isn't kept in this browser.")
                            TextAction("Hide photo", onClick = model::hidePhoto)
                        }
                    }
                }
                if (papers.references.isEmpty()) {
                    InfoRow("References", "None yet", labelWidth = WIDE_LABEL)
                } else {
                    papers.references.forEachIndexed { i, reference ->
                        InfoRow("Reference ${i + 1}", reference.name + "\n" + Labels.mobile(reference.mobile), labelWidth = WIDE_LABEL)
                    }
                }
                InfoRow("UPI ID for payouts", papers.upiId ?: "Not added yet", labelWidth = WIDE_LABEL)
            }
        }
    }
}

private fun kilobytes(bytes: Long): String = if (bytes < 1024 * 1024) "${(bytes + 1023) / 1024} KB" else "${bytes / (1024 * 1024)}.${(bytes % (1024 * 1024)) * 10 / (1024 * 1024)} MB"

/** Days, hours, prices and boosts, with the reason the change is made. The same limits as in the partner app. */
@Composable
internal fun ScheduleSheet(model: ScheduleModel, name: String) {
    val sheet by model.sheet.collectAsState()
    if (!sheet.open) return
    val form by model.form.collectAsState()
    FormSheet(
        title = "Change $name's hours and prices",
        message = "They see it in the partner app at once. Bookings already made stay as they are.",
        confirmLabel = "Save",
        onConfirm = model::confirm,
        onDismiss = model::close,
        busy = sheet.busy,
        error = sheet.error,
    ) {
        Caption("Working days")
        ChipGroup {
            DayOfWeek.entries.forEach { day ->
                ChoiceChip(IstFormat.dayShort(day), day in form.days, { model.edit { it.toggleDay(day) } })
            }
        }
        Caption("First visit starts")
        ScrollingRow(Modifier.padding(vertical = Spacing.xs), selectedIndex = form.fromHour - 6) {
            (6..22).forEach { h -> ChoiceChip(IstFormat.clock(h, 0), form.fromHour == h, { model.edit { it.withFrom(h) } }, numeric = true) }
        }
        Caption("Last visit ends")
        ScrollingRow(Modifier.padding(vertical = Spacing.xs), selectedIndex = form.toHour - 7) {
            (7..23).forEach { h -> ChoiceChip(IstFormat.clock(h, 0), form.toHour == h, { model.edit { it.withTo(h) } }, numeric = true) }
        }
        Caption("Services")
        ChipGroup {
            ServiceType.entries.forEach { service ->
                ChoiceChip(service.label, service in form.prices, { model.edit { it.toggleService(service) } })
            }
        }
        form.prices.entries.sortedBy { it.key.ordinal }.forEach { (service, price) ->
            AppTextField(
                price,
                { v -> model.edit { it.copy(prices = it.prices + (service to v.filter(Char::isDigit).take(5))) } },
                label = "${service.label} price",
                kind = FieldKind.Number,
                prefix = "₹",
                help = "₹100 to ₹5,000 a visit",
            )
        }
        ToggleRow(
            title = "Boosted visits",
            subtitle = "May be asked outside their hours when a customer adds a boost. Usually the professional's own choice.",
            checked = form.openToBoosts,
            onCheckedChange = { on -> model.edit { it.copy(openToBoosts = on) } },
        )
        AppTextField(form.reason, { v -> model.edit { it.copy(reason = v.take(300)) } }, label = "Reason", placeholder = "For the activity log, like \"They asked by phone\"")
    }
}
