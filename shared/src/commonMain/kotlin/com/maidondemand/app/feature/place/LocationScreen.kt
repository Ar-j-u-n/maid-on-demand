package com.maidondemand.app.feature.place

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.store.MapConfig
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.MapPicker
import com.maidondemand.design.components.MapPoint
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.Skeleton
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.pressable
import com.maidondemand.design.theme.Elevation
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

/**
 * "Confirm the location": a map under a fixed pin. The customer drags the map until the pin is on their
 * door; the server says what's there. Confirming opens the details form; saving closes the page.
 */
@Composable
fun LocationScreen(viewModel: PlaceViewModel, map: MapConfig, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val t = words()
    val mapState = state.map

    LaunchedEffect(state.savedFromMap) {
        if (state.savedFromMap) {
            viewModel.mapClosed()
            onBack()
        }
    }
    LaunchedEffect(Unit) { if (viewModel.state.value.map == null) viewModel.openMap() }
    if (mapState == null) return

    Box(Modifier.fillMaxSize().background(Palette.Canvas)) {
        MapPicker(
            target = MapPoint(mapState.target.lat, mapState.target.lng),
            move = mapState.move,
            tileUrl = map.tileUrl,
            attribution = map.attribution,
            onSettle = { viewModel.pinMoved(it.lat, it.lng) },
            zoom = map.defaultZoom,
            minZoom = map.minZoom,
            maxZoom = map.maxZoom,
            pinNote = t["place.map.pinNote"],
            description = t["place.map.description"],
            modifier = Modifier.fillMaxSize(),
        )

        Row(
            Modifier.statusBarsPadding().padding(Spacing.screen).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(t["common.back"], onClick = { viewModel.closeMap(); onBack() })
            Spacer(Modifier.width(Spacing.m))
            Text(
                t["place.map.title"],
                Modifier
                    .shadow(Elevation.raised, RoundedCornerShape(percent = 50))
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Color.White)
                    .padding(horizontal = Spacing.l, vertical = Spacing.s),
                style = MaterialTheme.typography.titleSmall,
            )
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .shadow(Elevation.floating, RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl))
                .clip(RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl))
                .background(Color.White)
                .navigationBarsPadding()
                .padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caption(t["place.map.selected"], Modifier.weight(1f))
                SmallButton(if (state.locating) t["place.locating"] else t["place.map.locate"], onClick = { viewModel.locate(onFound = {}) })
            }
            val place = mapState.place
            if (place == null || mapState.resolving) {
                Skeleton(Modifier.fillMaxWidth(0.5f).height(20.dp))
                Skeleton(Modifier.fillMaxWidth().height(16.dp))
            } else {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(AppIcons.Place, null, tint = Palette.Leaf, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(Spacing.s))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(place.title, style = MaterialTheme.typography.titleMedium)
                        Text(place.subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                    }
                }
                if (place.notice != null) {
                    NotServedNotice(
                        title = place.notice!!,
                        body = null,
                        action = t["place.notify"],
                        waitlisted = viewModel.onWaitlist(place.cityId, place.pincode),
                        error = state.waitlistError,
                        onNotify = { viewModel.notifyMe(place.cityId, place.pincode) },
                    )
                }
            }
            mapState.failed?.let { Notice(t["place.map.failed"], it, Tone.Warning) }
            state.locateProblem?.let { Notice(t["place.problem.title"], t["place.problem.${it}"], Tone.Warning) }
            AppButton(
                t["place.map.confirm"],
                onClick = viewModel::confirmPin,
                enabled = place != null && !mapState.resolving && place.cityId != null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    AddressFormSheet(viewModel, state)
}

/** A round white back button that floats over the map. */
@Composable
private fun RoundButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .shadow(Elevation.raised, CircleShape)
            .clip(CircleShape)
            .background(Color.White)
            .pressable(onClick = onClick, role = Role.Button, onClickLabel = label),
        contentAlignment = Alignment.Center,
    ) { Icon(AppIcons.Back, label, tint = Palette.Ink) }
}
