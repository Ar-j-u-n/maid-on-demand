package com.maidondemand.core.http

import com.maidondemand.core.api.CancelDenial
import com.maidondemand.core.api.PriceQuote
import com.maidondemand.core.api.QuoteLine
import com.maidondemand.core.api.RefundStep
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingVisit
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.PhotoStamp
import com.maidondemand.core.model.VisitPhoto
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.AddressLabel
import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.City
import com.maidondemand.core.model.CityStatus
import com.maidondemand.core.model.Payment
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.BonusExpiry
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.WalletEntry
import com.maidondemand.core.model.WalletEntryType
import com.maidondemand.core.model.WalletTerms
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.api.SearchResult
import com.maidondemand.core.model.Slot
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek

/*
 * Server JSON -> app models. The server is more general than the app (more services,
 * recurring bookings, wallets); anything the app can't show maps to null and is left out.
 */

/** The city id the server sent; older servers send none, and everything they hold is in Bengaluru. */
/**
 * The server's city id, kept as sent. The server owns the list of cities: one this app version doesn't know (added
 * after it shipped) must still show, not vanish or turn into another city. Only records from before cities
 * existed have none; the server treats those as its default city, and so do we.
 */
internal fun cityOf(id: String?): String = id?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: Cities.DEFAULT.id

internal fun serviceOf(name: String): ServiceType? = ServiceType.entries.firstOrNull { it.name == name }

/** Rate cards and quotes are whole rupees. */
internal fun rupees(amount: Double): Int = amount.roundToInt()

/** A refund is rounded down: the app never shows more than was actually refunded (e.g. 50% of 449). */
internal fun refundRupees(amount: Double): Int = floor(amount).toInt()

internal fun MaidDto.toProfessional(): Professional? {
    val prices = serviceRates.mapNotNull { (skill, rate) -> serviceOf(skill)?.let { it to rupees(rate) } }.toMap()
    val weekly = availability.firstOrNull { it.type == "WEEKLY" }
    val workingDays = weekly?.days?.mapNotNull { day -> DayOfWeek.entries.firstOrNull { it.name == day } }?.toSet()
    return Professional(
        id = id,
        name = name,
        cityId = cityOf(city),
        area = locality.trim(),
        rating = rating,
        reviewCount = reviewCount,
        experienceYears = experienceYears,
        languages = languages,
        bio = bio,
        prices = prices,
        workStartHour = weekly?.from?.hourOrNull() ?: 7,
        workEndHour = weekly?.to?.hourOrNull() ?: 21,
        daysOff = workingDays?.let { DayOfWeek.entries.toSet() - it }.orEmpty(),
        openToBoosts = openToBoosts == true,
    )
}

private fun String.hourOrNull(): Int? = substringBefore(':').toIntOrNull()

internal fun SlotDto.toSlot() = Slot(Instant.parse(start), rupees(surcharge), surchargeLabel?.takeIf { rupees(surcharge) > 0 })

internal fun DaySearchResultDto.toResult(): SearchResult? =
    maid.toProfessional()?.let { SearchResult(it, rupees(price), earliestSlot.toSlot(), matchingSlots) }

internal fun PaymentDto.toPayment(): Payment? {
    val method = PaymentMethod.entries.firstOrNull { it.name == method } ?: return null
    return Payment(
        id = id,
        method = method,
        amountPaise = paise(amount),
        // A refunded payment did succeed; the refund shows on the booking.
        status = if (status == "FAILED") PaymentStatus.DECLINED else PaymentStatus.SUCCEEDED,
        createdAt = Instant.parse(createdAt),
        declineReason = failureReason,
    )
}

