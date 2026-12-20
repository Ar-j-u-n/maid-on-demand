package com.maidondemand.partner

import kotlin.time.Duration.Companion.seconds
import com.maidondemand.core.partner.PartnerSignIn
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.VisitPhoto
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.partner.camera.CameraShot
import com.maidondemand.partner.camera.VisitCamera
import com.maidondemand.partner.location.Position
import com.maidondemand.partner.location.PositionFix
import com.maidondemand.partner.location.PositionSource
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.partner.PartnerApplication
import com.maidondemand.core.partner.PartnerGender
import com.maidondemand.core.partner.PartnerHome
import com.maidondemand.core.partner.PartnerStage
import com.maidondemand.core.partner.PayoutStatement
import com.maidondemand.core.partner.StatementKind
import com.maidondemand.core.partner.StatementLine
import com.maidondemand.core.util.IdGenerator
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.partner.Handover
import com.maidondemand.core.partner.Job
import com.maidondemand.core.partner.PartnerApi
import com.maidondemand.core.partner.PartnerSession
import com.maidondemand.core.partner.WorkSchedule
import com.maidondemand.core.partner.IdPhotoInfo
import com.maidondemand.core.partner.PartnerReference
import com.maidondemand.core.partner.ReviewPapers
import com.maidondemand.core.partner.UpiIds
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.storage.InMemorySecretStore
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.ui.Load
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

private val NOW = Instant.parse("2026-12-22T04:20:00Z") // Tue 22 Dec, 9:50 AM IST

private class FixedClock(var instant: Instant = NOW) : AppClock {
    override val zone: TimeZone = TimeZone.of("Asia/Kolkata")
    override fun now(): Instant = instant
}

private val ASHA = Professional(
    id = "pro-asha", name = "Asha Kumari", cityId = "bengaluru", area = "Indiranagar", rating = 4.8, reviewCount = 212,
    experienceYears = 6, languages = listOf("Kannada"), bio = "", prices = mapOf(ServiceType.CLEANING to 449),
    workStartHour = 7, workEndHour = 21, daysOff = setOf(DayOfWeek.SUNDAY),
)

private fun job(
    id: String,
    start: Instant = NOW + 10.minutes,
    decision: PartnerDecision = PartnerDecision.PENDING,
    visit: VisitStatus = VisitStatus.SCHEDULED,
    cancelled: Boolean = false,
) = Job(
    bookingId = id, visitId = "occ-$id", service = ServiceType.CLEANING, start = start, end = start + 1.hours, pricePaise = 44_900,
    payoutPaise = 35_920, bookingStatus = if (cancelled) BookingStatus.CANCELLED else BookingStatus.CONFIRMED, cancelled = cancelled,
    decision = decision, visit = visit, startedAt = null, completedAt = null,
    customer = CustomerDetails("Priya Sharma", "9876543210", "12 CMH Road"), createdAt = NOW - 1.hours,
)

/**
 * Server stand-in: keeps jobs and applies the partner actions to them. 9000000001 is Asha, approved; any other number
 * signs up and applies; 9000000666 is paused. Payouts and deletion follow the server's rules.
 */
private class FakePartnerApi(var jobs: MutableList<Job>) : PartnerApi {
    var schedule: WorkSchedule? = null
    val calls = mutableListOf<String>()
    private var signedIn: String? = null
    val homes = mutableMapOf<String, PartnerHome>()
    var earnedPaise = 71840L
    val payouts = mutableMapOf<String, Long>()
    var failWithdrawals = false
    var blockers = listOf<String>()

    override suspend fun requestCode(mobile: String): CodeChallenge {
        val number = mobile.filter(Char::isDigit)
        if (number == "9000000666") throw ApiError.Forbidden("Your profile is suspended. Contact support.")
        return CodeChallenge("otp-$number", number, NOW + 30.seconds)
    }

    override suspend fun verifyCode(challenge: CodeChallenge, code: String): PartnerSignIn {
        if (code != DEMO_SIGN_IN_CODE) throw ApiError.Invalid("code", "Wrong code: 4 tries left.")
        signedIn = challenge.mobile
        return if (challenge.mobile == "9000000001") PartnerSignIn("tok-asha", challenge.mobile, PartnerSession(ASHA, challenge.mobile))
        else PartnerSignIn("tok-${challenge.mobile}", challenge.mobile, homes[challenge.mobile]?.profile)
    }

    override suspend fun signOut(token: String) { calls += "signOut:$token" }

    /** The profile as the server has it: an admin's schedule change replaces it. */
    var professional = ASHA
    override suspend fun profile(maidId: String) = PartnerSession(professional, "9000000001")
    override suspend fun jobs(maidId: String): List<Job> = jobs.toList().also { calls += "jobs" }

    override suspend fun accept(bookingId: String) = update(bookingId) { it.copy(decision = PartnerDecision.ACCEPTED) }.also { calls += "accept" }
    /** Whether another professional is free to take a job this one turns down or gives up. */
    var someoneElseFree = true

    override suspend fun decline(bookingId: String): Handover = handOn(bookingId).also { calls += "decline" }
    override suspend fun release(bookingId: String): Handover = handOn(bookingId).also { calls += "release" }

    private fun handOn(bookingId: String): Handover = if (someoneElseFree) {
        jobs.removeAll { it.bookingId == bookingId }
        Handover.HANDED_ON
    } else {
        update(bookingId) { it.copy(decision = PartnerDecision.DECLINED, cancelled = true) }
        Handover.WITHDRAWN
    }

    override suspend fun start(bookingId: String, visitId: String, code: String) {
        if (code != "4821") throw ApiError.Invalid("code", "That code doesn't match. Ask the customer to read it again.")
        if (photosOf(bookingId).needed(PhotoKind.BEFORE) > 0) throw ApiError.Invalid("photos", "Take at least 1 before photo, then enter the start code.")
        update(bookingId) { it.copy(visit = VisitStatus.IN_PROGRESS) }
    }

    override suspend fun complete(bookingId: String, visitId: String) {
        if (photosOf(bookingId).needed(PhotoKind.AFTER) > 0) throw ApiError.Invalid("photos", "Take at least 1 after photo, then finish the visit.")
        update(bookingId) { it.copy(visit = VisitStatus.COMPLETED) }
    }

    // Visit photos, kept on the job as the server does; [failUploads] makes the next sends fail as if offline.
    var failUploads = 0
    val photosSent = mutableListOf<Pair<PhotoKind, LocationReading?>>()
    private var photoIds = 0

    private fun photosOf(bookingId: String) = jobs.first { it.bookingId == bookingId }.photos

    override suspend fun uploadVisitPhoto(
        bookingId: String,
        visitId: String,
        kind: PhotoKind,
        picture: ByteArray,
        at: LocationReading?,
    ): VisitPhotos {
        if (failUploads > 0) {
            failUploads--
            throw ApiError.Unreachable("http://test")
        }
        if (!photosOf(bookingId).hasRoom(kind)) throw ApiError.Invalid("photos", "Remove a photo to take another.")
        val photo = VisitPhoto("ph-${++photoIds}", kind, "http://test/api/v1/visit-photos/ph-$photoIds", NOW)
        update(bookingId) { it.copy(photos = it.photos.with(photo)) }
        photosSent += kind to at
        return photosOf(bookingId)
    }

