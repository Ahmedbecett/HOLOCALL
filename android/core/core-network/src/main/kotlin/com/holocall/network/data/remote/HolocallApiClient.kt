package com.holocall.network.data.remote

import com.holocall.network.data.model.*
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*

/**
 * HOLOCALL API Client - Retrofit interface for all backend endpoints.
 */
interface HolocallApiClient {

    // ============================================
    // Authentication
    // ============================================

    @POST("auth/register")
    suspend fun register(@Body request: RegisterRequest): Response<AuthResponse>

    @POST("auth/login")
    suspend fun login(@Body request: LoginRequest): Response<AuthResponse>

    @POST("auth/logout")
    suspend fun logout(@Body request: LogoutRequest): Response<Unit>

    @POST("auth/refresh")
    suspend fun refreshToken(@Body request: RefreshTokenRequest): Response<AuthResponse>

    // ============================================
    // Users
    // ============================================

    @GET("users/me")
    suspend fun getMe(): Response<UserResponse>

    @PATCH("users/me")
    suspend fun updateMe(@Body request: UpdateUserRequest): Response<UserResponse>

    @DELETE("users/me")
    suspend fun deleteAccount(): Response<Unit>

    @GET("users/{id}")
    suspend fun getUserById(@Path("id") id: String): Response<UserResponse>

    @GET("users/search")
    suspend fun searchUsers(@Query("q") query: String): Response<List<UserSearchResult>>

    @POST("auth/forgot-password")
    suspend fun forgotPassword(@Body request: ForgotPasswordRequest): Response<ForgotPasswordResponse>

    @POST("auth/reset-password")
    suspend fun resetPassword(@Body request: ResetPasswordRequest): Response<Map<String, Any>>

    @GET("users/{id}/avatar")
    suspend fun getPeerAvatar(@Path("id") id: String): Response<PeerAvatarResponse>

    // ============================================
    // Profiles
    // ============================================

    @GET("profiles/me")
    suspend fun getMyProfile(): Response<ProfileResponse>

    @PATCH("profiles/me")
    suspend fun updateProfile(@Body request: UpdateProfileRequest): Response<ProfileResponse>

    // ============================================
    // Contacts
    // ============================================

    // ========================= HOLO MOMENTS =========================
    @GET("moments")
    suspend fun getMoments(): Response<List<MomentResponse>>

    @POST("moments")
    suspend fun createMoment(@Body body: CreateMomentRequest): Response<MomentResponse>

    @POST("moments/{id}/view")
    suspend fun viewMoment(@Path("id") id: String): Response<Map<String, Any>>

    @DELETE("moments/{id}")
    suspend fun deleteMoment(@Path("id") id: String): Response<Map<String, Any>>

    // ========================= HOLOCALL AI =========================
    @POST("ai/translate")
    suspend fun aiTranslate(@Body body: AiTranslateRequest): Response<AiResultResponse>

    @POST("ai/summarize")
    suspend fun aiSummarize(@Body body: AiSummarizeRequest): Response<AiResultResponse>

    @GET("contacts")
    suspend fun getContacts(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 50,
    ): Response<PaginatedResponse<ContactResponse>>

    @GET("contacts/requests")
    suspend fun getPendingRequests(): Response<List<FriendRequestResponse>>

    @POST("contacts/requests")
    suspend fun sendFriendRequest(@Body request: SendFriendRequestRequest): Response<FriendshipResponse>

    @POST("contacts/requests/{id}/accept")
    suspend fun acceptFriendRequest(@Path("id") id: String): Response<FriendshipResponse>

    @POST("contacts/requests/{id}/reject")
    suspend fun rejectFriendRequest(@Path("id") id: String): Response<FriendshipResponse>

    @DELETE("contacts/{id}")
    suspend fun removeContact(@Path("id") id: String): Response<Unit>

    // ============================================
    // Avatars
    // ============================================

    @GET("avatars/me")
    suspend fun getMyAvatar(): Response<AvatarResponse>

    @POST("avatars/jobs")
    suspend fun createAvatarJob(@Body request: CreateAvatarJobRequest): Response<AvatarJobResponse>

    @GET("avatars/jobs/{id}")
    suspend fun getAvatarJobStatus(@Path("id") id: String): Response<AvatarJobResponse>

