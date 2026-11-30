package com.holocall.network.data.remote

import com.google.gson.JsonParser
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Retrofit models describe payloads; Nest wraps successful responses in data. */
internal fun unwrapApiEnvelope(body: String): String {
    val json = runCatching { JsonParser.parseString(body) }.getOrNull() ?: return body
    if (!json.isJsonObject) return body
    val obj = json.asJsonObject
    val success = obj.get("success")
    return if (success != null && success.isJsonPrimitive &&
        success.asJsonPrimitive.isBoolean && success.asBoolean && obj.has("data")) {
        obj.get("data").toString()
    } else body
}

class ApiEnvelopeInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val body = response.body ?: return response
        if (!response.isSuccessful || body.contentType()?.subtype?.contains("json") != true) {
            return response
        }
        val payload = unwrapApiEnvelope(body.string())
        return response.newBuilder()
            .removeHeader("Content-Length")
            .removeHeader("Content-Encoding")
            .body(payload.toResponseBody(body.contentType()))
            .build()
    }
}