    override suspend fun deleteVisitPhoto(bookingId: String, visitId: String, photoId: String): VisitPhotos {
        calls += "unphoto:$photoId"
        update(bookingId) { it.copy(photos = it.photos.without(photoId)) }
        return photosOf(bookingId)
    }

    override suspend fun updateSchedule(maidId: String, schedule: WorkSchedule): PartnerSession {
        this.schedule = schedule
        return PartnerSession(ASHA.copy(prices = schedule.prices, workStartHour = schedule.fromHour, workEndHour = schedule.toHour, daysOff = DayOfWeek.entries.toSet() - schedule.days, openToBoosts = schedule.openToBoosts), "9000000001")
    }

    override suspend fun home(): PartnerHome {
        val mobile = signedIn ?: throw ApiError.Unauthorized()
        calls += "home"
        if (mobile == "9000000001") return PartnerHome(PartnerStage.APPROVED, null, NOW - 100.hours, mobile, PartnerSession(ASHA, mobile), PartnerGender.FEMALE)
        return homes[mobile] ?: PartnerHome(PartnerStage.NOT_APPLIED, null, null, mobile, null, null)
    }

    override suspend fun apply(application: PartnerApplication): PartnerHome {
        val mobile = signedIn ?: throw ApiError.Unauthorized()
        if (homes[mobile]?.stage == PartnerStage.APPROVED) throw ApiError.Invalid("application", "You're already approved.")
        calls += "apply:${application.name}"
        val pro = ASHA.copy(
            id = "pro-new", name = application.name, cityId = application.cityId!!, area = application.area, rating = 0.0, reviewCount = 0,
            experienceYears = application.experienceYears, languages = application.languages, bio = application.bio,
            prices = application.schedule.prices, workStartHour = application.schedule.fromHour, workEndHour = application.schedule.toHour,
            daysOff = DayOfWeek.entries.toSet() - application.schedule.days,
        )
        return PartnerHome(PartnerStage.APPLIED, null, NOW, mobile, PartnerSession(pro, mobile), application.gender).also { homes[mobile] = it }
    }

    /** What the admin does in the portal. */
    fun review(mobile: String, stage: PartnerStage, note: String? = null) {
        homes[mobile] = homes.getValue(mobile).copy(stage = stage, note = note)
    }

    override suspend fun statement(maidId: String): PayoutStatement {
        val paid = payouts.values.sum()
        return PayoutStatement(
            earnedPaise, paid, earnedPaise - paid, 10000, 20,
            payouts.map { (key, amount) -> StatementLine("payout:$key", StatementKind.PAYOUT, NOW, null, null, -amount, null, null, null, null) } +
                StatementLine("bk-1:occ-1", StatementKind.VISIT, NOW - 2.hours, "bk-1", ServiceType.CLEANING, earnedPaise, 89800, 17960, 0, null) +
                StatementLine("bk-0:occ-0", StatementKind.VISIT, NOW - 400.hours, "bk-0", ServiceType.CLEANING, 1000, 1250, 250, 0, null),
        )
    }

    override suspend fun withdraw(maidId: String, amountPaise: Long, key: String): PayoutStatement {
        calls += "withdraw:$amountPaise:$key"
        if (key !in payouts) payouts[key] = amountPaise
        if (failWithdrawals) throw ApiError.Timeout() // the payout went through; the answer was lost
        return statement(maidId)
    }

    override suspend fun deletionCheck() =
        DeletionCheck(blockers.isEmpty(), blockers, listOf("Your profile"), listOf("Past visits and payouts"))

    override suspend fun deleteAccount() {
        if (blockers.isNotEmpty()) throw ApiError.Invalid("account", blockers.first() + ".")
        calls += "delete"
    }

    private fun update(id: String, change: (Job) -> Job) {
        jobs = jobs.map { if (it.bookingId == id) change(it) else it }.toMutableList()
    }

    // Papers for review and the UPI ID, with the server's rules.
    var papers = ReviewPapers.NONE
    val uploads = mutableListOf<Pair<Int, String>>()
    var upi: String? = null

    override suspend fun papers(): ReviewPapers = papers

    override suspend fun uploadIdPhoto(bytes: ByteArray, contentType: String): ReviewPapers {
        if (!papers.canChange) throw ApiError.Invalid("papers", "Your profile is already reviewed.")
        uploads += bytes.size to contentType
        papers = papers.copy(idPhoto = IdPhotoInfo(contentType, bytes.size.toLong(), NOW))
        return papers
    }

    override suspend fun setReferences(references: List<PartnerReference>): ReviewPapers {
        if (!papers.canChange) throw ApiError.Invalid("papers", "Your profile is already reviewed.")
        calls += "references:" + references.joinToString { "${it.name}/${it.mobile}" }
        papers = papers.copy(references = references)
        return papers
    }

    override suspend fun upiId(maidId: String): String? = upi

    override suspend fun setUpiId(maidId: String, upiId: String): String {
        UpiIds.problem(upiId)?.let { throw ApiError.Invalid("upiId", it) }
        return UpiIds.clean(upiId).also { upi = it }
    }
}

/** Keys k1, k2, ... so a test can tell one withdrawal attempt from the next. */
private class CountingIds : IdGenerator {
    private var n = 0
    override fun idempotencyKey() = "k${++n}"
    override fun bookingId() = "bk-${++n}"
    override fun paymentId() = "pay-${++n}"
}