/** Null for bookings the app can't show (another service, or not a single visit). */
internal fun BookingDto.toBooking(): Booking? {
    if (occurrences.isEmpty()) return null
    // A weekly booking shows as its next visit (the first one still on), priced for all of them.
    val live = occurrences.filter { it.status != "CANCELLED" && it.status != "EXPIRED" }
    val visit = live.firstOrNull { it.visitStatus != "COMPLETED" } ?: live.firstOrNull() ?: occurrences.first()
    val service = serviceOf(service) ?: return null
    val status = BookingStatus.entries.firstOrNull { it.name == status } ?: return null
    val created = Instant.parse(createdAt)
    return Booking(
        id = id,
        customerId = customerId,
        professionalId = maidId,
        professionalName = maidName ?: "Professional",
        area = locality?.trim().orEmpty(),
        cityId = cityOf(city),
        service = service,
        startAt = Instant.parse(visit.start),
        pricePaise = occurrences.sumOf { paise(it.price) },
        customer = customer?.let { CustomerDetails(it.name, it.mobile, it.address) } ?: CustomerDetails("", "", ""),
        status = status,
        createdAt = created,
        holdExpiresAt = holdExpiresAt?.let(Instant::parse) ?: (created + 10.minutes),
        payment = latestPayment?.toPayment(),
        refundPaise = if (status == BookingStatus.CANCELLED) paise(totalRefunded) else null,
        refundedTo = latestPayment?.refundedTo
            ?.takeIf { status == BookingStatus.CANCELLED && totalRefunded > 0 }
            ?.let { to -> RefundTo.entries.firstOrNull { it.name == to } },
        startCode = startCode,
        partnerDecision = PartnerDecision.entries.firstOrNull { it.name == partnerDecision },
        visitStatus = VisitStatus.entries.firstOrNull { it.name == visit.visitStatus },
        surchargePaise = occurrences.sumOf { paise(it.surcharge) },
        tipPaise = occurrences.sumOf { paise(it.tip) },
        boostPaise = occurrences.sumOf { paise(it.boost) },
        ruleVersion = ruleVersion,
        tasks = tasks,
        display = display,
        cancel = cancel?.toState(),
        minutes = visit.minutes(),
        visits = if (occurrences.size == 1) emptyList() else occurrences.mapNotNull { o ->
            val at = parseInstant(o.start) ?: return@mapNotNull null
            val state = BookingStatus.entries.firstOrNull { it.name == o.status } ?: return@mapNotNull null
            BookingVisit(o.id, at, o.minutes() ?: 60, paise(o.price), state, o.discountLabel)
        },
        discountPaise = occurrences.sumOf { paise(it.discount ?: 0.0) },
        discountLabel = occurrences.firstNotNullOfOrNull { it.discountLabel },
        photos = photosToShow(visit),
    )
}

/** The shown visit's photos; when it has none yet (the next weekly visit), the latest visit's that has some. */
private fun BookingDto.photosToShow(visit: OccurrenceDto): VisitPhotos {
    val shown = visit.photos?.toPhotos() ?: VisitPhotos.NONE
    if (!shown.isEmpty) return shown
    return occurrences.mapNotNull { it.photos?.toPhotos() }.lastOrNull { !it.isEmpty } ?: shown
}

/** The server's photos of one visit; a photo of an unknown kind or with an unreadable time is left out. */
internal fun VisitPhotosDto.toPhotos(): VisitPhotos = VisitPhotos(
    before = before.mapNotNull { it.toPhoto() },
    after = after.mapNotNull { it.toPhoto() },
    minBefore = minBefore,
    minAfter = minAfter,
    maxPerKind = maxPerKind,
)

internal fun VisitPhotoDto.toPhoto(): VisitPhoto? = VisitPhoto(
    id = id,
    kind = PhotoKind.entries.firstOrNull { it.name == kind } ?: return null,
    url = url,
    takenAt = parseInstant(takenAt) ?: return null,
    width = width,
    height = height,
    stamp = stamp?.let { s ->
        PhotoStamp(parseInstant(s.takenAt) ?: return@let null, s.lat, s.lng, s.accuracyMeters, s.mocked,
            s.distanceMeters, s.far, s.device)
    },
)

private fun OccurrenceDto.minutes(): Int? =
    runCatching { (Instant.parse(end) - Instant.parse(start)).inWholeMinutes.toInt() }.getOrNull()

