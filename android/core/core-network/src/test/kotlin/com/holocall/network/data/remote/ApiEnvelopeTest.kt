package com.holocall.network.data.remote

import com.google.gson.Gson
import com.holocall.network.data.model.AuthResponse
import org.junit.Assert.*
import org.junit.Test

class ApiEnvelopeTest {
    @Test fun loginTokensAreUnwrapped() {
        val payload = unwrapApiEnvelope("""{"success":true,"data":{"accessToken":"access","refreshToken":"refresh","expiresIn":"15m"},"error":null}""")
        val tokens = Gson().fromJson(payload, AuthResponse::class.java)
        assertEquals("access", tokens.accessToken)
        assertEquals("refresh", tokens.refreshToken)
    }

    @Test fun arraysAndNullPayloadsAreSupported() {
        assertEquals("[1,2]", unwrapApiEnvelope("""{"success":true,"data":[1,2]}"""))
        assertEquals("null", unwrapApiEnvelope("""{"success":true,"data":null}"""))
    }

    @Test fun rawPayloadsErrorsAndNonJsonAreUnchanged() {
        listOf("""{"accessToken":"raw"}""", """{"success":false,"data":null}""", "<html>error</html>", "[]", "").forEach {
            assertEquals(it, unwrapApiEnvelope(it))
        }
    }
}
