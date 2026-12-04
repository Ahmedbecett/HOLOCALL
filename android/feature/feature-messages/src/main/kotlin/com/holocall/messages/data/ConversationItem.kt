package com.holocall.messages.data

data class ConversationItem(
    val id: String,
    val otherUserId: String,
    val otherUserName: String,
    val otherUserProfileImage: String?,
    /** Friendly preview already mapped (📷 Photo / 🎤 Voice / text). */
    val lastMessage: String?,
    val lastMessageTime: String?,
    val unreadCount: Int,
    val pinned: Boolean = false,
    val isOnline: Boolean = false,
    /** True when [otherUserName] is a nickname the user set, not the real name. */
    val nameIsNickname: Boolean = false,
)
