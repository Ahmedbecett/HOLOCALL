package com.holocall.network.data.model

import com.google.gson.annotations.SerializedName

/**
 * SYSTEM A — HOLOCALL AI 3D Companion (digital human).
 *
 * These models are intentionally separate from every user/contact/conversation
 * model: the AI companion is an independent entity, never a stand-in for a real
 * person (that is SYSTEM B — real human 3D presence).
 */

data class AiCompanionPersona(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("tagline") val tagline: String = "",
    @SerializedName("language") val language: String = "ar",
    @SerializedName("palette") val palette: Int = 0,
    /** "feminine" | "masculine" — a hint for picking the closest device voice. */
    @SerializedName("voice") val voice: String = "feminine",
    @SerializedName("greeting") val greeting: String = "",
)

data class AiCompanionPersonasResponse(
    @SerializedName("ok") val ok: Boolean = false,
    @SerializedName("configured") val configured: Boolean = false,
    @SerializedName("personas") val personas: List<AiCompanionPersona> = emptyList(),
)

data class AiCompanionTurn(
    @SerializedName("role") val role: String,
    @SerializedName("text") val text: String,
)

data class AiCompanionChatRequest(
    @SerializedName("personaId") val personaId: String,
    @SerializedName("messages") val messages: List<AiCompanionTurn>,
    @SerializedName("language") val language: String? = null,
)

data class AiCompanionChatResponse(
    @SerializedName("ok") val ok: Boolean = false,
    @SerializedName("personaId") val personaId: String = "",
    @SerializedName("reply") val reply: String = "",
    @SerializedName("latencyMs") val latencyMs: Long = 0,
)
