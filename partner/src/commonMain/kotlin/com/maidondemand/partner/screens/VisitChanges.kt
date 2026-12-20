package com.maidondemand.partner.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.maidondemand.core.format.money
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.partner.Job
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonPair
import com.maidondemand.design.components.LiveStatusLine
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.theme.Spacing
import com.maidondemand.partner.LocationShare
import com.maidondemand.partner.VisitChangesState
import kotlin.time.Duration.Companion.minutes

/** A customer's request for more time while the visit is under way, with the professional's yes or no. */
@Composable
internal fun ExtensionRequestCard(
    job: Job,
    state: VisitChangesState,
    clock: AppClock,
    onAccept: (String) -> Unit,
    onDecline: (String) -> Unit,
) {
    val pending = state.changes.valueOrNull?.extension?.takeIf { job.visit == VisitStatus.IN_PROGRESS }?.pending ?: return
    val until = IstFormat.time(job.end + pending.minutes.minutes, clock.zone)
    SurfaceCard {
        SectionTitle("${job.customer.name.substringBefore(" ")} asks for ${pending.minutes} min more")
        BodyText(
            "They've paid ${money(pending.amountPaise)} for it (simulated), and your payout includes it. " +
                "Say yes only if you can stay until $until IST.",
            small = true,
        )
        ButtonPair(
            primaryLabel = "Stay longer",
            onPrimary = { onAccept(pending.id) },
            secondaryLabel = "Can't stay",
            onSecondary = { onDecline(pending.id) },
            busy = state.busy,
        )
    }
}

/** The line under the journey while the professional is on their way: whether the customer can see them on a map. */
@Composable
internal fun LocationLine(share: LocationShare) {
    when (share) {
        LocationShare.SHARING -> LiveStatusLine("Sharing your location with the customer", live = true)
        LocationShare.NOT_SHARED -> LiveStatusLine(
            "Location is off, so the customer can't see you on the map. They still see that you're on your way.",
            live = false,
        )
        LocationShare.NONE -> Unit
    }
}

/**
 * Why "I'm on my way" asks for location, before the phone's own prompt does. [onShare] goes on to that prompt,
 * [onNotNow] sets off without sharing; swiping the sheet away ([onCancel]) doesn't set off at all. The sheet closes
 * ([onCancel] runs) before either choice does, so the choices mustn't depend on the sheet still being asked for.
 */
@Composable
internal fun LocationQuestionSheet(customerName: String, onShare: () -> Unit, onNotNow: () -> Unit, onCancel: () -> Unit) {
    AppBottomSheet(
        onDismiss = onCancel,
        title = "Share your location on the way?",
        message = "${customerName.substringBefore(" ")} can follow you on a map until you tap \"I've arrived\". " +
            "We share it only while you're on your way and the app is open, never at any other time.",
    ) { dismiss ->
        BodyText("Without it, they still see that you're on your way, just not where you are.", small = true)
        Spacer(Modifier.size(Spacing.xs))
        ButtonPair(
            primaryLabel = "Share location",
            onPrimary = { dismiss(onShare) },
            secondaryLabel = "Not now",
            onSecondary = { dismiss(onNotNow) },
        )
    }
}
