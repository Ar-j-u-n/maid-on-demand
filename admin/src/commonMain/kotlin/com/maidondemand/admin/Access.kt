package com.maidondemand.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminArea
import com.maidondemand.core.admin.AdminMe
import kotlinx.coroutines.CoroutineScope

/*
 * What the signed-in admin's role allows, for the portal to show only the pages and actions they can use. The server
 * decides (every admin route is guarded by area); this only keeps refused buttons off the screen.
 */

/** The signed-in admin, provided by the workspace once `/admin/me` has answered. Null shows no actions. */
val LocalAdminMe = staticCompositionLocalOf<AdminMe?> { null }

/** The signed-in admin can make changes in [area]. */
@Composable
internal fun canChange(area: AdminArea): Boolean = LocalAdminMe.current?.canChange(area) == true

/** The signed-in admin can see [area]. */
@Composable
internal fun canRead(area: AdminArea): Boolean = LocalAdminMe.current?.canRead(area) == true

/** The area the server guards each section's data under. */
val Section.area: AdminArea
    get() = when (this) {
        Section.Dashboard, Section.Activity -> AdminArea.GENERAL
        Section.Partners -> AdminArea.PROFESSIONALS
        Section.Customers -> AdminArea.CUSTOMERS
        Section.Bookings -> AdminArea.BOOKINGS
        Section.Catalogue -> AdminArea.CATALOGUE
        Section.Coupons -> AdminArea.COUPONS
        Section.Support -> AdminArea.SUPPORT_CASES
        Section.GiftCards -> AdminArea.MONEY
        Section.Rules -> AdminArea.RULES
        Section.Admins -> AdminArea.ADMINS
    }

/** The sections [this] admin can open, in the side navigation's order. */
fun AdminMe.sections(): List<Section> = Section.entries.filter { canRead(it.area) }

/** Who is signed in and what their role allows. */
class MeModel(private val api: AdminApi, scope: CoroutineScope) : PageModel<AdminMe>(scope) {
    override suspend fun fetch() = api.me()
}
