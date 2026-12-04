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

    /** SYSTEM A — HOLOCALL AI digital human (separate from real contacts). */
    data object AiCompanion : MainRoutes("ai_companion")
    data object Calls : MainRoutes("calls")
    data object Messages : MainRoutes("messages")
    data object Chat : MainRoutes("chat/{conversationId}?peerId={peerId}&peerName={peerName}") {
        /** Optional peer fields live in query params so empty names/IDs never create blank path segments. */
        fun create(conversationId: String, peerId: String, peerName: String): String {
            val query = buildList {
                if (peerId.isNotBlank()) add("peerId=${android.net.Uri.encode(peerId)}")
                if (peerName.isNotBlank()) add("peerName=${android.net.Uri.encode(peerName)}")
            }.joinToString("&")
            return "chat/${android.net.Uri.encode(conversationId)}" + if (query.isEmpty()) "" else "?$query"
        }
    }
    data object Profile : MainRoutes("profile")
    data object PublicProfile : MainRoutes("public_profile/{userId}") {
        fun create(userId: String): String = "public_profile/${android.net.Uri.encode(userId)}"
    }
    data object Settings : MainRoutes("settings")
    data object Devices : MainRoutes("devices")
    data object Blocked : MainRoutes("blocked")
    // Legal / informational pages (real screens, not placeholders).
    data object PrivacyPolicy : MainRoutes("privacy_policy")
    data object Terms : MainRoutes("terms")
    data object Help : MainRoutes("help")
    data object About : MainRoutes("about")
    data object AvatarCreation : MainRoutes("avatar_creation")
    data object AvatarCustomization : MainRoutes("avatar_customization")
    data object AvatarPreview : MainRoutes("avatar_preview")
}
