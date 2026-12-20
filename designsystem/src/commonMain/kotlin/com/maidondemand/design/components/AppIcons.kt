package com.maidondemand.design.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The icon set of both apps. Screens pick from here so the same idea always has the same icon. */
object AppIcons {
    val Back: ImageVector = Icons.AutoMirrored.Filled.ArrowBack
    val Chevron: ImageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight
    val Logout: ImageVector = Icons.AutoMirrored.Filled.ExitToApp
    val Jobs: ImageVector = Icons.AutoMirrored.Filled.List
    val Book: ImageVector = Icons.Filled.Home
    val Search: ImageVector = Icons.Filled.Search
    val Calendar: ImageVector = Icons.Filled.DateRange
    val Account: ImageVector = Icons.Filled.AccountCircle
    val Developer: ImageVector = Icons.Filled.Build
    val Settings: ImageVector = Icons.Filled.Settings
    val Refresh: ImageVector = Icons.Filled.Refresh
    val Close: ImageVector = Icons.Filled.Close
    val Check: ImageVector = Icons.Filled.Check
    val Done: ImageVector = Icons.Filled.CheckCircle
    val Edit: ImageVector = Icons.Filled.Edit
    val Info: ImageVector = Icons.Filled.Info
    val Warning: ImageVector = Icons.Filled.Warning
    val Lock: ImageVector = Icons.Filled.Lock
    val Place: ImageVector = Icons.Filled.LocationOn
    val Call: ImageVector = Icons.Filled.Call
    val Start: ImageVector = Icons.Filled.PlayArrow
    val Star: ImageVector = Icons.Filled.Star
    val Add: ImageVector = Icons.Filled.Add
    val Share: ImageVector = Icons.Filled.Share
    val Expand: ImageVector = Icons.Filled.KeyboardArrowDown
    val Collapse: ImageVector = Icons.Filled.KeyboardArrowUp
    val Person: ImageVector = Icons.Filled.Person
    val Phone: ImageVector = Icons.Filled.Phone
    val Cart: ImageVector = Icons.Filled.ShoppingCart
    val ThumbUp: ImageVector = Icons.Filled.ThumbUp

    /** The bookings tab: a clipboard with lines. */
    val Bookings: ImageVector by lazy {
        icon(
            "Bookings",
            "M19,3h-4.18C14.4,1.84 13.3,1 12,1c-1.3,0 -2.4,0.84 -2.82,2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V5" +
                "c0,-1.1 -0.9,-2 -2,-2zM12,3c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zM14,17H7v-2h7v2zM17,13H7v-2h10v2z" +
                "M17,9H7V7h10v2z",
        )
    }

    /** A house: the brand mark in the admin portal's side navigation. */
    val Home: ImageVector by lazy { icon("Home", "M10,20v-6h4v6h5v-8h3L12,3L2,12h3v8z") }

    /** An overview: four tiles. */
    val Dashboard: ImageVector by lazy {
        icon("Dashboard", "M3,13h8V3H3v10zM3,21h8v-6H3v6zM13,21h8V11h-8v10zM13,3v6h8V3h-8z")
    }

    /** People: two heads, for lists of professionals or customers. */
    val People: ImageVector by lazy {
        icon(
            "People",
            "M16,11c1.66,0 3,-1.34 3,-3s-1.34,-3 -3,-3c-1.66,0 -3,1.34 -3,3s1.34,3 3,3zM8,11c1.66,0 3,-1.34 3,-3S9.66,5 8,5" +
                "C6.34,5 5,6.34 5,8s1.34,3 3,3zM8,13c-2.33,0 -7,1.17 -7,3.5V19h14v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5zM16,13" +
                "c-0.29,0 -0.62,0.02 -0.97,0.05c1.16,0.84 1.97,1.97 1.97,3.45V19h6v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5z",
        )
    }

    /** History: a clock with a turning arrow, for the audit log. */
    val History: ImageVector by lazy {
        icon(
            "History",
            "M13,3c-4.97,0 -9,4.03 -9,9H1l3.9,3.9L9,12H6c0,-3.87 3.13,-7 7,-7s7,3.13 7,7s-3.13,7 -7,7c-1.93,0 -3.68,-0.79 -4.94,-2.06" +
                "l-1.42,1.42C8.27,19.99 10.51,21 13,21c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9zM12,8v5l4.28,2.54l0.72,-1.21l-3.5,-2.08V8z",
        )
    }

    /** Help and support: a headset. */
    val Help: ImageVector by lazy {
        icon("Help", "M12,3a9,9 0 0,0 -9,9v6a3,3 0 0,0 3,3h2v-8H5v-1a7,7 0 0,1 14,0v1h-3v8h2a3,3 0 0,0 3,-3v-6a9,9 0 0,0 -9,-9z")
    }

    /** Morning: the sun rising over the horizon. */
    val Morning: ImageVector by lazy {
        icon(
            "Morning",
            "M2,18h20v2H2zM7,17a5,5 0 0,1 10,0zM11,5h2v4h-2zM4.2,9.6l1.4,-1.4l2.4,2.4l-1.4,1.4zM16,11l2.4,-2.4l1.4,1.4l-2.4,2.4z",
        )
    }

