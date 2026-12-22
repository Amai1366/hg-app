// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.kit

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class CampusIconStyle { Outlined, Filled }

/** Draws a service or action icon. Use null for decoration; label standalone controls at the call site. */
@Composable
fun CampusIcon(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalContentColor.current,
    contentDescription: String? = null,
    style: CampusIconStyle = CampusIconStyle.Outlined,
) {
    Icon(
        imageVector = campusIconVector(name, style == CampusIconStyle.Filled),
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        tint = tint,
    )
}

// Only semantic identifiers come from the app. Vector geometry is provided by AndroidX
// Material Icons (Apache-2.0), not bundled from another icon pack.
private fun campusIconVector(name: String, filled: Boolean): ImageVector = when (name) {
    "arrow-up" -> if (filled) Icons.Filled.ArrowUpward else Icons.Outlined.ArrowUpward
    "award" -> if (filled) Icons.Filled.WorkspacePremium else Icons.Outlined.WorkspacePremium
    "bell" -> if (filled) Icons.Filled.Notifications else Icons.Outlined.Notifications
    "bell-ring" -> if (filled) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsActive
    "book-open" -> if (filled) Icons.AutoMirrored.Filled.MenuBook else Icons.AutoMirrored.Outlined.MenuBook
    "building-2" -> if (filled) Icons.Filled.Apartment else Icons.Outlined.Apartment
    "calendar-check-2" -> if (filled) Icons.Filled.EventAvailable else Icons.Outlined.EventAvailable
    "calendar-days" -> if (filled) Icons.Filled.CalendarMonth else Icons.Outlined.CalendarMonth
    "calendar-range" -> if (filled) Icons.Filled.DateRange else Icons.Outlined.DateRange
    "chart-no-axes-column-increasing" -> if (filled) Icons.Filled.Leaderboard else Icons.Outlined.Leaderboard
    "chevron-down" -> if (filled) Icons.Filled.ExpandMore else Icons.Outlined.ExpandMore
    "chevron-left" -> if (filled) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Outlined.KeyboardArrowLeft
    "chevron-right" -> if (filled) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Outlined.KeyboardArrowRight
    "chevron-up" -> if (filled) Icons.Filled.ExpandLess else Icons.Outlined.ExpandLess
    "circle-alert" -> if (filled) Icons.Filled.Error else Icons.Outlined.Error
    "circle-help" -> if (filled) Icons.AutoMirrored.Filled.HelpOutline else Icons.AutoMirrored.Outlined.HelpOutline
    "circle-slash" -> if (filled) Icons.Filled.Block else Icons.Outlined.Block
    "clipboard-check" -> if (filled) Icons.Filled.AssignmentTurnedIn else Icons.Outlined.AssignmentTurnedIn
    "clock" -> if (filled) Icons.Filled.Schedule else Icons.Outlined.Schedule
    "copy" -> if (filled) Icons.Filled.ContentCopy else Icons.Outlined.ContentCopy
    "credit-card" -> if (filled) Icons.Filled.CreditCard else Icons.Outlined.CreditCard
    "database" -> if (filled) Icons.Filled.Storage else Icons.Outlined.Storage
    "door-open" -> if (filled) Icons.Filled.MeetingRoom else Icons.Outlined.MeetingRoom
    "ellipsis" -> if (filled) Icons.Filled.MoreHoriz else Icons.Outlined.MoreHoriz
    "external-link" -> if (filled) Icons.AutoMirrored.Filled.OpenInNew else Icons.AutoMirrored.Outlined.OpenInNew
    "eye" -> if (filled) Icons.Filled.Visibility else Icons.Outlined.Visibility
    "eye-off" -> if (filled) Icons.Filled.VisibilityOff else Icons.Outlined.VisibilityOff
    "flask-conical" -> if (filled) Icons.Filled.Science else Icons.Outlined.Science
    "graduation-cap" -> if (filled) Icons.Filled.School else Icons.Outlined.School
    "house" -> if (filled) Icons.Filled.Home else Icons.Outlined.Home
    "inbox" -> if (filled) Icons.Filled.Inbox else Icons.Outlined.Inbox
    "info" -> if (filled) Icons.Filled.Info else Icons.Outlined.Info
    "layout-grid" -> if (filled) Icons.Filled.GridView else Icons.Outlined.GridView
    "list" -> if (filled) Icons.AutoMirrored.Filled.List else Icons.AutoMirrored.Outlined.List
    "list-checks" -> if (filled) Icons.Filled.Checklist else Icons.Outlined.Checklist
    "lock-keyhole" -> if (filled) Icons.Filled.Lock else Icons.Outlined.Lock
    "map-pin" -> if (filled) Icons.Filled.Place else Icons.Outlined.Place
    "message-square" -> if (filled) Icons.Filled.ChatBubbleOutline else Icons.Outlined.ChatBubbleOutline
    "network" -> if (filled) Icons.Filled.AccountTree else Icons.Outlined.AccountTree
    "package" -> if (filled) Icons.Filled.Inventory2 else Icons.Outlined.Inventory2
    "package-check" -> if (filled) Icons.Filled.Inventory else Icons.Outlined.Inventory
    "palette" -> if (filled) Icons.Filled.ColorLens else Icons.Outlined.ColorLens
    "pencil" -> if (filled) Icons.Filled.Edit else Icons.Outlined.Edit
    "plus" -> if (filled) Icons.Filled.Add else Icons.Outlined.Add
    "qr-code" -> if (filled) Icons.Filled.QrCode else Icons.Outlined.QrCode
    "refresh-cw", "rotate-cw" -> if (filled) Icons.Filled.Refresh else Icons.Outlined.Refresh
    "search" -> if (filled) Icons.Filled.Search else Icons.Outlined.Search
    "shield-check" -> if (filled) Icons.Filled.VerifiedUser else Icons.Outlined.VerifiedUser
    "sliders-horizontal" -> if (filled) Icons.Filled.Tune else Icons.Outlined.Tune
    "sparkles" -> if (filled) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome
    "square-pen" -> if (filled) Icons.Filled.EditNote else Icons.Outlined.EditNote
    "star" -> if (filled) Icons.Filled.Star else Icons.Outlined.Star
    "stethoscope" -> if (filled) Icons.Filled.MedicalServices else Icons.Outlined.MedicalServices
    "trash-2" -> if (filled) Icons.Filled.DeleteOutline else Icons.Outlined.DeleteOutline
    "trending-up" -> if (filled) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Outlined.TrendingUp
    "triangle-alert" -> if (filled) Icons.Filled.ReportProblem else Icons.Outlined.ReportProblem
    "trophy" -> if (filled) Icons.Filled.EmojiEvents else Icons.Outlined.EmojiEvents
    "user-round" -> if (filled) Icons.Filled.Person else Icons.Outlined.Person
    "zap" -> if (filled) Icons.Filled.Bolt else Icons.Outlined.Bolt
    // Default service icon, also used when a remote menu entry has no known category.
    else -> if (filled) Icons.Filled.Apps else Icons.Outlined.Apps
}
