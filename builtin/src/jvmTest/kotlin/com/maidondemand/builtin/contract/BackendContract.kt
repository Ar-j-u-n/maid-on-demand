package com.maidondemand.builtin.contract

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.Session
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.payment.DemoPayments
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.payment.TestCardOutcome
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.time.SystemIstClock
import com.maidondemand.core.time.today
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assume.assumeTrue

/**
 * One contract for every backend the apps talk to: the same scenarios, through the same interfaces the apps call
 * ([com.maidondemand.core.api.MaidApi], [com.maidondemand.core.store.StoreApi], the partner app's
 * [com.maidondemand.core.partner.PartnerApi]), run against the built-in backend ([BuiltInContractTest], always) and
 * the maid-booking server ([ServerContractTest], when one is given). Where the two disagree, one of them is wrong.
 *
 * Each scenario stands alone, so it can run against a server that has been up for days: it signs in afresh, books its
 * own visit and cancels what it can when it is done. It uses the demo logins (customer [CUSTOMER_MOBILE], Asha at
 * [PARTNER_MOBILE], code [DEMO_SIGN_IN_CODE]) and simulated payments only (the demo card and the decline card).
 *
 * Real time, not virtual: a server has its own clock. Visits are booked two days ahead, so the refund is the full one
 * whatever the time of day, except the partner's, which takes the first time Asha is free.
 */
abstract class BackendContract {

    /** A fresh connection to the backend under test, with nobody signed in. */
    internal abstract fun connect(): Connection

    @Test
    fun `a customer signs in with the demo code and keeps an address`() = runBlocking<Unit> {
        val backend = connect()
        val challenge = backend.api.requestCode(CUSTOMER_MOBILE)
        assertEquals(CUSTOMER_MOBILE, challenge.mobile)
        val wrong = assertFailsWith<ApiError.Invalid> { backend.api.verifyCode(challenge, WRONG_SIGN_IN_CODE) }
        assertEquals("code", wrong.field)

        val me = backend.api.verifyCode(challenge, DEMO_SIGN_IN_CODE)
        assertEquals(CUSTOMER_MOBILE, me.mobile)
        assertTrue(me.customerId.isNotBlank())

        backend.sessions.customer = me
        val home = backend.home(me)
        assertEquals("bengaluru", home.cityId)
        assertTrue(backend.api.addresses(me.customerId).any { it.id == home.id }, "the address isn't among the customer's")
    }

    @Test
    fun `paying with the demo card confirms the booking with a start code`() = runBlocking<Unit> {
        val backend = connect()
        val me = backend.signIn()
        val (held, quotedPaise) = backend.hold(backend.home(me), key("hold"), DAYS_AHEAD)
        assertEquals(BookingStatus.PENDING_PAYMENT, held.status)
        assertEquals(quotedPaise, held.pricePaise, "charged other than quoted")
        assertNotNull(held.holdExpiresAt, "a hold says when it lapses")

        val payKey = key("pay")
        val paid = backend.api.pay(PayRequest(me.customerId, held.id, PaymentMethod.CARD, card(TestCardOutcome.SUCCEEDS)), payKey)
        assertEquals(PaymentStatus.SUCCEEDED, paid.payment.status)
        assertEquals(PaymentMethod.CARD, paid.payment.method)
        assertEquals(held.pricePaise, paid.payment.amountPaise)
        assertEquals(BookingStatus.CONFIRMED, paid.booking.status)
        val code = assertNotNull(paid.booking.startCode, "a paid booking has a start code")
        assertTrue(code.length == 4 && code.all(Char::isDigit), "the start code is four digits: $code")

        // Paying again with the same key is the same payment, not a second charge.
        val again = backend.api.pay(PayRequest(me.customerId, held.id, PaymentMethod.CARD, card(TestCardOutcome.SUCCEEDS)), payKey)
        assertEquals(paid.payment.id, again.payment.id)

        val stored = backend.api.booking(me.customerId, held.id)
        assertEquals(BookingStatus.CONFIRMED, stored.status)
        assertEquals(code, stored.startCode)
        assertTrue(stored.cancel?.allowed == true, "two days ahead it can be cancelled")
        assertTrue(backend.api.bookings(me.customerId).any { it.id == held.id && it.status == BookingStatus.CONFIRMED })

        backend.api.cancel(me.customerId, held.id, key("tidy")) // frees the time on a long-lived server
    }

