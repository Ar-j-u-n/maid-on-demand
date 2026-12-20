package com.maidondemand.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminArea
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.ActionRow
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SurfaceCard

/**
 * "Devices": the phones signed in to an account, newest use first, each with its app, system and last use, and a
 * Sign out for admins who may change customers. Shown on a customer's and a professional's page.
 */
@Composable
internal fun DevicesCard(api: AdminApi, accountId: String) {
    val scope = rememberCoroutineScope()
    val model = remember(accountId) { DevicesModel(api, scope, accountId) }
    LaunchedEffect(model) { model.refresh() }
    val data by model.data.collectAsState()
    val notice by model.notice.collectAsState()
    val mayChange = canChange(AdminArea.CUSTOMERS)
    SurfaceCard {
        SectionTitle("Devices")
        DoneNotice(notice, model::dismissNotice)
        when (val loaded = data) {
            Load.Loading -> LoadingState()
            is Load.Failed -> Caption("Can't load them. ${loaded.message}")
            is Load.Ready -> {
                if (loaded.value.isEmpty()) Caption("Not signed in anywhere.")
                loaded.value.forEach { device ->
                    ActionRow(
                        title = Labels.deviceName(device),
                        subtitle = Labels.deviceDetail(device),
                        icon = AppIcons.Phone,
                        actionLabel = "Sign out".takeIf { mayChange },
                        onAction = { model.askToSignOut(device) }.takeIf { mayChange },
                    )
                }
            }
        }
    }
    DeviceSheet(model)
}

@Composable
private fun DeviceSheet(model: DevicesModel) {
    val sheet by model.sheet.collectAsState()
    val device = sheet.kind ?: return
    FormSheet(
        title = "Sign out on ${Labels.deviceName(device)}?",
        message = "The app on it stops working until they sign in again with a code. Their other phones stay signed in.",
        confirmLabel = "Sign out",
        onConfirm = model::confirm,
        onDismiss = model::close,
        busy = sheet.busy,
        error = sheet.error,
        destructive = true,
    )
}