@OptIn(ExperimentalCoroutinesApi::class)
class PartnerViewModelsTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    @Test
    fun jobsSplitIntoNewUpcomingAndPast() {
        val lists = splitJobs(
            listOf(
                job("new"),
                job("accepted", decision = PartnerDecision.ACCEPTED),
                job("done", decision = PartnerDecision.ACCEPTED, visit = VisitStatus.COMPLETED),
                job("declined", decision = PartnerDecision.DECLINED, cancelled = true),
                job("missed", start = NOW - 3.hours),
            ),
            NOW,
        )
        assertEquals(listOf("new"), lists.new.map { it.bookingId })
        assertEquals(listOf("accepted"), lists.upcoming.map { it.bookingId })
        assertEquals(setOf("done", "declined", "missed"), lists.past.map { it.bookingId }.toSet())
    }

    @Test
    fun aVisitCanStartFrom15MinutesBeforeOrOnceArrivedUntilItEnds() {
        val accepted = job("a", start = NOW + 10.minutes, decision = PartnerDecision.ACCEPTED)
        assertTrue(accepted.canStart(NOW))
        assertTrue(!accepted.canStart(NOW - 10.minutes)) // 20 minutes before
        assertTrue(!accepted.canStart(accepted.end))
        assertTrue(!job("p").canStart(NOW)) // not accepted yet
        assertTrue(accepted.canStart(NOW - 60.minutes, arrived = true)) // at the door, an hour early
        assertTrue(!accepted.canStart(accepted.end, arrived = true))
    }

    @Test
    fun signInKeepsTheProfessionalAndAPausedNumberSaysSo() = runTest(dispatcher) {
        val store = InMemoryKeyValueStore()
        val secrets = InMemorySecretStore()
        val session = PartnerSessionRepository(FakePartnerApi(mutableListOf()), store, secrets)
        val vm = PartnerLoginViewModel(session, FixedClock())

        vm.onMobileChange("9000000666")
        vm.sendCode()
        advanceUntilIdle()
        assertTrue(vm.state.value.mobileError!!.contains("suspended"))

        vm.onMobileChange("9000000001")
        vm.sendCode()
        advanceUntilIdle()
        vm.onCodeChange("000000")
        vm.verifyCode()
        advanceUntilIdle()
        assertEquals("Wrong code: 4 tries left.", vm.state.value.codeError)

        vm.onCodeChange(DEMO_SIGN_IN_CODE)
        vm.verifyCode()
        advanceUntilIdle()
        assertTrue(vm.state.value.signedIn)
        assertEquals("tok-asha", session.token)
        assertEquals("pro-asha", PartnerSessionRepository(FakePartnerApi(mutableListOf()), store, secrets).maidId.value) // survives restart
    }

    @Test
    fun anIdSavedBeforeCodeSignInCountsAsSignedOut() {
        val store = InMemoryKeyValueStore()
        store.putString("maidId", "pro-asha")
        assertEquals(null, PartnerSessionRepository(FakePartnerApi(mutableListOf()), store, InMemorySecretStore()).maidId.value)
    }

    @Test
    fun signingOutForgetsTheTokenAndTellsTheServer() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = PartnerSessionRepository(api, InMemoryKeyValueStore(), InMemorySecretStore(), background = this)
        session.signInForTest()

        session.signOut()
        advanceUntilIdle()

        assertEquals(null, session.token)
        assertEquals(null, session.maidId.value)
        assertEquals(listOf("signOut:tok-asha"), api.calls.filter { it.startsWith("signOut") })
    }

    @Test
    fun acceptingMovesTheJobToUpcoming() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(job("bk-1")))
        val vm = JobsViewModel(api, "pro-asha", FixedClock())
        dispatcher.scheduler.runCurrent()
        assertEquals(1, (vm.state.value.jobs as Load.Ready).value.new.size)

        vm.accept((vm.state.value.jobs as Load.Ready).value.new.single())
        dispatcher.scheduler.runCurrent()

        val lists = (vm.state.value.jobs as Load.Ready).value
        assertTrue(lists.new.isEmpty())
        assertEquals("bk-1", lists.upcoming.single().bookingId)
        assertNull(vm.state.value.busyJob)
        vm.viewModelScopeCancel()
    }

    @Test
    fun aDeclinedJobGoesToSomeoneElseOrTheCustomerIsRefunded() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(job("bk-1"), job("bk-2")))
        val vm = JobsViewModel(api, "pro-asha", FixedClock())
        dispatcher.scheduler.runCurrent()

        vm.decline((vm.state.value.jobs as Load.Ready).value.new.first { it.bookingId == "bk-1" })
        dispatcher.scheduler.runCurrent()
        assertEquals("Declined. We've offered it to another professional.", vm.state.value.message)
        assertEquals(listOf("bk-2"), (vm.state.value.jobs as Load.Ready).value.new.map { it.bookingId })

        api.someoneElseFree = false
        vm.decline((vm.state.value.jobs as Load.Ready).value.new.single())
        dispatcher.scheduler.runCurrent()
        assertEquals("Declined. Nobody else was free, so the customer chooses a new time, a refund or Money.", vm.state.value.message)
        vm.viewModelScopeCancel()
    }

    @Test
    fun pullingTheInboxDownShowsTheSpinnerButItsOwnChecksStayQuiet() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(job("bk-1")))
        val changes = MutableSharedFlow<LiveChange>()
        val vm = JobsViewModel(api, "pro-asha", FixedClock(), changes = changes)
        dispatcher.scheduler.runCurrent()

        val seen = mutableListOf<Boolean>()
        val watch = launch { vm.state.collect { seen += it.refreshing } }
        changes.emit(LiveChange.Booking("bk-1")) // a reload the app does by itself
        dispatcher.scheduler.runCurrent()
        assertTrue(true !in seen)

        vm.pull()
        assertTrue(vm.state.value.refreshing)
        dispatcher.scheduler.runCurrent()
        assertTrue(!vm.state.value.refreshing)
        watch.cancel()
        vm.viewModelScopeCancel()
    }

    @Test
    fun theInboxReloadsTheMomentTheServerSaysAJobChanged() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val changes = MutableSharedFlow<LiveChange>()
        val vm = JobsViewModel(api, "pro-asha", FixedClock(), changes = changes)
        dispatcher.scheduler.runCurrent()
        assertTrue((vm.state.value.jobs as Load.Ready).value.new.isEmpty())

        api.jobs += job("bk-9") // handed to Asha by the server
        changes.emit(LiveChange.Booking("bk-9"))
        dispatcher.scheduler.runCurrent()

        assertEquals("bk-9", (vm.state.value.jobs as Load.Ready).value.new.single().bookingId)
        vm.viewModelScopeCancel()
    }

    @Test
    fun pullingTheVisitDownShowsTheSpinnerUntilItIsBack() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(job("bk-1", decision = PartnerDecision.ACCEPTED)))
        val vm = VisitViewModel(api, "pro-asha", "bk-1", FixedClock())
        advanceUntilIdle()

        vm.pull()
        assertTrue(vm.state.value.refreshing)
        advanceUntilIdle()
        assertTrue(!vm.state.value.refreshing)
        assertTrue(vm.state.value.job is Load.Ready)
    }

    @Test
    fun anAcceptedVisitCanBeGivenUpUntilItStarts() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(job("bk-1", decision = PartnerDecision.ACCEPTED)))
        val vm = VisitViewModel(api, "pro-asha", "bk-1", FixedClock())
        advanceUntilIdle()

        vm.release()
        advanceUntilIdle()

        // It's off their list now: the screen says why instead of "not found".
        assertEquals("Done. We've asked another professional to go instead.", vm.state.value.gone)
        assertTrue(vm.state.value.job is Load.Ready)
        assertEquals(listOf("release"), api.calls.filter { it == "release" })
    }

    @Test
    fun aJobMovedToSomeoneElseWhileOpenSaysSoInsteadOfNotFound() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(job("bk-1")))
        val changes = MutableSharedFlow<LiveChange>()
        val vm = VisitViewModel(api, "pro-asha", "bk-1", FixedClock(), changes)
        advanceUntilIdle()

        api.jobs.clear() // the server handed it on: no answer in time, or the team moved it
        changes.emit(LiveChange.Booking("bk-1"))
        advanceUntilIdle()

        assertEquals("This visit has gone to someone else, so it's no longer in your jobs.", vm.state.value.gone)
        vm.viewModelScopeCancel()
    }

    @Test
    fun theirOwnDeclineStaysTheReasonWhenTheServersEventArrivesToo() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(job("bk-1")))
        val changes = MutableSharedFlow<LiveChange>()
        val vm = VisitViewModel(api, "pro-asha", "bk-1", FixedClock(), changes)
        advanceUntilIdle()

        vm.decline()
        advanceUntilIdle()
        changes.emit(LiveChange.Booking("bk-1")) // the server's word on the same change, a moment later
        advanceUntilIdle()

        assertEquals("Declined. We've offered it to another professional.", vm.state.value.gone)
        vm.viewModelScopeCancel()
    }

    @Test
    fun aJobThatWasNeverHereIsNotFound() = runTest(dispatcher) {
        val vm = VisitViewModel(FakePartnerApi(mutableListOf()), "pro-asha", "bk-1", FixedClock())
        advanceUntilIdle()

        assertTrue(vm.state.value.job is Load.Failed)
        assertNull(vm.state.value.gone)
    }

    @Test
    fun aWrongCodeStaysOnTheCodeSheetAndTheRightOneStarts() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(job("bk-1", decision = PartnerDecision.ACCEPTED)))
        val vm = VisitViewModel(api, "pro-asha", "bk-1", FixedClock())
        advanceUntilIdle()

        vm.start("1111")
        advanceUntilIdle()
        assertTrue(vm.state.value.codeError!!.contains("doesn't match"))
        assertNull(vm.state.value.error)

        vm.start("4821")
        advanceUntilIdle()
        assertNull(vm.state.value.codeError)
        assertEquals(VisitStatus.IN_PROGRESS, vm.state.value.job.valueOrNull!!.visit)

        vm.complete()
        advanceUntilIdle()
        assertEquals(VisitStatus.COMPLETED, vm.state.value.job.valueOrNull!!.visit)
    }

    private suspend fun signedIn(api: FakePartnerApi) =
        PartnerSessionRepository(api, InMemoryKeyValueStore(), InMemorySecretStore()).also { it.signInForTest() }

    @Test
    fun aSetUpScheduleOpensOnTheSummary() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val vm = AvailabilityViewModel(api, signedIn(api))
        advanceUntilIdle()
        assertEquals(AvailabilityPage.Summary, vm.state.value.page)
        assertTrue(!vm.state.value.page.canGoBack)
        assertTrue(!vm.state.value.changed)
    }

    @Test
    fun aFirstScheduleIsSetUpInFourStepsAndHoursMoveOnByThemselves() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        api.professional = ASHA.copy(prices = emptyMap())
        val vm = AvailabilityViewModel(api, signedIn(api))
        advanceUntilIdle()
        assertEquals(AvailabilityPage.Setup(ScheduleStep.DAYS), vm.state.value.page) // no services yet
        assertTrue(!vm.state.value.page.canGoBack)

        vm.next()
        assertEquals(AvailabilityPage.Setup(ScheduleStep.HOURS), vm.state.value.page)
        assertTrue(vm.state.value.page.canGoBack)

        vm.setFrom(8)
        advanceTimeBy(1_000)
        assertEquals(AvailabilityPage.Setup(ScheduleStep.HOURS), vm.state.value.page) // the last end isn't picked yet
        vm.setTo(20)
        advanceTimeBy(349)
        assertEquals(AvailabilityPage.Setup(ScheduleStep.HOURS), vm.state.value.page) // the choice is seen first
        advanceTimeBy(2)
        assertEquals(AvailabilityPage.Setup(ScheduleStep.SERVICES), vm.state.value.page)

        vm.next()
        assertEquals("Offer at least one service.", vm.state.value.error)
        assertEquals(AvailabilityPage.Setup(ScheduleStep.SERVICES), vm.state.value.page)

        vm.toggleService(ServiceType.CLEANING, 399)
        vm.next()
        assertEquals(AvailabilityPage.Setup(ScheduleStep.PRICES), vm.state.value.page) // prices only for what's offered
        assertTrue(!vm.state.value.page.backLeaves) // in setup, back is the step before
        assertNull(api.schedule)

        vm.changePrice(ServiceType.CLEANING, 25)
        vm.next() // the last step saves
        advanceUntilIdle()
        assertEquals(WorkSchedule(DayOfWeek.entries.toSet() - ASHA.daysOff, 8, 20, mapOf(ServiceType.CLEANING to 424)), api.schedule)
        assertEquals(AvailabilityPage.Summary, vm.state.value.page)
        assertEquals("You're all set. Customers can book you now.", vm.state.value.message)
    }

    @Test
    fun backWalksTheStepsAndCancelsAnAutoAdvance() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        api.professional = ASHA.copy(prices = emptyMap())
        val vm = AvailabilityViewModel(api, signedIn(api))
        advanceUntilIdle()

        vm.next()
        vm.setFrom(9)
        vm.setTo(18)
        vm.back() // before the pause is over
        advanceUntilIdle()
        assertEquals(AvailabilityPage.Setup(ScheduleStep.DAYS), vm.state.value.page)
        assertEquals(9, vm.state.value.schedule!!.fromHour) // the pick is kept

        DayOfWeek.entries.forEach { if (it in vm.state.value.schedule!!.days) vm.toggleDay(it) }
        vm.next()
        assertEquals("Pick at least one working day.", vm.state.value.error)
        assertEquals(AvailabilityPage.Setup(ScheduleStep.DAYS), vm.state.value.page)

        vm.toggleDay(DayOfWeek.MONDAY)
        vm.next()
        vm.setTo(19) // a new visit to the step: one pick isn't enough
        advanceUntilIdle()
        assertEquals(AvailabilityPage.Setup(ScheduleStep.HOURS), vm.state.value.page)
        vm.next() // Next still works on the hours step
        assertEquals(AvailabilityPage.Setup(ScheduleStep.SERVICES), vm.state.value.page)
        vm.back()
        vm.back()
        vm.back() // nothing before the first step
        assertEquals(AvailabilityPage.Setup(ScheduleStep.DAYS), vm.state.value.page)
        assertNull(api.schedule)
    }

    @Test
    fun aSummaryRowOpensTheStepsAtItsOwnAndNextWalksOnToSave() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = signedIn(api)
        val vm = AvailabilityViewModel(api, session)
        advanceUntilIdle()
        val saved = vm.state.value.saved!!

        vm.open(ScheduleStep.HOURS)
        assertEquals(AvailabilityPage.Edit(ScheduleStep.HOURS), vm.state.value.page)
        assertTrue(vm.state.value.page.canGoBack)
        assertTrue(vm.state.value.page.backLeaves) // the step the row opened: back is Cancel
        vm.setFrom(9)
        vm.setTo(18)
        advanceTimeBy(1_000)
        assertEquals(AvailabilityPage.Edit(ScheduleStep.HOURS), vm.state.value.page) // no auto-advance when editing

        vm.next()
        assertEquals(AvailabilityPage.Edit(ScheduleStep.SERVICES, from = ScheduleStep.HOURS), vm.state.value.page)
        assertTrue(!vm.state.value.page.backLeaves)
        vm.back()
        assertEquals(AvailabilityPage.Edit(ScheduleStep.HOURS), vm.state.value.page) // back to the opened step, edits kept
        assertEquals(9, vm.state.value.schedule!!.fromHour)
        vm.next()
        vm.next()
        assertEquals(AvailabilityPage.Edit(ScheduleStep.PRICES, from = ScheduleStep.HOURS), vm.state.value.page)
        assertTrue(vm.state.value.page.isLastStep)
        assertNull(api.schedule)

        vm.next()
        advanceUntilIdle()
        assertEquals(saved.copy(fromHour = 9, toHour = 18), api.schedule)
        assertEquals(AvailabilityPage.Summary, vm.state.value.page)
        assertEquals("Saved. Customers see the change now.", vm.state.value.message)
        assertEquals(9, session.profile.value!!.professional.workStartHour)
        assertEquals("9 AM to 6 PM", vm.state.value.saved!!.hoursSummary())
    }

    @Test
    fun saveAtTheTopSavesFromAnyOpenedStepOnceThatStepIsRight() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val vm = AvailabilityViewModel(api, signedIn(api))
        advanceUntilIdle()
        val saved = vm.state.value.saved!!

        vm.saveNow() // only on an opened step
        assertNull(api.schedule)

        vm.open(ScheduleStep.DAYS)
        DayOfWeek.entries.forEach { if (it in vm.state.value.schedule!!.days) vm.toggleDay(it) }
        vm.saveNow()
        assertEquals("Pick at least one working day.", vm.state.value.error)
        assertEquals(AvailabilityPage.Edit(ScheduleStep.DAYS), vm.state.value.page)

        vm.toggleDay(DayOfWeek.SATURDAY)
        vm.saveNow()
        advanceUntilIdle()
        assertEquals(saved.copy(days = setOf(DayOfWeek.SATURDAY)), api.schedule)
        assertEquals(AvailabilityPage.Summary, vm.state.value.page)
        assertEquals("Saved. Customers see the change now.", vm.state.value.message)
    }

    @Test
    fun theOfferStepNeedsAServiceAndThePricesStepOnlyFairPrices() {
        val week = DayOfWeek.entries.toSet()
        val none = WorkSchedule(week, 9, 21, emptyMap())
        assertEquals("Offer at least one service.", none.problemIn(ScheduleStep.SERVICES))
        assertEquals("Offer at least one service.", none.problemIn(ScheduleStep.PRICES))
        val cheap = WorkSchedule(week, 9, 21, mapOf(ServiceType.CLEANING to 50))
        assertNull(cheap.problemIn(ScheduleStep.SERVICES)) // the price is the next step's business
        assertEquals("Prices must be between ₹100 and ₹5,000 a visit.", cheap.problemIn(ScheduleStep.PRICES))
        assertNull(cheap.copy(prices = mapOf(ServiceType.CLEANING to 399)).problemIn(ScheduleStep.PRICES))
        assertEquals(listOf("About you", "Where you work", "Working days", "Hours", "What you offer", "Your prices"), JoinStep.entries.map { it.title })
    }

    @Test
    fun backFromAStepOpenedAloneDropsItsEdits() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val vm = AvailabilityViewModel(api, signedIn(api))
        advanceUntilIdle()
        val saved = vm.state.value.saved!!

        vm.open(ScheduleStep.SERVICES)
        vm.toggleService(ServiceType.COOKING, 399)
        vm.changePrice(ServiceType.COOKING, 25)
        assertEquals(424, vm.state.value.schedule!!.prices[ServiceType.COOKING])
        assertTrue(vm.state.value.changed)

        vm.back()
        assertEquals(AvailabilityPage.Summary, vm.state.value.page)
        assertEquals(saved, vm.state.value.schedule)
        assertNull(api.schedule)
    }

    @Test
    fun theBoostSwitchSavesAtOnceWithNothingElse() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = signedIn(api)
        val vm = AvailabilityViewModel(api, session)
        advanceUntilIdle()
        val saved = vm.state.value.saved!!

        vm.setBoosts(true)
        advanceUntilIdle()
        assertEquals(saved.copy(openToBoosts = true), api.schedule)
        assertTrue(session.profile.value!!.professional.openToBoosts)
        assertEquals(AvailabilityPage.Summary, vm.state.value.page)
    }

    @Test
    fun theSummaryReadsLikeASentence() {
        val week = DayOfWeek.entries.toSet()
        fun days(vararg d: DayOfWeek) = WorkSchedule(d.toSet(), 9, 21, emptyMap()).daysSummary()
        assertEquals("Every day", WorkSchedule(week, 9, 21, emptyMap()).daysSummary())
        assertEquals("No days yet", days())
        assertEquals("Mon–Fri", days(*(week - DayOfWeek.SATURDAY - DayOfWeek.SUNDAY).toTypedArray()))
        assertEquals("Mon–Thu, Sat, Sun", days(*(week - DayOfWeek.FRIDAY).toTypedArray()))
        assertEquals("Mon, Tue, Thu", days(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY))

        assertEquals("9 AM to 9 PM", WorkSchedule(week, 9, 21, emptyMap()).hoursSummary())
        assertEquals("12 PM to 12 AM", WorkSchedule(week, 12, 24, emptyMap()).hoursSummary())

        assertEquals("No services yet", WorkSchedule(week, 9, 21, emptyMap()).servicesSummary())
        assertEquals("1 service at ₹469", WorkSchedule(week, 9, 21, mapOf(ServiceType.CLEANING to 469)).servicesSummary())
        assertEquals(
            "2 services from ₹299",
            WorkSchedule(week, 9, 21, mapOf(ServiceType.CLEANING to 449, ServiceType.COOKING to 299)).servicesSummary(),
        )

        fun offer(vararg s: ServiceType) = WorkSchedule(week, 9, 21, s.associateWith { 399 }).offerSummary()
        assertEquals("No services yet", offer())
        assertEquals("Cooking", offer(ServiceType.COOKING))
        assertEquals("Cleaning and Cooking", offer(ServiceType.COOKING, ServiceType.CLEANING)) // the catalogue's order
        assertEquals("Cleaning, Cooking and 2 more", offer(ServiceType.LAUNDRY, ServiceType.COOKING, ServiceType.CLEANING, ServiceType.ELDER_CARE))
    }

    @Test
    fun theApplicationGoesOnePageAtATimeAndChecksEachPage() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = PartnerSessionRepository(api, InMemoryKeyValueStore(), InMemorySecretStore())
        session.verify(session.requestCode("9000000123"), DEMO_SIGN_IN_CODE)
        val vm = JoinViewModel(api, session, pollEvery = 30.seconds)
        try {
            dispatcher.scheduler.runCurrent()
            assertEquals(JoinStep.ABOUT, vm.state.value.step)
            assertTrue(!vm.state.value.canGoBack) // nothing sent yet: the form is the page

            vm.setName("Meena Rao")
            vm.next()
            assertEquals("Choose how you'd like to be described.", vm.state.value.error)
            assertEquals(JoinStep.ABOUT, vm.state.value.step)

            vm.setGender(PartnerGender.FEMALE)
            vm.next()
            assertEquals(JoinStep.AREA, vm.state.value.step)
            assertNull(vm.state.value.error)
            vm.next()
            assertEquals("Pick the city you work in.", vm.state.value.error)
            vm.setCity("bengaluru")
            vm.setArea("HSR Layout")
            vm.next()
            assertEquals(JoinStep.DAYS, vm.state.value.step)
            vm.back()
            assertEquals(JoinStep.AREA, vm.state.value.step)
            vm.next()
            vm.next()
            assertEquals(JoinStep.HOURS, vm.state.value.step)

            vm.setFrom(8)
            vm.setTo(17)
            dispatcher.scheduler.advanceTimeBy(351)
            dispatcher.scheduler.runCurrent()
            assertEquals(JoinStep.SERVICES, vm.state.value.step)
            assertTrue(api.calls.none { it.startsWith("apply:") })

            if (vm.state.value.form.schedule.prices.isEmpty()) vm.toggleService(ServiceType.CLEANING, 399)
            vm.next()
            assertEquals(JoinStep.PRICES, vm.state.value.step)
            assertTrue(api.calls.none { it.startsWith("apply:") })
            vm.next() // the last page sends it
            dispatcher.scheduler.runCurrent()
            assertEquals("apply:Meena Rao", api.calls.last())
            assertEquals(PartnerStage.APPLIED, vm.state.value.stage)
            assertEquals(JoinStep.ABOUT, vm.state.value.step)

            vm.edit()
            assertTrue(vm.state.value.canGoBack) // a change to a sent application can be left
            vm.back()
            assertTrue(!vm.state.value.editing)
        } finally {
            vm.cancelPolling()
        }
    }

    @Test
    fun earningsPeriodsEndToday() {
        val today = LocalDate(2026, 12, 23) // a Wednesday
        assertEquals(LocalDate(2026, 12, 21) to today, EarningsPeriod.WEEK.range(today))
        assertEquals(LocalDate(2026, 12, 1) to today, EarningsPeriod.MONTH.range(today))
        assertEquals(LocalDate(2026, 11, 24) to today, EarningsPeriod.DAYS_30.range(today))
    }

    @Test
    fun theStatementSumsThePeriodAndLeavesPayoutsOut() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        api.payouts["old"] = 5000
        val vm = EarningsViewModel(api, "pro-asha", FixedClock())
        advanceUntilIdle()

        assertEquals(PeriodSummary(71840, 1), vm.summary()) // this week: one visit; the payout and last month's visit don't count
        vm.select(EarningsPeriod.DAYS_30)
        assertEquals(PeriodSummary(72840, 2), vm.summary())
        assertEquals(66840, vm.state.value.statement.valueOrNull!!.availablePaise)
        assertTrue(!vm.state.value.statement.valueOrNull!!.isBlank)
    }

    @Test
    fun aPeriodCountsItsTipsAndNothingAtAllIsOneEmptyState() {
        val zone = TimeZone.of("Asia/Kolkata")
        val today = LocalDate(2026, 12, 23)
        val at = Instant.parse("2026-12-22T06:00:00Z")
        val visit = StatementLine("v", StatementKind.VISIT, at, "bk", ServiceType.CLEANING, 41920, 44900, 8980, 5000, null)
        val statement = PayoutStatement(41920, 0, 41920, 10000, 20, listOf(visit))
        assertEquals(PeriodSummary(41920, 1, tipsPaise = 5000), statement.summary(EarningsPeriod.WEEK, today, zone))
        assertTrue(!statement.summary(EarningsPeriod.WEEK, today, zone).isEmpty)

        val earlier = statement.summary(EarningsPeriod.WEEK, LocalDate(2027, 1, 20), zone)
        assertTrue(earlier.isEmpty) // a quiet week says so in one line
        assertEquals("No visits this week yet. Finished visits show here.", EarningsPeriod.WEEK.nothingYet)

        assertTrue(PayoutStatement(0, 0, 0, 10000, 20, emptyList()).isBlank)
        assertTrue(!statement.isBlank)
    }

    @Test
    fun amountsAreReadAsRupees() {
        assertEquals(35920, parsePaise("359.20"))
        assertEquals(35950, parsePaise("₹359.5"))
        assertEquals(100000, parsePaise("1,000"))
        assertNull(parsePaise("12.345"))
        assertNull(parsePaise("abc"))
    }

    @Test
    fun aWithdrawalIsCheckedThenSentOnce() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val vm = EarningsViewModel(api, "pro-asha", FixedClock(), CountingIds())
        advanceUntilIdle()

        vm.openWithdraw()
        assertEquals("718.40", vm.state.value.amount) // everything, to start with
        vm.setAmount("50")
        vm.withdraw()
        assertEquals("Withdraw from ₹100 up to ₹718.40.", vm.state.value.error)
        assertTrue(api.calls.none { it.startsWith("withdraw") })

        vm.setAmount("300")
        vm.withdraw()
        advanceUntilIdle()

        assertEquals(listOf("withdraw:30000:k1"), api.calls)
        assertTrue(!vm.state.value.withdrawing)
        assertEquals("₹300 is on its way to your UPI (simulated).", vm.state.value.message)
        assertEquals(41840, vm.state.value.statement.valueOrNull!!.availablePaise)
    }

    @Test
    fun tryingAgainAfterALostAnswerUsesTheSameKey() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val vm = EarningsViewModel(api, "pro-asha", FixedClock(), CountingIds())
        advanceUntilIdle()
        vm.openWithdraw()
        vm.setAmount("200")

        api.failWithdrawals = true
        vm.withdraw()
        advanceUntilIdle()
        assertTrue(vm.state.value.withdrawing)
        assertTrue(vm.state.value.error != null)

        api.failWithdrawals = false
        vm.withdraw()
        advanceUntilIdle()

        assertEquals(listOf("withdraw:20000:k1", "withdraw:20000:k1"), api.calls)
        assertEquals(20000, vm.state.value.statement.valueOrNull!!.paidOutPaise) // paid once

        vm.openWithdraw() // a new withdrawal gets a new key
        vm.withdraw()
        advanceUntilIdle()
        assertEquals("withdraw:51840:k2", api.calls.last())
    }

    @Test
    fun aNewNumberSignsUpAndHasNoIdUntilApproved() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = PartnerSessionRepository(api, InMemoryKeyValueStore(), InMemorySecretStore())

        session.verify(session.requestCode("9000000123"), DEMO_SIGN_IN_CODE)

        assertTrue(session.signedIn.value)
        assertEquals(PartnerStage.NOT_APPLIED, session.home.value!!.stage)
        assertNull(session.maidId.value)
    }

    @Test
    fun anApplicationIsCheckedThenSentAndWaitsForReview() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = PartnerSessionRepository(api, InMemoryKeyValueStore(), InMemorySecretStore())
        session.verify(session.requestCode("9000000123"), DEMO_SIGN_IN_CODE)
        val vm = JoinViewModel(api, session, pollEvery = 30.seconds)
        try {
            dispatcher.scheduler.runCurrent()
            assertTrue(vm.state.value.editing) // the form, straight away

            vm.setName("Meena Rao")
            vm.submit()
            assertEquals("Choose how you'd like to be described.", vm.state.value.error)

            vm.setGender(PartnerGender.FEMALE)
            vm.setCity("bengaluru")
            vm.setArea("HSR Layout")
            vm.setExperience("3 years")
            vm.setLanguages("Kannada, , Tamil")
            vm.submit()
            dispatcher.scheduler.runCurrent()

            assertEquals("apply:Meena Rao", api.calls.last())
            assertEquals(PartnerStage.APPLIED, vm.state.value.stage)
            assertTrue(!vm.state.value.editing)
            assertEquals("Application sent. We'll review it within 2 working days.", vm.state.value.message)
            assertEquals(listOf("Kannada", "Tamil"), session.profile.value!!.professional.languages)
            assertEquals(3, session.profile.value!!.professional.experienceYears)
            assertNull(session.maidId.value)

            api.review("9000000123", PartnerStage.REJECTED, "Add a line about your work")
            dispatcher.scheduler.advanceTimeBy(31.seconds)
            dispatcher.scheduler.runCurrent()
            assertEquals(PartnerStage.REJECTED, vm.state.value.stage)
            assertNull(vm.state.value.message) // "Application sent" is gone
        } finally {
            vm.cancelPolling()
        }
    }

    @Test
    fun anApprovalArrivesByItselfAndGivesTheId() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = PartnerSessionRepository(api, InMemoryKeyValueStore(), InMemorySecretStore())
        session.verify(session.requestCode("9000000123"), DEMO_SIGN_IN_CODE)
        api.apply(ApplicationForm(name = "Meena Rao", gender = PartnerGender.FEMALE, cityId = "bengaluru", area = "HSR Layout").toApplication())
        val vm = JoinViewModel(api, session, pollEvery = 30.seconds)
        try {
            dispatcher.scheduler.runCurrent()
            assertEquals(PartnerStage.APPLIED, vm.state.value.stage)

            api.review("9000000123", PartnerStage.APPROVED)
            dispatcher.scheduler.advanceTimeBy(31.seconds)
            dispatcher.scheduler.runCurrent()

            assertEquals(PartnerStage.APPROVED, vm.state.value.stage)
            assertEquals("pro-new", session.maidId.value)
        } finally {
            vm.cancelPolling()
        }
    }

    @Test
    fun aRejectedApplicationShowsWhyAndIsSentAgainWithTheFix() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = PartnerSessionRepository(api, InMemoryKeyValueStore(), InMemorySecretStore())
        session.verify(session.requestCode("9000000123"), DEMO_SIGN_IN_CODE)
        api.apply(ApplicationForm(name = "Meena Rao", gender = PartnerGender.FEMALE, cityId = "bengaluru", area = "HSR Layout").toApplication())
        api.review("9000000123", PartnerStage.REJECTED, "Add the languages you speak")
        val vm = JoinViewModel(api, session, pollEvery = 30.seconds)
        try {
            dispatcher.scheduler.runCurrent()

            assertEquals("Add the languages you speak", vm.state.value.home.valueOrNull!!.note)
            assertTrue(!vm.state.value.editing)

            vm.edit()
            assertEquals("Meena Rao", vm.state.value.form.name) // what was sent before
            assertEquals(PartnerGender.FEMALE, vm.state.value.form.gender)
            vm.setLanguages("Kannada")
            vm.submit()
            dispatcher.scheduler.runCurrent()

            assertEquals(PartnerStage.APPLIED, vm.state.value.stage)
            assertEquals("Changes sent. We'll review your application again.", vm.state.value.message)
        } finally {
            vm.cancelPolling()
        }
    }

    @Test
    fun deletingIsBlockedUntilEarningsAreWithdrawnThenSignsOut() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = PartnerSessionRepository(api, InMemoryKeyValueStore(), InMemorySecretStore(), background = this)
        session.signInForTest()
        api.blockers = listOf("Withdraw your ₹718.40 of earnings first")
        val vm = AccountViewModel(api, session)

        vm.openDeletion()
        advanceUntilIdle()
        vm.setTyped("DELETE")
        vm.delete()
        advanceUntilIdle()
        assertEquals(false, vm.deletion.value.check.valueOrNull!!.allowed)
        assertTrue("delete" !in api.calls)
        assertTrue(session.signedIn.value)

        api.blockers = emptyList()
        vm.closeDeletion()
        vm.openDeletion()
        advanceUntilIdle()
        vm.setTyped("delete") // must be the word exactly
        vm.delete()
        advanceUntilIdle()
        assertTrue("delete" !in api.calls)

        vm.setTyped(" DELETE ")
        vm.delete()
        advanceUntilIdle()
        assertTrue("delete" in api.calls)
        assertTrue(!session.signedIn.value)
        assertNull(session.token)
        assertTrue(api.calls.none { it.startsWith("signOut") }) // the server already ended the session
    }
}

