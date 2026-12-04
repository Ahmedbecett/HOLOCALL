package com.holocall.avatar.motion

/**
 * One frame of a real person's motion, ready to be sent to the peer.
 *
 * Why a binary packet instead of JSON: a call is already carrying audio and
 * video. A JSON landmark dump is ~1 KB per frame, i.e. ~120 kbit/s at 15 fps —
 * as much as the video itself. Everything here is quantised (angles to whole
 * degrees, normalised coordinates to 1/1000, blendshapes to 8 bits) and packed
 * into ~250 bytes, then Base64 for the text transport.
 *
 * Coordinate convention: MediaPipe normalised landmarks, x/y in 0..1 with the
 * origin at the TOP-LEFT of the frame and y growing DOWNWARDS, z roughly in
 * the same scale as x (negative = towards the camera).
 */
class MotionPacket(
    val timestampMs: Long,
    /** Head rotation in degrees, already smoothed by the tracker. */
    val headYaw: Float,
    val headPitch: Float,
    val headRoll: Float,
    /** ARKit-style facial coefficients, all 0..1. */
    val jawOpen: Float,
    val mouthSmile: Float,
    val eyeBlinkLeft: Float,
    val eyeBlinkRight: Float,
    val browRaise: Float,
    /** [POSE_POINT_COUNT] landmarks: shoulders, elbows, wrists, hips, knees, ankles, nose. */
    val pose: FloatArray,
    val poseConfidence: Float,
    /** Up to two hands, each [HAND_POINT_COUNT] * 3 values; empty when no hand is visible. */
    val hands: List<FloatArray>,
    /** 0 = left, 1 = right — parallel to [hands]. */
    val handSides: List<Int>,
) {
    fun hasPose(): Boolean = pose.size >= POSE_POINT_COUNT * 3 && poseConfidence > 0.15f

    fun hasHands(): Boolean = hands.isNotEmpty()

    fun copyNormalised(): MotionPacket = MotionPacket(
        timestampMs = timestampMs,
        headYaw = clamp(headYaw, -90f, 90f),
        headPitch = clamp(headPitch, -60f, 60f),
        headRoll = clamp(headRoll, -60f, 60f),
        jawOpen = clamp01(jawOpen),
        mouthSmile = clamp01(mouthSmile),
        eyeBlinkLeft = clamp01(eyeBlinkLeft),
        eyeBlinkRight = clamp01(eyeBlinkRight),
        browRaise = clamp01(browRaise),
        pose = pose,
        poseConfidence = clamp01(poseConfidence),
        hands = hands,
        handSides = handSides,
    )

    fun encode(): String {
        val poseCount = if (hasPose()) POSE_POINT_COUNT else 0
        val handList = hands.filter { it.size >= HAND_POINT_COUNT * 3 }.take(2)
        // 15 = version+flags+timestamp+angles+blendshapes+poseCount,
        // then pose, confidence byte, handCount byte, and each hand.
        val size = 15 + poseCount * 6 + 2 + handList.size * (1 + HAND_POINT_COUNT * 6)
        val out = ByteArray(size)
        var i = 0
        out[i++] = VERSION.toByte()
        out[i++] = ((if (poseCount > 0) FLAG_POSE else 0) or
            (if (handList.isNotEmpty()) FLAG_HANDS else 0) or FLAG_FACE).toByte()
        putInt(out, i, (timestampMs and 0xFFFFFFFFL).toInt()); i += 4
        out[i++] = clamp(headYaw, -127f, 127f).toInt().toByte()
        out[i++] = clamp(headPitch, -127f, 127f).toInt().toByte()
        out[i++] = clamp(headRoll, -127f, 127f).toInt().toByte()
        out[i++] = (clamp01(jawOpen) * 255f).toInt().toByte()
        out[i++] = (clamp01(mouthSmile) * 255f).toInt().toByte()
        out[i++] = (clamp01(eyeBlinkLeft) * 255f).toInt().toByte()
        out[i++] = (clamp01(eyeBlinkRight) * 255f).toInt().toByte()
        out[i++] = (clamp01(browRaise) * 255f).toInt().toByte()
        out[i++] = poseCount.toByte()
        for (index in 0 until poseCount * 3) {
            putShort(out, i, quantize(pose[index])); i += 2
        }
        out[i++] = (clamp01(poseConfidence) * 255f).toInt().toByte()
        out[i++] = handList.size.toByte()
        handList.forEachIndexed { handIndex, hand ->
            out[i++] = (handSides.getOrElse(handIndex) { 2 }).toByte()
            for (component in 0 until HAND_POINT_COUNT * 3) {
                putShort(out, i, quantize(hand[component])); i += 2
            }
        }
        return Base64Codec.encode(out)
    }

    companion object {
        const val VERSION = 1
        const val POSE_POINT_COUNT = 13
        const val HAND_POINT_COUNT = 21
        /** Hard cap on one packet, so a malicious peer cannot flood the room. */
        const val MAX_ENCODED_CHARS = 1400
        const val MAX_PACKET_BYTES = 900

        private const val FLAG_FACE = 1
        private const val FLAG_POSE = 2
        private const val FLAG_HANDS = 4

        /** Index of each pose point inside [pose], in the MediaPipe pose order. */
        const val NOSE = 0
        const val LEFT_SHOULDER = 1
        const val RIGHT_SHOULDER = 2
        const val LEFT_ELBOW = 3
        const val RIGHT_ELBOW = 4
        const val LEFT_WRIST = 5
        const val RIGHT_WRIST = 6
        const val LEFT_HIP = 7
        const val RIGHT_HIP = 8
        const val LEFT_KNEE = 9
        const val RIGHT_KNEE = 10
        const val LEFT_ANKLE = 11
        const val RIGHT_ANKLE = 12

        /** MediaPipe pose landmark ids (33-point model) for the points above. */
        val POSE_LANDMARK_IDS = intArrayOf(0, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28)

        fun decode(encoded: String?): MotionPacket? {
            if (encoded.isNullOrBlank() || encoded.length > MAX_ENCODED_CHARS) return null
            val bytes = runCatching { Base64Codec.decode(encoded) }.getOrNull() ?: return null
            if (bytes.size < 15 || bytes.size > MAX_PACKET_BYTES) return null
            if (bytes[0].toInt() != VERSION) return null
            val flags = bytes[1].toInt()
            val timestamp = (readInt(bytes, 2).toLong() and 0xFFFFFFFFL)
            var i = 6
            val yaw = bytes[i++].toFloat()
            val pitch = bytes[i++].toFloat()
            val roll = bytes[i++].toFloat()
            val jaw = (bytes[i++].toInt() and 0xFF) / 255f
            val smile = (bytes[i++].toInt() and 0xFF) / 255f
            val blinkL = (bytes[i++].toInt() and 0xFF) / 255f
            val blinkR = (bytes[i++].toInt() and 0xFF) / 255f
            val brow = (bytes[i++].toInt() and 0xFF) / 255f
            val poseCount = bytes[i++].toInt() and 0xFF
            if (poseCount != 0 && poseCount != POSE_POINT_COUNT) return null
            val pose = FloatArray(POSE_POINT_COUNT * 3)
            for (index in 0 until poseCount * 3) {
                if (i + 2 > bytes.size) return null
                pose[index] = readShort(bytes, i) / 1000f
                i += 2
            }
            if (i >= bytes.size) return null
            val confidence = (bytes[i++].toInt() and 0xFF) / 255f
            if (i >= bytes.size) return null
            val handCount = bytes[i++].toInt() and 0xFF
            if (handCount > 2) return null
            val hands = ArrayList<FloatArray>(handCount)
            val sides = ArrayList<Int>(handCount)
            repeat(handCount) {
                if (i >= bytes.size) return null
                sides.add(bytes[i++].toInt())
                val hand = FloatArray(HAND_POINT_COUNT * 3)
                for (component in 0 until HAND_POINT_COUNT * 3) {
                    if (i + 2 > bytes.size) return null
                    hand[component] = readShort(bytes, i) / 1000f
                    i += 2
                }
                hands.add(hand)
            }
            if (flags and FLAG_FACE == 0) return null
            return MotionPacket(
                timestampMs = timestamp,
                headYaw = yaw,
                headPitch = pitch,
                headRoll = roll,
                jawOpen = jaw,
                mouthSmile = smile,
                eyeBlinkLeft = blinkL,
                eyeBlinkRight = blinkR,
                browRaise = brow,
                pose = pose,
                poseConfidence = confidence,
                hands = hands,
                handSides = sides,
            )
        }

        private fun quantize(value: Float): Int =
            (if (value.isFinite()) value else 0f).times(1000f).toInt().coerceIn(-32768, 32767)

        private fun clamp(value: Float, min: Float, max: Float): Float =
            if (value.isFinite()) value.coerceIn(min, max) else 0f

        private fun clamp01(value: Float): Float = clamp(value, 0f, 1f)

        private fun putInt(target: ByteArray, offset: Int, value: Int) {
            target[offset] = (value ushr 24).toByte()
            target[offset + 1] = (value ushr 16).toByte()
            target[offset + 2] = (value ushr 8).toByte()
            target[offset + 3] = value.toByte()
        }

        private fun putShort(target: ByteArray, offset: Int, value: Int) {
            target[offset] = (value ushr 8).toByte()
            target[offset + 1] = value.toByte()
        }

        private fun readInt(source: ByteArray, offset: Int): Int =
            ((source[offset].toInt() and 0xFF) shl 24) or
                ((source[offset + 1].toInt() and 0xFF) shl 16) or
                ((source[offset + 2].toInt() and 0xFF) shl 8) or
                (source[offset + 3].toInt() and 0xFF)

        private fun readShort(source: ByteArray, offset: Int): Int =
            (((source[offset].toInt() and 0xFF) shl 8) or (source[offset + 1].toInt() and 0xFF)).toShort().toInt()
    }
}