    @GET("avatars/jobs")
    suspend fun getMyAvatarJobs(): Response<List<AvatarJobResponse>>

    @PATCH("avatars/me/quality")
    suspend fun updateAvatarQuality(@Body request: UpdateQualityRequest): Response<AvatarResponse>

    @PATCH("avatars/me/customization")
    suspend fun updateAvatarCustomization(
        @Body request: UpdateAvatarCustomizationRequest,
    ): Response<AvatarCustomizationResponse>

    @POST("avatars/me/customization/from-description")
    suspend fun applyCustomizationFromDescription(
        @Body request: CreateCustomizationFromDescriptionRequest,
    ): Response<AvatarCustomizationResponse>

    @DELETE("avatars/me")
    suspend fun deleteAvatar(): Response<Unit>

    // ============================================
    // Calls
    // ============================================

    @POST("calls")
    suspend fun createCall(@Body request: CreateCallRequest): Response<CallResponse>

    @POST("calls/{id}/accept")
    suspend fun acceptCall(@Path("id") id: String): Response<AcceptCallResponse>

    @POST("calls/{id}/reject")
    suspend fun rejectCall(@Path("id") id: String): Response<Unit>

    @POST("calls/{id}/end")
    suspend fun endCall(@Path("id") id: String): Response<Unit>

    @GET("calls/history")
    suspend fun getCallHistory(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20,
    ): Response<PaginatedResponse<CallHistoryResponse>>

    // ============================================
    // Messages
    // ============================================

    @GET("conversations")
    suspend fun getConversations(): Response<List<ConversationResponse>>

    @POST("conversations")
    suspend fun createConversation(@Body request: CreateConversationRequest): Response<ConversationResponse>

    @GET("conversations/{id}/messages")
    suspend fun getMessages(
        @Path("id") id: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 50,
    ): Response<PaginatedResponse<MessageResponse>>

    @POST("conversations/{conversationId}/messages/{messageId}/react")
    suspend fun reactToMessage(
        @Path("conversationId") conversationId: String,
        @Path("messageId") messageId: String,
        @Body body: ReactMessageRequest,
    ): Response<Map<String, Any>>

    @POST("conversations/{id}/read-all")
    suspend fun markAllMessagesRead(@Path("id") id: String): Response<Map<String, Int>>

    @POST("conversations/{id}/messages")
    suspend fun sendMessage(
        @Path("id") id: String,
        @Body request: SendMessageRequest,
    ): Response<MessageResponse>

    // ============================================
    // Media (avatars, voice notes) — DB-backed, JWT required
    // ============================================

    @Multipart
    @POST("media")
    suspend fun uploadMedia(@Part file: MultipartBody.Part): Response<MediaUploadResponse>

    @Streaming
    @GET("media/{id}")
    suspend fun fetchMedia(@Path("id") id: String): Response<ResponseBody>

    // ============================================
    // Devices (FCM push token registration)
    // ============================================

    @PUT("devices")
    suspend fun registerDevice(@Body request: DeviceRegistrationRequest): Response<DeviceResponse>

    @GET("devices/me")
    suspend fun getMyDevices(): Response<List<DeviceResponse>>

    @DELETE("devices/{deviceId}")
    suspend fun removeDevice(@Path("deviceId") deviceId: String): Response<Unit>

    // ============================================
    // Notifications
    // ============================================

    @GET("notifications")
    suspend fun getNotifications(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20,
    ): Response<NotificationsResponse>

    @POST("notifications/read-all")
    suspend fun markAllNotificationsRead(): Response<Unit>

    // ============================================
    // Reports
    // ============================================

    @POST("reports")
    suspend fun createReport(@Body request: CreateReportRequest): Response<ReportResponse>

    @POST("reports/users/{id}/block")
    suspend fun blockUser(@Path("id") id: String): Response<Unit>

    // ============================================
    // Storage
    // ============================================

    @POST("storage/upload-url")
    suspend fun getUploadUrl(@Body request: UploadUrlRequest): Response<UploadUrlResponse>

    // ============================================
    // ICE / TURN (WebRTC)
    // ============================================

    @GET("ice-servers")
    suspend fun getIceServers(): Response<IceServersResponse>
}
