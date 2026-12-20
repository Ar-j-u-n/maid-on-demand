package com.maidondemand.app.feature.bookings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.maidondemand.app.ui.image
import com.maidondemand.app.ui.words
import com.maidondemand.core.format.money
import com.maidondemand.core.model.Booking
import com.maidondemand.core.api.CancelDenial
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.store.BookingDisplay
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.Avatar
import com.maidondemand.design.components.BookingRow
import com.maidondemand.design.components.CodeDisplay
import com.maidondemand.design.components.CollapsibleList
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.Pill
import com.maidondemand.design.components.RemoteImage
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SummaryCard
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * The booking's state right now, as the last part of its copy key (`booking.status.<key>`), and its colour.
 * The words come from the server: its own label when the booking carries one ([statusText]).
 */
fun bookingStatus(booking: Booking, now: Instant): Pair<String, Tone> = when (booking.status) {
    BookingStatus.CONFIRMED -> when {
        booking.visitStatus == VisitStatus.COMPLETED || booking.hasEnded(now) -> "COMPLETED" to Tone.Neutral
        booking.hasStarted(now) -> "IN_PROGRESS" to Tone.Info
        booking.awaitingPartner -> "AWAITING_PARTNER" to Tone.Warning
        else -> "CONFIRMED" to Tone.Positive
    }
    BookingStatus.PENDING_PAYMENT ->
        if (booking.payment?.status == PaymentStatus.PENDING) "CONFIRMING_PAYMENT" to Tone.Warning else "AWAITING_PAYMENT" to Tone.Warning
    BookingStatus.CANCELLED ->
        if (booking.partnerDecision == PartnerDecision.DECLINED) "DECLINED" to Tone.Negative else "CANCELLED" to Tone.Negative
    BookingStatus.EXPIRED -> "NOT_PAID" to Tone.Neutral
}

/** What a customer calls the booking's state: the server's label, else the server's word for [bookingStatus]. */
@Composable
fun statusText(booking: Booking, now: Instant): Pair<String, Tone> {
    val t = words()
    val (key, tone) = bookingStatus(booking, now)
    return (booking.display?.statusLabel?.takeIf { it.isNotBlank() } ?: t["booking.status.${key}"]) to tone
}

/** The booking's name: the server's title, else "<service> with <professional>". */
@Composable
fun bookingTitle(booking: Booking): String {
    val t = words()
    return booking.display?.title?.takeIf { it.isNotBlank() }
        ?: t("booking.title", "service" to t["booking.service.${booking.service.name}"], "name" to booking.professionalName)
}

/** When the visit is: the server's label, else the app's own format. */
fun whenText(booking: Booking, zone: TimeZone, today: kotlinx.datetime.LocalDate? = null): String =
    booking.display?.whenLabel?.takeIf { it.isNotBlank() } ?: IstFormat.visit(booking.startAt, booking.endAt, zone, today)

/** Whether to show the start code: paid, accepted (or no partner step), and not started yet. */
fun showsStartCode(booking: Booking, now: Instant): Boolean =
    booking.startCode != null && booking.status == BookingStatus.CONFIRMED &&
        booking.partnerDecision != PartnerDecision.DECLINED && !booking.hasStarted(now)

/**
 * Why the booking page offers no Cancel, when that's worth saying: not once it is cancelled (the page says so) or the
 * visit is over (by the clock, or marked done early), where the question no longer comes up.
 */
fun cancelNote(booking: Booking, now: Instant): CancelDenial? =
    booking.cancel?.reason?.takeIf { booking.status != BookingStatus.CANCELLED && !booking.hasEnded(now) }

/**
 * The booking as a list row: picture, title, the status then when, who comes for how long, and one [action] (its label),
 * such as "Book again". No booking id: the detail page has the short reference.
 */
@Composable
fun BookingSummary(
    booking: Booking,
    now: Instant,
    zone: TimeZone,
    today: kotlinx.datetime.LocalDate,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    val t = words()
    val (label, tone) = statusText(booking, now)
    val display = booking.display
    val picture = display?.image?.let { image(it) }
    BookingRow(
        title = display?.title?.takeIf { it.isNotBlank() } ?: bookingTitle(booking),
        status = label,
        statusTone = tone,
        whenLabel = whenText(booking, zone, today),
        imageUrl = picture,
        avatarName = if (picture == null) booking.professionalName else null,
        detail = display?.subtitle ?: booking.professionalName,
        action = action,
        onAction = onAction,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = t["bookings.quickActions"],
    )
}

