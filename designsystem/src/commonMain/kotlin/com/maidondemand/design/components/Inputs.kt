package com.maidondemand.design.components

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.autofill.ContentType
import com.maidondemand.design.platform.rememberPhoneNumberHint
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.flow.first
import androidx.compose.ui.layout.Layout
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.maidondemand.design.glass.GlassTone
import com.maidondemand.design.theme.Motion
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

/**
 * Kinds of text a field takes; picks the keyboard and capitalisation. Address is one line tall like any other field
 * and grows to three only when what is typed needs them. The payment kinds (the simulated card and UPI pages) turn
 * keyboard suggestions and autocorrect off and show the digits as they're printed: CardNumber in groups of four,
 * CardExpiry as MM/YY, CardCode as dots. Their value is digits only ([PaymentId] is a UPI id).
 */
enum class FieldKind { Text, Name, Phone, Address, Url, Number, CardNumber, CardExpiry, CardCode, CardName, PaymentId }

private val PAYMENT_KINDS = setOf(FieldKind.CardNumber, FieldKind.CardExpiry, FieldKind.CardCode, FieldKind.CardName, FieldKind.PaymentId)

/**
 * The text field of both apps: white with a hairline edge, the label above the text, an error or help line
 * under it, and the right keyboard for [kind]. [tone] Dark is for fields over video.
 */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    kind: FieldKind = FieldKind.Text,
    prefix: String? = null,
    placeholder: String? = null,
    error: String? = null,
    help: String? = null,
    enabled: Boolean = true,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
    tone: GlassTone = GlassTone.Light,
) {
    val dark = tone == GlassTone.Dark
    val text = if (dark) Color.White else Palette.Ink
    val sub = if (dark) Color.White.copy(alpha = 0.75f) else Palette.Muted
    val multiLine = kind == FieldKind.Address
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        prefix = prefix?.let { { Text(it, color = text) } },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = !multiLine,
        minLines = 1,
        maxLines = if (multiLine) 3 else 1,
        enabled = enabled,
        isError = error != null,
        supportingText = (error ?: help)?.let { { Text(it) } },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = text).let { if (kind in PAYMENT_KINDS) it.merge(Numeric) else it },
        shape = RoundedCornerShape(Radius.m),
        visualTransformation = paymentTransformation(kind),
        keyboardOptions = KeyboardOptions(
            keyboardType = when (kind) {
                FieldKind.Phone -> KeyboardType.Phone
                FieldKind.Url -> KeyboardType.Uri
                FieldKind.Number, FieldKind.CardCode -> KeyboardType.NumberPassword
                FieldKind.CardNumber, FieldKind.CardExpiry -> KeyboardType.Number
                FieldKind.PaymentId -> KeyboardType.Email
                else -> KeyboardType.Text
            },
            capitalization = when (kind) {
                FieldKind.Name -> KeyboardCapitalization.Words
                FieldKind.CardName -> KeyboardCapitalization.Characters
                FieldKind.Address, FieldKind.Text -> KeyboardCapitalization.Sentences
                else -> KeyboardCapitalization.None
            },
            autoCorrectEnabled = kind !in PAYMENT_KINDS,
            imeAction = if (onDone != null) ImeAction.Done else imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = if (dark) Color.White.copy(alpha = 0.16f) else Color.White,
            unfocusedContainerColor = if (dark) Color.White.copy(alpha = 0.1f) else Color.White,
            disabledContainerColor = if (dark) Color.White.copy(alpha = 0.06f) else Palette.Well,
            focusedBorderColor = if (dark) Color.White else Palette.Leaf,
            unfocusedBorderColor = if (dark) Color.White.copy(alpha = 0.35f) else Color(0xFFD5D9DD),
            focusedLabelColor = if (dark) Color.White else Palette.Leaf,
            unfocusedLabelColor = sub,
            focusedSupportingTextColor = sub,
            unfocusedSupportingTextColor = sub,
            cursorColor = if (dark) Color.White else Palette.Leaf,
            focusedPrefixColor = text,
            unfocusedPrefixColor = text,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** How a payment field shows its digits; every other kind shows what was typed. */
private fun paymentTransformation(kind: FieldKind): VisualTransformation = when (kind) {
    FieldKind.CardNumber -> CardNumberTransformation
    FieldKind.CardExpiry -> ExpiryTransformation
    FieldKind.CardCode -> PasswordVisualTransformation()
    else -> VisualTransformation.None
}

/** "4242424242424242" shown as "4242 4242 4242 4242"; the cursor skips the spaces. */
internal object CardNumberTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.text
        val shown = digits.chunked(4).joinToString(" ")
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                (if (offset <= 0) 0 else offset + (offset - 1) / 4).coerceAtMost(shown.length)
            override fun transformedToOriginal(offset: Int): Int = (offset - offset / 5).coerceIn(0, digits.length)
        }
        return TransformedText(AnnotatedString(shown), mapping)
    }
}