/** The jobs and joining screens poll forever; end the loop so runTest can finish. */
private fun androidx.lifecycle.ViewModel.viewModelScopeCancel() {
    androidx.lifecycle.ViewModelStore().apply { put("vm", this@viewModelScopeCancel) }.clear()
}

private fun JoinViewModel.cancelPolling() = viewModelScopeCancel()

private suspend fun PartnerSessionRepository.signInForTest() = verify(requestCode("9000000001"), DEMO_SIGN_IN_CODE)

/** Papers for review, the UPI ID, and an admin's schedule change arriving live. */
@OptIn(ExperimentalCoroutinesApi::class)
class PapersAndPayoutsViewModelsTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(300)

    private fun papers(api: FakePartnerApi, read: suspend (String) -> ByteArray = { png }) =
        PapersViewModel(api, ownMobile = { "9000000005" }, readSample = read)

    @Test
    fun aSamplePhotoIsSentAsItsBytesWithTheTypeTheyShow() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val read = mutableListOf<String>()
        val vm = papers(api) { read += it; png }
        vm.load()
        advanceUntilIdle()
        assertTrue(!vm.state.value.papers.valueOrNull!!.complete)

        vm.openPhoto()
        vm.uploadPicked()
        assertEquals("Choose a photo of your ID.", vm.state.value.error)

        vm.pick(vm.samples.last())
        vm.uploadPicked()
        advanceUntilIdle()

        assertEquals(listOf(DEMO_ID_PHOTOS.last().path), read)
        assertEquals(listOf(png.size to "image/png"), api.uploads)
        assertEquals(null, vm.state.value.sheet)
        assertEquals("image/png", vm.state.value.papers.valueOrNull!!.idPhoto?.contentType)
        assertTrue(vm.state.value.message!!.contains("Only our review team"))
    }

    @Test
    fun aFileThatIsNotAPhotoIsRefusedBeforeSending() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val vm = papers(api) { "%PDF-1.7".encodeToByteArray() }
        vm.openPhoto()
        vm.pick(vm.samples.first())
        vm.uploadPicked()
        advanceUntilIdle()

        assertTrue(api.uploads.isEmpty())
        assertEquals("Choose a JPEG or PNG photo.", vm.state.value.error)
        assertEquals(PapersSheet.PHOTO, vm.state.value.sheet)
    }

    @Test
    fun referencesAreCheckedThenSavedAndBlankRowsAreLeftOut() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val vm = papers(api)
        vm.load()
        advanceUntilIdle()

        vm.openReferences()
        assertEquals(1, vm.state.value.drafts.size)
        vm.setName(0, "Kavya Rao")
        vm.setMobile(0, "9000000005") // their own number
        vm.saveReferences()
        assertEquals("A reference has to be someone else, not your own number.", vm.state.value.error)

        vm.setMobile(0, "+91 90000 00071")
        vm.addReference()
        vm.addReference() // the limit is two
        assertEquals(2, vm.state.value.drafts.size)
        assertTrue(!vm.state.value.canAddReference)
        vm.saveReferences()
        advanceUntilIdle()

        assertEquals("references:Kavya Rao/9000000071", api.calls.last())
        assertEquals(null, vm.state.value.sheet)
        assertEquals(1, vm.state.value.papers.valueOrNull!!.references.size)
    }

    @Test
    fun onceReviewedTheServersRefusalShowsInTheSheet() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        api.papers = ReviewPapers.NONE.copy(canChange = false)
        val vm = papers(api)
        vm.openPhoto()
        vm.pick(vm.samples.first())
        vm.uploadPicked()
        advanceUntilIdle()

        assertEquals("Your profile is already reviewed.", vm.state.value.error)
        assertTrue(api.uploads.isEmpty())
    }

    @Test
    fun theUpiIdIsCheckedThenSavedCleanedUp() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val vm = UpiViewModel(api, "pro-asha")
        advanceUntilIdle()
        assertEquals(null, vm.state.value.upiId.valueOrNull)

        vm.open()
        vm.setDraft("asha")
        vm.save()
        assertEquals("Enter a UPI ID like name@bank.", vm.state.value.error)
        assertEquals(null, api.upi)

        vm.setDraft(" Asha.K@OKBank ")
        vm.save()
        advanceUntilIdle()
        assertEquals("asha.k@okbank", api.upi)
        assertEquals("asha.k@okbank", vm.state.value.upiId.valueOrNull)
        assertTrue(!vm.state.value.editing)
        assertEquals("Payouts now go to asha.k@okbank.", vm.state.value.message)
    }

    @Test
    fun anAdminsScheduleChangeReloadsAvailabilityAndSaysSo() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf())
        val session = PartnerSessionRepository(api, InMemoryKeyValueStore(), InMemorySecretStore())
        session.signInForTest()
        val changes = MutableSharedFlow<LiveChange>()
        val vm = AvailabilityViewModel(api, session, changes)
        advanceUntilIdle()
        assertEquals(7, vm.state.value.schedule!!.fromHour)

        api.professional = ASHA.copy(workStartHour = 10, prices = mapOf(ServiceType.CLEANING to 499))
        changes.emit(LiveChange.Profile("someone-else"))
        advanceUntilIdle()
        assertEquals(7, vm.state.value.schedule!!.fromHour)

        changes.emit(LiveChange.Profile("pro-asha"))
        advanceUntilIdle()
        assertEquals(10, vm.state.value.schedule!!.fromHour)
        assertEquals(499, vm.state.value.schedule!!.prices[ServiceType.CLEANING])
        assertTrue(vm.state.value.changedByTeam)
        assertTrue(!vm.state.value.changed)

        vm.dismissTeamChange()
        assertTrue(!vm.state.value.changedByTeam)
        vm.viewModelScopeCancel()
    }
}

