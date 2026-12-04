package com.holocall.avatar.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPacketTest {

    private fun fullPacket(
        jaw: Float = 0.62f,
        yaw: Float = -27.4f,
        blinkRight: Float = 0.05f,
        withHands: Boolean = true,
    ): MotionPacket {
        val pose = FloatArray(MotionPacket.POSE_POINT_COUNT * 3) { it * 0.01f }
        val hand = FloatArray(MotionPacket.HAND_POINT_COUNT * 3) { 0.5f - it * 0.001f }
        return MotionPacket(
            timestampMs = 123_456L,
            headYaw = yaw,
            headPitch = 12.2f,
            headRoll = 4.5f,
            jawOpen = jaw,
            mouthSmile = 0.31f,
            eyeBlinkLeft = 0.9f,
            eyeBlinkRight = blinkRight,
            browRaise = 0.44f,
            pose = pose,
            poseConfidence = 0.88f,
            hands = if (withHands) listOf(hand, hand) else emptyList(),
            handSides = if (withHands) listOf(0, 1) else emptyList(),
        )
    }

    @Test
    fun `a full motion frame survives the wire`() {
        val packet = fullPacket()
        val encoded = packet.encode()
        assertTrue("packet is too big: ${encoded.length}", encoded.length < MotionPacket.MAX_ENCODED_CHARS)

        val back = MotionPacket.decode(encoded)
        assertNotNull(back)
        back!!
        assertEquals(-27f, back.headYaw, 1.5f)
        assertEquals(12f, back.headPitch, 1.5f)
        assertEquals(0.62f, back.jawOpen, 0.01f)
        assertEquals(0.9f, back.eyeBlinkLeft, 0.01f)
        assertEquals(0.88f, back.poseConfidence, 0.01f)
        assertEquals(2, back.hands.size)
        assertEquals(0, back.handSides[0])
        assertEquals(1, back.handSides[1])
        assertEquals(packet.pose[3], back.pose[3], 0.002f)
        assertTrue(back.hasPose())
        assertTrue(back.hasHands())
    }

    @Test
    fun `bandwidth stays inside a call budget`() {
        val encoded = fullPacket().encode()
        assertTrue("${encoded.length} chars/frame", encoded.length * 15 < 10_000)
    }

    @Test
    fun `garbage from the network is rejected, never thrown`() {
        val bad = listOf(
            null,
            "",
            "!!!not-base64!!!",
            "A".repeat(MotionPacket.MAX_ENCODED_CHARS + 1),
            "AAAA",
            "QUJDREVGR0hJSktMTU5PUA==",
        )
        bad.forEach { payload -> assertNull("accepted: $payload", MotionPacket.decode(payload)) }
    }

    @Test
    fun `a packet without hands still decodes`() {
        val packet = fullPacket(withHands = false)
        val back = MotionPacket.decode(packet.encode())
        assertNotNull(back)
        assertEquals(0, back!!.hands.size)
    }

    @Test
    fun `values are clamped before they leave the device`() {
        val wild = fullPacket(jaw = 9f, yaw = 400f, blinkRight = -3f)
        val back = MotionPacket.decode(wild.copyNormalised().encode())!!
        assertEquals(1f, back.jawOpen, 0.01f)
        assertEquals(0f, back.eyeBlinkRight, 0.01f)
        assertTrue(back.headYaw <= 90f)
    }
}