/**
 * Minimal, dependency-free Base64: `android.util.Base64` would make the codec
 * untestable on the JVM and `java.util.Base64` needs API 26 (minSdk is 24).
 */
internal object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(data: ByteArray): String {
        val builder = StringBuilder((data.size + 2) / 3 * 4)
        var index = 0
        while (index < data.size) {
            val b0 = data[index].toInt() and 0xFF
            val b1 = if (index + 1 < data.size) data[index + 1].toInt() and 0xFF else -1
            val b2 = if (index + 2 < data.size) data[index + 2].toInt() and 0xFF else -1
            builder.append(ALPHABET[b0 ushr 2])
            builder.append(
                ALPHABET[
                    ((b0 and 0x03) shl 4) or (if (b1 >= 0) (b1 ushr 4) else 0),
                ],
            )
            builder.append(if (b1 >= 0) ALPHABET[((b1 and 0x0F) shl 2) or (if (b2 >= 0) (b2 ushr 6) else 0)] else '=')
            builder.append(if (b2 >= 0) ALPHABET[b2 and 0x3F] else '=')
            index += 3
        }
        return builder.toString()
    }

    fun decode(text: String): ByteArray {
        val clean = text.filter { it != '\n' && it != '\r' && it != '=' }
        require(clean.length % 4 != 1) { "Invalid base64 length" }
        val output = ByteArray(clean.length * 3 / 4)
        var buffer = 0
        var bits = 0
        var written = 0
        for (char in clean) {
            val value = ALPHABET.indexOf(char)
            require(value >= 0) { "Invalid base64 character" }
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                output[written++] = (buffer ushr bits).toByte()
            }
        }
        return if (written == output.size) output else output.copyOf(written)
    }
}
