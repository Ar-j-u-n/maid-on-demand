package com.maidondemand.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminArea
import com.maidondemand.core.admin.AdminCatalogue
import com.maidondemand.core.admin.CatalogueEntry
import com.maidondemand.core.format.money
import com.maidondemand.core.model.Cities
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.Choice
import com.maidondemand.design.components.DataTable
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.PictureChoice
import com.maidondemand.design.components.SearchableChoice
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TableCell
import com.maidondemand.design.components.TableColumn
import com.maidondemand.design.components.ToggleRow
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing

/**
 * The catalogue: every service at base prices, on sale or not; adding and changing one; city prices; and the
 * version history. Pictures come from [mediaBase] (the server's address).
 */
@Composable
internal fun CataloguePage(api: AdminApi, mediaBase: String) {
    val scope = rememberCoroutineScope()
    val model = remember { CatalogueModel(api, scope) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val notice by model.notice.collectAsState()
    val mayChange = canChange(AdminArea.CATALOGUE)
    PageHeader("Catalogue", subtitle = "What customers can book, at base prices. A change is in force at once; bookings already made keep theirs.") {
        RefreshButton(model::refresh)
        if (mayChange) {
            SmallButton("City prices", onClick = { model.open(CatalogueSheet.CityPrices) })
            SmallButton("Add a service", onClick = { model.open(CatalogueSheet.Service(null)) }, icon = AppIcons.Add)
        }
    }
    PageBody {
        DoneNotice(notice, model::dismissNotice)
        Loaded(data, model::refresh) { o ->
            val c = o.catalogue
            DataTable(
                columns = listOf(TableColumn("Service", 2f), TableColumn("Lengths and base prices", 2.6f), TableColumn("Done by", 1f), TableColumn("Status", 1f)),
                rows = c.services.map { s ->
                    listOf(
                        TableCell(s.name, listOfNotNull(c.categories.firstOrNull { it.id == s.category }?.name, s.badge).joinToString(", ")),
                        TableCell(CatalogueText.lengths(s), s.lengths.takeIf { l -> l.any { it.mrpPaise > it.pricePaise } }?.let { "Before discount: " + CatalogueText.mrps(s) }),
                        TableCell(c.skills.firstOrNull { it.id == s.skill }?.name ?: s.skill),
                        if (s.hidden) TableCell("Not sold", tone = Tone.Neutral) else TableCell("On sale", tone = Tone.Positive),
                    )
                },
                empty = "No services yet.",
                onRowClick = if (mayChange) { index -> model.open(CatalogueSheet.Service(c.services[index].id)) } else null,
            )
            SurfaceCard {
                SectionTitle("City prices") {
                    if (mayChange) SmallButton("Edit", onClick = { model.open(CatalogueSheet.CityPrices) }, icon = AppIcons.Edit)
                }
                CatalogueText.cityPrices(c).forEach { (factor, cities) -> InfoRow(factor, cities, labelWidth = WIDE_LABEL) }
                Caption("Customers pay the base price times their city's factor, to the whole rupee.")
            }
            SectionTitle("Versions")
            DataTable(
                columns = listOf(TableColumn("Version", 2.4f), TableColumn("Published", 1.3f)),
                rows = o.versions.map { v ->
                    listOf(
                        TableCell("Version ${v.version}", v.note.ifBlank { null }),
                        TableCell(if (v.createdBy == "system") "With the service" else Labels.dateTime(v.createdAt)),
                    )
                },
                empty = "No versions yet.",
            )
        }
    }
    CatalogueSheets(model, mediaBase)
}

@Composable
private fun CatalogueSheets(model: CatalogueModel, mediaBase: String) {
    val sheet by model.sheet.collectAsState()
    val kind = sheet.kind ?: return
    val catalogue = model.data.collectAsState().value.valueOrNull?.catalogue ?: return
    when (kind) {
        is CatalogueSheet.Service -> {
            val form by model.service.collectAsState()
            val existing = catalogue.services.firstOrNull { it.id == kind.id }
            FormSheet(
                title = existing?.let { "Change ${it.name}" } ?: "Add a service",
                message = "Publishes version ${catalogue.version + 1}, in force at once. Bookings already made keep their names and prices.",
                confirmLabel = if (existing == null) "Add" else "Save",
                onConfirm = model::confirm,
                onDismiss = model::close,
                busy = sheet.busy,
                error = sheet.error,
            ) {
                ServiceFields(form, catalogue, existing, mediaBase, model::editService)
                AppTextField(form.note, { v -> model.editService { it.copy(note = v.take(280)) } }, label = "What changed and why", placeholder = "For the version history")
            }
        }
        CatalogueSheet.CityPrices -> {
            val form by model.prices.collectAsState()
            FormSheet(
                title = "Change city prices",
                message = "Publishes version ${catalogue.version + 1}, in force at once. 1 is the base price; 0.9 is 10% less.",
                confirmLabel = "Save",
                onConfirm = model::confirm,
                onDismiss = model::close,
                busy = sheet.busy,
                error = sheet.error,
            ) {
                AppTextField(form.defaultFactor, { v -> model.editPrices { it.copy(defaultFactor = v) } }, label = "Cities not listed below", help = "Their factor.")
                form.cities.forEachIndexed { i, (id, factor) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                        AppTextField(factor, { v -> model.editPrices { it.withCity(i, v) } }, label = Cities.all.firstOrNull { it.id == id }?.name ?: id, modifier = Modifier.weight(1f))
                        SmallButton("Remove", onClick = { model.editPrices { f -> f.copy(cities = f.cities.filterIndexed { j, _ -> j != i }) } }, icon = AppIcons.Remove)
                    }
                }
                Caption("Add a city")
                SearchableChoice(
                    choices = Cities.all.filter { c -> form.cities.none { it.first == c.id } }.map { Choice(it.id, it.name, it.aliases + it.state) },
                    selectedId = null,
                    onPick = { c -> model.editPrices { it.adding(c.id) } },
                    placeholder = "Search cities",
                    empty = "Not a city we serve.",
                )
                AppTextField(form.note, { v -> model.editPrices { it.copy(note = v.take(280)) } }, label = "What changed and why", placeholder = "For the version history")
            }
        }
    }
}

