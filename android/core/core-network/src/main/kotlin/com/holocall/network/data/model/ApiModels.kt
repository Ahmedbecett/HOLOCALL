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
    @SerializedName("dateOfBirth") val dateOfBirth: String? = null,
    @SerializedName("language") val language: String? = null,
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

data class PublicUserResponse(
    @SerializedName("id") val id: String,
    @SerializedName("username") val username: String,
    @SerializedName("displayName") val displayName: String?,
    @SerializedName("profile") val profile: ProfileResponse?,
    @SerializedName("avatar") val avatar: AvatarSummary?,
    @SerializedName("isFriend") val isFriend: Boolean = false,
    @SerializedName("isOnline") val isOnline: Boolean = false,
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
    @SerializedName("bio") val bio: String? = null,
    @SerializedName("countryCode") val countryCode: String? = null,
    @SerializedName("language") val language: String? = null,
    @SerializedName("privacySettings") val privacySettings: Map<String, Any>? = null,
    // Facebook-style profile picture: reference the media key returned by
    // POST /media upload, e.g. "db:<mediaId>".
    @SerializedName("profileImageKey") val profileImageKey: String? = null,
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
    @SerializedName("isOnline") val isOnline: Boolean = false,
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

/** Outgoing friend request (contacts/requests/sent) — receiver included. */
data class SentRequestResponse(
    @SerializedName("id") val id: String,
    @SerializedName("receiver") val receiver: ContactResponse,
    @SerializedName("status") val status: String,
    @SerializedName("createdAt") val createdAt: String,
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
    @SerializedName("customization") val customization: AvatarCustomization? = null,
    @SerializedName("aiGenerated") val aiGenerated: Boolean? = null,
    @SerializedName("consentOnFile") val consentOnFile: Boolean? = null,
)

data class CreateAvatarJobRequest(
    @SerializedName("inputFileKeys") val inputFileKeys: List<String>,
    @SerializedName("qualityLevel") val qualityLevel: String?,
    @SerializedName("consentVersion") val consentVersion: String,
    @SerializedName("consentConfirmed") val consentConfirmed: Boolean,
)

// ============================================
// Avatar customization (clothing / appearance / pose / background)
// ============================================

data class AvatarOutfit(
    @SerializedName("style") val style: String? = null,
    @SerializedName("primaryColor") val primaryColor: String? = null,
    @SerializedName("secondaryColor") val secondaryColor: String? = null,
    @SerializedName("shoes") val shoes: String? = null,
    @SerializedName("accessory") val accessory: String? = null,
)

data class AvatarAppearance(
    @SerializedName("hairStyle") val hairStyle: String? = null,
    @SerializedName("hairColor") val hairColor: String? = null,
    @SerializedName("eyeColor") val eyeColor: String? = null,
    @SerializedName("skinTone") val skinTone: String? = null,
    @SerializedName("bodyBuild") val bodyBuild: String? = null,
)

data class AvatarPose(
    @SerializedName("style") val style: String? = null,
    @SerializedName("facingAngle") val facingAngle: Int? = null,
)

data class AvatarBackground(
    @SerializedName("scene") val scene: String? = null,
    @SerializedName("color") val color: String? = null,
)

data class AvatarCustomization(
    @SerializedName("outfit") val outfit: AvatarOutfit? = null,
    @SerializedName("appearance") val appearance: AvatarAppearance? = null,
    @SerializedName("pose") val pose: AvatarPose? = null,
    @SerializedName("background") val background: AvatarBackground? = null,
)

data class UpdateAvatarCustomizationRequest(
    @SerializedName("outfit") val outfit: AvatarOutfit? = null,
    @SerializedName("appearance") val appearance: AvatarAppearance? = null,
    @SerializedName("pose") val pose: AvatarPose? = null,
    @SerializedName("background") val background: AvatarBackground? = null,
)

data class AvatarCustomizationResponse(
    @SerializedName("customization") val customization: AvatarCustomization,
)

// AI: free-text look description -> applied customization (POST avatars/me/customization/from-description)
data class CreateCustomizationFromDescriptionRequest(
    @SerializedName("description") val description: String,
)

// ============================================
// Peer avatar (call screen rendering)
// ============================================

data class PeerAvatarResponse(
    @SerializedName("user") val user: CallUser,
    @SerializedName("avatar") val avatar: PeerAvatarDetail?,
    @SerializedName("aiGenerated") val aiGenerated: Boolean,
)

data class PeerAvatarDetail(
    @SerializedName("processingStatus") val processingStatus: String,
    @SerializedName("qualityLevel") val qualityLevel: String,
    @SerializedName("modelVersion") val modelVersion: String?,
    @SerializedName("customization") val customization: AvatarCustomization?,
    @SerializedName("consentOnFile") val consentOnFile: Boolean,
    @SerializedName("previewUrl") val previewUrl: String?,
    @SerializedName("modelUrl") val modelUrl: String?,
)

// ============================================
// Devices (FCM push registration)
// ============================================

data class DeviceRegistrationRequest(
    @SerializedName("deviceId") val deviceId: String,
    @SerializedName("platform") val platform: String,
    @SerializedName("pushToken") val pushToken: String?,
    @SerializedName("deviceName") val deviceName: String?,
    @SerializedName("deviceModel") val deviceModel: String?,
)

data class DeviceResponse(
    @SerializedName("id") val id: String,
    @SerializedName("deviceId") val deviceId: String,
    @SerializedName("platform") val platform: String,
    @SerializedName("pushToken") val pushToken: String?,
    @SerializedName("deviceName") val deviceName: String?,
    @SerializedName("deviceModel") val deviceModel: String?,
    @SerializedName("lastSeenAt") val lastSeenAt: String?,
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
    @SerializedName("otherUserId") val otherUserId: String? = null,
    @SerializedName("groupMemberIds") val groupMemberIds: List<String>? = null,
    @SerializedName("groupName") val groupName: String? = null,
)

data class ConversationResponse(
    @SerializedName("id") val id: String,
    @SerializedName("conversationType") val conversationType: String,
    @SerializedName("otherUser") val otherUser: ContactResponse?,
    @SerializedName("lastMessage") val lastMessage: LastMessage?,
    @SerializedName("unreadCount") val unreadCount: Int = 0,
    @SerializedName("groupMembers") val groupMembers: List<ContactResponse>? = emptyList(),
    @SerializedName("pinned") val pinned: Boolean = false,
    /** Nicknames this user set for other members (targetUserId -> name). */
    @SerializedName("nicknames") val nicknames: Map<String, String>? = null,
)

data class LastMessage(
    @SerializedName("id") val id: String,
    @SerializedName("senderId") val senderId: String?,
    @SerializedName("messageType") val messageType: String,
    @SerializedName("content") val content: String?,
    @SerializedName("createdAt") val createdAt: String,
)

data class SendMessageRequest(
    @SerializedName("messageType") val messageType: String,
    @SerializedName("content") val content: String?,
    @SerializedName("mediaStorageKey") val mediaStorageKey: String?,
    // Voice notes (mediaId from /media upload), location shares (lat/lng),
    // and any future per-type metadata live here.
    @SerializedName("metadata") val metadata: Map<String, Any?>? = null,
    // Stage A: ISO-8601 schedule time — server stores status=scheduled until due.
    @SerializedName("scheduledAt") val scheduledAt: String? = null,
)

data class MediaUploadResponse(
    @SerializedName("mediaId") val mediaId: String,
    @SerializedName("kind") val kind: String,
    @SerializedName("mime") val mime: String,
    @SerializedName("size") val size: Int,
    @SerializedName("url") val url: String,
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
// Moments (24h stories, friends-only)
// ============================================

data class MomentResponse(
    @SerializedName("id") val id: String,
    @SerializedName("userId") val userId: String,
    @SerializedName("mine") val mine: Boolean = false,
    @SerializedName("kind") val kind: String,
    @SerializedName("text") val text: String?,
    @SerializedName("mediaId") val mediaId: String?,
    @SerializedName("createdAt") val createdAt: String,
    @SerializedName("expiresAt") val expiresAt: String,
    @SerializedName("user") val user: ContactResponse?,
    @SerializedName("viewersCount") val viewersCount: Int = 0,
    @SerializedName("viewedByMe") val viewedByMe: Boolean = false,
)

data class CreateMomentRequest(
    @SerializedName("kind") val kind: String,
    @SerializedName("text") val text: String? = null,
    @SerializedName("mediaId") val mediaId: String? = null,
)

data class ReactMessageRequest(
    @SerializedName("emoji") val emoji: String,
)

// ============================================
// HOLOCALL AI
// ============================================

data class AiTranslateRequest(
    @SerializedName("text") val text: String,
    @SerializedName("target") val target: String,
)

data class AiSummarizeRequest(
    @SerializedName("conversationId") val conversationId: String? = null,
    @SerializedName("text") val text: String? = null,
)

data class AiResultResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("translated") val translated: String? = null,
    @SerializedName("summary") val summary: String? = null,
    @SerializedName("reason") val reason: String? = null,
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

// ============================================
// ICE / TURN (WebRTC)
// ============================================

data class IceServersResponse(
    @SerializedName("iceServers") val iceServers: List<IceServerDto>,
    @SerializedName("turnAvailable") val turnAvailable: Boolean,
    @SerializedName("ttlSeconds") val ttlSeconds: Int,
)

data class IceServerDto(
    @SerializedName("urls") val urls: List<String>,
    @SerializedName("username") val username: String?,
    @SerializedName("credential") val credential: String?,
)

// ============================================
// User search (add-friend flow)
// ============================================

data class UserSearchResult(
    @SerializedName("id") val id: String,
    @SerializedName("username") val username: String,
    @SerializedName("displayName") val displayName: String?,
    @SerializedName("profileImageKey") val profileImageKey: String?,
    @SerializedName("avatarPreviewKey") val avatarPreviewKey: String?,
    /** NONE | PENDING_SENT | PENDING_RECEIVED | FRIENDS */
    @SerializedName("friendshipStatus") val friendshipStatus: String,
    /** Friendship row id when a request exists — the accept/decline target. */
    @SerializedName("friendshipRequestId") val friendshipRequestId: String? = null,
)

data class ForgotPasswordRequest(
    @SerializedName("email") val email: String,
)

data class ForgotPasswordResponse(
    @SerializedName("sent") val sent: Boolean,
    @SerializedName("via") val via: String?,
)

data class ResetPasswordRequest(
    @SerializedName("email") val email: String,
    @SerializedName("code") val code: String,
    @SerializedName("newPassword") val newPassword: String,
)

// ============================================
// Stage A: pin chats / scheduled messages / sync
// ============================================

data class PinRequest(
    @SerializedName("pinned") val pinned: Boolean = true,
)

data class PinResponse(
    @SerializedName("conversationId") val conversationId: String,
    @SerializedName("pinned") val pinned: Boolean,
)

data class ConversationDelta(
    @SerializedName("id") val id: String,
    @SerializedName("updatedAt") val updatedAt: String,
)

data class SyncResponse(
    @SerializedName("since") val since: String,
    @SerializedName("now") val now: String,
    @SerializedName("conversationCount") val conversationCount: Int,
    @SerializedName("changedConversations") val changedConversations: List<ConversationDelta> = emptyList(),
    @SerializedName("messages") val messages: List<MessageResponse> = emptyList(),
    @SerializedName("hasMore") val hasMore: Boolean = false,
)

// ============================================
// Stage B: AI — STT / voice summaries / suggestions / rephrase
// ============================================

data class TranscribeRequest(
    @SerializedName("mediaId") val mediaId: String,
    @SerializedName("language") val language: String? = null,
)

data class TranscribeResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("text") val text: String? = null,
    @SerializedName("reason") val reason: String? = null,
)

data class VoiceSummaryResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("transcript") val transcript: String? = null,
    @SerializedName("summary") val summary: String? = null,
    @SerializedName("reason") val reason: String? = null,
)

