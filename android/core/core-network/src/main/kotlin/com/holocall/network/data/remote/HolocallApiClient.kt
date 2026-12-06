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

    @POST("auth/phone/request")
    suspend fun requestPhoneCode(@Body body: PhoneOtpRequest): Response<PhoneOtpSentResponse>

    @POST("auth/phone/verify")
    suspend fun verifyPhoneCode(@Body body: PhoneOtpVerifyRequest): Response<PhoneOtpAccountResponse>

    @POST("auth/login")
    suspend fun login(@Body request: LoginRequest): Response<AuthResponse>

    @POST("auth/google")
    suspend fun googleLogin(@Body request: Map<String, String>): Response<AuthResponse>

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
    suspend fun getUserById(@Path("id") id: String): Response<PublicUserResponse>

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

    // ---- SYSTEM A: AI 3D companion (digital human, Gemini via backend) ----
    @GET("ai/companion/personas")
    suspend fun getCompanionPersonas(): Response<AiCompanionPersonasResponse>

    @POST("ai/companion/chat")
    suspend fun companionChat(@Body body: AiCompanionChatRequest): Response<AiCompanionChatResponse>

    @GET("contacts")
    suspend fun getContacts(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 50,
    ): Response<PaginatedResponse<ContactResponse>>

    @GET("contacts/requests/sent")
    suspend fun getSentRequests(): Response<List<com.holocall.network.data.model.SentRequestResponse>>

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

    @GET("calls/incoming")
    suspend fun getIncomingCall(): Response<IncomingCallResponse>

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

    @GET("conversations/{id}/nicknames")
    suspend fun getNicknames(@Path("id") id: String): Response<NicknamesResponse>

    @PUT("conversations/{id}/nicknames")
    suspend fun setNickname(
        @Path("id") id: String,
        @Body request: SetNicknameRequest,
    ): Response<NicknameResultResponse>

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

    // ============================================
    // Stage A: pin / scheduled / sync
    // ============================================

    @POST("conversations/{id}/pin")
    suspend fun setConversationPinned(@Path("id") id: String, @Body body: PinRequest): Response<PinResponse>

    @GET("conversations/sync")
    suspend fun syncConversations(@Query("since") since: String): Response<SyncResponse>

    // ============================================
    // Stage B: AI extras
    // ============================================

    @POST("ai/transcribe")
    suspend fun aiTranscribe(@Body body: TranscribeRequest): Response<TranscribeResponse>

    @POST("ai/summarize-voice")
    suspend fun aiSummarizeVoice(@Body body: TranscribeRequest): Response<VoiceSummaryResponse>

    @POST("ai/suggest-replies")
    suspend fun aiSuggestReplies(@Body body: SuggestRepliesRequest): Response<SuggestRepliesResponse>

    @POST("ai/rephrase")
    suspend fun aiRephrase(@Body body: RephraseRequest): Response<RephraseResponse>

    // ============================================
    // Stage E: HOLO Rooms
    // ============================================

    @GET("rooms")
    suspend fun getRooms(@Query("mine") mine: Int = 0): Response<List<RoomResponse>>

    @POST("rooms")
    suspend fun createRoom(@Body body: CreateRoomRequest): Response<RoomResponse>

    @GET("rooms/{id}")
    suspend fun getRoom(@Path("id") id: String): Response<RoomResponse>

    @POST("rooms/{id}/join")
    suspend fun joinRoom(@Path("id") id: String): Response<JoinRoomResponse>

    @POST("rooms/{id}/leave")
    suspend fun leaveRoom(@Path("id") id: String): Response<SimpleOkResponse>

    @POST("rooms/{id}/mute")
    suspend fun setRoomMuted(@Path("id") id: String, @Body body: MuteRequest): Response<SimpleOkResponse>

    @DELETE("rooms/{id}")
    suspend fun endRoom(@Path("id") id: String): Response<SimpleOkResponse>

    // ============================================
    // Stage G: block management
    // ============================================

    @POST("contacts/users/{id}/block")
    suspend fun blockContact(@Path("id") id: String): Response<SimpleOkResponse>

    @POST("contacts/users/{id}/unblock")
    suspend fun unblockUser(@Path("id") id: String): Response<SimpleOkResponse>

    @GET("contacts/blocked")
    suspend fun getBlockedUsers(): Response<List<BlockedUserResponse>>

    // ============================================
    // ICE / TURN (WebRTC)
    // ============================================

    @GET("ice-servers")
    suspend fun getIceServers(): Response<IceServersResponse>
}
