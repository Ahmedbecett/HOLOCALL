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
        // Neutral pitch is defined against the eye-line→chin span (a real nose
        // tip sits ~0.30 of that span below the eyes), not the whole face.
        val faceHeight = max(abs(chin[1] - eyeMidY) + abs(forehead[1] - eyeMidY) * 0.15f, 1e-4f)

        // Roll: the line between the eyes tilts with the head. The horizontal
        // span is taken as a distance (|dx|), otherwise a face whose "left eye"
        // sits left of the "right eye" in image space reads as a 180° roll.
        val roll = Math.toDegrees(
            atan2(
                (leftEye[1] - rightEye[1]).toDouble(),
                (abs(leftEye[0] - rightEye[0]) + 1e-4f).toDouble(),
            ),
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
        // `acos` gives the angle BETWEEN the two segments (0° when they are in a
        // line). Anatomical flexion is the interior joint angle, so a straight
        // limb is 180° and a fully folded one is 0°.
        return 180f - Math.toDegrees(kotlin.math.acos(cosine).toDouble()).toFloat()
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


    /**
     * Retarget a tracked skeleton onto the persona rig's joint names.
     *
     * The persona body is rigid-skinned (one joint per limb segment), so a
     * limb is moved by rotating its joint — no IK solver needed and nothing to
     * diverge. Angles come from the tracked landmarks, not from guesses:
     *
     *  * shoulder: sideways raise (about Z) from the shoulder→elbow vector, and
     *    forward swing (about X) from the landmark depth difference;
     *  * elbow/knee: flexion from the three-point angle (180° = straight);
     *  * hip: abduction from the hip→knee vector.
     *
     * Everything is clamped to human ranges, and any non-finite input yields an
     * empty map so a corrupt packet can never turn the avatar inside out.
     */
    fun rigRotations(packet: MotionPacket): Map<String, FloatArray> {
        if (!packet.hasPose()) return emptyMap()
        val points = packet.pose
        fun point(index: Int): FloatArray =
            floatArrayOf(points[index * 3], points[index * 3 + 1], points[index * 3 + 2])

        val leftShoulder = point(MotionPacket.LEFT_SHOULDER)
        val rightShoulder = point(MotionPacket.RIGHT_SHOULDER)
        val leftElbow = point(MotionPacket.LEFT_ELBOW)
        val rightElbow = point(MotionPacket.RIGHT_ELBOW)
        val leftWrist = point(MotionPacket.LEFT_WRIST)
        val rightWrist = point(MotionPacket.RIGHT_WRIST)
        val leftHip = point(MotionPacket.LEFT_HIP)
        val rightHip = point(MotionPacket.RIGHT_HIP)
        val leftKnee = point(MotionPacket.LEFT_KNEE)
        val rightKnee = point(MotionPacket.RIGHT_KNEE)
        val leftAnkle = point(MotionPacket.LEFT_ANKLE)
        val rightAnkle = point(MotionPacket.RIGHT_ANKLE)

        val rotations = LinkedHashMap<String, FloatArray>(8)

        // Determine outward horizontal sign from the shoulders themselves so both
        // mirrored front cameras (leftShoulder.x < rightShoulder.x) and unmirrored
        // rear cameras (leftShoulder.x > rightShoulder.x) raise arms outward cleanly.
        val leftOutwardSign = if (leftShoulder[0] <= rightShoulder[0]) -1f else 1f
        val rightOutwardSign = -leftOutwardSign

        // ---- arms ----------------------------------------------------------
        rotations["shoulderL"] = armQuaternion(leftShoulder, leftElbow, outwardSign = leftOutwardSign)
        rotations["shoulderR"] = armQuaternion(rightShoulder, rightElbow, outwardSign = rightOutwardSign)
        // The rig bends the forearm at the elbow; a straight arm = no rotation.
        rotations["elbowL"] = axisAngle(
            1f, 0f, 0f,
            -Math.toRadians(((180f - flexionDegrees(leftShoulder, leftElbow, leftWrist, 1f)).coerceIn(0f, 150f)).toDouble()).toFloat(),
        )
        rotations["elbowR"] = axisAngle(
            1f, 0f, 0f,
            -Math.toRadians(((180f - flexionDegrees(rightShoulder, rightElbow, rightWrist, 1f)).coerceIn(0f, 150f)).toDouble()).toFloat(),
        )

        // ---- legs ----------------------------------------------------------
        rotations["hipL"] = legQuaternion(leftHip, leftKnee, outwardSign = leftOutwardSign)
        rotations["hipR"] = legQuaternion(rightHip, rightKnee, outwardSign = rightOutwardSign)
        rotations["kneeL"] = axisAngle(
            1f, 0f, 0f,
            Math.toRadians((180f - flexionDegrees(leftHip, leftKnee, leftAnkle, 1f)).coerceIn(0f, 120f).toDouble()).toFloat(),
        )
        rotations["kneeR"] = axisAngle(
            1f, 0f, 0f,
            Math.toRadians((180f - flexionDegrees(rightHip, rightKnee, rightAnkle, 1f)).coerceIn(0f, 120f).toDouble()).toFloat(),
        )

        // ---- fingers -------------------------------------------------------
        rotations.putAll(fingerRotations(packet))

        return rotations.filterValues { quaternion -> quaternion.all { it.isFinite() } }
    }

    /**
     * Curl each of the ten fingers from the tracked hand landmarks.
     *
     * MediaPipe's hand layout is fixed: wrist = 0, then five fingers of four
     * joints each (thumb 1-4, index 5-8, middle 9-12, ring 13-16, little
     * 17-20). Curl is the bend at the knuckle (180° = straight), scaled to the
     * rig's hinge range. A hand that is missing from the packet simply produces
     * no keys, so the fingers rest instead of jumping.
     */
    fun fingerRotations(packet: MotionPacket): Map<String, FloatArray> {
        if (packet.hands.isEmpty()) return emptyMap()
        val result = HashMap<String, FloatArray>(10)
        packet.hands.forEachIndexed { handIndex, points ->
            if (points.size < HAND_POINT_COUNT_3) return@forEachIndexed
            // Encoder convention: 0 = the person's left hand, 1 = the right.
            val side = packet.handSides.getOrNull(handIndex) ?: handIndex
            val suffix = if (side == 0) "L" else "R"
            fun point(index: Int) = floatArrayOf(
                points[index * 3], points[index * 3 + 1], points[index * 3 + 2],
            )
            FINGER_NAMES.forEachIndexed { slot, name ->
                val mcp = point(1 + slot * 4)
                val pip = point(2 + slot * 4)
                val tip = point(4 + slot * 4)
                val bend = (180f - flexionDegrees(mcp, pip, tip, 1f)).coerceIn(0f, 100f)
                result["$name$suffix"] = axisAngle(
                    1f, 0f, 0f,
                    -Math.toRadians(bend.toDouble()).toFloat(),
                )
            }
        }
        return result
    }

    /** Raise (Z) + swing (X) of one upper arm, from the tracked shoulder/elbow. */
    private fun armQuaternion(shoulder: FloatArray, elbow: FloatArray, outwardSign: Float): FloatArray {
        val outward = (elbow[0] - shoulder[0]) * outwardSign
        val dy = elbow[1] - shoulder[1] // MediaPipe y points downward: hanging arm => dy > 0
        val dz = elbow[2] - shoulder[2]
        // 0° when hanging down (outward=0, dy>0), 90° when horizontal (outward>0, dy=0),
        // up to 110° when raised overhead (dy<0).
        val raise = Math.toDegrees(atan2(outward.toDouble(), dy.toDouble())).toFloat()
        // Towards/away from the camera: depth of the elbow relative to the arm length.
        val length = hypot(hypot(outward, dy), dz).coerceAtLeast(1e-4f)
        val swing = Math.toDegrees(kotlin.math.asin((dz / length).coerceIn(-1f, 1f).toDouble())).toFloat()
        return multiply(
            axisAngle(0f, 0f, 1f, Math.toRadians(clampIfFinite(raise, -10f, 110f).toDouble()).toFloat()),
            axisAngle(1f, 0f, 0f, Math.toRadians(clampIfFinite(swing, -45f, 45f).toDouble()).toFloat()),
        )
    }

    /** Abduction of one leg from the tracked hip/knee vector. */
    private fun legQuaternion(hip: FloatArray, knee: FloatArray, outwardSign: Float): FloatArray {
        val outward = (knee[0] - hip[0]) * outwardSign
        val dy = knee[1] - hip[1]
        val abduction = Math.toDegrees(atan2(outward.toDouble(), max(dy, 1e-4f).toDouble())).toFloat()
        return axisAngle(0f, 0f, 1f, Math.toRadians(clampIfFinite(abduction, -35f, 35f).toDouble()).toFloat())
    }

    private fun clampIfFinite(value: Float, min: Float, max: Float): Float =
        if (value.isFinite()) value.coerceIn(min, max) else 0f

    /** Quaternion (xyzw) for a rotation of [radians] around the given axis. */
    fun axisAngle(x: Float, y: Float, z: Float, radians: Float): FloatArray {
        if (!radians.isFinite()) return floatArrayOf(0f, 0f, 0f, 1f)
        val magnitude = hypot(hypot(x, y), z)
        if (magnitude < 1e-6f) return floatArrayOf(0f, 0f, 0f, 1f)
        val half = radians * 0.5f
        val sin = kotlin.math.sin(half) / magnitude
        return floatArrayOf(x * sin, y * sin, z * sin, kotlin.math.cos(half))
    }

    /** Hamilton product (xyzw), matching the renderer's convention. */
    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val ax = a[0]; val ay = a[1]; val az = a[2]; val aw = a[3]
        val bx = b[0]; val by = b[1]; val bz = b[2]; val bw = b[3]
        return floatArrayOf(
            aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
            aw * bw - ax * bx - ay * by - az * bz,
        )
    }

    /** 21 landmarks x 3 components. */
    private const val HAND_POINT_COUNT_3 = 63

    private val FINGER_NAMES = listOf("thumb", "index", "middle", "ring", "little")

    private fun clamp(value: Float, min: Float, max: Float): Float =
        if (value.isFinite()) value.coerceIn(min, max) else 0f
}