    @Test
    fun `a declined card leaves no charge and no booking`() = runBlocking<Unit> {
        val backend = connect()
        val me = backend.signIn()
        val moneyBefore = backend.api.wallet(me.customerId).totalPaise
        val (held, _) = backend.hold(backend.home(me), key("hold"), DAYS_AHEAD)

        val payKey = key("pay")
        val declined = PayRequest(me.customerId, held.id, PaymentMethod.CARD, card(TestCardOutcome.DECLINED))
        assertFailsWith<ApiError.PaymentDeclined> { backend.api.pay(declined, payKey) }
        // The same attempt again is the same decline, never a charge.
        assertFailsWith<ApiError.PaymentDeclined> { backend.api.pay(declined, payKey) }

        val after = backend.api.booking(me.customerId, held.id)
        assertNotEquals(BookingStatus.CONFIRMED, after.status)
        assertNotEquals(PaymentStatus.SUCCEEDED, after.payment?.status)
        assertTrue(backend.api.bookings(me.customerId).none { it.id == held.id && it.status == BookingStatus.CONFIRMED })
        assertEquals(moneyBefore, backend.api.wallet(me.customerId).totalPaise, "Money moved on a declined card")

        backend.api.cancel(me.customerId, held.id, key("tidy")) // the unpaid hold, so the time is free again
    }

    @Test
    fun `cancelling a paid booking two days ahead refunds all of it to the card`() = runBlocking<Unit> {
        val backend = connect()
        val me = backend.signIn()
        val booking = backend.paidVisit(me)

        val preview = backend.api.refundPreview(me.customerId, booking.id)
        assertEquals(booking.pricePaise, preview, "more than a day's notice refunds every paisa")

        val cancelKey = key("cancel")
        val cancelled = backend.api.cancel(me.customerId, booking.id, cancelKey)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertEquals(preview, cancelled.refundPaise)
        assertEquals(RefundTo.ORIGINAL, cancelled.refundedTo)
        assertTrue(cancelled.cancel?.allowed == false, "a cancelled booking can't be cancelled again")

        // The same cancellation again: the same answer, no second refund.
        val again = backend.api.cancel(me.customerId, booking.id, cancelKey)
        assertEquals(BookingStatus.CANCELLED, again.status)
        assertEquals(cancelled.refundPaise, again.refundPaise)
    }

    @Test
    fun `a refund into Money arrives to the paisa`() = runBlocking<Unit> {
        val backend = connect()
        val me = backend.signIn()
        val booking = backend.paidVisit(me)
        val before = backend.api.wallet(me.customerId).totalPaise

        val cancelled = backend.api.cancel(me.customerId, booking.id, key("cancel"), RefundTo.BALANCE)
        assertEquals(RefundTo.BALANCE, cancelled.refundedTo)
        assertEquals(booking.pricePaise, cancelled.refundPaise)
        assertEquals(before + booking.pricePaise, backend.api.wallet(me.customerId).totalPaise)
    }