data class SuggestRepliesRequest(
    @SerializedName("conversationId") val conversationId: String,
)

data class SuggestRepliesResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("suggestions") val suggestions: List<String> = emptyList(),
    @SerializedName("reason") val reason: String? = null,
)

data class RephraseRequest(
    @SerializedName("text") val text: String,
    @SerializedName("tone") val tone: String = "friendly",
)

data class RephraseResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("rephrased") val rephrased: String? = null,
    @SerializedName("reason") val reason: String? = null,
)

// ============================================
// Stage E: HOLO Rooms
// ============================================

data class CreateRoomRequest(
    @SerializedName("name") val name: String,
    @SerializedName("topic") val topic: String? = null,
    @SerializedName("maxSpeakers") val maxSpeakers: Int = 8,
)

data class RoomUser(
    @SerializedName("id") val id: String,
    @SerializedName("username") val username: String,
    @SerializedName("displayName") val displayName: String,
)

data class RoomParticipantResponse(
    @SerializedName("userId") val userId: String,
    @SerializedName("role") val role: String,
    @SerializedName("muted") val muted: Boolean = false,
    @SerializedName("user") val user: RoomUser? = null,
)

data class RoomResponse(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("topic") val topic: String? = null,
    @SerializedName("hostId") val hostId: String,
    @SerializedName("isActive") val isActive: Boolean = true,
    @SerializedName("maxSpeakers") val maxSpeakers: Int = 8,
    @SerializedName("createdAt") val createdAt: String? = null,
    @SerializedName("host") val host: RoomUser? = null,
    @SerializedName("participants") val participants: List<RoomParticipantResponse> = emptyList(),
    @SerializedName("participantCount") val participantCount: Int = 0,
)

