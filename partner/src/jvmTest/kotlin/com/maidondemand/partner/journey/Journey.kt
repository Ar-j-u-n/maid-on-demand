package com.maidondemand.partner.journey

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

// The journey tests' frame: the app's real screens, composed off screen on the desktop JVM (no device). The customer
// app's tests have the same few lines (shared/src/jvmTest/.../journey/Journey.kt); the two modules share no test code.

/** How long a step may take to show before the test fails: generous, because a cold JVM loads fonts and photos. */
const val STEP_TIMEOUT_MS = 10_000L

/**
 * Runs [block] against the screens with one clock for everything: Compose's test clock, which moves a frame at a time
 * while the test waits ([awaitNode], [awaitThat]). Compositions run on it, and so do the ViewModels (Dispatchers.Main)
 * and the app's own [com.maidondemand.core.time.AppClock], built from [scheduler]: a 30-second countdown takes 30
 * seconds of frames, not of the test's time. Nothing sleeps. When [block] ends the ViewModels are cleared, as when a
 * screen's activity finishes, so their loops (polling, countdowns) stop with the test.
 *
 * Main is unconfined: Compose's desktop test taps on the test's thread but composes on the UI thread, and the
 * navigation library insists on "the main thread" for both. An unconfined Main is whichever thread is running, as
 * Dispatchers.Main.immediate is on a phone, where both happen on the one main thread.
 */
@OptIn(ExperimentalTestApi::class)
fun runJourney(block: suspend ComposeUiTest.(scheduler: TestCoroutineScheduler) -> Unit) {
    val frames = StandardTestDispatcher()
    Dispatchers.setMain(UnconfinedTestDispatcher(frames.scheduler))
    // The test body runs on its own scheduler: Compose's clock must not share one with it.
    val config = ComposeUiTestConfig(effectContext = frames, runTestContext = StandardTestDispatcher(TestCoroutineScheduler()), testTimeout = 60.seconds)
    // A step that fails can leave a page half-opened, and closing the screens then fails too: report the step.
    var failedStep: Throwable? = null
    try {
        runComposeUiTest(config) {
            var owner: ViewModelStoreOwner? = null
            ownerSink = { owner = it }
            try {
                block(frames.scheduler)
            } catch (e: Throwable) {
                failedStep = e
                throw e
            } finally {
                ownerSink = null
                runOnUiThread { owner?.viewModelStore?.clear() }
            }
        }
    } catch (e: Throwable) {
        val first = failedStep
        if (first == null || first === e) throw e
        first.addSuppressed(e)
        throw first
    } finally {
        Dispatchers.resetMain()
    }
}

/** Shows [content], keeping hold of the screen's ViewModel store so [runJourney] can clear it at the end. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.show(content: @Composable () -> Unit) {
    val sink = ownerSink
    setContent {
        LocalViewModelStoreOwner.current?.let { sink?.invoke(it) }
        content()
    }
}

/** Set by [runJourney] while a test runs; tests run one at a time in a module's JVM. */
private var ownerSink: ((ViewModelStoreOwner) -> Unit)? = null

/** Waits, frame by frame on the test clock, until a node matching [matcher] is in the tree, then returns it. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.awaitNode(matcher: SemanticsMatcher, timeoutMillis: Long = STEP_TIMEOUT_MS): SemanticsNodeInteraction {
    waitUntil("${matcher.description} is shown", timeoutMillis) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }
    return onNode(matcher)
}

/** Waits, frame by frame on the test clock, until [condition] holds (state in the backend, for example). */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.awaitThat(what: String, timeoutMillis: Long = STEP_TIMEOUT_MS, condition: () -> Boolean) =
    waitUntil(what, timeoutMillis, condition)
