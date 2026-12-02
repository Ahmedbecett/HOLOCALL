package com.holocall.app.presentation.navigation.route

/**
 * Main application routes.
 */
sealed class MainRoutes(val route: String) {
    data object Home : MainRoutes("home")
    data object Contacts : MainRoutes("contacts")
    data object AddFriend : MainRoutes("add_friend")
    data object FriendRequests : MainRoutes("friend_requests")
    data object Moments : MainRoutes("moments")
    data object Calls : MainRoutes("calls")
    data object Messages : MainRoutes("messages")
    data object Chat : MainRoutes("chat/{conversationId}/{peerId}/{peerName}") {
        fun create(conversationId: String, peerId: String, peerName: String): String =
            "chat/$conversationId/$peerId/${android.net.Uri.encode(peerName)}"
    }
    data object Profile : MainRoutes("profile")
    data object Settings : MainRoutes("settings")
    data object Devices : MainRoutes("devices")
    data object Blocked : MainRoutes("blocked")
    data object AvatarCreation : MainRoutes("avatar_creation")
    data object AvatarCustomization : MainRoutes("avatar_customization")
    data object AvatarPreview : MainRoutes("avatar_preview")
}