/** "1229" shown as "12/29" once the year is being typed. */
internal object ExpiryTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.text
        val shown = if (digits.length <= 2) digits else digits.take(2) + "/" + digits.drop(2)
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = (if (offset <= 2) offset else offset + 1).coerceAtMost(shown.length)
            override fun transformedToOriginal(offset: Int): Int = (if (offset <= 2) offset else offset - 1).coerceIn(0, digits.length)
        }
        return TransformedText(AnnotatedString(shown), mapping)
    }
}

/**
 * A mobile number field: the phone keyboard, the country [prefix], and the phone's own numbers. On Android, the first
 * tap while it is empty opens Google's list of the phone's numbers (Phone Number Hint), so most people pick theirs
 * instead of typing it; dismissing the list leaves the field to type in, and it isn't offered again on this screen.
 * Autofill (the iPhone keyboard's suggestion, password managers) is told it is a phone number. [onValueChange] gets
 * a picked number as the phone gives it, such as "+919876543210", so it must accept that as well as typed digits.
 */
@Composable
fun MobileNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    prefix: String? = "+91 ",
    error: String? = null,
    help: String? = null,
    enabled: Boolean = true,
    onDone: (() -> Unit)? = null,
    tone: GlassTone = GlassTone.Light,
) {
    val hint = rememberPhoneNumberHint(onValueChange)
    var offered by rememberSaveable { mutableStateOf(false) }
    AppTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        modifier = modifier
            .semantics { contentType = ContentType.PhoneNumberNational }
            .onFocusChanged { focus ->
                if (focus.isFocused && !offered && value.isEmpty() && enabled && hint != null) {
                    offered = true
                    hint()
                }
            },
        kind = FieldKind.Phone,
        prefix = prefix,
        error = error,
        help = help,
        enabled = enabled,
        onDone = onDone,
        tone = tone,
    )
}

/** A filter or option chip: a small white rounded box. Selected is mint with a leaf edge and leaf text. */
@Composable
fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true, numeric: Boolean = false) {
    val shape = RoundedCornerShape(Radius.s)
    val style = MaterialTheme.typography.labelLarge.let { if (numeric) it.merge(Numeric) else it }
    Text(
        label,
        Modifier
            .alpha(if (enabled) 1f else 0.45f)
            .pressable(onClick = onClick, enabled = enabled, role = Role.RadioButton)
            .semantics { this.selected = selected }
            .flat(shape, selected)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        style = style,
        color = if (selected) Palette.LeafDeep else Palette.Ink,
    )
}

/**
 * One picture of several: square thumbnails that wrap onto as many lines as they need, each with its [label] under
 * it. The chosen one has a leaf edge and reads as selected. [urls] are full addresses for [RemoteImage].
 */