    @Test
    fun `a partner accepts the job, starts it with the customer's code after a before photo and finishes after an after photo`() = runBlocking<Unit> {
        val backend = connect()
        val partner = backend.partner
        assumeTrue("this backend has no partner side: the partner app works against the server only", partner != null)
        partner!!
        val me = backend.signIn()
        val (held, _) = backend.hold(backend.home(me), key("hold"), daysAhead = 0, preferred = ASHA)
        assertEquals(ASHA, held.professionalId, "booked with someone other than the professional asked for")
        val booking = backend.api.pay(PayRequest(me.customerId, held.id, PaymentMethod.CARD, card(TestCardOutcome.SUCCEEDS)), key("pay")).booking
        val startCode = assertNotNull(booking.startCode)

        val signedIn = partner.api.verifyCode(partner.api.requestCode(PARTNER_MOBILE), DEMO_SIGN_IN_CODE)
        backend.sessions.partnerToken = signedIn.token
        val asha = assertNotNull(signedIn.session, "the demo professional is approved").id
        assertEquals(ASHA, asha)

        val job = partner.api.jobs(asha).firstOrNull { it.bookingId == booking.id } ?: fail("the paid visit isn't among Asha's jobs")
        assertEquals(PartnerDecision.PENDING, job.decision)
        assertEquals(booking.pricePaise, job.pricePaise)
        partner.api.accept(booking.id)
        assertEquals(PartnerDecision.ACCEPTED, partner.api.jobs(asha).single { it.bookingId == booking.id }.decision)

        try {
            partner.visits.onTheWay(booking.id, job.visitId)
        } catch (e: ApiError.Invalid) {
            assumeTrue(
                "the server lets a professional set off only shortly before the visit; start it with " +
                    "--booking-changes.on-the-way-from-minutes=10080 (scripts/contract-test.sh does): ${e.message}",
                e.field != "too_early",
            )
            throw e
        }
        partner.visits.arrived(booking.id, job.visitId)

        val wrong = assertFailsWith<ApiError.Invalid> { partner.api.start(booking.id, job.visitId, otherCode(startCode)) }
        assertEquals("code", wrong.field)
        assertEquals(VisitStatus.SCHEDULED, partner.api.jobs(asha).single { it.bookingId == booking.id }.visit)

        // The right code still waits for a before photo.
        val noPhoto = assertFailsWith<ApiError.Invalid> { partner.api.start(booking.id, job.visitId, startCode) }
        assertEquals("photos", noPhoto.field)
        val taken = partner.api.uploadVisitPhoto(booking.id, job.visitId, PhotoKind.BEFORE, testJpeg(), null)
        val before = taken.before.single()
        assertEquals(1, taken.minBefore)
        assertNull(before.stamp, "the stamp's facts are for admins only")
        assertTrue(fetch(before.url).take(3) == listOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()), "the signed link serves a JPEG")
        assertEquals(listOf(before.id), partner.api.jobs(asha).single { it.bookingId == booking.id }.photos.before.map { it.id })

        partner.api.start(booking.id, job.visitId, startCode)
        val started = partner.api.jobs(asha).single { it.bookingId == booking.id }
        assertEquals(VisitStatus.IN_PROGRESS, started.visit)
        assertNotNull(started.startedAt)

        // Finishing waits for an after photo the same way.
        assertEquals("photos", assertFailsWith<ApiError.Invalid> { partner.api.complete(booking.id, job.visitId) }.field)
        partner.api.uploadVisitPhoto(booking.id, job.visitId, PhotoKind.AFTER, testJpeg(), null)
        partner.api.complete(booking.id, job.visitId)
        assertEquals(VisitStatus.COMPLETED, partner.api.jobs(asha).single { it.bookingId == booking.id }.visit)