    /** Afternoon: the full sun. */
    val Afternoon: ImageVector by lazy {
        icon(
            "Afternoon",
            "M8,12a4,4 0 1,0 8,0a4,4 0 1,0 -8,0zM11,1h2v3h-2zM11,20h2v3h-2zM1,11h3v2H1zM20,11h3v2h-3z" +
                "M17.66,4.93l1.41,1.41l-2.12,2.12l-1.41,-1.41zM4.93,6.34l1.41,-1.41l2.12,2.12l-1.41,1.41z" +
                "M15.54,16.95l1.41,-1.41l2.12,2.12l-1.41,1.41zM4.93,17.66l2.12,-2.12l1.41,1.41l-2.12,2.12z",
        )
    }

    /** Evening: a crescent moon. */
    val Evening: ImageVector by lazy { icon("Evening", "M12,3a9,9 0 1,0 9,9a7,7 0 0,1 -9,-9z") }

    /** Safety and trust: a shield. */
    val Shield: ImageVector by lazy { icon("Shield", "M12,2l8,3v6c0,5 -3.4,9.7 -8,11c-4.6,-1.3 -8,-6 -8,-11V5z") }

    /** A camera: taking a visit's photos. */
    val Camera: ImageVector by lazy {
        icon(
            "Camera",
            "M12,15.2a3.2,3.2 0 1,0 0,-6.4a3.2,3.2 0 1,0 0,6.4zM9,2L7.17,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16" +
                "c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5" +
                "s-2.24,5 -5,5z",
        )
    }

    /** Speed: a lightning bolt. */
    val Bolt: ImageVector by lazy { icon("Bolt", "M13,2L4,14h7l-1,8l9,-12h-7z") }

    /** "Use where I am": a crosshair around a dot. */
    val MyLocation: ImageVector by lazy {
        icon(
            "MyLocation",
            "M12,8a4,4 0 1,0 0,8a4,4 0 1,0 0,-8zM20.94,11A8.99,8.99 0 0,0 13,3.06V1h-2v2.06A8.99,8.99 0 0,0 3.06,11H1v2h2.06" +
                "A8.99,8.99 0 0,0 11,20.94V23h2v-2.06A8.99,8.99 0 0,0 20.94,13H23v-2h-2.06zM12,19a7,7 0 1,1 0,-14a7,7 0 1,1 0,14z",
        )
    }

    /** A work address: a briefcase. */
    val Work: ImageVector by lazy {
        icon(
            "Work",
            "M20,6h-4V4c0,-1.11 -0.89,-2 -2,-2h-4c-1.11,0 -2,0.89 -2,2v2H4c-1.11,0 -1.99,0.89 -1.99,2L2,19c0,1.11 0.89,2 2,2h16" +
                "c1.11,0 2,-0.89 2,-2V8c0,-1.11 -0.89,-2 -2,-2zM14,6h-4V4h4v2z",
        )
    }

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black)).build()

    /** A wallet, for the in-app balance. Material's "account balance wallet" outline, drawn here: the core set has none. */
    val Wallet: ImageVector by lazy {
        ImageVector.Builder("Wallet", 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(
                "M21,18v1c0,1.1 -0.9,2 -2,2L5,21c-1.11,0 -2,-0.9 -2,-2L3,5c0,-1.1 0.89,-2 2,-2h14c1.1,0 2,0.9 2,2v1h-9" +
                    "c-1.11,0 -2,0.9 -2,2v8c0,1.1 0.89,2 2,2h9zM12,16h10L22,8L12,8v8zM16,13.5c-0.83,0 -1.5,-0.67 -1.5,-1.5" +
                    "s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z",
            ),
            fill = SolidColor(Color.Black),
        ).build()
    }

    /** A wrapped present: rewards for inviting friends. */
    val Gift: ImageVector by lazy {
        icon(
            "Gift",
            "M20,6h-2.18c0.11,-0.31 0.18,-0.65 0.18,-1 0,-1.66 -1.34,-3 -3,-3 -1.05,0 -1.96,0.54 -2.5,1.35l-0.5,0.67 -0.5,-0.68" +
                "C10.96,2.54 10.05,2 9,2 7.34,2 6,3.34 6,5c0,0.35 0.07,0.69 0.18,1H4c-1.11,0 -1.99,0.89 -1.99,2L2,19c0,1.11 0.89,2 2,2h16" +
                "c1.11,0 2,-0.89 2,-2V8c0,-1.11 -0.89,-2 -2,-2zM15,4c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zM9,4" +
                "c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zM20,19H4v-2h16v2zM20,14H4V8h5.08L7,10.83 8.62,12 11,8.76" +
                "l1,-1.36 1,1.36L15.38,12 17,10.83 14.92,8H20v6z",
        )
    }

    /** A viewfinder's corners with a line across: scanning a card. */
    val Scan: ImageVector by lazy {
        icon("Scan", "M4,4h6v2H6v4H4zM14,4h6v6h-2V6h-4zM4,14h2v4h4v2H4zM18,14h2v6h-6v-2h4zM3,11h18v2H3z")
    }

    /** A payment card. Material's "credit card", drawn here: the core set has none. */
    val PaymentCard: ImageVector by lazy {
        icon("PaymentCard", "M20,4H4c-1.11,0 -2,0.89 -2,2v12c0,1.11 0.89,2 2,2h16c1.11,0 2,-0.89 2,-2V6c0,-1.11 -0.89,-2 -2,-2zM20,18H4v-6h16v6zM20,8H4V6h16v2z")
    }

    /** Take one away: the minus of a stepper. */
    val Remove: ImageVector by lazy { icon("Remove", "M19,13H5v-2h14v2z") }
}