@Composable
fun PictureChoice(urls: List<String>, selected: String?, onPick: (String) -> Unit, label: (String) -> String) {
    ChipGroup {
        urls.forEach { url ->
            val chosen = url == selected
            Column(
                Modifier
                    .width(88.dp)
                    .pressable(onClick = { onPick(url) }, role = Role.RadioButton)
                    .semantics { this.selected = chosen; contentDescription = label(url) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RemoteImage(
                    url,
                    Modifier.size(88.dp).clip(RoundedCornerShape(Radius.s)).flat(RoundedCornerShape(Radius.s), chosen)
                        .padding(if (chosen) 3.dp else 0.dp).clip(RoundedCornerShape(Radius.s)),
                )
                Text(
                    label(url),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (chosen) Palette.LeafDeep else Palette.Muted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** Chips that wrap onto as many lines as they need. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipGroup(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
        content = content,
    )
}

/**
 * A row that scrolls sideways: dates, hours, quick filters. When it first appears it scrolls so the
 * item at [selectedIndex] sits in the middle, so a choice made earlier is never hidden off screen.
 * Later taps don't move it: the finger is already where the user is looking.
 */
@Composable
fun ScrollingRow(modifier: Modifier = Modifier, selectedIndex: Int = -1, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    // Centre of the selected item, written once it has been placed; read only by the effect below.
    val selectedCentre = remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        if (selectedIndex < 0) return@LaunchedEffect
        val centre = snapshotFlow { selectedCentre.intValue }.first { it >= 0 }
        scroll.scrollTo((centre - scroll.viewportSize / 2).coerceIn(0, scroll.maxValue))
    }
    Layout(content, modifier.fillMaxWidth().horizontalScroll(scroll)) { measurables, constraints ->
        val gap = Spacing.s.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val width = placeables.sumOf { it.width } + gap * (placeables.size - 1).coerceAtLeast(0)
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width.coerceAtLeast(constraints.minWidth), height) {
            var x = 0
            placeables.forEachIndexed { i, p ->
                p.placeRelative(x, (height - p.height) / 2)
                if (i == selectedIndex && selectedCentre.intValue < 0) selectedCentre.intValue = x + p.width / 2
                x += p.width + gap
            }
        }
    }
}

/** How a [SegmentedControl] marks the choice: a dark thumb (switching views), or leaf (picking a value). */
enum class SegmentStyle { Dark, Leaf }

/**
 * A segmented control: a white track with a hairline and a thumb that slides to the choice. For two to four
 * short options, e.g. "Upcoming / Previous" or "Morning / Afternoon / Evening" (with [icon]s).
 */
@Composable
fun <T> SegmentedControl(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: SegmentStyle = SegmentStyle.Dark,
    icon: ((T) -> androidx.compose.ui.graphics.vector.ImageVector?)? = null,
) {
    val shape = RoundedCornerShape(percent = 50)
    val thumb = if (style == SegmentStyle.Dark) Palette.Ink else Palette.Leaf
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .flat(shape)
            .padding(4.dp),
    ) {
        val segment = maxWidth / options.size
        val index = options.indexOf(selected).coerceAtLeast(0)
        val offset by animateDpAsState(segment * index, Motion.settle(), label = "thumb")
        Box(
            Modifier
                .offset(x = offset)
                .width(segment)
                .fillMaxHeight()
                .clip(shape)
                .background(thumb),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEach { option ->
                val isSelected = option == selected
                val color by animateColorAsState(if (isSelected) Color.White else Palette.Ink, label = "segment")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(shape)
                        .pressable(onClick = { onSelect(option) }, enabled = enabled, role = Role.RadioButton)
                        .semantics { this.selected = isSelected },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        icon?.invoke(option)?.let {
                            androidx.compose.material3.Icon(it, null, tint = color, modifier = Modifier.size(16.dp))
                            androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                        }
                        Text(label(option), style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * A setting that is on or off, with a line saying what it does. The whole row is the switch: one tap target, read
 * out as "[title], switch, on/off".
 */
@Composable
fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = Spacing.m)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null, // the row handles it
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Leaf, uncheckedTrackColor = Palette.Well),
        )
    }
}

/**
 * Entry for a short numeric code (the customer's start code). One cell per digit; the
 * number keyboard opens on tap and [onComplete] runs when the last digit is typed.
 */
@Composable
fun CodeInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    length: Int = 4,
    error: String? = null,
    autoFocus: Boolean = false,
    onComplete: (String) -> Unit = {},
    /** What a screen reader calls the field: the boxes are drawn, so the field has no visible label of its own. */
    label: String = "Sign-in code",
) {
    val focus = remember { FocusRequester() }
    if (autoFocus) {
        LaunchedEffect(Unit) {
            // Let a sheet finish opening first, then bring up the number pad.
            delay(250)
            runCatching { focus.requestFocus() }
        }
    }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicTextField(
            value = value,
            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = label },
            onValueChange = { typed ->
                val digits = typed.filter(Char::isDigit).take(length)
                onValueChange(digits)
                if (digits.length == length) onComplete(digits)
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            singleLine = true,
            decorationBox = { innerTextField ->
                // Boxes share the width (a 6-digit code fits a small phone) up to 56 dp each.
                Box {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally)) {
                    repeat(length) { i ->
                        val digit = value.getOrNull(i)
                        val focused = i == value.length
                        Box(
                            Modifier.weight(1f).widthIn(max = 56.dp).height(if (length > 4) 60.dp else 66.dp)
                                .flat(RoundedCornerShape(Radius.s), selected = focused || digit != null),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                digit?.toString() ?: "",
                                style = MaterialTheme.typography.headlineMedium.merge(Numeric),
                                color = Palette.LeafDeep,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                // The real field, invisible over the boxes: a tap anywhere on them focuses it, and it takes the
                // typing (and, in a browser, the page's hidden input). Without it nothing can be typed on the web.
                Box(Modifier.matchParentSize().alpha(0f)) { innerTextField() }
                }
            },
        )
        if (error != null) {
            Text(error, Modifier.padding(top = Spacing.s), style = MaterialTheme.typography.bodySmall, color = Palette.Danger)
        }
    }
}

/**
 * The second step of sign-in: the code sent by SMS, with "Resend code" (counting down until allowed)
 * and "Change number". Checks itself when the last digit is typed. On the white sign-in page.
 */
/** The words [SignInCodeEntry] shows, so an app can pass its own (the customer app's come from the server). */
data class CodeEntryWords(
    val prompt: (length: Int, sentTo: String) -> String = { length, sentTo -> "Enter the $length-digit code sent to $sentTo." },
    val field: String = "Sign-in code",
    val verify: String = "Continue",
    val resend: String = "Resend code",
    val resendIn: (seconds: Int) -> String = { "Resend in ${it}s" },
    val changeNumber: String = "Change number",
)

@Composable
fun SignInCodeEntry(
    sentTo: String,
    code: String,
    onCodeChange: (String) -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    onChangeNumber: () -> Unit,
    modifier: Modifier = Modifier,
    length: Int = 6,
    error: String? = null,
    busy: Boolean = false,
    resendIn: Int = 0,
    hint: String? = null,
    words: CodeEntryWords = CodeEntryWords(),
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        BodyText(words.prompt(length, sentTo), muted = false)
        CodeInput(code, onCodeChange, length = length, error = error, autoFocus = true, onComplete = { onVerify() }, label = words.field)
        AppButton(words.verify, onClick = onVerify, busy = busy)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            AppButton(
                if (resendIn > 0) words.resendIn(resendIn) else words.resend,
                onClick = onResend,
                modifier = Modifier.weight(1f),
                kind = ButtonKind.Quiet,
                enabled = resendIn == 0 && !busy,
            )
            AppButton(words.changeNumber, onClick = onChangeNumber, modifier = Modifier.weight(1f), kind = ButtonKind.Quiet)
        }
        if (hint != null) BodyText(hint, small = true)
    }
}

