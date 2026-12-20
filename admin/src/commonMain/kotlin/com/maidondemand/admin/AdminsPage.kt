package com.maidondemand.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminMember
import com.maidondemand.core.admin.AdminRoleOption
import com.maidondemand.core.admin.AdminRole
import com.maidondemand.design.components.ActionSheet
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.DataTable
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.SheetAction
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.TableCell
import com.maidondemand.design.components.TableColumn
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing

/**
 * Admins (owners only): everyone who can sign in to the portal, with their role. Owners add an admin by mobile
 * number, change a role, or remove someone. There is always at least one owner.
 */
@Composable
internal fun AdminsPage(api: AdminApi) {
    val scope = rememberCoroutineScope()
    val model = remember { AdminsModel(api, scope) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val notice by model.notice.collectAsState()
    var picked by remember { mutableStateOf<AdminMember?>(null) }

    PageHeader("Admins", subtitle = "Who can sign in to this portal, and what their role lets them do. Every change goes in the activity log.") {
        RefreshButton(model::refresh)
        SmallButton("Add an admin", onClick = { model.open(AdminsSheet.Add) }, icon = AppIcons.Add)
    }
    PageBody {
        DoneNotice(notice, model::dismissNotice)
        Loaded(data, model::refresh) { team ->
            DataTable(
                columns = listOf(TableColumn("Admin", 2f), TableColumn("Role", 1.2f), TableColumn("Admin since", 1.2f)),
                rows = team.members.map { member ->
                    listOf(
                        TableCell(member.name ?: Labels.mobile(member.mobile), if (member.you) "You" else Labels.mobile(member.mobile)),
                        TableCell(member.roleLabel, tone = if (member.role == AdminRole.OWNER) Tone.Info else Tone.Neutral),
                        TableCell(Labels.dateTime(member.since)),
                    )
                },
                empty = "No admins yet.",
                onRowClick = { index -> picked = team.members[index] },
            )
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                team.roles.forEach { Caption("${it.label}: ${it.description}") }
            }
        }
    }

    picked?.let { member ->
        ActionSheet(
            title = member.name ?: Labels.mobile(member.mobile),
            message = "${member.roleLabel}, ${Labels.mobile(member.mobile)}",
            actions = listOf(
                SheetAction("Change role", AppIcons.Edit) { model.open(AdminsSheet.ChangeRole(member)) },
                SheetAction("Remove from the portal", AppIcons.Remove, destructive = true) { model.open(AdminsSheet.Remove(member)) },
            ),
            onDismiss = { picked = null },
        )
    }
    AdminsSheets(model)
}

@Composable
private fun AdminsSheets(model: AdminsModel) {
    val sheet by model.sheet.collectAsState()
    val form by model.form.collectAsState()
    val roles = model.data.collectAsState().value.valueOrNull?.roles.orEmpty()
    when (val kind = sheet.kind ?: return) {
        AdminsSheet.Add -> FormSheet(
            title = "Add an admin",
            message = "They sign in to the portal with this number and a code sent to it.",
            confirmLabel = "Add admin",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
        ) {
            AppTextField(form.mobile, { v -> model.edit { it.copy(mobile = v) } }, label = "Mobile number", kind = FieldKind.Phone, prefix = "+91 ")
            AppTextField(form.name, { v -> model.edit { it.copy(name = v) } }, label = "Name", kind = FieldKind.Name)
            RolePicker(roles, form.role) { role -> model.edit { it.copy(role = role) } }
        }
        is AdminsSheet.ChangeRole -> FormSheet(
            title = "Change ${kind.member.name ?: Labels.mobile(kind.member.mobile)}'s role",
            message = "It applies to their next click in the portal.",
            confirmLabel = "Change role",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
        ) {
            RolePicker(roles, form.role) { role -> model.edit { it.copy(role = role) } }
        }
        is AdminsSheet.Remove -> FormSheet(
            title = "Remove ${kind.member.name ?: Labels.mobile(kind.member.mobile)}?",
            message = "They're signed out at once and can't sign in to the portal again. What they did stays in the activity log.",
            confirmLabel = "Remove",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
            destructive = true,
            confirmEnabled = model.whyNotRemove(kind.member) == null,
        )
    }
}

@Composable
private fun RolePicker(roles: List<AdminRoleOption>, selected: AdminRole?, onPick: (AdminRole) -> Unit) {
    Caption("Role")
    roles.forEach { option ->
        SelectableCard(option.label, option.description, selected == option.role, { onPick(option.role) })
    }
}
