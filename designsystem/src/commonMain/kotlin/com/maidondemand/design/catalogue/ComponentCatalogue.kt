package com.maidondemand.design.catalogue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.maidondemand.design.components.CollapsibleList
import com.maidondemand.design.components.GiftCardPromo
import com.maidondemand.design.components.SignOffWordmark
import com.maidondemand.design.components.StepLabels
import com.maidondemand.design.components.ActionBar
import com.maidondemand.design.components.BookingRow
import com.maidondemand.design.components.ActionRow
import com.maidondemand.design.components.ArtKind
import com.maidondemand.design.components.ArtState
import com.maidondemand.design.components.BannerTint
import com.maidondemand.design.components.BrandHeader
import com.maidondemand.design.components.BulletLine
import com.maidondemand.design.components.CheckLine
import com.maidondemand.design.components.FaqItem
import com.maidondemand.design.components.FeatureBadge
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.OptionCard
import com.maidondemand.design.components.ProcessStep
import com.maidondemand.design.components.PromoBanner
import com.maidondemand.design.components.HomeHero
import com.maidondemand.design.components.DetailSkeleton
import com.maidondemand.design.components.BookingListSkeleton
import com.maidondemand.design.components.ServiceGridSkeleton
import com.maidondemand.design.components.SlotGrid
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.maidondemand.design.components.PullableFill
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.HelperIllustration
import com.maidondemand.design.components.HeaderButton
import com.maidondemand.design.components.OfferCard
import com.maidondemand.design.components.SectionHeading
import com.maidondemand.design.components.TaskTile
import com.maidondemand.design.components.DurationCard
import com.maidondemand.design.components.PairCard
import com.maidondemand.design.components.CartLine
import com.maidondemand.design.components.InfoCard
import com.maidondemand.design.components.BillCard
import com.maidondemand.design.components.BillRow
import com.maidondemand.design.components.CartBar
import com.maidondemand.design.components.RatingTag
import com.maidondemand.design.components.Skeleton
import com.maidondemand.design.components.RemotePhotoHero
import com.maidondemand.design.components.MapPicker
import com.maidondemand.design.components.MapPoint
import com.maidondemand.design.components.SegmentStyle
import com.maidondemand.design.components.ServiceTile
import com.maidondemand.design.components.SlotChip
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.TimelineStep
import com.maidondemand.design.components.TipChip
import com.maidondemand.design.components.ActionSheet
import com.maidondemand.design.components.ActivityRow
import com.maidondemand.design.components.DataTable
import com.maidondemand.design.components.FigureTile
import com.maidondemand.design.components.DeletionSheet
import com.maidondemand.design.components.DocumentPhoto
import com.maidondemand.design.components.PhotoStrip
import com.maidondemand.design.components.PhotoViewerSheet
import com.maidondemand.design.components.StripPhoto
import com.maidondemand.design.components.StripPhotoState
import com.maidondemand.design.components.ViewerPhoto
import com.maidondemand.design.resources.Res
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.SearchField
import com.maidondemand.design.components.SideNav
import com.maidondemand.design.components.TableCell
import com.maidondemand.design.components.TableColumn
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.BarItem
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.ButtonPair
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.CardCodeField
import com.maidondemand.design.components.CardExpiryField
import com.maidondemand.design.components.CardNameField
import com.maidondemand.design.components.CardNumberField
import com.maidondemand.design.components.CountdownRing
import com.maidondemand.design.components.PaymentCardPreview
import com.maidondemand.design.components.ScanViewfinder
import com.maidondemand.design.components.TestCardRow
import com.maidondemand.design.components.AppVersionRow
import com.maidondemand.design.components.UpdateRequiredPage
import com.maidondemand.design.components.UpdateSheet
import com.maidondemand.design.components.UpiIdField
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.CodeDisplay
import com.maidondemand.design.components.CodeInput
import com.maidondemand.design.components.ConfirmSheet
import com.maidondemand.design.components.DateTile
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.BottomNav
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.Pill
import com.maidondemand.design.components.PriceLine
import com.maidondemand.design.components.RatingBadge
import com.maidondemand.design.components.StarRatingInput
import com.maidondemand.design.components.MobileNumberField
import com.maidondemand.design.components.ScrollingRow
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.Choice
import com.maidondemand.design.components.SearchableChoice
import com.maidondemand.design.components.PhotoHero
import com.maidondemand.design.components.HeaderChip
import com.maidondemand.design.components.HeroAmountCard
import com.maidondemand.design.components.AmountChip
import com.maidondemand.design.components.LedgerRow
import com.maidondemand.design.components.ShortcutTile
import com.maidondemand.design.components.IconLine
import com.maidondemand.design.components.CopyableCode
import com.maidondemand.design.components.SegmentedControl
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.SheetAction
import com.maidondemand.design.components.Stat
import com.maidondemand.design.components.StatStrip
import com.maidondemand.design.components.StatTile
import com.maidondemand.design.components.SummaryCard
import com.maidondemand.design.components.JourneyStep
import com.maidondemand.design.components.JourneyTracker
import com.maidondemand.design.components.LiveStatusLine
import com.maidondemand.design.components.ProfessionalCard
import com.maidondemand.design.components.ProfessionalListSkeleton
import com.maidondemand.design.components.ProfileHeader
import com.maidondemand.design.components.LiveVisitBar
import com.maidondemand.design.components.TrackingMap
import com.maidondemand.design.components.StepPager
import com.maidondemand.design.components.StepProgress
import com.maidondemand.design.components.PictureChoice
import com.maidondemand.design.components.ToggleRow
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.motion.PhotoMosaic
import com.maidondemand.design.theme.Spacing

