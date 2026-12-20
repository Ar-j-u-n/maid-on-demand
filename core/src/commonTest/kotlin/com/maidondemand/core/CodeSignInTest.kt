package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.data.BookingRepository
import com.maidondemand.core.data.RetryPolicy
import com.maidondemand.core.data.SessionRepository
import com.maidondemand.core.storage.InMemorySecretStore
import com.maidondemand.core.ui.CodeSignIn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Sign-in by code: the built-in backend's rules, and the number-then-code flow both apps share. */
class CodeSignInTest {

    // ---------- Built-in backend ----------

    @Test
    fun theDemoCodeSignsInAndOnlyOnce() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val challenge = backend.api.requestCode("98765 43210")

        val session = backend.session.verify(challenge, DEMO_SIGN_IN_CODE)

        assertEquals(CUSTOMER, session.customerId)
        assertNull(session.token) // the built-in backend has no tokens
        assertEquals(session, backend.session.session.value)
        assertEquals("code", assertFailsWith<ApiError.Invalid> { backend.api.verifyCode(challenge, DEMO_SIGN_IN_CODE) }.field)
    }

    @Test
    fun wrongCodesCountDownThenTheCodeIsSpent() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val challenge = backend.api.requestCode("9876543210")

        val first = assertFailsWith<ApiError.Invalid> { backend.api.verifyCode(challenge, "000000") }
        assertEquals("Wrong code: 4 tries left.", first.message)
        repeat(4) { assertFailsWith<ApiError.Invalid> { backend.api.verifyCode(challenge, "000000") } }

        val spent = assertFailsWith<ApiError.Invalid> { backend.api.verifyCode(challenge, DEMO_SIGN_IN_CODE) }
        assertTrue("Ask for a new one" in spent.message.orEmpty())
    }

    @Test
    fun aCodeExpiresAfterFiveMinutes() = runTest {
        val clock = TestClock()
        val backend = TestBackend(clock)
        val challenge = backend.api.requestCode("9876543210")

        clock.advance(5.minutes + 1.seconds)

        assertTrue("expired" in assertFailsWith<ApiError.Invalid> { backend.api.verifyCode(challenge, DEMO_SIGN_IN_CODE) }.message.orEmpty())
    }

    @Test
    fun anotherCodeWaitsThirtySeconds() = runTest {
        val clock = TestClock()
        val backend = TestBackend(clock)
        val first = backend.api.requestCode("9876543210")
        assertEquals(clock.now() + 30.seconds, first.resendAt)

        clock.advance(10.seconds)
        assertEquals(21, assertFailsWith<ApiError.RateLimited> { backend.api.requestCode("9876543210") }.retryAfterSeconds)

        clock.advance(21.seconds)
        backend.api.requestCode("9876543210")
    }

    @Test
    fun aSessionTheServerEndedIsForgotten() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val ended = object : MaidApi by backend.api {
            override suspend fun bookings(customerId: String) = throw ApiError.Unauthorized()
        }
        val session = SessionRepository(ended, InMemorySecretStore())
        session.login("9876543210")
        val bookings = BookingRepository(ended, session, backend.ids, RetryPolicy.None)

        assertFailsWith<ApiError.Unauthorized> { bookings.bookings() }

        assertNull(session.session.value)
    }

    // ---------- The shared flow ----------

    private fun TestScope.flow(backend: TestBackend) = CodeSignIn(
        scope = backgroundScope,
        clock = backend.clock,
        request = backend.session::requestCode,
        verify = { challenge, code -> backend.session.verify(challenge, code) },
        message = { it.message.orEmpty() },
    )

    @Test
    fun numberThenCodeSignsIn() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val flow = flow(backend)

        flow.sendCode()
        assertEquals("Enter your mobile number.", flow.state.value.mobileError)

        flow.onMobileChange("98765 4321")
        assertEquals("987654321", flow.state.value.mobile) // digits only
        flow.sendCode()
        assertEquals("Enter a valid 10-digit Indian mobile number.", flow.state.value.mobileError)
        flow.onMobileChange("9876543210")
        runCurrent()
        assertTrue(flow.state.value.onCodeStep)
        assertEquals(30, flow.state.value.resendIn)

        flow.onCodeChange("12 34")
        flow.verifyCode()
        assertEquals("Enter the 6-digit code.", flow.state.value.codeError)

        flow.onCodeChange(DEMO_SIGN_IN_CODE)
        flow.verifyCode()
        runCurrent()
        assertTrue(flow.state.value.signedIn)
        assertEquals(CUSTOMER, backend.session.session.value?.customerId)
    }

    @Test
    fun aWrongCodeClearsTheBoxesAndResendWaitsForTheCountdown() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val flow = flow(backend)
        flow.onMobileChange("9876543210")
        flow.sendCode()
        runCurrent()

        flow.onCodeChange("000000")
        flow.verifyCode()
        runCurrent()
        assertEquals("", flow.state.value.code)
        assertEquals("Wrong code: 4 tries left.", flow.state.value.codeError)

        flow.resend()
        runCurrent()
        val firstChallenge = flow.state.value.challenge
        assertEquals("otp-1", firstChallenge?.id) // too early: nothing sent

        advanceTimeBy(30.seconds)
        runCurrent()
        assertEquals(0, flow.state.value.resendIn)
        flow.resend()
        runCurrent()
        assertEquals("otp-2", flow.state.value.challenge?.id)

        flow.changeNumber()
        assertFalse(flow.state.value.onCodeStep)
        assertEquals("9876543210", flow.state.value.mobile)
        advanceUntilIdle()
    }

    @Test
    fun typingTheTenthDigitSendsTheCodeOnce() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val flow = flow(backend)

        "9876543210".forEachIndexed { i, _ -> flow.onMobileChange("9876543210".take(i + 1)) }
        runCurrent()

        assertTrue(flow.state.value.onCodeStep)
        assertEquals("otp-1", flow.state.value.challenge?.id)
        flow.sendCode() // the button too, while the code step shows: nothing more is sent
        runCurrent()
        assertEquals("otp-1", flow.state.value.challenge?.id)
    }

    @Test
    fun aNumberPickedFromThePhoneOrPastedLosesItsCountryCodeAndIsSent() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val flow = flow(backend)

        flow.onMobileChange("+91 98765-43210") // as the phone's number picker gives it
        assertEquals("9876543210", flow.state.value.mobile)
        val pasted = flow(backend)
        pasted.onMobileChange("+91 98765 43213.") // a stray character doesn't make it a different number
        assertEquals("9876543213", pasted.state.value.mobile)
        runCurrent()
        assertTrue(flow.state.value.onCodeStep)

        val other = flow(backend)
        other.onMobileChange("09876543211")
        assertEquals("9876543211", other.state.value.mobile)
        // Without a plus, typed digits are taken as they are: 9198765432 is a mobile number too.
        val typed = flow(backend)
        typed.onMobileChange("919876543212")
        assertEquals("9198765432", typed.state.value.mobile)
        advanceUntilIdle()
    }

    @Test
    fun aTenDigitNumberThatCantBeAMobileSaysWhyInsteadOfSending() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val flow = flow(backend)

        flow.onMobileChange("5876543210")
        runCurrent()

        assertFalse(flow.state.value.onCodeStep)
        assertEquals("Enter a valid 10-digit Indian mobile number.", flow.state.value.mobileError)
    }
}
