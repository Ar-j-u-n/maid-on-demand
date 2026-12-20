package com.maidondemand.admin

import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.SignedInDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phones signed in to one account, on a customer's or a professional's page, and signing one out. The sheet's
 * kind is the device being signed out.
 */
class DevicesModel(private val api: AdminApi, scope: CoroutineScope, private val accountId: String) :
    PageModel<List<SignedInDevice>>(scope) {
    private val _sheet = MutableStateFlow(SheetState<SignedInDevice>())
    val sheet: StateFlow<SheetState<SignedInDevice>> = _sheet.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    override suspend fun fetch() = api.devices(accountId)

    /** Opens the "sign out this phone?" sheet. */
    fun askToSignOut(device: SignedInDevice) {
        _sheet.value = SheetState(device)
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun dismissNotice() {
        _notice.value = null
    }

    fun confirm() {
        val device = _sheet.value.kind ?: return
        scope.submit(_sheet, _notice) {
            show(api.signOutDevice(accountId, device.id))
            "Signed out on ${Labels.deviceName(device)}. They need to sign in again on it."
        }
    }
}
