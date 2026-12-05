package com.holocall.avatar.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MotionRetargeterTest {

    private fun landmark(x: Float, y: Float, z: Float = 0f) = floatArrayOf(x, y, z)

    @Test
    fun `a straight face means a straight head`() {
        val angles = MotionRetargeter.headFromFace(
            nose = landmark(0.5f, 0.55f),
            leftEye = landmark(0.44f, 0.48f),
            rightEye = landmark(0.56f, 0.48f),
            forehead = landmark(0.5f, 0.36f),
            chin = landmark(0.5f, 0.72f),
        )
        assertEquals(0f, angles.yaw, 2f)
        assertEquals(0f, angles.roll, 2f)
        assertTrue(abs(angles.pitch) < 6f)
    }

    @Test
    fun `turning the head left or right moves yaw in opposite directions`() {
        val left = MotionRetargeter.headFromFace(
            landmark(0.46f, 0.55f), landmark(0.44f, 0.48f), landmark(0.56f, 0.48f),
            landmark(0.5f, 0.36f), landmark(0.5f, 0.72f),
        )
        val right = MotionRetargeter.headFromFace(
            landmark(0.54f, 0.55f), landmark(0.44f, 0.48f), landmark(0.56f, 0.48f),
            landmark(0.5f, 0.36f), landmark(0.5f, 0.72f),
        )
        assertTrue("expected left turn, got ${left.yaw}", left.yaw < -5f)
        assertTrue("expected right turn, got ${right.yaw}", right.yaw > 5f)
    }

    @Test
    fun `tilting the head rolls the model`() {
        val angles = MotionRetargeter.headFromFace(
            landmark(0.5f, 0.55f), landmark(0.44f, 0.44f), landmark(0.56f, 0.50f),
            landmark(0.5f, 0.36f), landmark(0.5f, 0.72f),
        )
        assertTrue("roll should be non-zero, got ${angles.roll}", abs(angles.roll) > 5f)
    }

    @Test
    fun `a straight arm is straight and a folded arm is folded`() {
        val shoulder = landmark(0.4f, 0.3f)
        val elbow = landmark(0.4f, 0.45f)
        val straight = MotionRetargeter.flexionDegrees(shoulder, elbow, landmark(0.4f, 0.6f), 1f)
        val folded = MotionRetargeter.flexionDegrees(shoulder, elbow, landmark(0.4f, 0.30f), 1f)
        assertEquals(180f, straight, 3f)
        assertEquals(0f, folded, 3f)
    }

    @Test
    fun `blendshapes merge left and right and stay in range`() {
        val coefficients = MotionRetargeter.mapBlendshapes(
            mapOf(
                "jawOpen" to 0.7f,
                "mouthSmileLeft" to 0.2f,
                "mouthSmileRight" to 0.8f,
                "eyeBlinkLeft" to 1.4f,
                "browOuterUpLeft" to 0.3f,
                "browInnerUp" to 0.6f,
            ),
        )
        assertEquals(0.7f, coefficients.jawOpen, 0.001f)
        assertEquals(0.8f, coefficients.mouthSmile, 0.001f)
        assertEquals(1f, coefficients.eyeBlinkLeft, 0.001f)
        assertEquals(0.6f, coefficients.browRaise, 0.001f)
    }

    @Test
    fun `an armed pose produces finite rig rotations for every limb`() {
        val pose = FloatArray(MotionPacket.POSE_POINT_COUNT * 3)
        fun set(index: Int, x: Float, y: Float, z: Float = 0f) {
            pose[index * 3] = x; pose[index * 3 + 1] = y; pose[index * 3 + 2] = z
        }
        set(MotionPacket.LEFT_SHOULDER, 0.40f, 0.30f)
        set(MotionPacket.LEFT_ELBOW, 0.30f, 0.30f)   // arm out to the side
        set(MotionPacket.LEFT_WRIST, 0.20f, 0.30f)
        set(MotionPacket.RIGHT_SHOULDER, 0.60f, 0.30f)
        set(MotionPacket.RIGHT_ELBOW, 0.60f, 0.45f)  // arm down
        set(MotionPacket.RIGHT_WRIST, 0.60f, 0.60f)
        set(MotionPacket.LEFT_HIP, 0.46f, 0.55f)
        set(MotionPacket.LEFT_KNEE, 0.46f, 0.75f)
        set(MotionPacket.LEFT_ANKLE, 0.46f, 0.95f)
        set(MotionPacket.RIGHT_HIP, 0.54f, 0.55f)
        set(MotionPacket.RIGHT_KNEE, 0.54f, 0.72f)
        set(MotionPacket.RIGHT_ANKLE, 0.58f, 0.95f)

        val packet = MotionPacket(
            timestampMs = 1L, headYaw = 0f, headPitch = 0f, headRoll = 0f,
            jawOpen = 0f, mouthSmile = 0f, eyeBlinkLeft = 0f, eyeBlinkRight = 0f, browRaise = 0f,
            pose = pose, poseConfidence = 0.9f, hands = emptyList(), handSides = emptyList(),
        )
        val rotations = MotionRetargeter.rigRotations(packet)

        listOf("shoulderL", "shoulderR", "elbowL", "elbowR", "hipL", "hipR", "kneeL", "kneeR").forEach { joint ->
            val quaternion = rotations[joint]
            assertTrue("missing $joint", quaternion != null)
            assertEquals("$joint must be a unit quaternion", 1f, kotlin.math.sqrt(
                quaternion!!.take(3).sumOf { (it * it).toDouble() }.toFloat() + quaternion[3] * quaternion[3],
            ), 0.01f)
        }
        // The left arm is horizontal: the shoulder must actually be rotated (~90°).
        assertFalse(rotations["shoulderL"]!!.contentEquals(floatArrayOf(0f, 0f, 0f, 1f)))
        assertTrue("expected strong left shoulder raise, got z=${rotations["shoulderL"]!![2]}", abs(rotations["shoulderL"]!![2]) > 0.5f)
        // The right arm hangs straight down: shoulder rotation stays near identity.
        assertTrue("hanging arm should stay relaxed, got z=${rotations["shoulderR"]!![2]}", abs(rotations["shoulderR"]!![2]) < 0.05f)
    }

    @Test
    fun `21-landmark hand tracking curls folded fingers and leaves straight fingers flat`() {
        val openHand = FloatArray(21 * 3)
        val fistHand = FloatArray(21 * 3)
        // Set all 5 fingers (indices 1..4, 5..8, 9..12, 13..16, 17..20)
        for (slot in 0 until 5) {
            val base = 1 + slot * 4
            // Open: straight line down/up along y
            openHand[base * 3] = 0.5f; openHand[base * 3 + 1] = 0.6f
            openHand[(base + 1) * 3] = 0.5f; openHand[(base + 1) * 3 + 1] = 0.5f
            openHand[(base + 3) * 3] = 0.5f; openHand[(base + 3) * 3 + 1] = 0.4f
            // Fist: tip folds back toward mcp
            fistHand[base * 3] = 0.5f; fistHand[base * 3 + 1] = 0.6f
            fistHand[(base + 1) * 3] = 0.5f; fistHand[(base + 1) * 3 + 1] = 0.5f
            fistHand[(base + 3) * 3] = 0.5f; fistHand[(base + 3) * 3 + 1] = 0.6f
        }
        val packet = MotionPacket(
            timestampMs = 2L, headYaw = 0f, headPitch = 0f, headRoll = 0f,
            jawOpen = 0f, mouthSmile = 0f, eyeBlinkLeft = 0f, eyeBlinkRight = 0f, browRaise = 0f,
            pose = FloatArray(MotionPacket.POSE_POINT_COUNT * 3),
            poseConfidence = 0f,
            hands = listOf(openHand, fistHand),
            handSides = listOf(0, 1),
        )
        val fingers = MotionRetargeter.fingerRotations(packet)
        assertEquals(10, fingers.size)
        // Left hand (open): minimal curl
        assertTrue("open index should be straight", abs(fingers["indexL"]!![0]) < 0.05f)
        // Right hand (fist): strong curl (> 45°)
        assertTrue("folded index should curl strongly", abs(fingers["indexR"]!![0]) > 0.5f)
    }

    @Test
    fun `a packet without pose produces no rotations instead of garbage`() {
        val packet = MotionPacket(
            timestampMs = 0L, headYaw = 0f, headPitch = 0f, headRoll = 0f,
            jawOpen = 0f, mouthSmile = 0f, eyeBlinkLeft = 0f, eyeBlinkRight = 0f, browRaise = 0f,
            pose = FloatArray(MotionPacket.POSE_POINT_COUNT * 3),
            poseConfidence = 0f,
            hands = emptyList(), handSides = emptyList(),
        )
        assertTrue(MotionRetargeter.rigRotations(packet).isEmpty())
    }

    @Test
    fun `NaN landmarks never reach the renderer`() {
        val pose = FloatArray(MotionPacket.POSE_POINT_COUNT * 3) { Float.NaN }
        val packet = MotionPacket(
            timestampMs = 0L, headYaw = 0f, headPitch = 0f, headRoll = 0f,
            jawOpen = 0f, mouthSmile = 0f, eyeBlinkLeft = 0f, eyeBlinkRight = 0f, browRaise = 0f,
            pose = pose, poseConfidence = 0.9f, hands = emptyList(), handSides = emptyList(),
        )
        val rotations = MotionRetargeter.rigRotations(packet)
        rotations.values.forEach { quaternion -> assertTrue(quaternion.all { it.isFinite() }) }
    }
}
