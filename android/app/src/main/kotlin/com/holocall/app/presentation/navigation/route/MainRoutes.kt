package com.holocall.app.presentation.navigation.route

/**
 * Main application routes.
 */
sealed class MainRoutes(val route: String) {
    data object Home : MainRoutes("home")
    data object Contacts : MainRoutes("contacts")
    data object Calls : MainRoutes("calls")
    data object Messages : MainRoutes("messages")
    data object Profile : MainRoutes("profile")
    data object Settings : MainRoutes("settings")
    data object AvatarCreation : MainRoutes("avatar_creation")
    data object AvatarCustomization : MainRoutes("avatar_customization")
    data object AvatarPreview : MainRoutes("avatar_preview")
}