/**
 * A booking the server described: its picture (or the professional's initials), title, and the lines under it.
 */
@Composable
private fun DisplayCard(
    booking: Booking,
    display: BookingDisplay,
    lines: List<String>,
    trailing: String?,
    footer: @Composable () -> Unit,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    title: String? = null,
    body: (@Composable () -> Unit)? = null,
) {
    val t = words()
    SurfaceCard(
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = if (onLongClick != null) t["bookings.quickActions"] else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val picture = image(display.image)
            if (picture != null) {
                RemoteImage(picture, Modifier.size(56.dp).clip(RoundedCornerShape(Radius.m)))
            } else {
                Avatar(booking.professionalName)
            }
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Text(title ?: display.title.ifBlank { bookingTitle(booking) }, style = MaterialTheme.typography.titleMedium)
                lines.filter { it.isNotBlank() }.forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (trailing != null) {
                Text(
                    trailing,
                    Modifier.padding(start = Spacing.m),
                    style = MaterialTheme.typography.titleLarge.merge(Numeric),
                )
            }
        }
        if (body != null) {
            Spacer(Modifier.size(Spacing.m))
            body()
        }
        Spacer(Modifier.size(Spacing.m))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) { footer() }
    }
}

/** What the professional is doing about the visit, when the backend tells us. */
@Composable
fun PartnerNotice(booking: Booking, now: Instant, tracked: Boolean = false) {
    val t = words()
    val first = booking.professionalName.substringBefore(" ")
    when {
        // The server's note says what happened when a booking was handed on or refunded; the app's words otherwise.
        booking.partnerDecision == PartnerDecision.DECLINED -> Notice(
            t("booking.partner.declined.title", "name" to first),
            booking.display?.note ?: t["booking.partner.declined.body"],
            Tone.Negative,
        )
        booking.awaitingPartner -> Notice(
            t("booking.partner.waiting.title", "name" to first),
            booking.display?.note ?: t("booking.partner.waiting.body", "name" to first),
            Tone.Info,
        )
        // Started and finished are steps of the visit tracker, when it shows.
        tracked -> Unit
        booking.status == BookingStatus.CONFIRMED && booking.visitStatus == VisitStatus.IN_PROGRESS -> Notice(
            t("booking.partner.started.title", "name" to first),
            t("booking.partner.started.body", "minutes" to (booking.minutes ?: Booking.VISIT_LENGTH.inWholeMinutes)),
            Tone.Info,
        )
        booking.status == BookingStatus.CONFIRMED && booking.visitStatus == VisitStatus.COMPLETED -> Notice(
            t["booking.partner.completed.title"],
            t("booking.partner.completed.body", "name" to first),
            Tone.Positive,
        )
        else -> Unit
    }
    if (showsStartCode(booking, now)) {
        SurfaceCard { CodeDisplay(booking.startCode!!, t("booking.startCode.label", "name" to first)) }
    }
}

/**
 * The booking's facts, shared by the detail and confirmation screens. A visit with several services names them in
 * its card ("2 services", then each one; past two, "View more (+n)" opens the rest), so they aren't listed twice.
 */
