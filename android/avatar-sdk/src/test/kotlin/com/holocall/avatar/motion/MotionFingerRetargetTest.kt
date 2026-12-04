package com.holocall.avatar.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionFingerRetargetTest {

    /** Builds one hand; [curl] 0 = flat, 1 = fully folded. */
    private fun hand(curl: Float): FloatArray {
        val points = FloatArray(63)
        fun set(i: Int, x: Float, y: Float) {
            points[i * 3] = x; points[i * 3 + 1] = y; points[i * 3 + 2] = 0f
        }
        set(0, 0.5f, 0.9f)
        for (slot in 0..4) {
            val base = 1 + slot * 4
            val x = 0.45f + slot * 0.025f
            set(base, x, 0.80f)
            set(base + 1, x, 0.76f - curl * 0.02f)
            // The tip travels back towards the palm as the finger folds.
            set(base + 2, x, 0.73f - curl * 0.04f)
            set(base + 3, x + curl * 0.05f, 0.70f + curl * 0.12f)
        }
        return points
    }

    private fun packet(hands: List<FloatArray>, sides: List<Int>) = MotionPacket(
        timestampMs = 1L, headYaw = 0f, headPitch = 0f, headRoll = 0f,
        jawOpen = 0f, mouthSmile = 0f, eyeBlinkLeft = 0f, eyeBlinkRight = 0f, browRaise = 0f,
        pose = FloatArray(MotionPacket.POSE_POINT_COUNT * 3), poseConfidence = 0f,
        hands = hands, handSides = sides,
    )

    @Test
    fun `ten fingers are driven from two hands`() {
        val rotations = MotionRetargeter.fingerRotations(
            packet(listOf(hand(0f), hand(0f)), listOf(1, 0)),
        )
        assertEquals(10, rotations.size)
        listOf("thumbL", "indexL", "middleL", "ringL", "littleL").forEach {
            assertTrue("missing $it", rotations.containsKey(it))
        }
        listOf("thumbR", "indexR", "middleR", "ringR", "littleR").forEach {
            assertTrue("missing $it", rotations.containsKey(it))
        }
    }

    @Test
    fun `a fist folds further than an open hand`() {
        // Side 0 is the person's left hand in the wire format.
        val open = MotionRetargeter.fingerRotations(packet(listOf(hand(0f)), listOf(0)))
        val fist = MotionRetargeter.fingerRotations(packet(listOf(hand(1f)), listOf(0)))
        val openAngle = kotlin.math.abs(open.getValue("indexL")[0])
        val fistAngle = kotlin.math.abs(fist.getValue("indexL")[0])
        assertTrue("fist $fistAngle should exceed open $openAngle", fistAngle > openAngle)
        assertTrue("curl must stay bounded", fistAngle < 1f)
    }

    @Test
    fun `no hands means resting fingers, not garbage rotations`() {
        assertTrue(MotionRetargeter.fingerRotations(packet(emptyList(), emptyList())).isEmpty())
    }

    @Test
    fun `a truncated hand is ignored`() {
        assertTrue(MotionRetargeter.fingerRotations(packet(listOf(FloatArray(12)), listOf(1))).isEmpty())
    }

    @Test
    fun `body rotations include the fingers when hands are present`() {
        val pose = FloatArray(MotionPacket.POSE_POINT_COUNT * 3)
        fun set(index: Int, x: Float, y: Float) {
            pose[index * 3] = x; pose[index * 3 + 1] = y
        }
        set(MotionPacket.LEFT_SHOULDER, 0.4f, 0.3f)
        set(MotionPacket.LEFT_ELBOW, 0.4f, 0.45f)
        set(MotionPacket.LEFT_WRIST, 0.4f, 0.6f)
        set(MotionPacket.RIGHT_SHOULDER, 0.6f, 0.3f)
        set(MotionPacket.RIGHT_ELBOW, 0.6f, 0.45f)
        set(MotionPacket.RIGHT_WRIST, 0.6f, 0.6f)
        set(MotionPacket.LEFT_HIP, 0.46f, 0.55f)
        set(MotionPacket.LEFT_KNEE, 0.46f, 0.75f)
        set(MotionPacket.LEFT_ANKLE, 0.46f, 0.95f)
        set(MotionPacket.RIGHT_HIP, 0.54f, 0.55f)
        set(MotionPacket.RIGHT_KNEE, 0.54f, 0.72f)
        set(MotionPacket.RIGHT_ANKLE, 0.58f, 0.95f)
        val full = MotionPacket(
            timestampMs = 1L, headYaw = 0f, headPitch = 0f, headRoll = 0f,
            jawOpen = 0f, mouthSmile = 0f, eyeBlinkLeft = 0f, eyeBlinkRight = 0f, browRaise = 0f,
            pose = pose, poseConfidence = 0.9f,
            hands = listOf(hand(0.3f), hand(0.6f)), handSides = listOf(1, 0),
        )
        val rotations = MotionRetargeter.rigRotations(full)
        assertTrue(rotations.containsKey("indexL"))
        assertTrue(rotations.containsKey("indexR"))
        rotations.values.forEach { q -> assertTrue(q.all { it.isFinite() }) }
    }
}
