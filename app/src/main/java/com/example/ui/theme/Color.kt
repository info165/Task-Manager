package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Clean Modern Corporate Light-First Palette
val CorporateBlue = Color(0xFF1D4ED8)
val CorporateBlueDark = Color(0xFF1E40AF)
val CorporateBlueContainer = Color(0xFFEFF6FF)
val OnCorporateBlueContainer = Color(0xFF1E3A8A)

val NavyDarkNav = Color(0xFF142A4B)
val NavyNavSelected = Color(0xFF1E3A5F)
val NavyNavText = Color(0xFFE2E8F0)

val CobaltPrimary = CorporateBlue
val CobaltDark = CorporateBlueDark
val CobaltContainer = CorporateBlueContainer
val OnCobaltContainer = OnCorporateBlueContainer

val SkySecondary = Color(0xFF0284C7)
val SkyContainer = Color(0xFFE0F2FE)
val OnSkyContainer = Color(0xFF0C4A6E)

val SlateTertiary = Color(0xFF64748B)
val SlateContainer = Color(0xFFF1F5F9)

// Light Mode Surfaces & Typography (Section 8)
val SurfaceCanvas = Color(0xFFF7F9FC)
val SurfaceWhite = Color(0xFFFFFFFF)
val SurfaceSubtle = Color(0xFFF1F5F9)
val OutlineBorder = Color(0xFFCBD5E1)
val OutlineSubtle = Color(0xFFE2E8F0)

val InkPrimary = Color(0xFF183153)
val InkSecondary = Color(0xFF64748B)
val InkMuted = Color(0xFF94A3B8)

// Dark Mode Tokens (Optional Setting)
val DarkSurfaceCanvas = Color(0xFF0B1324)
val DarkSurfaceCard = Color(0xFF131F36)
val DarkSurfaceElevated = Color(0xFF1C2B47)
val DarkCobaltPrimary = Color(0xFF60A5FA)
val DarkCobaltContainer = Color(0xFF1E3A8A)

// Exact 7 Operational Task Status Semantic Palettes (Accessible Contrast)
val StatusOverdue = Color(0xFFDC2626)
val StatusOverdueText = Color(0xFF991B1B)
val StatusOverdueContainer = Color(0xFFFEF2F2)
val StatusOverdueBorder = Color(0xFFFCA5A5)

val StatusBlocked = Color(0xFFEA580C)
val StatusBlockedContainer = Color(0xFFFFF7ED)

val StatusDueToday = Color(0xFFD97706)
val StatusDueTodayText = Color(0xFF92400E)
val StatusDueTodayContainer = Color(0xFFFFFBEB)
val StatusDueTodayBorder = Color(0xFFFDE68A)

val StatusAssigned = Color(0xFF2563EB)
val StatusAssignedText = Color(0xFF1E40AF)
val StatusAssignedContainer = Color(0xFFEFF6FF)
val StatusAssignedBorder = Color(0xFFBFDBFE)

val StatusAccepted = Color(0xFF4F46E5)
val StatusAcceptedContainer = Color(0xFFEEF2FF)

val StatusInProgress = Color(0xFF0D9488)
val StatusInProgressContainer = Color(0xFFF0FDFA)

val StatusCompleted = Color(0xFF16A34A)
val StatusCompletedContainer = Color(0xFFF0FDF4)

// Compatibility Aliases
val StatusSuccess = StatusCompleted
val StatusSuccessContainer = StatusCompletedContainer
val StatusWarning = StatusDueToday
val StatusWarningContainer = StatusDueTodayContainer
val StatusDanger = StatusOverdue
val StatusDangerContainer = StatusOverdueContainer
val StatusInfo = StatusAssigned
val StatusInfoContainer = StatusAssignedContainer
val StatusPurple = StatusAccepted
val StatusPurpleContainer = StatusAcceptedContainer