        // The customer sees both on the booking.
        val seen = backend.api.booking(me.customerId, booking.id).photos
        assertEquals(1, seen.before.size)
        assertEquals(1, seen.after.size)
    }

    // ---- The steps the scenarios share ------------------------------------------------------------------------

    /** Signs the demo customer in afresh; every later call on this connection is theirs. */
    private suspend fun Connection.signIn(): Session {
        val me = api.verifyCode(api.requestCode(CUSTOMER_MOBILE), DEMO_SIGN_IN_CODE)
        sessions.customer = me
        return me
    }

    /** The customer's Bengaluru address, saved first if they have none (a fresh backend). */
    private suspend fun Connection.home(me: Session): Address =
        api.addresses(me.customerId).firstOrNull { it.cityId == TEST_HOME.cityId } ?: api.saveAddress(me.customerId, TEST_HOME)

    /**
     * Holds [VISIT] as the customer app books it: the times on offer, the bill for one, then the booking of what was
     * quoted. Takes the first time offered at least [daysAhead] days from today (IST) that the quote accepts, with
     * [preferred] free then when one is named. Answers with the held booking and the total quoted.
     */
    private suspend fun Connection.hold(home: Address, key: String, daysAhead: Int, preferred: String? = null): Pair<Booking, Long> {
        val ask = CartRequest(city = home.cityId, items = VISIT, mode = CartMode.SCHEDULED, addressId = home.id, preferredMaidId = preferred)
        val firstDay = SystemIstClock().today().plus(daysAhead, DateTimeUnit.DAY)
        val times = store.slots(ask).days
            .filter { LocalDate.parse(it.date) >= firstDay }
            .flatMap { day -> day.periods.flatMap { it.slots } }
        for (time in times) {
            val quote = store.quote(ask.copy(start = time.start))
            if (quote.problem != null || (preferred != null && quote.preferred?.free != true)) continue
            val booking = store.book(
                CartBookingRequest(
                    addressId = home.id, city = home.cityId, items = VISIT, mode = CartMode.SCHEDULED, start = time.start,
                    boost = quote.boostPaise != null, preferredMaidId = preferred,
                ),
                key,
            )
            return booking to quote.total.paise
        }
        fail("no time offered from $firstDay${preferred?.let { " with $it free" }.orEmpty()}")
    }

    /** A visit two days ahead, held and paid with the demo card. */
    private suspend fun Connection.paidVisit(me: Session): Booking {
        val (held, _) = hold(home(me), key("hold"), DAYS_AHEAD)
        val paid = api.pay(PayRequest(me.customerId, held.id, PaymentMethod.CARD, card(TestCardOutcome.SUCCEEDS)), key("pay"))
        assertEquals(BookingStatus.CONFIRMED, paid.booking.status)
        return paid.booking
    }

    /** The demo card that does [outcome]: only the published test cards' tokens ever reach a backend. */
    private fun card(outcome: TestCardOutcome): PaymentInstrument =
        PaymentInstrument(PaymentMethod.CARD, DemoPayments.TEST_CARDS.first { it.outcome == outcome }.token)

    /** A fresh idempotency key, as the app makes one per attempt. */
    private fun key(what: String) = "contract-$what-${UUID.randomUUID()}"

    /** Four digits that aren't [code]. */
    private fun otherCode(code: String): String = ((code.toInt() + 1) % 10_000).toString().padStart(4, '0')

    /** A small real JPEG, as the phone's camera would send after making it smaller: the server decodes it. */
    private fun testJpeg(): ByteArray {
        val picture = BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB)
        picture.createGraphics().apply { color = Color(30, 140, 90); fillRect(0, 0, 64, 48); dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(picture, "jpg", it) }.toByteArray()
    }

    /** The bytes at a signed photo link, fetched with no session, as an image loader does. */
    private fun fetch(url: String): List<Byte> = URI(url).toURL().openStream().use { it.readBytes() }.toList()

    private companion object {
        /** The demo customer and professional: any number signs up as a customer; Asha is seeded on both backends. */
        const val CUSTOMER_MOBILE = "9876500124"
        const val PARTNER_MOBILE = "9000000001"
        const val ASHA = "pro-asha"
        const val WRONG_SIGN_IN_CODE = "000000"
        /** Two days ahead is always more than a day's notice: the full refund. */
        const val DAYS_AHEAD = 2

        /** An hour of sweeping and mopping: Asha does it, on both backends. */
        val VISIT = listOf(CartItem("sweeping-mopping", 60))

        /** A made-up address in Indiranagar, Bengaluru (Asha's area). */
        val TEST_HOME = Address(
            house = "Flat 0 Contract Test", street = "Test Street", area = "Indiranagar", cityId = "bengaluru",
            pincode = "560038", lat = 12.9719, lng = 77.6412,
        )
    }
}