@Composable
fun BookingCard(booking: Booking, now: Instant, zone: TimeZone) {
    val t = words()
    val (label, tone) = statusText(booking, now)
    val place = listOf(booking.area, Cities.byId(booking.cityId)?.name.orEmpty()).filter { it.isNotBlank() }.joinToString(", ")
    val display = booking.display
    val tasks = booking.tasks.map { it.name }.takeIf { it.size > 1 }
    val taskList: (@Composable () -> Unit)? = tasks?.let { names ->
        {
            CollapsibleList(
                names,
                moreLabel = { hidden -> t("booking.tasks.more", "count" to hidden) },
                lessLabel = t["booking.tasks.less"],
            )
        }
    }
    if (display != null) {
        DisplayCard(
            booking = booking,
            display = display,
            lines = listOf(display.subtitle ?: place),
            trailing = null,
            footer = { Pill(label, tone) },
            title = tasks?.let { t("booking.tasks.count", "count" to it.size) },
            body = taskList,
        )
    } else {
        SummaryCard(
            title = tasks?.let { t("booking.tasks.count", "count" to it.size) } ?: bookingTitle(booking),
            subtitle = place,
            avatarName = booking.professionalName,
            footer = { Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) { taskList?.invoke(); Pill(label, tone) } },
        )
    }
    if (booking.visits.isNotEmpty()) {
        SurfaceCard {
            SectionTitle(t("booking.visits", "count" to booking.visits.size))
            booking.visits.forEach { visit ->
                InfoRow(
                    "${IstFormat.date(visit.startAt.toLocalDateTime(zone).date)}, ${IstFormat.time(visit.startAt, zone)}",
                    listOfNotNull(t["booking.visit.${visit.status.name}"], visit.discountLabel).joinToString(", "),
                )
            }
        }
    }
    SurfaceCard {
        InfoRow(t["booking.info.when"], whenText(booking, zone))
        InfoRow(t["booking.info.address"], booking.customer.address)
        InfoRow(t["booking.info.contact"], t("booking.info.contact.value", "name" to booking.customer.name, "mobile" to booking.customer.mobile))
        // A short code to quote to support, last and quiet: copyable, but not something to read past.
        booking.display?.reference?.let { reference -> SelectionContainer { InfoRow(t["booking.info.reference"], reference) } }
    }
    SurfaceCard {
        SectionTitle(t["booking.payment"])
        InfoRow(t["booking.payment.price"], money(booking.pricePaise))
        if (booking.discountPaise > 0) {
            InfoRow(
                booking.discountLabel ?: t["booking.payment.discount"],
                t("booking.payment.discount.value", "amount" to money(booking.discountPaise)),
            )
        }
        if (booking.surchargePaise > 0) {
            InfoRow(t["booking.payment.busyTime"], t("booking.payment.busyTime.value", "amount" to money(booking.surchargePaise)))
        }
        if (booking.tipPaise > 0) {
            InfoRow(
                t["booking.payment.tip"],
                t("booking.payment.tip.value", "amount" to money(booking.tipPaise), "name" to booking.professionalName.substringBefore(' ')),
            )
        }
        if (booking.boostPaise > 0) {
            InfoRow(
                t["booking.payment.boost"],
                t("booking.payment.boost.value", "amount" to money(booking.boostPaise), "name" to booking.professionalName.substringBefore(' ')),
            )
        }
        val payment = booking.payment
        if (payment == null) {
            InfoRow(t["booking.payment.status"], t["booking.payment.status.NOT_PAID"])
        } else {
            InfoRow(t["booking.payment.method"], t("booking.payment.method.value", "method" to t["cart.method.${payment.method.name}"]))
            InfoRow(
                t["booking.payment.status"],
                when (payment.status) {
                    PaymentStatus.SUCCEEDED -> {
                        // Weekly: one payment per visit, so what's paid is every paid visit.
                        val paid = if (booking.visits.isEmpty()) payment.amountPaise
                        else booking.visits.filter { it.status == BookingStatus.CONFIRMED }.sumOf { it.pricePaise }
                        t("booking.payment.status.SUCCEEDED", "amount" to money(paid))
                    }
                    PaymentStatus.PENDING -> t["booking.payment.status.PENDING"]
                    PaymentStatus.DECLINED -> t["booking.payment.status.DECLINED"]
                },
            )
        }
        booking.refundPaise?.takeIf { it > 0 }?.let { refund ->
            val amount = money(refund)
            InfoRow(
                t["booking.refund"],
                when (booking.refundedTo) {
                    RefundTo.BALANCE -> t("booking.refund.toBalance", "amount" to amount)
                    RefundTo.ORIGINAL -> booking.payment?.method?.let { method ->
                        t("booking.refund.toMethod", "amount" to amount, "method" to t["cart.method.${method.name}"])
                    } ?: t("booking.refund.toOriginal", "amount" to amount)
                    null -> t("booking.refund.amount", "amount" to amount)
                },
            )
        }
    }
}
