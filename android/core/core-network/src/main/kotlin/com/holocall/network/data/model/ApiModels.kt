package com.holocall.network.data.model

import com.google.gson.annotations.SerializedName

// ============================================
// Common
// ============================================

data class ApiResponse<T>(
    @SerializedName("success") val success: Boolean,
    @SerializedName("data") val data: T?,
    @SerializedName("error") val error: ApiError?,
    @SerializedName("requestId") val requestId: String?,
    @SerializedName("timestamp") val timestamp: String?,
)

data class ApiError(
    @SerializedName("code") val code: String?,
    @SerializedName("message") val message: List<String>?,
    @SerializedName("statusCode") val statusCode: Int?,
)

data class PaginatedResponse<T>(
    @SerializedName("items") val items: List<T>,
    @SerializedName("meta") val meta: PaginationMeta,
)

data class PaginationMeta(
    @SerializedName("total") val total: Int,
    @SerializedName("page") val page: Int,
    @SerializedName("limit") val limit: Int,
    @SerializedName("totalPages") val totalPages: Int,
    @SerializedName("hasNextPage") val hasNextPage: Boolean,
    @SerializedName("hasPreviousPage") val hasPreviousPage: Boolean,
)

// ============================================
// Auth
// ============================================

data class RegisterRequest(
    @SerializedName("username") val username: String,
    @SerializedName("email") val email: String,
    @SerializedName("password") val password: String,
    @SerializedName("displayName") val displayName: String?,
    @SerializedName("dateOfBirth") val dateOfBirth: String?,
    @SerializedName("language") val language: String?,
)

data class LoginRequest(
    @SerializedName("email") val email: String,
    @SerializedName("password") val password: String,
)

data class LogoutRequest(
    @SerializedName("deviceId") val deviceId: String?,
)

data class RefreshTokenRequest(
    @SerializedName("refreshToken") val refreshToken: String,
    @SerializedName("userId") val userId: String,
)

data class AuthResponse(
    @SerializedName("accessToken") val accessToken: String,
    @SerializedName("refreshToken") val refreshToken: String,
    @SerializedName("expiresIn") val expiresIn: String,
)

// ============================================
// Users
// ============================================

data class UpdateUserRequest(
    @SerializedName("username") val username: String?,
    @SerializedName("displayName") val displayName: String?,
)

data class UserResponse(
    @SerializedName("id") val id: String,
    @SerializedName("username") val username: String,
    @SerializedName("email") val email: String,
    @SerializedName("displayName") val displayName: String?,
    @SerializedName("accountStatus") val accountStatus: String,
    @SerializedName("profile") val profile: ProfileResponse?,
    @SerializedName("avatar") val avatar: AvatarSummary?,
)

data class AvatarSummary(
    @SerializedName("previewStorageKey") val previewStorageKey: String?,
    @SerializedName("processingStatus") val processingStatus: String?,
)

// ============================================
// Profiles
// ============================================

data class ProfileResponse(
    @SerializedName("id") val id: String,
    @SerializedName("userId") val userId: String,
    @SerializedName("bio") val bio: String?,
    @SerializedName("profileImageKey") val profileImageKey: String?,
    @SerializedName("countryCode") val countryCode: String?,
    @SerializedName("language") val language: String?,
    @SerializedName("privacySettings") val privacySettings: Map<String, Any>?,
)

data class UpdateProfileRequest(
    @SerializedName("bio") val bio: String?,
    @SerializedName("countryCode") val countryCode: String?,
    @SerializedName("language") val language: String?,
    @SerializedName("privacySettings") val privacySettings: Map<String, Any>?,
)

// ============================================
// Contacts
// ============================================

data class ContactResponse(
    @SerializedName("id") val id: String,
    @SerializedName("username") val username: String,
    @SerializedName("displayName") val displayName: String?,
    @SerializedName("profile") val profile: ContactProfile?,
    @SerializedName("avatar") val avatar: AvatarSummary?,
)

data class ContactProfile(
    @SerializedName("profileImageKey") val profileImageKey: String?,
)

data class SendFriendRequestRequest(
    @SerializedName("userId") val userId: String,
)

data class FriendRequestResponse(
    @SerializedName("id") val id: String,
    @SerializedName("requester") val requester: ContactResponse,
    @SerializedName("status") val status: String,
    @SerializedName("createdAt") val createdAt: String,
)

data class FriendshipResponse(
    @SerializedName("id") val id: String,
    @SerializedName("requesterId") val requesterId: String,
    @SerializedName("receiverId") val receiverId: String,
    @SerializedName("status") val status: String,
)

// ============================================
// Avatars
// ============================================

data class AvatarResponse(
    @SerializedName("id") val id: String,
    @SerializedName("userId") val userId: String,
    @SerializedName("modelStorageKey") val modelStorageKey: String?,
    @SerializedName("previewStorageKey") val previewStorageKey: String?,
    @SerializedName("modelVersion") val modelVersion: String?,
    @SerializedName("qualityLevel") val qualityLevel: String,
    @SerializedName("processingStatus") val processingStatus: String,
    @SerializedName("isTemporary") val isTemporary: Boolean,
)