@Composable
private fun ServiceFields(
    form: ServiceForm,
    catalogue: AdminCatalogue,
    existing: CatalogueEntry?,
    mediaBase: String,
    edit: ((ServiceForm) -> ServiceForm) -> Unit,
) {
    AppTextField(form.name, { v -> edit { it.copy(name = v) } }, label = "Name customers see", kind = FieldKind.Name)
    if (existing == null && form.name.isNotBlank()) {
        Caption("Its id will be " + runCatching { ServiceForm.idFrom(form.name) }.getOrDefault("–") + ". It can't change later.")
    }
    Caption("Category")
    ChipGroup {
        catalogue.categories.forEach { c -> ChoiceChip(c.name, form.category == c.id, { edit { it.copy(category = c.id) } }) }
    }
    Caption("Done by professionals who offer")
    ChipGroup {
        catalogue.skills.forEach { s -> ChoiceChip(s.name, form.skill == s.id, { edit { it.copy(skill = s.id) } }) }
    }
    Caption("Picture")
    PictureChoice(
        urls = catalogue.images.map { mediaBase + it },
        selected = form.image.takeIf { it.isNotEmpty() }?.let { mediaBase + it },
        onPick = { url -> edit { it.copy(image = url.removePrefix(mediaBase)) } },
        label = CatalogueText::pictureName,
    )
    AppTextField(form.badge, { v -> edit { it.copy(badge = v.take(20)) } }, label = "Tag", help = "A short word on the card, like New. Leave it empty for none.")
    AppTextField(form.summary, { v -> edit { it.copy(summary = v) } }, label = "Summary", help = "One line under the name.")

    SectionTitle("Lengths and base prices") {
        SmallButton("Add a length", onClick = { edit { it.copy(lengths = it.lengths + LengthForm()) } }, icon = AppIcons.Add)
    }
    form.lengths.forEachIndexed { i, l ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            AppTextField(l.minutes, { v -> edit { it.withLength(i) { c -> c.copy(minutes = v) } } }, label = "Minutes", kind = FieldKind.Number, modifier = Modifier.weight(1f))
            AppTextField(l.price, { v -> edit { it.withLength(i) { c -> c.copy(price = v) } } }, label = "Price", prefix = "₹ ", modifier = Modifier.weight(1f))
            AppTextField(l.mrp, { v -> edit { it.withLength(i) { c -> c.copy(mrp = v) } } }, label = "MRP", prefix = "₹ ", modifier = Modifier.weight(1f))
            SmallButton("Remove", onClick = { edit { f -> f.copy(lengths = f.lengths.filterIndexed { j, _ -> j != i }) } }, icon = AppIcons.Remove)
        }
    }
    Caption("Base prices are before GST. The MRP is shown struck out; leave it empty for no discount.")
    val typed = form.lengths.mapNotNull { it.minutes.trim().toIntOrNull() }.distinct().sorted()
    if (typed.size > 1) {
        Caption("Chosen at first")
        ChipGroup {
            typed.forEach { m -> ChoiceChip(RulesText.minutes(m), form.defaultMinutes == m.toString(), { edit { it.copy(defaultMinutes = m.toString()) } }) }
        }
    }

    LinesEditor("What's included", form.included) { lines -> edit { it.copy(included = lines) } }
    LinesEditor("Not included", form.excluded) { lines -> edit { it.copy(excluded = lines) } }

    ToggleRow(
        "On sale",
        if (form.onSale) "Customers can book it." else "Customers no longer see it. Bookings already made keep it.",
        form.onSale,
        { on -> edit { it.copy(onSale = on) } },
    )
}

