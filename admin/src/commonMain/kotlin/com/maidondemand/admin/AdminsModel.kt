package com.maidondemand.admin

import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminMember
import com.maidondemand.core.admin.AdminRole
import com.maidondemand.core.admin.AdminTeam
import com.maidondemand.core.input.Validation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Which sheet is open on the Admins page, and for whom. */
sealed interface AdminsSheet {
    data object Add : AdminsSheet
    data class ChangeRole(val member: AdminMember) : AdminsSheet
    data class Remove(val member: AdminMember) : AdminsSheet
}

/** What the add and change-role sheets hold while the owner types. */
data class AdminForm(val mobile: String = "", val name: String = "", val role: AdminRole? = null) {
    fun problem(adding: Boolean): String? = when {
        adding && Validation.normalizeMobile(mobile) == null -> "Enter a 10-digit mobile number."
        adding && name.trim().length < 2 -> "Enter their name."
        role == null -> "Pick a role."
        else -> null
    }
}

/**
 * The Admins page (owners only): who can sign in to the portal and with which role. The server keeps at least one
 * owner and refuses removing yourself; this only says so before asking.
 */
class AdminsModel(private val api: AdminApi, scope: CoroutineScope) : PageModel<AdminTeam>(scope) {
    private val _sheet = MutableStateFlow(SheetState<AdminsSheet>())
    val sheet: StateFlow<SheetState<AdminsSheet>> = _sheet.asStateFlow()
    private val _form = MutableStateFlow(AdminForm())
    val form: StateFlow<AdminForm> = _form.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    override suspend fun fetch() = api.admins()

    /** Whether [member] can be removed: never yourself, never the last owner. Null if they can, else why not. */
    fun whyNotRemove(member: AdminMember): String? = when {
        member.you -> "You can't remove yourself. Ask another owner."
        member.role == AdminRole.OWNER && (data.value.valueOrNull?.owners ?: 0) <= 1 -> "They're the only owner. Make someone else an owner first."
        else -> null
    }

    fun open(kind: AdminsSheet) {
        _form.value = when (kind) {
            AdminsSheet.Add -> AdminForm()
            is AdminsSheet.ChangeRole -> AdminForm(role = kind.member.role)
            is AdminsSheet.Remove -> AdminForm()
        }
        _sheet.value = SheetState(kind, error = (kind as? AdminsSheet.Remove)?.member?.let(::whyNotRemove))
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun edit(change: (AdminForm) -> AdminForm) {
        _form.update(change)
        _sheet.update { it.copy(error = null) }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    fun confirm() {
        val kind = _sheet.value.kind ?: return
        val form = _form.value
        val problem = when (kind) {
            AdminsSheet.Add -> form.problem(adding = true)
            is AdminsSheet.ChangeRole -> form.problem(adding = false)
                ?: "They already have the ${roleLabel(kind.member.role)} role.".takeIf { form.role == kind.member.role }
            is AdminsSheet.Remove -> whyNotRemove(kind.member)
        }
        if (problem != null) {
            _sheet.update { it.copy(error = problem) }
            return
        }
        scope.submit(_sheet, _notice) {
            val message = when (kind) {
                AdminsSheet.Add -> {
                    val added = api.addAdmin(form.mobile, form.name.trim(), form.role!!)
                    "${added.name ?: Labels.mobile(added.mobile)} can sign in now, with the ${roleLabel(added.role)} role."
                }
                is AdminsSheet.ChangeRole -> {
                    val changed = api.changeAdminRole(kind.member.accountId, form.role!!)
                    "${changed.name ?: Labels.mobile(changed.mobile)} has the ${roleLabel(changed.role)} role now."
                }
                is AdminsSheet.Remove -> {
                    api.removeAdmin(kind.member.accountId)
                    "${kind.member.name ?: Labels.mobile(kind.member.mobile)} can't sign in to the portal any more."
                }
            }
            show(api.admins())
            message
        }
    }

    private fun roleLabel(role: AdminRole): String =
        data.value.valueOrNull?.roles?.firstOrNull { it.role == role }?.label ?: role.name.lowercase().replaceFirstChar { it.uppercase() }
}
