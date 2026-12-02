package com.holocall.messages.data

data class ConversationItem(
    val id: String,
    val otherUserId: String,
    val otherUserName: String,
    val otherUserProfileImage: String?,
    val lastMessage: String?,
    val lastMessageTime: String?,
    val unreadCount: Int,
    val pinned: Boolean = false,
)