/** A visit's photos: taken, sent with where the phone is, retried after a failure, removed for a retake. */
@OptIn(ExperimentalCoroutinesApi::class)
class VisitPhotosViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    /** The camera: hands back [shots] in turn (a photo when they run out); counts how often it opened. */
    private class FakeCamera(vararg shots: CameraShot) : VisitCamera {
        private val queue = shots.toMutableList()
        var opened = 0
        override suspend fun take(fromLibrary: Boolean): CameraShot {
            opened++
            return queue.removeFirstOrNull() ?: CameraShot.Taken(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1))
        }
    }

    /** A phone whose location is allowed and, here, simulated. */
    private object SimulatedPhone : PositionSource {
        override fun allowed() = true
        override suspend fun ask() = true
        override suspend fun current(): PositionFix = PositionFix.Found(Position(12.97, 77.64, 9.0, mocked = true))
    }

    private val rules = VisitPhotos(minBefore = 1, minAfter = 1, maxPerKind = 2)
    private val atTheDoor = job("bk-1", decision = PartnerDecision.ACCEPTED).copy(photos = rules)

    private fun open(api: FakePartnerApi, camera: VisitCamera, positions: PositionSource = PositionSource.Unavailable) =
        VisitPhotosViewModel(api, "bk-1", camera, positions).also { it.show("occ-bk-1", api.jobs.first().photos) }

    @Test
    fun aPhotoIsSentWithWhereThePhoneIsAndWhichPhoneThenTheStartCodeIsOpen() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(atTheDoor))
        val vm = open(api, FakeCamera(), SimulatedPhone)
        assertEquals(NextStep.BEFORE_PHOTOS, nextStep(atTheDoor, ProgressStep.ARRIVED, vm.state.value.photos))

        vm.take(PhotoKind.BEFORE)
        advanceUntilIdle()

        val sent = api.photosSent.single()
        assertEquals(PhotoKind.BEFORE, sent.first)
        assertEquals(LocationReading(12.97, 77.64, 9.0, mocked = true), sent.second)
        val state = vm.state.value
        assertEquals(listOf("ph-1"), state.photos.before.map { it.id })
        assertTrue(state.pending.isEmpty())
        assertEquals(1, state.revision) // the screen reloads the job
        assertEquals(NextStep.START, nextStep(atTheDoor, ProgressStep.ARRIVED, state.photos))
        vm.viewModelScopeCancel()
    }

    @Test
    fun aPhotoThatFailsStaysOnThePhoneUntilSentAgainOrDropped() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(atTheDoor)).apply { failUploads = 2 }
        val vm = open(api, FakeCamera())

        vm.take(PhotoKind.BEFORE)
        advanceUntilIdle()
        val failed = vm.state.value.pending.single()
        assertTrue(failed.failed != null)
        assertTrue(vm.state.value.error != null)
        assertTrue(vm.state.value.photos.before.isEmpty())

        vm.retry(failed.key)
        advanceUntilIdle()
        assertTrue(vm.state.value.pending.single().failed != null) // offline again

        vm.retry(failed.key)
        advanceUntilIdle()
        assertTrue(vm.state.value.pending.isEmpty())
        assertEquals(1, vm.state.value.photos.before.size)
        assertNull(api.photosSent.single().second) // this phone has no location to send

        api.failUploads = 1
        vm.take(PhotoKind.BEFORE)
        advanceUntilIdle()
        vm.discard(vm.state.value.pending.single().key)
        assertTrue(vm.state.value.pending.isEmpty())
        assertEquals(1, api.photosSent.size)
        vm.viewModelScopeCancel()
    }

    @Test
    fun aPhotoIsRemovedForARetake() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(atTheDoor))
        val vm = open(api, FakeCamera())
        vm.take(PhotoKind.BEFORE)
        advanceUntilIdle()

        vm.remove(vm.state.value.photos.before.single())
        advanceUntilIdle()

        assertTrue(vm.state.value.photos.before.isEmpty())
        assertEquals("unphoto:ph-1", api.calls.last())
        assertEquals(2, vm.state.value.revision)
        vm.viewModelScopeCancel()
    }

    @Test
    fun theCameraOpensOnlyWhileThereIsRoomAndSaysWhenItIsRefused() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(atTheDoor))
        val camera = FakeCamera(CameraShot.Cancelled, CameraShot.Denied)
        val vm = open(api, camera)

        vm.take(PhotoKind.BEFORE)
        advanceUntilIdle()
        assertNull(vm.state.value.error) // closed without a photo: nothing to say
        vm.take(PhotoKind.BEFORE)
        advanceUntilIdle()
        assertEquals("Allow camera access in Settings to take the visit's photos.", vm.state.value.error)

        repeat(3) {
            vm.take(PhotoKind.BEFORE)
            advanceUntilIdle()
        }
        assertEquals(2, vm.state.value.photos.before.size) // the most allowed
        assertEquals(4, camera.opened) // not opened once full
        assertEquals(false, vm.state.value.canTake(PhotoKind.BEFORE))
        vm.viewModelScopeCancel()
    }

    @Test
    fun startingAndFinishingWithoutThePhotosIsRefusedInTheServersWords() = runTest(dispatcher) {
        val api = FakePartnerApi(mutableListOf(atTheDoor))
        val vm = VisitViewModel(api, "maid-asha", "bk-1", FixedClock())
        advanceUntilIdle()

        vm.start("4821")
        advanceUntilIdle()

        assertEquals("Take at least 1 before photo, then enter the start code.", vm.state.value.error)
        assertEquals(VisitStatus.SCHEDULED, api.jobs.first().visit)
        vm.viewModelScopeCancel()
    }
}
