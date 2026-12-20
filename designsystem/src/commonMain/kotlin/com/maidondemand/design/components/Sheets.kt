package com.maidondemand.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing
import kotlinx.coroutines.launch

/**
 * The only modal surface in both apps: a sheet that rises from the bottom over a dimmed screen.
 * There are no alert dialogs; confirmations use [ConfirmSheet] and menus use [ActionSheet].
 * [content] gets a `dismiss` that animates the sheet away before [onDismiss] runs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    onDismiss: () -> Unit,
    title: String? = null,
    message: String? = null,
    content: @Composable ColumnScope.(dismiss: (then: () -> Unit) -> Unit) -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val dismiss: (() -> Unit) -> Unit = { then ->
        scope.launch { state.hide() }.invokeOnCompletion {
            onDismiss()
            then()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        shape = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl),
        containerColor = Color.White,
        scrimColor = Color.Black.copy(alpha = 0.45f),
    ) {
        Column(
            // Tall sheets (a schedule, a form) scroll inside; the sheet itself never grows past the screen.
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xl).padding(bottom = Spacing.l).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
            if (message != null) BodyText(message)
            content(dismiss)
        }
    }
}

/**
 * "Are you sure?" as a sheet: what will happen, one button to do it and one to back out.
 * [destructive] colours the confirm button for actions that can't be undone.
 */
@Composable
fun ConfirmSheet(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    /** A choice that goes with the confirmation, e.g. where a refund goes; shown between the message and the buttons. */
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    AppBottomSheet(onDismiss = onDismiss, title = title, message = message) { dismiss ->
        content?.invoke(this)
        Spacer(Modifier.size(Spacing.xs))
        ButtonPair(
            primaryLabel = confirmLabel,
            onPrimary = { dismiss(onConfirm) },
            secondaryLabel = dismissLabel,
            onSecondary = { dismiss {} },
            destructive = destructive,
        )
    }
}

/** One row of an [ActionSheet]. */
data class SheetAction(
    val label: String,
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * The menu of quick actions a long press opens (on a card or a tab). The sheet closes, then the
 * chosen action runs.
 */
@Composable
fun ActionSheet(title: String?, actions: List<SheetAction>, onDismiss: () -> Unit, message: String? = null) {
    AppBottomSheet(onDismiss = onDismiss, title = title, message = message) { dismiss ->
        Column(Modifier.fillMaxWidth().flat(RoundedCornerShape(Radius.l))) {
            actions.forEachIndexed { i, action ->
                if (i > 0) Hairline(Modifier.padding(horizontal = Spacing.l))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressable(onClick = { dismiss(action.onClick) }, role = Role.Button)
                        .padding(horizontal = Spacing.l, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val color = if (action.destructive) Palette.Danger else Palette.Ink
                    if (action.icon != null) {
                        Icon(action.icon, null, tint = if (action.destructive) Palette.Danger else Palette.Leaf, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(Spacing.m))
                    }
                    Text(action.label, style = MaterialTheme.typography.bodyLarge, color = color, modifier = Modifier.weight(1f))
                }
            }
        }
        AppButton("Close", onClick = { dismiss {} }, kind = ButtonKind.Secondary)
    }
}

/**
 * A change that is sent to a server and can be refused: unlike [ConfirmSheet] it stays open while [busy], shows the
 * refusal in [error] so the person can fix the form and try again, and is closed by its owner once the change is
 * made. [content] holds the form (a reason, an amount).
 */
@Composable
fun FormSheet(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    message: String? = null,
    busy: Boolean = false,
    error: String? = null,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    dismissLabel: String = "Cancel",
    content: @Composable ColumnScope.() -> Unit = {},
) {
    AppBottomSheet(onDismiss = { if (!busy) onDismiss() }, title = title, message = message) {
        content()
        if (error != null) Notice(title = "Not done", message = error, tone = Tone.Negative)
        Spacer(Modifier.size(Spacing.xs))
        ButtonPair(
            primaryLabel = confirmLabel,
            onPrimary = onConfirm,
            secondaryLabel = dismissLabel,
            onSecondary = onDismiss,
            destructive = destructive,
            primaryEnabled = confirmEnabled,
            busy = busy,
        )
    }
}

/**
 * Deleting one's own account, in every app. While [loading] it waits for the check; if anything [blockers] lists has
 * to happen first, it says so and can't be confirmed. Otherwise it lists what is [removed] and what is [kept], and
 * the person types [confirmWord] to unlock the red button.
 */
@Composable
fun DeletionSheet(
    typed: String,
    onTypedChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    blockers: List<String>,
    removed: List<String>,
    kept: List<String>,
    title: String = "Delete your account?",
    confirmWord: String = "DELETE",
    loading: Boolean = false,
    busy: Boolean = false,
    error: String? = null,
) {
    val blocked = blockers.isNotEmpty()
    FormSheet(
        title = title,
        message = if (blocked || loading) null else "This can't be undone.",
        confirmLabel = "Delete account",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        busy = busy,
        error = error,
        destructive = true,
        confirmEnabled = !loading && !blocked && typed.trim() == confirmWord,
        dismissLabel = if (blocked) "Close" else "Keep my account",
    ) {
        when {
            loading -> LoadingState(Modifier.fillMaxWidth().height(120.dp), label = "Checking your account")
            blocked -> Notice("Not yet", "Sort these out first, then try again.", Tone.Warning) {
                Column { blockers.forEach { BulletLine(it) } }
            }
            else -> {
                if (removed.isNotEmpty()) {
                    SectionTitle("Removed")
                    removed.forEach { BulletLine(it) }
                }
                if (kept.isNotEmpty()) {
                    SectionTitle("Kept")
                    kept.forEach { BulletLine(it) }
                }
                AppTextField(
                    value = typed,
                    onValueChange = { onTypedChange(it.uppercase().take(confirmWord.length + 2)) },
                    label = "Type $confirmWord to confirm",
                    enabled = !busy,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                )
            }
        }
    }
}