/** Null if the server's quote has nothing the app can price (an unknown line kind is left out). */
internal fun QuoteResponseDto.toQuote(): PriceQuote? {
    val arrive = parseInstant(arriveBy) ?: return null
    return PriceQuote(
        ruleVersion = ruleVersion,
        lines = lines.mapNotNull { line ->
            QuoteLine.Kind.entries.firstOrNull { it.name == line.kind }?.let { QuoteLine(it, line.label, rupees(line.amount)) }
        },
        total = rupees(total),
        gstPercent = gstPercent,
        gstIncluded = gstIncluded,
        arriveBy = arrive,
        refunds = refunds.mapNotNull { step ->
            parseInstant(step.until)?.let { RefundStep(it, step.percent, refundRupees(step.refund)) }
        },
        cancellationPolicy = cancellationPolicy,
        tipOptions = tipOptions,
    )
}

/** A server timestamp, or null if it isn't one. */
internal fun parseInstant(text: String): Instant? = runCatching { Instant.parse(text) }.getOrNull()

/** The server writes "Wrong code: 4 tries left"; screens show sentences: "Wrong code. 4 tries left." */
internal fun sentence(message: String): String {
    val text = message.replace(": ", ". ").replaceFirstChar { it.uppercase() }
    return if (text.endsWith('.')) text else "$text."
}

/** Rupees as the server writes them (262.5) in paise (26250). */
internal fun paise(amount: Double): Long = kotlin.math.round(amount * 100).toLong()

internal fun WalletRulesDto.toTerms() = WalletTerms(
    topUpOptions = topUpOptions,
    minTopUp = minTopUp,
    maxTopUp = maxTopUp,
    bonusPercent = topUpBonusPercent,
    bonusMinTopUp = bonusMinTopUp,
    bonusExpiryDays = bonusExpiryDays,
    bonusMaxSharePercent = bonusMaxSharePercent,
    referrerReward = referrerReward,
    refereeReward = refereeReward,
)

/** Entries of a kind the app doesn't know are left out of the list; the totals still count them. */
internal fun WalletDto.toWallet() = Wallet(
    cashPaise = paise(cash),
    bonusPaise = paise(bonus),
    expiredPaise = paise(expired),
    nextExpiry = nextExpiry?.let { next -> parseInstant(next.at)?.let { BonusExpiry(paise(next.amount), it) } },
    entries = entries.mapNotNull { it.toEntry() },
    terms = rules?.toTerms() ?: WalletTerms.STANDARD,
)

private fun WalletEntryDto.toEntry(): WalletEntry? {
    val type = WalletEntryType.entries.firstOrNull { it.name == type } ?: return null
    return WalletEntry(
        id = id,
        type = type,
        bonus = bucket == "BONUS",
        amountPaise = paise(amount),
        note = note.orEmpty(),
        at = parseInstant(createdAt) ?: return null,
        expiresAt = expiresAt?.let(::parseInstant),
    )
}

internal fun ReferralDto.toStatus() = ReferralStatus(
    code = code,
    unlocked = unlocked,
    referrerReward = referrerReward,
    refereeReward = refereeReward,
    friendsJoined = friendsJoined,
    friendsRewarded = friendsRewarded,
    earnedPaise = paise(earned),
    joinedWith = joinedWith,
    canUseCode = canUseCode,
)

/** A city the app knows gets its local details (aliases, pincodes); a newer one is built from what the server sent. */
internal fun CityStatusDto.toStatus(): CityStatus? {
    if (id.isBlank()) return null
    val city = Cities.byId(id) ?: City(id = cityOf(id), name = name.ifBlank { id }, state = state)
    return CityStatus(city, served, professionals)
}

internal fun AddressDto.toAddress(): Address? = Address(
    id = id ?: return null,
    label = AddressLabel.entries.firstOrNull { it.name == label } ?: AddressLabel.OTHER,
    house = house, street = street, area = area, landmark = landmark,
    cityId = cityOf(city), // never drop a saved address because its city is newer than this app
    pincode = pincode, lat = lat, lng = lng, title = title, subtitle = subtitle,
)

/** The server's refusal codes, grouped the way the booking screen explains them. */
internal fun CancelStateDto.toState() = com.maidondemand.core.model.CancelState(
    allowed = allowed,
    reason = when (reason) {
        null -> null
        "ALREADY_CANCELLED" -> CancelDenial.ALREADY_CANCELLED
        "HOLD_EXPIRED" -> CancelDenial.NOT_ACTIVE
        else -> CancelDenial.ALREADY_STARTED // ALREADY_STARTED, ALREADY_ENDED, NOTHING_TO_CANCEL
    },
)
