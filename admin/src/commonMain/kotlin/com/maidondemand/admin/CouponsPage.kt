package com.maidondemand.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminArea
import com.maidondemand.core.admin.AdminCoupon
import com.maidondemand.core.admin.CouponKind
import com.maidondemand.core.format.rupees
import com.maidondemand.core.time.AppClock
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.DataTable
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.TableCell
import com.maidondemand.design.components.TableColumn
import com.maidondemand.design.components.ToggleRow
import com.maidondemand.design.components.Tone
import kotlin.time.Instant

/**
 * Coupons: every code customers can type at checkout, what it takes off, how many visits use it now, and whether
 * it works. The platform pays for every discount: professionals are paid as if it weren't there.
 */
@Composable
internal fun CouponsPage(api: AdminApi, clock: AppClock) {
    val scope = rememberCoroutineScope()
    val model = remember { CouponsModel(api, clock, scope) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val notice by model.notice.collectAsState()
    val mayChange = canChange(AdminArea.COUPONS)
    PageHeader("Coupons", subtitle = "Codes customers use at checkout. The platform pays the discount; professionals are paid in full.") {
        RefreshButton(model::refresh)
        if (mayChange) SmallButton("Add a coupon", onClick = { model.open(null) }, icon = AppIcons.Add)
    }
    PageBody {
        DoneNotice(notice, model::dismissNotice)
        Loaded(data, model::refresh) { coupons ->
            val now = clock.now()
            DataTable(
                columns = listOf(TableColumn("Coupon", 2f), TableColumn("Conditions", 2.4f), TableColumn("Visits using it", 1f), TableColumn("Status", 1f)),
                rows = coupons.map { c ->
                    listOf(
                        TableCell(c.code, c.title),
                        TableCell(CouponText.offer(c), c.conditions.ifBlank { null }),
                        TableCell(c.used.toString()),
                        CouponText.status(c, now),
                    )
                },
                empty = "No coupons yet. Add one to offer customers a discount.",
                onRowClick = if (mayChange) { index -> model.open(coupons[index].code) } else null,
            )
        }
    }
    CouponSheets(model)
}

@Composable
private fun CouponSheets(model: CouponsModel) {
    val sheet by model.sheet.collectAsState()
    val kind = sheet.kind ?: return
    val form by model.form.collectAsState()
    val edit = model::edit
    FormSheet(
        title = kind.code?.let { "Change $it" } ?: "Add a coupon",
        message = "In force at once. Visits already booked keep the discount they got.",
        confirmLabel = if (kind.code == null) "Add" else "Save",
        onConfirm = model::confirm,
        onDismiss = model::close,
        busy = sheet.busy,
        error = sheet.error,
    ) {
        if (kind.code == null) {
            AppTextField(form.code, { v -> edit { it.copy(code = v.filter(Char::isLetterOrDigit).uppercase().take(20)) } }, label = "Code", help = "What customers type, like WELCOME50. It can't change later.")
        }
        AppTextField(form.title, { v -> edit { it.copy(title = v.take(60)) } }, label = "Offer", placeholder = "50% off your first visit")
        AppTextField(form.description, { v -> edit { it.copy(description = v.take(200)) } }, label = "More about it", help = "Optional. Shown under the offer.")
        Caption("Takes off")
        ChipGroup {
            ChoiceChip("A percent", form.kind == CouponKind.PERCENT, { edit { it.copy(kind = CouponKind.PERCENT) } })
            ChoiceChip("An amount", form.kind == CouponKind.FLAT, { edit { it.copy(kind = CouponKind.FLAT) } })
        }
        if (form.kind == CouponKind.PERCENT) {
            FieldPair(
                { AppTextField(form.amount, { v -> edit { it.copy(amount = v) } }, label = "Percent off", kind = FieldKind.Number, help = "Of the services' price.") },
                { AppTextField(form.maxDiscount, { v -> edit { it.copy(maxDiscount = v) } }, label = "At most", prefix = "₹ ", kind = FieldKind.Number, help = "Leave empty for no limit.") },
            )
        } else {
            AppTextField(form.amount, { v -> edit { it.copy(amount = v) } }, label = "Amount off", prefix = "₹ ", kind = FieldKind.Number)
        }
        AppTextField(form.minOrder, { v -> edit { it.copy(minOrder = v) } }, label = "Smallest order", prefix = "₹ ", kind = FieldKind.Number, help = "The services' total it needs. 0 for any.")
        ToggleRow(
            "First visit only",
            if (form.firstBookingOnly) "Only for customers who haven't had a paid visit." else "For every customer.",
            form.firstBookingOnly,
            { on -> edit { it.copy(firstBookingOnly = on) } },
        )
        if (!form.firstBookingOnly) {
            AppTextField(form.perCustomer, { v -> edit { it.copy(perCustomer = v) } }, label = "Visits per customer", kind = FieldKind.Number, help = "How many visits one customer can use it on.")
        }
        Caption("Ends")
        ChipGroup {
            CouponEnd.entries.filter { it != CouponEnd.Keep || form.keptUntil != null }.forEach { end ->
                val label = if (end == CouponEnd.Keep) "On " + Labels.dateTime(form.keptUntil!!) else end.label
                ChoiceChip(label, form.end == end, { edit { it.copy(end = end) } })
            }
        }
        ToggleRow(
            "Switched on",
            if (form.active) "Customers can use it." else "Customers can't use it. Visits already booked keep their discount.",
            form.active,
            { on -> edit { it.copy(active = on) } },
        )
    }
}

/** Coupons in words, for the table. */
internal object CouponText {
    /** "50% off, up to ₹150" or "₹100 off". */
    fun offer(c: AdminCoupon): String = when (c.kind) {
        CouponKind.PERCENT -> "${c.amount}% off" + (c.maxDiscount?.let { ", up to " + rupees(it) } ?: "")
        CouponKind.FLAT -> rupees(c.amount) + " off"
    }

    fun status(c: AdminCoupon, now: Instant): TableCell = when {
        !c.active -> TableCell("Off", tone = Tone.Neutral)
        c.validUntil != null && now >= c.validUntil!! -> TableCell("Ended", tone = Tone.Neutral)
        c.validFrom != null && now < c.validFrom!! -> TableCell("Starts later", Labels.dateTime(c.validFrom!!), tone = Tone.Info)
        else -> TableCell("Live", c.validUntil?.let { "Until " + Labels.dateTime(it) }, tone = Tone.Positive)
    }
}