/** One choice of a [SearchableChoice]: shown as [label], found by it or any of [keywords]. */
data class Choice(val id: String, val label: String, val keywords: List<String> = emptyList())

/**
 * Pick one of many (a city out of thirty): a search box over chips that narrow as you type. [empty] is
 * said when nothing matches.
 */
@Composable
fun SearchableChoice(
    choices: List<Choice>,
    selectedId: String?,
    onPick: (Choice) -> Unit,
    placeholder: String,
    empty: String,
    modifier: Modifier = Modifier,
) {
    var query by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SearchField(query, { query = it }, placeholder, Modifier.fillMaxWidth())
        val q = query.trim()
        val matches = choices.filter { c -> q.isEmpty() || c.label.contains(q, ignoreCase = true) || c.keywords.any { it.contains(q, ignoreCase = true) } }
        ChipGroup { matches.forEach { c -> ChoiceChip(c.label, c.id == selectedId, { onPick(c) }) } }
        if (matches.isEmpty()) Caption(empty)
    }
}

/** A value nudged up and down in steps, e.g. a price: "−  ₹449  +". */
@Composable
fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit, label: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, modifier = Modifier.weight(1f))
        StepButton("−", "Decrease $label", onMinus)
        Text(
            value,
            Modifier.width(88.dp),
            style = MaterialTheme.typography.titleMedium.merge(Numeric),
            textAlign = TextAlign.Center,
        )
        StepButton("+", "Increase $label", onPlus)
    }
}

@Composable
private fun StepButton(symbol: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .pressable(onClick = onClick, role = Role.Button, onClickLabel = description)
            .flat(RoundedCornerShape(percent = 50)),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = MaterialTheme.typography.titleLarge, color = Palette.Leaf)
    }
}
