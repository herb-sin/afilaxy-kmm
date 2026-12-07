package com.afilaxy.app.navigation

object AppRoutes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val CONSENT = "consent"
    const val HOME = "home"
    const val EMERGENCY = "emergency"
    const val EMERGENCY_REQUEST = "emergency_request"
    const val EMERGENCY_RESPONSE = "emergency_response/{emergencyId}"
    const val CHAT = "chat/{emergencyId}"
    const val PROFILE = "profile"
    const val HISTORY = "history"
    const val TERMS = "terms"
    const val PRIVACY = "privacy"
    const val ABOUT = "about"

    const val AUTOCUIDADO = "autocuidado"
    const val PORTAL = "portal"
    const val CRM_LOOKUP = "crm_lookup"
    const val MAP = "map"
    const val MAP_PHARMACY = "map_pharmacy"
    const val HELP = "help"
    const val HEALTH_REPORT = "health_report"
    const val EXPORT_DATA = "export_data"
    const val DELETE_ACCOUNT = "delete_account"
    const val SETTINGS = "settings"
    const val ACT_TEST = "act_test"
    const val ACT_HISTORY = "act_history"
    const val INHALER_GUIDE = "inhaler_guide"

    const val NAVIGATION = "navigation/{lat}/{lng}/{name}"

    // Rotas sem tela de configurações dedicada — usadas como strings no NavGraph
    const val EMAIL_VERIFICATION = "email_verification"
    // "quick" é query arg opcional (nullable + default null): rotas sem quick
    // ("check_in/MORNING") continuam casando com o padrão.
    const val CHECK_IN = "check_in/{type}?quick={quick}"

    fun checkIn(type: String, quick: Boolean? = null) =
        if (quick == null) "check_in/$type" else "check_in/$type?quick=$quick"

    fun emergencyResponse(emergencyId: String) = "emergency_response/$emergencyId"
    fun chat(emergencyId: String) = "chat/$emergencyId"

    fun navigation(lat: Double, lng: Double, name: String) =
        "navigation/$lat/$lng/${android.net.Uri.encode(name)}"
}