data class JoinRoomResponse(
    @SerializedName("room") val room: RoomResponse? = null,
    @SerializedName("participant") val participant: RoomParticipantResponse? = null,
    @SerializedName("role") val role: String = "listener",
)

// ============================================
// Stage G: block management
// ============================================

data class BlockedUserResponse(
    @SerializedName("id") val id: String,
    @SerializedName("user") val user: ContactResponse,
    @SerializedName("createdAt") val createdAt: String,
)

data class SimpleOkResponse(
    @SerializedName("ok") val ok: Boolean,
)

data class MuteRequest(
    @SerializedName("muted") val muted: Boolean = true,
    @SerializedName("targetUserId") val targetUserId: String? = null,
)

/**
 * Ringing call addressed to me (GET /calls/incoming).
 *
 * Primary delivery is FCM push; this endpoint exists so the phone still rings
 * while the app is open even when the server has no Firebase service account.
 */
data class IncomingCallResponse(
    @SerializedName("call") val call: RingingCall? = null,
)

data class RingingCall(
    @SerializedName("callId") val callId: String,
    @SerializedName("callType") val callType: String,
    @SerializedName("status") val status: String?,
    @SerializedName("createdAt") val createdAt: String?,
    @SerializedName("callerId") val callerId: String,
    @SerializedName("callerName") val callerName: String?,
)

/** Messengers nicknames: what *this* user calls the other members. */
data class NicknamesResponse(
    val conversationId: String = "",
    val nicknames: Map<String, String> = emptyMap(),
)

data class SetNicknameRequest(
    val targetUserId: String,
    val nickname: String,
)

data class NicknameResultResponse(
    val conversationId: String = "",
    val targetId: String = "",
    val nickname: String? = null,
)

// ============================================
// Phone login (OTP)
// ============================================

data class PhoneOtpRequest(val phone: String)

data class PhoneOtpVerifyRequest(val phone: String, val code: String)

data class PhoneOtpSentResponse(
    val phone: String = "",
    val sent: Boolean = false,
    val expiresInSeconds: Int = 300,
    /** Present only on a development server without an SMS provider. */
    val devCode: String? = null,
)

data class PhoneOtpAccountResponse(
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresIn: String = "",
    val created: Boolean = false,
    val userId: String = "",
)
