package com.afilaxy.app.ui.theme

import androidx.compose.ui.graphics.Color

// Paleta Material 3 a partir do azul #00628F, a mesma do iOS (DesignSystem/AfilaxyColors.swift).
// Todos os pares texto/fundo têm contraste ≥ 4,5:1 (WCAG AA). A paleta anterior usava
// #4A90E2 (3,3:1 com texto branco), verde #2ECC71 (2,1:1) e deixava sem definir as cores
// surfaceVariant, onSurfaceVariant, outline e tertiaryContainer, que caíam no padrão lilás
// e rosa do Material 3.

// ── Tema claro ────────────────────────────────────────────────────────────────
val PrimaryLight = Color(0xFF00628F)
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFFCAE6FF)
val OnPrimaryContainerLight = Color(0xFF001E2F)

val SecondaryLight = Color(0xFF525F74)
val OnSecondaryLight = Color(0xFFFFFFFF)
val SecondaryContainerLight = Color(0xFFD5E3F7)
val OnSecondaryContainerLight = Color(0xFF0F1C2D)

val TertiaryLight = Color(0xFF00657A)
val OnTertiaryLight = Color(0xFFFFFFFF)
val TertiaryContainerLight = Color(0xFFB8EAFF)
val OnTertiaryContainerLight = Color(0xFF001F26)

val ErrorLight = Color(0xFFBA1A1A)
val OnErrorLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFFDAD6)
val OnErrorContainerLight = Color(0xFF410002)

val BackgroundLight = Color(0xFFF8F9FA)
val SurfaceLight = Color(0xFFFFFFFF)
val OnSurfaceLight = Color(0xFF191C1E)
val SurfaceVariantLight = Color(0xFFDDE3EA)
val OnSurfaceVariantLight = Color(0xFF41474D)
val OutlineLight = Color(0xFF72777F)
val OutlineVariantLight = Color(0xFFC2C7CF)
val InversePrimaryLight = Color(0xFF8DCDFF)

// ── Tema escuro ───────────────────────────────────────────────────────────────
val PrimaryDark = Color(0xFF8DCDFF)
val OnPrimaryDark = Color(0xFF003450)
val PrimaryContainerDark = Color(0xFF004B6D)
val OnPrimaryContainerDark = Color(0xFFCAE6FF)

val SecondaryDark = Color(0xFFB9C7DB)
val OnSecondaryDark = Color(0xFF243141)
val SecondaryContainerDark = Color(0xFF3A4759)
val OnSecondaryContainerDark = Color(0xFFD5E3F7)

val TertiaryDark = Color(0xFF5DD5F9)
val OnTertiaryDark = Color(0xFF003641)
val TertiaryContainerDark = Color(0xFF004E5D)
val OnTertiaryContainerDark = Color(0xFFB8EAFF)

val ErrorDark = Color(0xFFFFB4AB)
val OnErrorDark = Color(0xFF690005)
val ErrorContainerDark = Color(0xFF93000A)
val OnErrorContainerDark = Color(0xFFFFDAD6)

val BackgroundDark = Color(0xFF1A1A1A)
val SurfaceDark = Color(0xFF2C2C2C)
val OnSurfaceDark = Color(0xFFE2E2E5)
val SurfaceVariantDark = Color(0xFF41474D)
val OnSurfaceVariantDark = Color(0xFFC1C7CE)
val OutlineDark = Color(0xFF8B9198)
val OutlineVariantDark = Color(0xFF41474D)
val InversePrimaryDark = Color(0xFF00628F)

// Sucesso (fora do esquema do Material 3): "Resolvida" no histórico.
// 5,1:1 sobre branco e 6,9:1 sobre a superfície escura.
val SuccessLight = Color(0xFF2E7D32)
val SuccessDark = Color(0xFF81C784)
