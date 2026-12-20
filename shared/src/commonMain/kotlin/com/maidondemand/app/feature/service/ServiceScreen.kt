package com.maidondemand.app.feature.service

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.feature.cart.CartViewModel
import com.maidondemand.app.store.Storefront
import com.maidondemand.app.ui.image
import com.maidondemand.app.ui.words
import com.maidondemand.core.model.ServiceType
import com.maidondemand.design.components.ActionRow
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.CartBar
import com.maidondemand.design.components.CheckLine
import com.maidondemand.design.components.DurationCard
import com.maidondemand.design.components.FaqItem
import com.maidondemand.design.components.PairCard
import com.maidondemand.design.components.ProcessStep
import com.maidondemand.design.components.RatingTag
import com.maidondemand.design.components.RemotePhotoHero
import com.maidondemand.design.components.SectionHeading
import com.maidondemand.design.components.Skeleton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing

/**
 * A service's page, as Pronto's: the photo, how long (each length an Add button), what goes well with it,
 * how it's done, what's included and not, and questions. It opens at once from the catalogue the app
 * already has; nothing on it waits for the network.
 */
@Composable
fun ServiceScreen(
    serviceId: String,
    cityId: String,
    storefront: Storefront,
    cart: CartViewModel,
    onBack: () -> Unit,
    onOpenService: (String) -> Unit,
    onOpenCart: () -> Unit,
    /** "See all professionals" for this service's skill (a service type's name); null leaves the link out. */
    onFindProfessionals: ((service: String) -> Unit)? = null,
) {
    val catalogues by storefront.catalogues.collectAsStateWithLifecycle()
    val cartState by cart.state.collectAsStateWithLifecycle()
    val t = words()
    val catalogue = catalogues[cityId] ?: storefront.catalogue(cityId)
    val service = catalogue?.get(serviceId)
    LaunchedEffect(cityId, service == null) {
        if (service == null) runCatching { storefront.refreshCatalogue(cityId) }
    }
    val inCart = cartState.items.associate { it.serviceId to it.minutes }

    AppScaffold(
        topBar = {},
        bottomBar = {
            if (!cartState.isEmpty) {
                val quote = cartState.quote
                CartBar(
                    title = quote?.summary?.title ?: t["cart.bar.loading"],
                    subtitle = quote?.summary?.subtitle,
                    action = t["cart.go"],
                    onAction = onOpenCart,
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.s),
                )
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            item(key = "hero") { RemotePhotoHero(image(service?.image), onBack, t["common.back"]) }
            if (service == null) {
                item(key = "loading") {
                    Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                        Skeleton(Modifier.fillMaxWidth(0.7f).height(28.dp))
                        Skeleton(Modifier.fillMaxWidth(0.4f).height(16.dp))
                        Skeleton(Modifier.fillMaxWidth().height(120.dp))
                    }
                }
                return@LazyColumn
            }
            item(key = "title") {
                Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Text(service.name, style = MaterialTheme.typography.headlineSmall)
                    service.ratingLabel?.let { RatingTag(it) }
                    service.summary?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted) }
                }
            }
            val skill = service.skill?.takeIf { name -> ServiceType.entries.any { it.name == name } }
            if (onFindProfessionals != null && skill != null) {
                item(key = "professionals") {
                    SurfaceCard(Modifier.padding(horizontal = Spacing.screen)) {
                        ActionRow(
                            title = t["service.findPros.title"],
                            subtitle = t["service.findPros.subtitle"],
                            icon = AppIcons.People,
                            onClick = { onFindProfessionals(skill) },
                        )
                    }
                }
            }
            item(key = "durations") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    Text(t["service.durations"], Modifier.padding(horizontal = Spacing.screen), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = Spacing.screen),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                    ) {
                        items(service.durations, key = { it.minutes }) { option ->
                            val selected = inCart[service.id] == option.minutes
                            DurationCard(
                                label = option.label,
                                price = option.priceLabel,
                                wasPrice = option.mrpLabel,
                                action = if (selected) t["service.added"] else t["service.add"],
                                selected = selected,
                                onClick = { if (selected) cart.remove(service.id) else cart.add(service, option.minutes) },
                                modifier = Modifier.width(112.dp),
                            )
                        }
                    }
                }
            }
            val pairs = service.pairsWith.mapNotNull { catalogue[it] }
            if (pairs.isNotEmpty()) {
                item(key = "pairs") {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                        SectionHeading(t["service.pairs"], Modifier.padding(horizontal = Spacing.screen))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = Spacing.screen),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                        ) {
                            items(pairs, key = { it.id }) { pair ->
                                val added = pair.id in inCart
                                PairCard(
                                    title = pair.name,
                                    image = image(pair.image),
                                    price = pair.fromPriceLabel,
                                    wasPrice = pair.fromMrpLabel,
                                    added = added,
                                    onAdd = { if (added) cart.remove(pair.id) else cart.add(pair) },
                                    onOpen = { onOpenService(pair.id) },
                                    addLabel = t(if (added) "service.remove.named" else "service.add.named", "name" to pair.name),
                                )
                            }
                        }
                    }
                }
            }
            if (service.steps.isNotEmpty()) {
                item(key = "steps") {
                    Column(Modifier.padding(horizontal = Spacing.screen)) {
                        SectionHeading(t["service.steps"])
                        service.steps.forEach { ProcessStep(it.title, it.body, icon = AppIcons.Check) }
                    }
                }
            }
            if (service.included.isNotEmpty() || service.excluded.isNotEmpty()) {
                item(key = "scope") {
                    Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        if (service.included.isNotEmpty()) {
                            SectionHeading(t["service.included"])
                            service.included.forEach { CheckLine(it, included = true) }
                        }
                        if (service.excluded.isNotEmpty()) {
                            Row(Modifier.padding(top = Spacing.m)) { SectionHeading(t["service.excluded"]) }
                            service.excluded.forEach { CheckLine(it, included = false) }
                        }
                    }
                }
            }
            if (service.faqs.isNotEmpty()) {
                item(key = "faqs") {
                    Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        SectionHeading(t["service.faqs"])
                        service.faqs.forEach { FaqItem(it.question, it.answer) }
                    }
                }
            }
        }
    }
}
