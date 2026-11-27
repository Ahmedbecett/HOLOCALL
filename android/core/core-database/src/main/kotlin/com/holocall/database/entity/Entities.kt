package com.holocall.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Date

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: String,
    val username: String,
    val email: String,
    val displayName: String?,
    val profileImageKey: String?,
    val avatarPreviewKey: String?,
    val lastUpdated: Date,
)

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val userId: String,
    val username: String,
    val displayName: String?,
    val profileImageKey: String?,
    val avatarPreviewKey: String?,
    val friendshipStatus: String,
    val lastUpdated: Date,
)

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val otherUserId: String,
    val otherUsername: String,
    val otherDisplayName: String?,
    val otherProfileImageKey: String?,
    val lastMessagePreview: String?,
    val lastMessageTime: Date?,
    val unreadCount: Int,
    val lastUpdated: Date,
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val messageType: String,
    val content: String?,
    val mediaKey: String?,
    val sentAt: Date,
    val readAt: Date?,
    val isOutgoing: Boolean,
)

@Entity(tableName = "call_history")
data class CallHistoryEntity(
    @PrimaryKey val id: String,
    val callerId: String,
    val callerName: String,
    val receiverId: String,
    val receiverName: String,
    val callType: String,
    val status: String,
    val startedAt: Date?,
    val endedAt: Date?,
    val duration: Long?,
)

@Entity(tableName = "avatars")
data class AvatarEntity(
    @PrimaryKey val userId: String,
    val modelKey: String?,
    val previewKey: String?,
    val qualityLevel: String,
    val processingStatus: String,
    val lastUpdated: Date,
)
