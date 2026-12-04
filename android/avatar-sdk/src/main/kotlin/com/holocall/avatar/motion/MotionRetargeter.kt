package com.holocall.avatar.motion

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Turns raw landmark coordinates into the numbers the 3D stage consumes.
 *
 * Pure maths on purpose: it is the part of the tracking pipeline that can be
 * verified on a JVM (see MotionRetargeterTest) instead of "it compiles, ship it".
 *
 * All inputs are MediaPipe normalised landmarks: [x, y, z] with x/y in 0..1,
 * origin top-left, y down. `aspect` = frameWidth / frameHeight, used to undo
 * the non-square pixel grid before measuring angles.
 */
object MotionRetargeter {

    data class HeadAngles(val yaw: Float, val pitch: Float, val roll: Float)

    data class FaceCoefficients(
        val jawOpen: Float = 0f,
        val mouthSmile: Float = 0f,
        val eyeBlinkLeft: Float = 0f,
        val eyeBlinkRight: Float = 0f,
        val browRaise: Float = 0f,
    )

    /**
     * Head rotation from a face mesh.
     *
     * @param nose     landmark 1 (nose tip)
     * @param leftEye  landmark 263 (outer corner of the subject's left eye)
     * @param rightEye landmark 33 (outer corner of the subject's right eye)
     * @param forehead landmark 10 (top centre of the forehead)
     * @param chin     landmark 152 (bottom of the chin)
     */
    fun headFromFace(
        nose: FloatArray,
        leftEye: FloatArray,
        rightEye: FloatArray,
        forehead: FloatArray,
        chin: FloatArray,
    ): HeadAngles {
        val eyeMidX = (leftEye[0] + rightEye[0]) * 0.5f
        val eyeMidY = (leftEye[1] + rightEye[1]) * 0.5f
        val eyeSpan = max(hypot(leftEye[0] - rightEye[0], leftEye[1] - rightEye[1]), 1e-4f)
        val faceHeight = max(hypot(forehead[0] - chin[0], forehead[1] - chin[1]), 1e-4f)

        // Roll: the line between the eyes tilts with the head.
        val roll = Math.toDegrees(
            atan2((leftEye[1] - rightEye[1]).toDouble(), (leftEye[0] - rightEye[0]).toDouble()),
        ).toFloat()

        // Yaw: the nose slides sideways relative to the eye line. ±0.5 eye-span
        // ≈ ±45°, which is the range a normal face reaches.
        val yaw = ((nose[0] - eyeMidX) / (eyeSpan * 0.5f)) * 45f

        // Pitch: the nose slides vertically relative to the eye-to-chin axis.
        val vertical = (nose[1] - eyeMidY) / faceHeight
        val pitch = (vertical - 0.30f) * 90f

        return HeadAngles(
            yaw = clamp(yaw, -75f, 75f),
            pitch = clamp(pitch, -50f, 50f),
            roll = clamp(roll, -60f, 60f),
        )
    }

    /**
     * Flexion at joint [b], in degrees (180° = straight segment, 0° = fully folded).
     * Example: shoulder → elbow → wrist gives elbow flexion.
     */
    fun flexionDegrees(a: FloatArray, b: FloatArray, c: FloatArray, aspect: Float): Float {
        val abx = (b[0] - a[0]) * aspect
        val aby = b[1] - a[1]
        val cbx = (c[0] - b[0]) * aspect
        val cby = c[1] - b[1]
        val dot = abx * cbx + aby * cby
        val magA = hypot(abx, aby)
        val magB = hypot(cbx, cby)
        if (magA < 1e-5f || magB < 1e-5f) return 180f
        val cosine = (dot / (magA * magB)).coerceIn(-1f, 1f)
        return Math.toDegrees(kotlin.math.acos(cosine).toDouble()).toFloat()
    }

    /** Elevation of the upper arm away from the torso, in degrees. */
    fun shoulderAbductionDegrees(
        hip: FloatArray,
        shoulder: FloatArray,
        elbow: FloatArray,
        aspect: Float,
    ): Float {
        val torsoX = (shoulder[0] - hip[0]) * aspect
        val torsoY = shoulder[1] - hip[1]
        val armX = (elbow[0] - shoulder[0]) * aspect
        val armY = elbow[1] - shoulder[1]
        val torsoMag = hypot(torsoX, torsoY)
        val armMag = hypot(armX, armY)
        if (torsoMag < 1e-5f || armMag < 1e-5f) return 0f
        val cosine = ((torsoX * armX + torsoY * armY) / (torsoMag * armMag)).coerceIn(-1f, 1f)
        return Math.toDegrees(kotlin.math.acos(cosine).toDouble()).toFloat()
    }

    /**
     * MediaPipe Face Landmarker emits 52 ARKit-style blendshapes. The stage only
     * needs five of them, and left/right pairs are merged where a single value
     * drives the procedural face.
     */
    fun mapBlendshapes(scores: Map<String, Float>): FaceCoefficients {
        fun value(name: String) = (scores[name] ?: 0f).coerceIn(0f, 1f)
        return FaceCoefficients(
            jawOpen = value("jawOpen"),
            mouthSmile = max(value("mouthSmileLeft"), value("mouthSmileRight")),
            eyeBlinkLeft = value("eyeBlinkLeft"),
            eyeBlinkRight = value("eyeBlinkRight"),
            browRaise = max(
                max(value("browInnerUp"), value("browOuterUpLeft")),
                value("browOuterUpRight"),
            ),
        )
    }

    /**
     * Pack raw pose landmarks (33 points) into the 13 points the packet keeps.
     * Missing/low-confidence points are copied as zeros and lower the confidence.
     */
    fun compactPose(landmarks: List<FloatArray>, visibilities: List<Float>): Pair<FloatArray, Float> {
        if (landmarks.size < 33) return FloatArray(MotionPacket.POSE_POINT_COUNT * 3) to 0f
        val out = FloatArray(MotionPacket.POSE_POINT_COUNT * 3)
        var total = 0f
        MotionPacket.POSE_LANDMARK_IDS.forEachIndexed { slot, landmarkId ->
            val point = landmarks[landmarkId]
            out[slot * 3] = point[0]
            out[slot * 3 + 1] = point[1]
            out[slot * 3 + 2] = point[2]
            total += visibilities.getOrElse(landmarkId) { 0.5f }
        }
        return out to (total / MotionPacket.POSE_LANDMARK_IDS.size).coerceIn(0f, 1f)
    }

    /**
     * Approximate eye openness 0..1 from the upper/lower eyelid landmarks of the
     * face mesh (ids 159/145 left eye, 386/374 right eye). Faces seen from an
     * angle are less reliable, so the value is scaled by head yaw.
     */
    fun eyeOpenness(
        upper: FloatArray,
        lower: FloatArray,
        eyeOuter: FloatArray,
        eyeInner: FloatArray,
        headYawDegrees: Float,
    ): Float {
        val eyeWidth = hypot((eyeOuter[0] - eyeInner[0]) * 1f, eyeOuter[1] - eyeInner[1])
        val lidGap = abs(lower[1] - upper[1])
        if (eyeWidth < 1e-5f) return 1f
        val ratio = (lidGap / eyeWidth).coerceIn(0f, 1f)
        val faceForward = 1f - min(abs(headYawDegrees) / 70f, 1f) * 0.6f
        return (ratio / 0.28f * faceForward).coerceIn(0f, 1f)
    }

    private fun clamp(value: Float, min: Float, max: Float): Float =
        if (value.isFinite()) value.coerceIn(min, max) else 0f
}