data class CreateAvatarJobRequest(
    @SerializedName("inputFileKeys") val inputFileKeys: List<String>,
    @SerializedName("qualityLevel") val qualityLevel: String?,
    @SerializedName("consentVersion") val consentVersion: String,
)

data class AvatarJobResponse(
    @SerializedName("id") val id: String,
    @SerializedName("jobStatus") val jobStatus: String,
    @SerializedName("errorCode") val errorCode: String?,
    @SerializedName("errorMessage") val errorMessage: String?,
    @SerializedName("startedAt") val startedAt: String?,
    @SerializedName("completedAt") val completedAt: String?,
)

data class UpdateQualityRequest(
    @SerializedName("qualityLevel") val qualityLevel: String,
)

// ============================================
// Calls
// ============================================

data class CreateCallRequest(
    @SerializedName("receiverId") val receiverId: String,
    @SerializedName("callType") val callType: String,
)

data class CallResponse(
    @SerializedName("callId") val callId: String,
    @SerializedName("sessionId") val sessionId: String,
    @SerializedName("sessionToken") val sessionToken: String,
    @SerializedName("callType") val callType: String,
    @SerializedName("status") val status: String,
)

data class AcceptCallResponse(
    @SerializedName("callId") val callId: String,
    @SerializedName("status") val status: String,
    @SerializedName("answeredAt") val answeredAt: String,
)

data class CallHistoryResponse(
    @SerializedName("id") val id: String,
    @SerializedName("caller") val caller: CallUser,
    @SerializedName("receiver") val receiver: CallUser,
    @SerializedName("callType") val callType: String,
    @SerializedName("status") val status: String,
    @SerializedName("startedAt") val startedAt: String?,
    @SerializedName("endedAt") val endedAt: String?,
    @SerializedName("createdAt") val createdAt: String,
)

data class CallUser(
    @SerializedName("id") val id: String,
    @SerializedName("username") val username: String,
    @SerializedName("displayName") val displayName: String?,
)

// ============================================
// Messages
// ============================================

data class CreateConversationRequest(
    @SerializedName("otherUserId") val otherUserId: String,
)

data class ConversationResponse(
    @SerializedName("id") val id: String,
    @SerializedName("conversationType") val conversationType: String,
    @SerializedName("otherUser") val otherUser: ContactResponse?,
    @SerializedName("lastMessage") val lastMessage: LastMessage?,
)

data class LastMessage(
    @SerializedName("id") val id: String,
    @SerializedName("messageType") val messageType: String,
    @SerializedName("createdAt") val createdAt: String,
)

data class SendMessageRequest(
    @SerializedName("messageType") val messageType: String,
    @SerializedName("content") val content: String?,
    @SerializedName("mediaStorageKey") val mediaStorageKey: String?,
)

data class MessageResponse(
    @SerializedName("id") val id: String,
    @SerializedName("conversationId") val conversationId: String,
    @SerializedName("senderId") val senderId: String,
    @SerializedName("sender") val sender: CallUser?,
    @SerializedName("messageType") val messageType: String,
    @SerializedName("encryptedPayload") val encryptedPayload: Map<String, Any>?,
    @SerializedName("mediaStorageKey") val mediaStorageKey: String?,
    @SerializedName("createdAt") val createdAt: String,
    @SerializedName("readAt") val readAt: String?,
)

// ============================================
// Notifications
// ============================================

data class NotificationsResponse(
    @SerializedName("items") val items: List<NotificationItem>,
    @SerializedName("meta") val meta: PaginationMeta,
    @SerializedName("unreadCount") val unreadCount: Int,
)

data class NotificationItem(
    @SerializedName("id") val id: String,
    @SerializedName("notificationType") val notificationType: String,
    @SerializedName("title") val title: String?,
    @SerializedName("body") val body: String?,
    @SerializedName("payload") val payload: Map<String, Any>?,
    @SerializedName("readAt") val readAt: String?,
    @SerializedName("createdAt") val createdAt: String,
)

// ============================================
// Reports
// ============================================

data class CreateReportRequest(
    @SerializedName("reportedUserId") val reportedUserId: String,
    @SerializedName("reportType") val reportType: String,
    @SerializedName("description") val description: String?,
)

data class ReportResponse(
    @SerializedName("id") val id: String,
    @SerializedName("reportType") val reportType: String,
    @SerializedName("status") val status: String,
    @SerializedName("createdAt") val createdAt: String,
)

// ============================================
// Storage
// ============================================

data class UploadUrlRequest(
    @SerializedName("directory") val directory: String,
    @SerializedName("contentType") val contentType: String,
)

data class UploadUrlResponse(
    @SerializedName("uploadUrl") val uploadUrl: String,
    @SerializedName("fileKey") val fileKey: String,
)
