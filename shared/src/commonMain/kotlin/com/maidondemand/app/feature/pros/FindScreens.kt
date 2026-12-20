package com.maidondemand.app.feature.pros

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.format.ratingText
import com.maidondemand.core.format.rupees
import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.Slot
import com.maidondemand.core.model.TimeOfDay
import com.maidondemand.core.store.Copy
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.time.today
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.CheckoutBar
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.DetailSkeleton
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.MessageState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PriceLine
import com.maidondemand.design.components.ProfessionalCard
import com.maidondemand.design.components.ProfessionalListSkeleton
import com.maidondemand.design.components.ProfileHeader
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.PullableFill
import com.maidondemand.design.components.ScrollingRow
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.Skeleton
import com.maidondemand.design.components.SlotChip
import com.maidondemand.design.components.SlotGrid
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/**
 * Step 1 of choosing a professional yourself: what, where, which day, and optional filters, then "Show
 * professionals". The area ranks those who live there first; the city is the customer's.
 */
@Composable
fun SearchScreen(viewModel: SearchViewModel, onBack: () -> Unit, onSearch: (SearchQuery) -> Unit) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val form = state.form
    val city = Cities.byId(state.cityId)?.name ?: state.cityId

    AppScaffold(
        topBar = { AppTopBar(t["pros.search.title"], onBack = onBack) },
        bottomBar = {
            CheckoutBar {
                AppButton(t["pros.search.go"], onClick = { onSearch(viewModel.query()) }, modifier = Modifier.fillMaxWidth(), icon = AppIcons.Search)
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(vertical = Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            SurfaceCard(Modifier.padding(horizontal = Spacing.screen)) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    SectionTitle(t["pros.search.service"])
                    ChipGroup {
                        ServiceType.entries.forEach { service ->
                            ChoiceChip(t["booking.service.${service.name}"], form.service == service, { viewModel.setService(service) })
                        }
                    }
                    AppTextField(
                        value = form.area,
                        onValueChange = viewModel::setArea,
                        label = t["pros.search.area"],
                        kind = FieldKind.Name,
                        help = t("pros.search.area.help", "city" to city),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SectionTitle(t["pros.search.day"], Modifier.padding(horizontal = Spacing.screen))
                ScrollingRow(Modifier.padding(horizontal = Spacing.screen), selectedIndex = form.day) {
                    state.days.forEachIndexed { i, day -> ChoiceChip(dayLabel(t, day, state.days.first()), form.day == i, { viewModel.setDay(i) }) }
                }
            }
            SurfaceCard(Modifier.padding(horizontal = Spacing.screen)) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    SectionTitle(t["pros.search.time"])
                    // Chips like the filters below: four choices don't fit one segmented row on a narrow phone.
                    ChipGroup {
                        (listOf(null) + TimeOfDay.entries).forEach { part ->
                            ChoiceChip(t["pros.time.${part?.name ?: "ANY"}"], form.timeOfDay == part, { viewModel.setTimeOfDay(part) })
                        }
                    }
                    SectionTitle(t["pros.search.rating"])
                    ChipGroup {
                        ChoiceChip(t["pros.rating.any"], form.minRating == null, { viewModel.setMinRating(null) })
                        SearchViewModel.RATINGS.forEach { rating ->
                            ChoiceChip(t("pros.rating.atLeast", "rating" to ratingText(rating)), form.minRating == rating, { viewModel.setMinRating(rating) }, numeric = true)
                        }
                    }
                    SectionTitle(t["pros.search.price"])
                    ChipGroup {
                        ChoiceChip(t["pros.price.any"], form.maxPrice == null, { viewModel.setMaxPrice(null) })
                        SearchViewModel.PRICES.forEach { price ->
                            ChoiceChip(t("pros.price.upTo", "amount" to rupees(price)), form.maxPrice == price, { viewModel.setMaxPrice(price) }, numeric = true)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Step 2: who matches, earliest first. Each card says the price, the rating and the first time that suits;
 * tapping one opens their profile on the searched day. Pull down to look again.
 */
@Composable
fun ResultsScreen(viewModel: ResultsViewModel, clock: AppClock, onBack: () -> Unit, onOpen: (professionalId: String) -> Unit) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val query = viewModel.query
    // Quietly again on every return: a time taken meanwhile mustn't be offered as the earliest.
    LifecycleResumeEffect(viewModel) {
        viewModel.load()
        onPauseOrDispose { }
    }

    AppScaffold(
        topBar = {
            AppTopBar(
                title = t("pros.results.title", "service" to t["booking.service.${query.service.name}"]),
                subtitle = t("pros.results.subtitle", "day" to dayLabel(t, query.date, clock.today()), "city" to (Cities.byId(query.cityId)?.name ?: query.cityId)),
                onBack = onBack,
                actions = { SmallButton(t["pros.results.change"], onClick = onBack) },
            )
        },
    ) { padding ->
        PullToRefresh(refreshing, onRefresh = viewModel::pull, modifier = Modifier.fillMaxSize(), topInset = padding.calculateTopPadding()) {
            val inner = Modifier.padding(top = padding.calculateTopPadding() + Spacing.m)
            when (val s = state) {
                Load.Loading -> PullableFill { ProfessionalListSkeleton(inner) }
                is Load.Failed -> PullableFill { FailedState(s.isOffline, s.message, onRetry = viewModel::load, modifier = inner) }
                is Load.Ready -> if (s.value.isEmpty()) {
                    PullableFill {
                        MessageState(
                            t["pros.results.none.title"],
                            t["pros.results.none.body"],
                            inner,
                            actionLabel = t["pros.results.change"],
                            onAction = onBack,
                        )
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = Spacing.screen, end = Spacing.screen,
                            top = padding.calculateTopPadding() + Spacing.m, bottom = padding.calculateBottomPadding() + Spacing.xl,
                        ),
                        verticalArrangement = Arrangement.spacedBy(Spacing.m),
                    ) {
                        item(key = "count") { Caption(t("pros.results.count", "count" to s.value.size)) }
                        items(s.value, key = { it.professional.id }) { result ->
                            val pro = result.professional
                            ProfessionalCard(
                                name = pro.name,
                                ratingText = ratingText(pro.rating),
                                reviewCount = pro.reviewCount,
                                price = rupees(result.price),
                                priceCaption = t["pros.perVisit"],
                                place = pro.place,
                                earliest = t("pros.earliest", "when" to slotWhen(t, result.earliestSlot.start, clock)),
                                more = moreTimes(t, result.matchingSlots - 1),
                                onClick = { onOpen(pro.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Step 3: one professional: who they are, what they charge for each service, and their open 60-minute visits on the
 * chosen day, by part of the day. Tapping a time goes on to review and pay.
 */
@Composable
fun ProfessionalScreen(viewModel: ProfessionalViewModel, clock: AppClock, onBack: () -> Unit, onPickTime: (Instant) -> Unit) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    // On return from review and pay (a time was just taken, or they changed their mind): the day as it is now.
    LifecycleResumeEffect(viewModel) {
        viewModel.load()
        onPauseOrDispose { }
    }
    val detail = state.detail.valueOrNull

    AppScaffold(topBar = { AppTopBar(detail?.professional?.name ?: t["pros.profile.title"], onBack = onBack) }) { padding ->
        PullToRefresh(state.refreshing, onRefresh = viewModel::pull, modifier = Modifier.fillMaxSize(), topInset = padding.calculateTopPadding()) {
            val inner = Modifier.padding(top = padding.calculateTopPadding() + Spacing.m)
            val failed = state.detail as? Load.Failed
            when {
                failed != null -> PullableFill { FailedState(failed.isOffline, failed.message, onRetry = viewModel::load, modifier = inner) }
                detail == null -> PullableFill { DetailSkeleton(inner) }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = Spacing.screen, end = Spacing.screen,
                        top = padding.calculateTopPadding() + Spacing.m, bottom = padding.calculateBottomPadding() + Spacing.xl,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.l),
                ) {
                    val pro = detail.professional
                    item(key = "header") {
                        SurfaceCard {
                            ProfileHeader(
                                name = pro.name,
                                ratingText = ratingText(pro.rating),
                                reviewCount = pro.reviewCount,
                                place = pro.place,
                                facts = listOf(
                                    t("pros.profile.years", "years" to pro.experienceYears) to t["pros.profile.experience"],
                                    rupees(detail.price) to t("pros.profile.visitPrice", "service" to t["booking.service.${detail.service.name}"]),
                                ),
                            )
                        }
                    }
                    item(key = "about") {
                        SurfaceCard {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                                SectionTitle(t["pros.profile.about"])
                                BodyText(pro.bio)
                                InfoRow(t["pros.profile.languages"], pro.languages.joinToString(", "))
                            }
                        }
                    }
                    item(key = "prices") {
                        SurfaceCard {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                SectionTitle(t["pros.profile.prices"])
                                ServiceType.entries.forEach { service ->
                                    pro.priceFor(service)?.let { PriceLine(t["booking.service.${service.name}"], rupees(it), strong = service == detail.service) }
                                }
                                Caption(t["pros.profile.prices.note"])
                            }
                        }
                    }
                    item(key = "days") {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            SectionTitle(t["pros.profile.times"])
                            ScrollingRow(selectedIndex = state.days.indexOf(state.date)) {
                                state.days.forEach { day -> ChoiceChip(dayLabel(t, day, state.days.first()), day == state.date, { viewModel.selectDate(day) }) }
                            }
                        }
                    }
                    item(key = "slots") {
                        if (state.switching) {
                            Skeleton(Modifier.fillMaxWidth().height(160.dp))
                        } else {
                            DaySlots(t, detail.openSlots, clock.zone, onPickTime)
                        }
                    }
                }
            }
        }
    }
}

/** The open times of one day, under Morning, Afternoon and Evening; a busy-time surcharge shows on its chip. */
@Composable
private fun DaySlots(t: Copy, slots: List<Slot>, zone: TimeZone, onPick: (Instant) -> Unit) {
    if (slots.isEmpty()) {
        Notice(t["pros.profile.noTimes.title"], t["pros.profile.noTimes.body"], Tone.Info)
        return
    }
    SurfaceCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            TimeOfDay.entries.forEach { part ->
                val inPart = slots.filter { part.contains(it.start.toLocalDateTime(zone).hour) }
                if (inPart.isNotEmpty()) {
                    Caption(t["pros.time.${part.name}"])
                    SlotGrid(inPart) { slot, cell ->
                        SlotChip(
                            IstFormat.time(slot.start, zone),
                            selected = false,
                            onClick = { onPick(slot.start) },
                            modifier = cell,
                            extra = slot.surcharge.takeIf { it > 0 }?.let { t("pros.surcharge", "amount" to rupees(it)) },
                        )
                    }
                }
            }
            Caption(t["pros.profile.length"])
        }
    }
}

/** "Today", "Tomorrow", else "Wed, 23 Dec". */
internal fun dayLabel(t: Copy, day: LocalDate, today: LocalDate): String = when (day) {
    today -> t["pros.day.today"]
    today.plus(1, DateTimeUnit.DAY) -> t["pros.day.tomorrow"]
    else -> IstFormat.date(day)
}

/** "Today, 10:00 AM". */
internal fun slotWhen(t: Copy, start: Instant, clock: AppClock): String =
    t("pros.when", "day" to dayLabel(t, start.toLocalDateTime(clock.zone).date, clock.today()), "time" to IstFormat.time(start, clock.zone))

private fun moreTimes(t: Copy, count: Int): String? = when {
    count <= 0 -> null
    count == 1 -> t["pros.more.one"]
    else -> t("pros.more.many", "count" to count)
}