/** A list of short lines, each with Remove, and a button to add one. */
@Composable
private fun LinesEditor(title: String, lines: List<String>, onChange: (List<String>) -> Unit) {
    SectionTitle(title) {
        SmallButton("Add a line", onClick = { onChange(lines + "") }, icon = AppIcons.Add)
    }
    if (lines.isEmpty()) BodyText("None.")
    lines.forEachIndexed { i, line ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            AppTextField(line, { v -> onChange(lines.mapIndexed { j, l -> if (j == i) v else l }) }, label = "Line ${i + 1}", modifier = Modifier.weight(1f))
            SmallButton("Remove", onClick = { onChange(lines.filterIndexed { j, _ -> j != i }) }, icon = AppIcons.Remove)
        }
    }
}

/** The catalogue in words, for the table and cards. */
internal object CatalogueText {
    fun lengths(s: CatalogueEntry) = s.lengths.joinToString(", ") { RulesText.minutes(it.minutes) + " " + money(it.pricePaise) }

    fun mrps(s: CatalogueEntry) = s.lengths.joinToString(", ") { money(it.mrpPaise) }

    /** "/media/task_mopping.jpg" → "Mopping". */
    fun pictureName(path: String) =
        path.substringAfterLast('/').substringBeforeLast('.').substringAfter('_').replace('_', ' ').replaceFirstChar { it.uppercase() }

    /** Each factor with its cities, the default last: ("× 1", "Bengaluru, Mumbai"), ("× 0.9", "Every other city"). */
    fun cityPrices(c: AdminCatalogue): List<Pair<String, String>> {
        val listed = c.priceFactors.entries.groupBy({ it.value }, { it.key }).entries.sortedByDescending { it.key }.map { (factor, ids) ->
            "× " + CityPricesForm.factorText(factor) to ids.map { id -> Cities.all.firstOrNull { it.id == id }?.name ?: id }.sorted().joinToString(", ")
        }
        return listed + ("× " + CityPricesForm.factorText(c.defaultPriceFactor) to "Every other city")
    }
}