/**
 * Every component of the design system on one screen, with live state, so designers and developers
 * can see and try them on a real device. Reached from each app's developer menu.
 */
@Composable
fun ComponentCatalogue(onBack: () -> Unit) {
    var sheet by remember { mutableStateOf<String?>(null) }
    var segment by remember { mutableStateOf("Upcoming") }
    var chip by remember { mutableStateOf("Morning") }
    var choice by remember { mutableStateOf(0) }
    var date by remember { mutableStateOf(0) }
    var toggle by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("home") }
    var added by remember { mutableStateOf(false) }
    var stars by remember { mutableStateOf(4) }
    var slot by remember { mutableStateOf("10:00 AM") }
    var tip by remember { mutableStateOf(30) }
    var band by remember { mutableStateOf("Morning") }
    var search by remember { mutableStateOf("") }
    var section by remember { mutableStateOf("partners") }
    var reason by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var flowStep by remember { mutableStateOf(1) }
    var journey by remember { mutableStateOf(1) }

    when (sheet) {
        "confirm" -> ConfirmSheet(
            title = "Cancel this visit?",
            message = "Confirmations are sheets, never dialogs. The destructive action is the red one.",
            confirmLabel = "Cancel visit",
            onConfirm = {},
            dismissLabel = "Keep visit",
            onDismiss = { sheet = null },
            destructive = true,
        )
        "actions" -> ActionSheet(
            title = "Asha Nair",
            message = "A long press opens quick actions.",
            actions = listOf(
                SheetAction("View profile", AppIcons.Account) {},
                SheetAction("Book earliest slot", AppIcons.Calendar) {},
                SheetAction("Remove", AppIcons.Close, destructive = true) {},
            ),
            onDismiss = { sheet = null },
        )
        "form" -> FormSheet(
            title = "Suspend Ravi Kumar?",
            message = "FormSheet stays open, takes input and shows what went wrong.",
            confirmLabel = "Suspend",
            onConfirm = {},
            onDismiss = { sheet = null; reason = "" },
            error = if (reason.isBlank()) "Say why: it goes in the history." else null,
            destructive = true,
        ) {
            AppTextField(reason, { reason = it }, "Reason")
        }
        "delete" -> DeletionSheet(
            typed = typed,
            onTypedChange = { typed = it },
            onConfirm = {},
            onDismiss = { sheet = null; typed = "" },
            blockers = emptyList(),
            removed = listOf("Your profile, so customers can't find or book you", "Your sign-in on every phone"),
            kept = listOf("Past visits and payouts, for the customers' records and tax"),
        )
        "photos" -> PhotoViewerSheet(
            listOf(
                ViewerPhoto("/media/task_mopping.jpg", "PhotoViewerSheet: Before photo 1 of 2", "Taken at 9:42 AM"),
                ViewerPhoto("/media/task_kitchen.jpg", "Before photo 2 of 2", "Taken at 9:44 AM", aspectRatio = 4f / 3f),
            ),
            start = 0,
            onDismiss = { sheet = null },
        )
        "update" -> UpdateSheet(
            title = "Update available",
            message = "UpdateSheet: a newer release is out and this one still works.",
            laterLabel = "Later",
            updateLabel = "Update",
            onLater = { sheet = null },
            onUpdate = {},
            notesTitle = "What's new",
            notes = "Pay by card or UPI in the app.",
        )
        "delete-blocked" -> DeletionSheet(
            typed = "",
            onTypedChange = {},
            onConfirm = {},
            onDismiss = { sheet = null },
            blockers = listOf("Finish or cancel your 2 upcoming visits first", "Withdraw your ₹1,240 of earnings first"),
            removed = emptyList(),
            kept = emptyList(),
        )
    }

    AppScaffold(
        topBar = { AppTopBar("Design system", onBack = onBack) },
        bottomBar = {
            Column {
                ActionBar("Continue", onAction = {}, title = "₹449", caption = "ActionBar: key figure and one action")
                BottomNav(
                    items = listOf(
                        BarItem("home", "Home", AppIcons.Book),
                        BarItem("bookings", "Bookings", AppIcons.Bookings, badge = "2"),
                        BarItem("money", "Money", AppIcons.Wallet),
                    ),
                    selectedKey = tab,
                    onSelect = { tab = it.key },
                    onLongPress = { sheet = "actions" },
                )
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding.screen(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            item { BodyText("Tokens and components shared by the customer and partner apps. Long-press the cards and tabs.") }

            item { BrandHeader("Home", subtitle = "BrandHeader: the address; tap to change it", onTitleClick = {}, trailing = { HeaderChip(AppIcons.Wallet, "₹500", {}) }, atTop = false) }

            item { SectionTitle("Shop (pictures and words from the server)") }
            item {
                HomeHero(
                    title = "Home", subtitle = "HomeHero: address, buttons, headline, offers", onAddressClick = {}, addressClickLabel = "Change address",
                    headline = "One professional, multiple home services",
                    actions = {
                        HeaderButton(AppIcons.Wallet, "Money", {})
                        HeaderButton(AppIcons.Gift, "Invite friends", {}, badge = "₹100")
                        HeaderButton(AppIcons.Person, "Profile", {})
                    },
                    offers = {
                        OfferCard("Get Instant Service", AppIcons.Bolt, {}, Modifier.weight(1f), caption = "Back at 7 am", enabled = false)
                        OfferCard("Schedule for later", AppIcons.Calendar, {}, Modifier.weight(1f), action = "Pick a slot")
                    },
                )
            }
            item { SectionHeading("All house help services", subtitle = "SectionHeading: a big title and a quiet line") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    TaskTile("Sweeping & Mopping", null, "₹47", {}, {}, {}, {}, "Add", Modifier.weight(1f), wasPrice = "₹125", rating = "4.9 (74.4k)", stepLabels = demoSteps)
                    TaskTile("Utensils", null, "₹79", {}, {}, {}, {}, "Add", Modifier.weight(1f), wasPrice = "₹250", minutes = "60", minutesCaption = "Minutes", stepLabels = demoSteps)
                    TaskTile("Fridge Cleaning", null, "₹79", {}, {}, {}, {}, "Add", Modifier.weight(1f), badge = "New", stepLabels = demoSteps)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    DurationCard("30 mins", "₹47", "Added", true, {}, Modifier.weight(1f), wasPrice = "₹125")
                    DurationCard("60 mins", "₹79", "Add", false, {}, Modifier.weight(1f), wasPrice = "₹250")
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    PairCard("Bathroom Cleaning", null, "₹47", false, {}, {}, "Add", wasPrice = "₹125")
                    PairCard("Dusting & Wiping", null, "₹47", true, {}, {}, "Remove")
                }
            }
            item { CartLine("Sweeping & Mopping", null, "30 mins", "₹47", {}, {}, wasPrice = "₹125", stepLabels = demoSteps) }
            item { InfoCard("About your service", AppIcons.Info, subtitle = "InfoCard: 3 inclusions, 5 exclusions", onClick = {}) }
            item {
                BillCard(
                    rows = listOf(BillRow("Item total", "₹47", strike = "₹125"), BillRow("Professional service fee", "₹5"), BillRow("GST & service fees", "₹2.62")),
                    totalLabel = "To pay", totalValue = "₹54.62", headline = "To pay ₹54.62", savings = "₹78 saved on the total!",
                )
            }
            item { CartBar("1 service", "Go to cart", {}, subtitle = "CartBar: floats over the bottom of a page") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                    RatingTag("4.9 (74.4k)")
                    Skeleton(Modifier.weight(1f).height(20.dp))
                }
            }
            item { RemotePhotoHero(null, onBack = {}, backLabel = "Back", height = 160.dp) }
            item {
                MapPicker(
                    target = MapPoint(12.9716, 77.5946),
                    tileUrl = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
                    attribution = "© OpenStreetMap contributors",
                    onSettle = {},
                    pinNote = "MapPicker: drag the map under the pin",
                    modifier = Modifier.fillMaxWidth().height(220.dp),
                )
            }

            item { SectionTitle("Home and service page") }
            item {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    HelperIllustration(Modifier.height(120.dp))
                    BodyText("HelperIllustration: the drawn helper on the home top. The only drawing; every other picture is a photo.")
                }
            }
            item {
                var pulled by remember { mutableStateOf(false) }
                LaunchedEffect(pulled) { if (pulled) { delay(1200); pulled = false } }
                PullToRefresh(pulled, onRefresh = { pulled = true }, modifier = Modifier.fillMaxWidth().height(140.dp)) {
                    PullableFill {
                        BodyText("PullToRefresh with PullableFill: pull this down. The one way to refresh a page; no refresh buttons.")
                    }
                }
            }
            item { PhotoHero(ArtKind.Cleaning, onBack = {}, height = 180.dp) }
            item { PromoBanner("Fresh rotis at home", "PromoBanner: a photo on the right; the text sets the height.", ArtKind.Meal) }
            item { PromoBanner("Get 5% extra in Money", "PromoBanner in offer blue, with an action.", ArtKind.Dishes, tint = BannerTint.Offer, actionLabel = "Add money", onClick = {}) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    ServiceTile("Cleaning", "From ₹349", ArtKind.Cleaning, {}, Modifier.weight(1f), rating = "4.8 (812)")
                    ServiceTile("Cooking", "From ₹399", ArtKind.Cooking, {}, Modifier.weight(1f), rating = "4.7 (430)")
                    ServiceTile("Dishwashing", "₹299", ArtKind.Dishes, {}, Modifier.weight(1f), wasPrice = "₹349")
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    OptionCard("60 mins", "From ₹349", added, { added = !added }, caption = "6 professionals")
                    OptionCard("90 mins", "₹499", false, {}, wasPrice = "₹549")
                }
            }
            item { SurfaceCard { ProcessStep("Plan", "ProcessStep: a photo, a title and a line.", art = ArtKind.Chopping); ProcessStep("Verified", "Or an icon.", icon = AppIcons.Shield) } }
            item { SurfaceCard { CheckLine("Sweeping and mopping floors", included = true); CheckLine("Deep cleaning of walls", included = false); BulletLine("BulletLine, for a policy.") } }
            item { FaqItem("Do I need to provide supplies?", "FaqItem opens to its answer when tapped.") }
            item { SurfaceCard { CollapsibleList(listOf("Utensils", "Bathroom Cleaning", "Laundry", "Dusting"), { "View more (+$it)" }, "Show less") } }
            item { SignOffWordmark("Maid on Demand") }

            item { SectionTitle("Schedule and cart") }
            item {
                SegmentedControl(
                    listOf("Morning", "Afternoon", "Evening"), band, { it }, { band = it }, style = SegmentStyle.Leaf,
                    icon = { when (it) { "Morning" -> AppIcons.Morning; "Afternoon" -> AppIcons.Afternoon; else -> AppIcons.Evening } },
                )
            }
            item {
                // SlotGrid: even columns, four across on a phone.
                SlotGrid(listOf("8:00 AM" to "+₹20", "9:00 AM" to "+₹20", "10:00 AM" to null, "11:00 AM" to null, "12:00 PM" to null)) { (time, extra), cell ->
                    SlotChip(time, slot == time, { slot = time }, cell, extra = extra, enabled = time != "12:00 PM")
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    TipChip("No tip", tip == 0, { tip = 0 }, Modifier.weight(1f))
                    listOf(20, 30, 50).forEach { TipChip("₹$it", tip == it, { tip = it }, Modifier.weight(1f), tag = if (it == 30) "Popular" else null) }
                }
            }
            item {
                SurfaceCard {
                    ActionRow("Priya Sharma", subtitle = "+91 98xxxxxx10, Flat 4B", icon = AppIcons.Phone, actionLabel = "Update", onAction = {})
                    Hairline()
                    ActionRow("About your service", subtitle = "4 inclusions, 4 exclusions", icon = AppIcons.Info, onClick = {})
                }
            }
            item { Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) { SmallButton("Add", {}); SmallButton("Change", {}) } }
            item {
                SurfaceCard {
                    TimelineStep(1, "Add money", "TimelineStep: numbered, joined by dots.")
                    TimelineStep(2, "Get 5% extra", "On ₹250 or more.")
                    TimelineStep(3, "Pay in one tap", last = true)
                }
            }
            item {
                Row {
                    FeatureBadge(AppIcons.Star, "Earn\nbonus", Modifier.weight(1f))
                    FeatureBadge(AppIcons.Bolt, "Quick\ncheckout", Modifier.weight(1f))
                    FeatureBadge(AppIcons.Refresh, "Instant\nrefunds", Modifier.weight(1f))
                }
            }
            item { SectionTitle("Loading shapes (Skeletons)") }
            item { ServiceGridSkeleton() }
            item { Box(Modifier.height(260.dp)) { BookingListSkeleton(rows = 2) } }
            item { Box(Modifier.height(380.dp)) { DetailSkeleton() } }
            item { ArtState(ArtKind.Home, "No upcoming bookings", message = "ArtState: a photo empty state.", actionLabel = "Book a service", onAction = {}) }

            item { SectionTitle("Photo mosaic") }
            item { PhotoMosaic(Modifier.fillMaxWidth().height(280.dp)) }

            item { SectionTitle("Buttons") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    AppButton("Primary", onClick = {})
                    AppButton("Secondary", onClick = {}, kind = ButtonKind.Secondary)
                    AppButton("Destructive", onClick = { sheet = "confirm" }, kind = ButtonKind.Destructive)
                    AppButton("Busy", onClick = {}, busy = true)
                    AppButton("Quiet", onClick = {}, kind = ButtonKind.Quiet)
                }
            }
            item { SectionTitle("Button pair") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    ButtonPair("View bookings", {}, "Book another", {})
                    ButtonPair("Cancel visit", { sheet = "confirm" }, "Keep visit", {}, destructive = true)
                    ButtonPair("Saving", {}, "Cancel", {}, busy = true)
                }
            }

            item { SectionTitle("Cards") }
            item {
                SummaryCard(
                    title = "Asha Nair",
                    subtitle = "6 yrs experience, Indiranagar",
                    avatarName = "Asha Nair",
                    trailing = "₹449",
                    trailingCaption = "per visit",
                    meta = { RatingBadge("4.8", 212) },
                    footer = { Pill("Earliest 10:00 AM", Tone.Positive); Caption("13 slots open") },
                    onClick = {},
                    onLongClick = { sheet = "actions" },
                )
            }
            item {
                Column {
                    BookingRow(
                        title = "Sweeping & Mopping + 1 more",
                        status = "Confirmed",
                        statusTone = Tone.Positive,
                        whenLabel = "Tomorrow, 9:00 am",
                        avatarName = "Asha Nair",
                        detail = "With Asha N for 60 mins",
                        action = "Show start code",
                        onClick = {},
                    )
                    Hairline()
                    BookingRow(
                        title = "Home Cooking",
                        status = "Completed",
                        whenLabel = "24 Sep",
                        avatarName = "Meena Raj",
                        detail = "With Meena R for 90 mins",
                        action = "Book again",
                        onClick = {},
                    )
                }
            }
            item {
                SurfaceCard {
                    InfoRow("When", "Tomorrow, 10:00 – 11:00 AM")
                    PriceLine("Visit, 60 minutes", "₹449")
                    PriceLine("Total", "₹449", strong = true)
                    InfoRow("Booking reference", "#C2C8593B")
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    StatTile("₹3,592", "Earned this week", Modifier.weight(1f), emphasis = true)
                    StatTile("8", "Visits done", Modifier.weight(1f))
                }
            }
            item {
                StatStrip(
                    listOf(Stat("₹3,592", "Earned"), Stat("8", "Visits"), Stat("₹120", "Tips")),
                    footnote = "After 20% commission. Tips are all yours.",
                )
            }
            item { StatStrip(emptyList(), empty = "No visits this week yet. Finished visits show here.") }

            item { SectionTitle("Money") }
            item {
                HeroAmountCard(
                    label = "Wallet balance",
                    amount = "₹787.50",
                    caption = "₹750 cash and ₹37.50 bonus",
                    footer = { Pill("₹37.50 bonus expires 3 Jan", Tone.Warning) },
                )
            }
            item { GiftCardPromo("The gift of help at home", "GiftCardPromo: they add the code to their Money.") { ButtonPair("Buy a gift card", {}, "Add a code", {}) } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    listOf("₹250" to "+₹12.50", "₹500" to "+₹25", "₹1,000" to "+₹50").forEachIndexed { i, (amount, extra) ->
                        AmountChip(amount, selected = choice == i, onClick = { choice = i }, badge = extra, modifier = Modifier.weight(1f))
                    }
                }
            }
            item {
                SurfaceCard {
                    LedgerRow("Money added", "Today, 9:41 AM", "+₹500", incoming = true, icon = AppIcons.Add)
                    LedgerRow("Top-up bonus", "Lasts until 3 Jan", "+₹25", incoming = true, icon = AppIcons.Star, tag = "Bonus")
                    LedgerRow("Paid for a booking", "MOD-7Q2M", "−₹449", incoming = false, icon = AppIcons.Calendar)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    ShortcutTile(AppIcons.Calendar, "My bookings", onClick = {}, modifier = Modifier.weight(1f), detail = "2 upcoming")
                    ShortcutTile(AppIcons.Wallet, "Money", onClick = {}, modifier = Modifier.weight(1f), detail = "₹787.50")
                }
            }
            item { SurfaceCard { CopyableCode("K7M2QX", "Copy code", onAction = {}) } }
            item {
                SurfaceCard {
                    IconLine(AppIcons.Wallet, "Pay for any visit with your balance in one tap.")
                    IconLine(AppIcons.Star, "Bonus is used first and lasts 15 days.")
                }
            }

            item { SectionTitle("Choices") }
            item { StarRatingInput(stars, { stars = it }, label = "Rate the visit") }
            item { SegmentedControl(listOf("Upcoming", "Previous"), segment, { it }, { segment = it }) }
            item {
                ChipGroup {
                    listOf("Any time", "Morning", "Afternoon", "Evening").forEach { ChoiceChip(it, chip == it, { chip = it }) }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    SelectableCard("Cleaning", "Sweep, mop, dust", choice == 0, { choice = 0 }, trailing = "60 min")
                    SelectableCard("Cooking", "Two dishes and rotis", choice == 1, { choice = 1 }, trailing = "60 min")
                }
            }
            item {
                ScrollingRow {
                    listOf("Today", "Tomorrow", "Mon", "Tue", "Wed").forEachIndexed { i, day ->
                        DateTile(day, "${19 + i}", "Dec", date == i, { date = i })
                    }
                }
            }
            item { SurfaceCard { ToggleRow("Offline", "Every request fails before it leaves the phone.", toggle, { toggle = it }) } }
            item {
                // Thumbnails from the server's pictures; here they show their loading sheen.
                var picture by remember { mutableStateOf("/media/task_mopping.jpg") }
                PictureChoice(
                    urls = listOf("/media/task_mopping.jpg", "/media/task_kitchen.jpg", "/media/task_laundry.jpg"),
                    selected = picture,
                    onPick = { picture = it },
                    label = { it.substringAfterLast('_').substringBefore('.').replaceFirstChar { c -> c.uppercase() } },
                )
            }
            item {
                // A private picture held as bytes (an ID photo read through a signed-in call), shown whole.
                val bytes by produceState<ByteArray?>(null) { value = runCatching { Res.readBytes("drawable/room_tidy.jpg") }.getOrNull() }
                DocumentPhoto(bytes, contentDescription = "DocumentPhoto: a picture held as bytes", tag = "Demo")
            }
            item {
                // A visit's photos: one on the server (tap to open it large), one being sent, one that failed, and the
                // add tile. The pictures show their loading sheen here.
                SurfaceCard {
                    Caption("PhotoStrip")
                    PhotoStrip(
                        listOf(
                            StripPhoto("shown", "Before photo 1", url = "/media/task_mopping.jpg"),
                            StripPhoto("sending", "Before photo 2, being sent", state = StripPhotoState.SENDING),
                            StripPhoto("failed", "Before photo 3, not sent", state = StripPhotoState.FAILED),
                        ),
                        onOpen = { sheet = "photos" },
                        onRemove = {},
                        removeLabel = "Remove",
                        retryLabel = "Not sent. Tap to send again",
                        addLabel = "Take photo",
                    )
                }
            }

            item {
                var city by remember { mutableStateOf<String?>("pune") }
                SearchableChoice(
                    listOf(Choice("bengaluru", "Bengaluru", listOf("Bangalore")), Choice("mumbai", "Mumbai"), Choice("pune", "Pune"), Choice("kochi", "Kochi", listOf("Cochin"))),
                    selectedId = city,
                    onPick = { city = it.id },
                    placeholder = "SearchableChoice: type to narrow",
                    empty = "Nothing matches.",
                )
            }

            item { SectionTitle("Fields") }
            item { AppTextField(text, { text = it }, "Mobile number", kind = FieldKind.Phone, prefix = "+91 ", help = "We'll share visit updates here.") }
            item { MobileNumberField(phone, { phone = it.filter(Char::isDigit).takeLast(10) }, "Mobile number (sign-in)", help = "On Android, the first tap offers the phone's own numbers.") }
            item { CodeDisplay("4821", "Start code: read it to your professional") }
            item { CodeInput(code, { code = it }) }

            item { SectionTitle("Workspace (admin portal)") }
            item {
                Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(16.dp))) {
                    SideNav(
                        brand = "Maid on Demand",
                        caption = "SideNav",
                        items = listOf(
                            BarItem("dashboard", "Dashboard", AppIcons.Dashboard),
                            BarItem("partners", "Professionals", AppIcons.People, badge = "2"),
                            BarItem("activity", "Activity", AppIcons.History),
                        ),
                        selected = section,
                        onSelect = { section = it },
                        account = "Signed in as an admin",
                    )
                }
            }
            item { PageHeader("Professionals", subtitle = "PageHeader: a title, a line and actions.", onBack = {}) { SmallButton("Refresh", {}) } }
            item { SearchField(search, { search = it }, "SearchField: name, number or area") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    FigureTile("2", "Waiting for review", Modifier.weight(1f), emphasis = true, onClick = {})
                    FigureTile("9", "Active", Modifier.weight(1f))
                }
            }
            item {
                DataTable(
                    columns = listOf(TableColumn("Name", 2f), TableColumn("Jobs", alignEnd = true), TableColumn("Status")),
                    rows = listOf(
                        listOf(TableCell("Asha Nair", "Indiranagar"), TableCell("3"), TableCell("Active", tone = Tone.Positive)),
                        listOf(TableCell("Demo Applicant", "HSR Layout"), TableCell("0"), TableCell("Waiting", tone = Tone.Warning)),
                    ),
                    onRowClick = {},
                )
            }
            item {
                SurfaceCard {
                    ActivityRow("Professional approved", "Admin, Professional pro-asha", "10:41 AM", tone = Tone.Positive)
                    ActivityRow("Booking cancelled: customer asked", "Admin, Booking #D875955B", "10:37 AM", tone = Tone.Negative)
                }
            }
            item { AppButton("Open a FormSheet", onClick = { sheet = "form" }, kind = ButtonKind.Secondary) }
            item { AppButton("Open a DeletionSheet (type DELETE)", onClick = { sheet = "delete" }, kind = ButtonKind.Secondary) }
            item { AppButton("Open a DeletionSheet that's blocked", onClick = { sheet = "delete-blocked" }, kind = ButtonKind.Secondary) }

            item { SectionTitle("Steps and journeys") }
            item {
                val labels = listOf("Days", "Hours", "Services")
                SurfaceCard {
                    StepProgress(flowStep, labels.size, label = labels[flowStep])
                    StepPager(flowStep, Modifier.fillMaxWidth().height(56.dp), onBack = if (flowStep > 0) ({ flowStep-- }) else null) { shown ->
                        Caption("StepPager: page ${shown + 1}, ${labels[shown]}. It slides forward and back, and answers the back gesture.")
                    }
                    ButtonPair(
                        primaryLabel = "Next",
                        onPrimary = { flowStep = (flowStep + 1) % labels.size },
                        secondaryLabel = "Back",
                        onSecondary = { if (flowStep > 0) flowStep-- },
                    )
                }
            }
            item {
                SurfaceCard {
                    JourneyTracker(
                        steps = listOf(
                            JourneyStep("Accepted", "9:02 AM"),
                            JourneyStep("On the way", "9:40 AM"),
                            JourneyStep("Arrived"),
                            JourneyStep("Started"),
                            JourneyStep("Done"),
                        ),
                        current = journey,
                    )
                    Caption("JourneyTracker: done steps in green, the current one highlighted, the rest to come. Tap Next to move it.")
                    AppButton("Next", onClick = { journey = (journey + 1) % 5 }, kind = ButtonKind.Secondary)
                }
            }

            item { SectionTitle("Live status (partner visit)") }
            item {
                SurfaceCard {
                    LiveStatusLine("Sharing your location with the customer", live = true)
                    LiveStatusLine("Location is off, so the customer can't see you on the map", live = false)
                    Caption("LiveStatusLine: a pulsing green dot while something is live, a grey one with the reason when it isn't.")
                }
            }

            item { SectionTitle("Live visits") }
            item {
                LiveVisitBar(
                    title = "Asha is on the way",
                    subtitle = "LiveVisitBar: floats over Home, above the cart bar",
                    name = "Asha",
                    more = "+1 more",
                    onClick = {},
                )
            }
            item {
                TrackingMap(
                    home = MapPoint(12.9719, 77.6412),
                    professional = MapPoint(12.9352, 77.6245),
                    professionalName = "Asha",
                    tileUrl = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
                    attribution = "© OpenStreetMap contributors",
                    description = "TrackingMap: the home and where the professional is, framed to fit both",
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                )
            }
            item { Caption("TrackingMap: the home and the professional, framed to fit both. Not draggable; it follows them.") }

            item { SectionTitle("Choosing a professional") }
            item {
                ProfessionalCard(
                    name = "Asha Nair",
                    ratingText = "4.8",
                    reviewCount = 212,
                    price = "₹449",
                    priceCaption = "per visit",
                    place = "Indiranagar, Bengaluru",
                    earliest = "Earliest: Today, 10:00 AM",
                    more = "5 more times",
                    onClick = {},
                )
            }
            item { Caption("ProfessionalCard: one professional in a list of who can come. The whole card opens their profile.") }
            item {
                SurfaceCard {
                    ProfileHeader(
                        name = "Asha Nair",
                        ratingText = "4.8",
                        reviewCount = 212,
                        place = "Indiranagar, Bengaluru",
                        facts = listOf("8 yrs" to "Experience", "₹449" to "Cleaning, 60 min"),
                    )
                }
            }
            item { Caption("ProfileHeader: the top of a professional's profile, with up to three facts side by side.") }
            item { ProfessionalListSkeleton(Modifier.height(300.dp), rows = 2) }
            item { Caption("ProfessionalListSkeleton: the list's shape while it loads.") }

            item { SectionTitle("Paying (simulated)") }
            item {
                var number by remember { mutableStateOf("4242") }
                var expiry by remember { mutableStateOf("") }
                var code by remember { mutableStateOf("") }
                var name by remember { mutableStateOf("") }
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    PaymentCardPreview(number, expiry, name, tag = "Test card", nameHint = "Name on card")
                    CardNumberField(number, { number = it.filter(Char::isDigit).take(16) }, "Card number")
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        CardExpiryField(expiry, { expiry = it.filter(Char::isDigit).take(4) }, "Expiry (MM/YY)", Modifier.weight(1f))
                        CardCodeField(code, { code = it.filter(Char::isDigit).take(3) }, "Security code", Modifier.weight(1f))
                    }
                    CardNameField(name, { name = it }, "Name on card")
                }
            }
            item { Caption("PaymentCardPreview with CardNumberField, CardExpiryField, CardCodeField and CardNameField: the card drawn from what's typed. Digits only; no suggestions.") }
            item { TestCardRow("4242 4242 4242 4242", "Payment goes through", "Use", onClick = {}) }
            item { Caption("TestCardRow: a published test card and a button that fills the form with it.") }
            item {
                ScanViewfinder(scanning = true) { PaymentCardPreview("4242424242424242", "1230", "Test Customer", tag = "Test card") }
            }
            item { Caption("ScanViewfinder: the simulated scan, a line sweeping over the drawn card. Still with reduced motion; no camera.") }
            item {
                var id by remember { mutableStateOf("") }
                UpiIdField(id, { id = it }, "UPI ID", placeholder = "name@bank", help = "Demo UPI ID: maidondemand.demo@okbank")
            }
            item { Caption("UpiIdField: a UPI id, with the email keyboard and no capitals or suggestions.") }
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CountdownRing(0.8f, "4:00", caption = "Request expires in")
                }
            }
            item { Caption("CountdownRing: time left as a ring that empties, while a UPI request waits for approval.") }

            item { SectionTitle("Updates") }
            item { AppButton("Open an UpdateSheet (soft update)", onClick = { sheet = "update" }, kind = ButtonKind.Secondary) }
            item {
                var checked by remember { mutableStateOf(false) }
                SurfaceCard {
                    AppVersionRow(
                        title = "App version",
                        version = "Version 1.0 (1)",
                        checkLabel = "Check for updates",
                        onCheck = { checked = true },
                        status = "You're on the latest version.".takeIf { checked },
                    )
                }
            }
            item {
                // The real page fills the screen and ignores back; this one sits in a frame, and back still leaves the catalogue.
                SurfaceCard(padding = false) {
                    Box(Modifier.fillMaxWidth().height(460.dp)) {
                        UpdateRequiredPage(
                            title = "Update needed",
                            message = "UpdateRequiredPage: this release no longer works. The only way on is Update.",
                            updateLabel = "Update",
                            onUpdate = {},
                            notesTitle = "What's new",
                            notes = "Pay by card or UPI in the app.",
                            onBack = onBack,
                        )
                    }
                }
            }

            item { SectionTitle("Feedback") }
            item { Notice("Your time was just booked", "Someone else took it. Pick another time.", Tone.Warning) }
            item { Notice("Visit cancelled", "A refund of ₹449 is on its way.", Tone.Positive) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Tone.entries.forEach { Pill(it.name, it) }
                }
            }
            item { Box(Modifier.fillMaxWidth().height(120.dp).padding(Spacing.s)) { LoadingState(label = "Loading state") } }
        }
    }
}

private val demoSteps = StepLabels("Less time", "More time")
