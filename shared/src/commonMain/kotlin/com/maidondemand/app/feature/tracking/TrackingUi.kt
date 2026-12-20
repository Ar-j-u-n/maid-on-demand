package com.maidondemand.app.feature.tracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.maidondemand.app.ui.words
import com.maidondemand.core.changes.LiveVisit
import com.maidondemand.core.changes.TrackingStep
import com.maidondemand.core.changes.VisitTracking
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.store.MapConfig
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.JourneyStep
import com.maidondemand.design.components.JourneyTracker
import com.maidondemand.design.components.JourneyWords
import com.maidondemand.design.components.LiveVisitBar
import com.maidondemand.design.components.MapPoint
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TrackingMap
import com.maidondemand.design.theme.Spacing
import kotlinx.datetime.TimeZone
import kotlin.math.roundToInt

/**
 * Following the visit at the top of the booking's page: the server's title and subtitle, where the professional
 * is while they're on the way (or a line saying their point isn't live), and the journey's steps with their times.
 */
@Composable
fun VisitTrackerSection(tracking: VisitTracking, map: MapConfig, zone: TimeZone, modifier: Modifier = Modifier) {
    val t = words()
    SurfaceCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            // Read out when the step changes (on the way, at the door), as it does without a touch.
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                SectionTitle(tracking.title)
                if (tracking.subtitle.isNotBlank()) BodyText(tracking.subtitle, small = true)
            }
            val home = tracking.home
            val at = tracking.location?.position
            if (tracking.showsMap && home != null && at != null) {
                val name = tracking.professionalName ?: t["tracking.yourProfessional"]
                TrackingMap(
                    home = home.point(),
                    professional = at.point(),
                    professionalName = name,
                    tileUrl = map.tileUrl,
                    attribution = map.attribution,
                    description = t("tracking.map.description", "name" to name),
                    minZoom = map.minZoom,
                    modifier = Modifier.fillMaxWidth().height(MAP_HEIGHT),
                )
                tracking.distanceKm?.let { Caption(t("tracking.distance", "km" to oneDecimal(it))) }
            } else if (tracking.step == TrackingStep.ON_THE_WAY) {
                BodyText(t["tracking.notLive"], small = true)
            }
            JourneyTracker(
                steps = tracking.steps.map { JourneyStep(it.label, it.at?.let { at -> IstFormat.time(at, zone).lowercase() }) },
                current = tracking.currentIndex,
                words = JourneyWords(t["tracking.state.done"], t["tracking.state.now"], t["tracking.state.toCome"]),
            )
        }
    }
}

/** Home's floating bar for the visit in motion; tapping it opens that booking. */
@Composable
fun LiveVisitStrip(visit: LiveVisit, onOpen: (bookingId: String) -> Unit, modifier: Modifier = Modifier) {
    val t = words()
    LiveVisitBar(
        title = visit.title,
        subtitle = visit.subtitle.takeIf { it.isNotBlank() },
        name = visit.professionalName,
        more = if (visit.more > 0) t("tracking.more", "count" to visit.more) else null,
        onClick = { onOpen(visit.bookingId) },
        onClickLabel = t["tracking.open"],
        modifier = modifier,
    )
}

private fun LatLng.point() = MapPoint(lat, lng)

/** 2.46 → "2.5": a distance as people say it, the same on every platform. */
internal fun oneDecimal(km: Double): String {
    val tenths = (km * 10).roundToInt().coerceAtLeast(0)
    return "${tenths / 10}.${tenths % 10}"
}

private val MAP_HEIGHT = 200.dp
