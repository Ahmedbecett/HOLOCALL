package com.holocall.home.data

data class ContactItem(
    val id: String,
    val username: String,
    val displayName: String?,
    val profileImageKey: String?,
    val avatarPreviewKey: String?,
    val isOnline: Boolean,
    val lastSeenAt: Long?,
)
