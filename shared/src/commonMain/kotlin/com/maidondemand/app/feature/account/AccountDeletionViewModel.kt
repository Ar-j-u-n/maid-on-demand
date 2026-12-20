package com.maidondemand.app.feature.account

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.maidondemand.app.ui.words
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.DELETE_CONFIRM_WORD
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.store.RelationshipApi
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import com.maidondemand.design.components.DeletionSheet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccountDeletionState(
    val open: Boolean = false,
    val check: Load<DeletionCheck> = Load.Loading,
    val typed: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    /** The account is gone and the session forgotten: time to leave for sign-in. */
    val deleted: Boolean = false,
) {
    val canDelete: Boolean
        get() = !busy && typed.trim() == DELETE_CONFIRM_WORD && check.valueOrNull?.allowed == true
}

/**
 * Deleting the customer's own account. The server says what is removed, what is kept (bills, for the law) and what
 * has to happen first (visits still to come, Money left, Pass visits left); the customer types DELETE to confirm.
 * [signOut] forgets the session on this phone: the server has already ended it everywhere.
 */
class AccountDeletionViewModel(private val api: RelationshipApi, private val signOut: () -> Unit) : ViewModel() {
    private val _state = MutableStateFlow(AccountDeletionState())
    val state: StateFlow<AccountDeletionState> = _state.asStateFlow()

    fun open() {
        _state.value = AccountDeletionState(open = true)
        viewModelScope.launch {
            val check = try {
                Load.Ready(api.deletionCheck())
            } catch (e: ApiError) {
                Load.Failed(e)
            }
            _state.update { if (it.open) it.copy(check = check) else it }
        }
    }

    fun setTyped(value: String) = _state.update { it.copy(typed = value, error = null) }

    fun close() {
        if (!_state.value.busy) _state.value = AccountDeletionState()
    }

    /** Double-tap safe: deletes once, then signs out. */
    fun delete() {
        if (!_state.value.canDelete) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                api.deleteAccount()
                signOut()
                _state.value = AccountDeletionState(deleted = true)
            } catch (e: ApiError) {
                _state.update { it.copy(busy = false, error = e.userMessage()) }
            }
        }
    }
}

/** The "Delete account" sheet: blockers, what goes and what stays, then type DELETE. */
@Composable
internal fun AccountDeletionSheet(viewModel: AccountDeletionViewModel) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.open) return
    val check = state.check
    DeletionSheet(
        typed = state.typed,
        onTypedChange = viewModel::setTyped,
        onConfirm = viewModel::delete,
        onDismiss = viewModel::close,
        blockers = when (check) {
            is Load.Ready -> check.value.blockers
            is Load.Failed -> listOf(check.message)
            Load.Loading -> emptyList()
        },
        removed = check.valueOrNull?.removed.orEmpty(),
        kept = check.valueOrNull?.kept.orEmpty(),
        title = t["account.delete.title"],
        confirmWord = DELETE_CONFIRM_WORD,
        loading = check is Load.Loading,
        busy = state.busy,
        error = state.error,
    )
}
