package com.holocall.avatar

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A REAL human body for the HOLOCALL AI companions.
 *
 * Why this file exists: the AI screen used to render the GL fallback, a stack
 * of plain boxes lit by the hologram cone — on a phone that reads as "a blue
 * light beam with nothing inside it". The product rule is explicit: a visible
 * body (head, face, torso, arms, legs) must be on screen, never just glow.
 *
 * This builds a shaded, rigged humanoid mesh at runtime and gives it a tiny
 * skeleton, so the existing renderer animates it for free:
 *  - node "head"  → turns toward the user with the real head yaw/roll
 *  - node "jaw"   → opens with the speech amplitude (mouth sync)
 *  - idle breathing is driven by the pose pass every frame
 *
 * Every primitive carries per-vertex RGBA, so the three companions are three
 * visibly different people (build, height, skin, hair, clothes), not one body
 * with a renamed button.
 */
object PersonaHumanoid {

    /** Visual identity of one companion. Colours are linear RGBA 0..1. */
    data class Look(
        val id: String,
        val heightScale: Float,
        val shoulderScale: Float,
        val hipScale: Float,
        val skin: FloatArray,
        val hair: FloatArray,
        val top: FloatArray,
        val bottom: FloatArray,
        val shoe: FloatArray,
        val eye: FloatArray,
        val lip: FloatArray,
        val hairStyle: Int, // 0 = cropped, 1 = bun, 2 = long
    )

    fun look(personaId: String?): Look = when (personaId?.uppercase()) {
        "ATLAS" -> Look(
            id = "ATLAS",
            heightScale = 1.045f,
            shoulderScale = 1.14f,
            hipScale = 0.98f,
            skin = rgb(0.78f, 0.62f, 0.50f),
            hair = rgb(0.20f, 0.17f, 0.16f),
            top = rgb(0.16f, 0.32f, 0.62f),
            bottom = rgb(0.13f, 0.15f, 0.20f),
            shoe = rgb(0.10f, 0.10f, 0.12f),
            eye = rgb(0.10f, 0.22f, 0.30f),
            lip = rgb(0.55f, 0.35f, 0.32f),
            hairStyle = 0,
        )
        "LUMI" -> Look(
            id = "LUMI",
            heightScale = 0.96f,
            shoulderScale = 0.94f,
            hipScale = 1.02f,
            skin = rgb(0.86f, 0.70f, 0.58f),
            hair = rgb(0.42f, 0.24f, 0.13f),
            top = rgb(0.42f, 0.24f, 0.62f),
            bottom = rgb(0.24f, 0.20f, 0.30f),
            shoe = rgb(0.16f, 0.12f, 0.18f),
            eye = rgb(0.18f, 0.32f, 0.26f),
            lip = rgb(0.62f, 0.34f, 0.36f),
            hairStyle = 2,
        )
        else -> Look(
            id = "NOVA",
            heightScale = 1.0f,
            shoulderScale = 0.98f,
            hipScale = 1.05f,
            skin = rgb(0.82f, 0.66f, 0.55f),
            hair = rgb(0.14f, 0.13f, 0.18f),
            top = rgb(0.16f, 0.55f, 0.82f),
            bottom = rgb(0.16f, 0.18f, 0.26f),
            shoe = rgb(0.12f, 0.12f, 0.16f),
            eye = rgb(0.16f, 0.36f, 0.52f),
            lip = rgb(0.66f, 0.36f, 0.38f),
            hairStyle = 1,
        )
    }

    /** Builds the rigged, coloured mesh for one companion. */
    fun build(look: Look): GlbParser.Model {
        val h = look.heightScale
        val s = look.shoulderScale
        val w = look.hipScale

        // ---- skeleton (metres, feet on y = 0) --------------------------------
        // Joint order matters: the renderer animates nodes named head/jaw.
        val fingerNames = listOf("thumb", "index", "middle", "ring", "little")
        val bodyPoints = listOf(
            Triple("root", -1, floatArrayOf(0f, 0f, 0f)),
            Triple("hips", 0, floatArrayOf(0f, 0.92f * h, 0f)),
            Triple("spine", 1, floatArrayOf(0f, 0.14f * h, 0f)),
            Triple("chest", 2, floatArrayOf(0f, 0.18f * h, 0f)),
            Triple("neck", 3, floatArrayOf(0f, 0.20f * h, 0f)),
            Triple("head", 4, floatArrayOf(0f, 0.11f * h, 0f)),
            Triple("jaw", 5, floatArrayOf(0f, -0.035f * h, 0.045f * h)),
            Triple("shoulderL", 3, floatArrayOf(-0.175f * s, 0.205f * h, 0f)),
            Triple("elbowL", 7, floatArrayOf(-0.045f * s, -0.265f * h, 0f)),
            Triple("handL", 8, floatArrayOf(-0.020f * s, -0.255f * h, 0f)),
            Triple("shoulderR", 3, floatArrayOf(0.175f * s, 0.205f * h, 0f)),
            Triple("elbowR", 10, floatArrayOf(0.045f * s, -0.265f * h, 0f)),
            Triple("handR", 11, floatArrayOf(0.020f * s, -0.255f * h, 0f)),
            Triple("hipL", 1, floatArrayOf(-0.095f * w, 0f, 0f)),
            Triple("kneeL", 13, floatArrayOf(-0.010f * w, -0.46f * h, 0f)),
            Triple("footL", 14, floatArrayOf(0f, -0.41f * h, 0.02f)),
            Triple("hipR", 1, floatArrayOf(0.095f * w, 0f, 0f)),
            Triple("kneeR", 16, floatArrayOf(0.010f * w, -0.46f * h, 0f)),
            Triple("footR", 17, floatArrayOf(0f, -0.41f * h, 0.02f)),
        )

        // Fingers: one hinge joint per finger, appended AFTER the body so no
        // existing joint index shifts. Parent is the hand joint (index 9 / 12).
        val fingerJoints = ArrayList<Triple<String, Int, FloatArray>>(10)
        for (side in intArrayOf(-1, 1)) {
            val handIndex = if (side < 0) 9 else 12
            val suffix = if (side < 0) "L" else "R"
            fingerNames.forEachIndexed { slot, name ->
                // Knuckle spread across the palm; thumb sits lower and inward.
                val spread = (slot - 2) * 0.014f * s
                val inward = if (name == "thumb") -side * 0.030f * s else 0f
                val drop = if (name == "thumb") -0.042f * h else -0.055f * h
                fingerJoints.add(
                    Triple(
                        "$name$suffix",
                        handIndex,
                        floatArrayOf(spread + inward, drop, 0.006f),
                    ),
                )
            }
        }
        val rigPoints = bodyPoints + fingerJoints
        val jointIndex = rigPoints.mapIndexed { index, it -> it.first to index }.toMap()
        val nodes = rigPoints.map { (name, parent, translation) ->
            GlbParser.RigNode(
                name = name,
                parentIndex = parent,
                translation = translation,
                rotation = floatArrayOf(0f, 0f, 0f, 1f),
                scale = floatArrayOf(1f, 1f, 1f),
                matrix = null,
            )
        }

        // Bind-pose world position of every joint = cumulative translation.
        val worldPos = Array(rigPoints.size) { FloatArray(3) }
        for (i in rigPoints.indices) {
            val parent = rigPoints[i].second
            val local = rigPoints[i].third
            if (parent in 0 until i) {
                for (axis in 0..2) worldPos[i][axis] = worldPos[parent][axis] + local[axis]
            } else {
                for (axis in 0..2) worldPos[i][axis] = local[axis]
            }
        }
        // inverseBind = translate(-worldPosition) (bind pose has no rotation).
        val inverseBind = FloatArray(rigPoints.size * 16)
        for (i in rigPoints.indices) {
            val offset = i * 16
            inverseBind[offset] = 1f; inverseBind[offset + 5] = 1f
            inverseBind[offset + 10] = 1f; inverseBind[offset + 15] = 1f
            inverseBind[offset + 12] = -worldPos[i][0]
            inverseBind[offset + 13] = -worldPos[i][1]
            inverseBind[offset + 14] = -worldPos[i][2]
        }
        val identity = FloatArray(16).also {
            it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f
        }
        val skin = GlbParser.SkinBinding(
            jointNodes = IntArray(rigPoints.size) { it },
            inverseBindMatrices = inverseBind,
            inverseMeshWorld = identity,
        )
        val rig = GlbParser.Rig(nodes = nodes, tracks = emptyList())

        // ---- geometry -------------------------------------------------------
        // ONE closed shell per body part. Earlier versions stacked a second
        // torso, a hair cap and dozens of face ellipsoids on the same surface;
        // coplanar triangles z-fight, which is exactly the stripes/holes seen on
        // the device. Face features are painted into the head's vertex colours
        // instead of being extra geometry, so nothing is coincident.
        val parts = ArrayList<GlbParser.Primitive>(24)
        fun add(points: ArrayList<Float>, colors: ArrayList<Float>, normals: ArrayList<Float>, joint: String) {
            val vertexCount = points.size / 3
            val indices = IntArray(vertexCount * 4)
            val weights = FloatArray(vertexCount * 4)
            val j = jointIndex[joint] ?: 0
            for (v in 0 until vertexCount) {
                indices[v * 4] = j
                weights[v * 4] = 1f
            }
            parts.add(
                GlbParser.Primitive(
                    positions = points.toFloatArray(),
                    normals = normals.toFloatArray(),
                    colors = colors.toFloatArray(),
                    jointIndices = indices,
                    jointWeights = weights,
                    skin = skin,
                ),
            )
        }

        // Torso: hips → shoulders → neck base, in one lathe.
        val torso = lathe(
            profile = arrayOf(
                floatArrayOf(0.86f * h, 0.155f * w),
                floatArrayOf(0.95f * h, 0.145f * w),
                floatArrayOf(1.05f * h, 0.140f * w),
                floatArrayOf(1.18f * h, 0.156f * s),
                floatArrayOf(1.30f * h, 0.176f * s),
                floatArrayOf(1.40f * h, 0.180f * s),
                floatArrayOf(1.45f * h, 0.148f * s),
                floatArrayOf(1.50f * h, 0.080f * s),
            ),
            depth = 0.72f,
            segments = 26,
            color = look.top,
        )
        add(torso.pos, torso.col, torso.nor, "spine")

        // Neck (hidden inside the head and the torso top, so its caps never show).
        val neck = tube(
            x0 = 0f, y0 = 1.46f * h, z0 = -0.004f,
            x1 = 0f, y1 = 1.575f * h, z1 = -0.004f,
            r0 = 0.056f, r1 = 0.050f, segments = 16, color = look.skin,
        )
        add(neck.pos, neck.col, neck.nor, "neck")

        // Head — one sphere; hair, eyes, brows, nose and mouth are colours.
        val headCenterY = 1.655f * h
        val head = headSphere(
            cy = headCenterY,
            rx = 0.098f, ry = 0.118f, rz = 0.104f,
            segments = 28, rings = 20,
            look = look,
        )
        add(head.pos, head.col, head.nor, "head")

        // Arms: shoulder → elbow → wrist as two tubes, plus a hand sphere.
        for (side in intArrayOf(-1, 1)) {
            val sx = side * 0.168f * s
            val ex = side * 0.205f * s
            val wx = side * 0.212f * s
            val shoulderJoint = if (side < 0) "shoulderL" else "shoulderR"
            val elbowJoint = if (side < 0) "elbowL" else "elbowR"
            val handJoint = if (side < 0) "handL" else "handR"

            val upper = tube(
                x0 = sx, y0 = 1.435f * h, z0 = 0f,
                x1 = ex, y1 = 1.16f * h, z1 = 0.004f,
                r0 = 0.058f, r1 = 0.044f, segments = 14, color = look.top,
            )
            add(upper.pos, upper.col, upper.nor, shoulderJoint)

            val fore = tube(
                x0 = ex, y0 = 1.16f * h, z0 = 0.004f,
                x1 = wx, y1 = 0.945f * h, z1 = 0.008f,
                r0 = 0.044f, r1 = 0.034f, segments = 14, color = look.top,
            )
            add(fore.pos, fore.col, fore.nor, elbowJoint)

            val hand = sphere(
                cx = wx, cy = 0.905f * h, cz = 0.010f,
                rx = 0.046f, ry = 0.062f, rz = 0.030f,
                segments = 12, rings = 8,
            ) { _ -> look.skin }
            add(hand.pos, hand.col, hand.nor, handJoint)

            // Fingers: short tapered tubes bound to their own hinge joints.
            val suffix = if (side < 0) "L" else "R"
            fingerNames.forEachIndexed { slot, name ->
                val spread = (slot - 2) * 0.014f * s + (
                    if (name == "thumb") -side * 0.030f * s else 0f
                    )
                val knuckleY = 0.905f * h + (if (name == "thumb") -0.042f * h else -0.055f * h)
                val length = if (name == "thumb") 0.040f * h else (0.062f - slot * 0.004f) * h
                val finger = tube(
                    x0 = wx + spread, y0 = knuckleY, z0 = 0.010f + 0.006f,
                    x1 = wx + spread * 1.15f, y1 = knuckleY - length, z1 = 0.018f,
                    r0 = 0.0105f, r1 = 0.008f, segments = 8, color = look.skin,
                )
                add(finger.pos, finger.col, finger.nor, "$name$suffix")
            }
        }

        // Legs: hip → knee → ankle, plus a foot.
        for (side in intArrayOf(-1, 1)) {
            val hx = side * 0.086f * w
            val kx = side * 0.076f * w
            val ax = side * 0.070f * w
            val hipJoint = if (side < 0) "hipL" else "hipR"
            val kneeJoint = if (side < 0) "kneeL" else "kneeR"
            val footJoint = if (side < 0) "footL" else "footR"

            val thigh = tube(
                x0 = hx, y0 = 0.925f * h, z0 = 0f,
                x1 = kx, y1 = 0.505f * h, z1 = 0.004f,
                r0 = 0.083f, r1 = 0.060f, segments = 14, color = look.bottom,
            )
            add(thigh.pos, thigh.col, thigh.nor, hipJoint)

            val shin = tube(
                x0 = kx, y0 = 0.505f * h, z0 = 0.004f,
                x1 = ax, y1 = 0.095f * h, z1 = 0f,
                r0 = 0.060f, r1 = 0.046f, segments = 14, color = look.bottom,
            )
            add(shin.pos, shin.col, shin.nor, kneeJoint)

            val foot = sphere(
                cx = ax, cy = 0.050f * h, cz = 0.030f,
                rx = 0.056f, ry = 0.050f * h, rz = 0.105f,
                segments = 12, rings = 8,
            ) { normal -> if (normal[1] < -0.2f) look.shoe else look.bottom }
            add(foot.pos, foot.col, foot.nor, footJoint)
        }

        // Bounds from the real vertices (the renderer fits the body to 1.8 m).
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (primitive in parts) {
            val p = primitive.positions
            var i = 0
            while (i < p.size) {
                if (p[i] < minX) minX = p[i]
                if (p[i] > maxX) maxX = p[i]
                if (p[i + 1] < minY) minY = p[i + 1]
                if (p[i + 1] > maxY) maxY = p[i + 1]
                if (p[i + 2] < minZ) minZ = p[i + 2]
                if (p[i + 2] > maxZ) maxZ = p[i + 2]
                i += 3
            }
        }
        return GlbParser.Model(
            primitives = parts,
            bounds = GlbParser.Bounds(
                minX = minX, minY = minY, minZ = minZ,
                maxX = maxX, maxY = maxY, maxZ = maxZ,
            ),
            rig = rig,
        )
    }

    // ------------------------------------------------------------------
    // mesh helpers — every one of them emits ONE closed, convex-ish shell
    // ------------------------------------------------------------------

    private class Part(
        val pos: ArrayList<Float> = ArrayList(),
        val col: ArrayList<Float> = ArrayList(),
        val nor: ArrayList<Float> = ArrayList(),
    ) {
        fun tri(ax: FloatArray, bx: FloatArray, cx: FloatArray, na: FloatArray, nb: FloatArray, nc: FloatArray, ca: FloatArray, cb: FloatArray, cc: FloatArray) {
            push(ax, na, ca); push(bx, nb, cb); push(cx, nc, cc)
        }
        private fun push(p: FloatArray, n: FloatArray, c: FloatArray) {
            pos.add(p[0]); pos.add(p[1]); pos.add(p[2])
            nor.add(n[0]); nor.add(n[1]); nor.add(n[2])
            col.add(c[0]); col.add(c[1]); col.add(c[2]); col.add(1f)
        }
    }

    /** Vertical lathe with flat caps (caps sit inside the neighbouring part). */
    private fun lathe(
        profile: Array<FloatArray>, // [y, radiusX]
        depth: Float,
        segments: Int,
        color: FloatArray,
    ): Part {
        val part = Part()
        val rings = profile.size
        fun ringPoint(ring: Int, segment: Int): FloatArray {
            val angle = (segment.toFloat() / segments) * TWO_PI
            val y = profile[ring][0]
            val rx = profile[ring][1]
            return floatArrayOf(cos(angle) * rx, y, sin(angle) * rx * depth)
        }
        fun ringNormal(segment: Int): FloatArray {
            val angle = (segment.toFloat() / segments) * TWO_PI
            val n = floatArrayOf(cos(angle) / 1f, 0f, sin(angle) / depth)
            val len = sqrt(n[0] * n[0] + n[2] * n[2]).takeIf { it > 1e-5f } ?: 1f
            return floatArrayOf(n[0] / len, 0f, n[2] / len)
        }
        for (ring in 0 until rings - 1) {
            for (segment in 0 until segments) {
                val next = (segment + 1) % segments
                val a = ringPoint(ring, segment)
                val b = ringPoint(ring + 1, segment)
                val c = ringPoint(ring + 1, next)
                val d = ringPoint(ring, next)
                val na = ringNormal(segment)
                val nb = ringNormal(segment)
                val nc = ringNormal(next)
                val nd = ringNormal(next)
                part.tri(a, b, c, na, nb, nc, color, color, color)
                part.tri(a, c, d, na, nc, nd, color, color, color)
            }
        }
        // Caps (hidden inside the legs/hands in practice, but they keep the
        // shell closed so no background can leak through).
        val bottom = profile[0]
        val top = profile[rings - 1]
        for (segment in 0 until segments) {
            val next = (segment + 1) % segments
            val downNormal = floatArrayOf(0f, -1f, 0f)
            part.tri(
                floatArrayOf(0f, bottom[0], 0f),
                ringPoint(0, next), ringPoint(0, segment),
                downNormal, downNormal, downNormal, color, color, color,
            )
            val upNormal = floatArrayOf(0f, 1f, 0f)
            part.tri(
                floatArrayOf(0f, top[0], 0f),
                ringPoint(rings - 1, segment), ringPoint(rings - 1, next),
                upNormal, upNormal, upNormal, color, color, color,
            )
        }
        return part
    }

    /** Straight tapered tube between two points, with flat caps. */
    private fun tube(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        r0: Float, r1: Float,
        segments: Int,
        color: FloatArray,
    ): Part {
        val part = Part()
        val dx = x1 - x0
        val dy = y1 - y0
        val dz = z1 - z0
        val len = sqrt(dx * dx + dy * dy + dz * dz).takeIf { it > 1e-5f } ?: 1f
        val axis = floatArrayOf(dx / len, dy / len, dz / len)
        // Any vector not parallel to the axis gives the first tangent.
        val helper = if (kotlin.math.abs(axis[1]) > 0.9f) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)
        val t1 = normalize(cross(axis, helper))
        val t2 = normalize(cross(axis, t1))

        fun point(segment: Int, end: Boolean): FloatArray {
            val angle = (segment.toFloat() / segments) * TWO_PI
            val radius = if (end) r1 else r0
            val cx = if (end) x1 else x0
            val cy = if (end) y1 else y0
            val cz = if (end) z1 else z0
            val ox = cos(angle) * radius
            val oy = sin(angle) * radius
            return floatArrayOf(
                cx + t1[0] * ox + t2[0] * oy,
                cy + t1[1] * ox + t2[1] * oy,
                cz + t1[2] * ox + t2[2] * oy,
            )
        }
        fun normal(segment: Int): FloatArray {
            val angle = (segment.toFloat() / segments) * TWO_PI
            val ox = cos(angle)
            val oy = sin(angle)
            return floatArrayOf(
                t1[0] * ox + t2[0] * oy,
                t1[1] * ox + t2[1] * oy,
                t1[2] * ox + t2[2] * oy,
            )
        }
        for (segment in 0 until segments) {
            val next = (segment + 1) % segments
            val a = point(segment, false)
            val b = point(segment, true)
            val c = point(next, true)
            val d = point(next, false)
            val na = normal(segment)
            val nc = normal(next)
            part.tri(a, b, c, na, na, nc, color, color, color)
            part.tri(a, c, d, na, nc, nc, color, color, color)
        }
        val startCenter = floatArrayOf(x0, y0, z0)
        val endCenter = floatArrayOf(x1, y1, z1)
        val backAxis = floatArrayOf(-axis[0], -axis[1], -axis[2])
        for (segment in 0 until segments) {
            val next = (segment + 1) % segments
            part.tri(startCenter, point(segment, false), point(next, false), backAxis, backAxis, backAxis, color, color, color)
            part.tri(endCenter, point(next, true), point(segment, true), axis, axis, axis, color, color, color)
        }
        return part
    }

    /** UV sphere with a per-vertex colour function (used for the painted face). */
    private fun sphere(
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        segments: Int, rings: Int,
        colorFor: (FloatArray) -> FloatArray,
    ): Part {
        val part = Part()
        fun point(ring: Int, segment: Int): FloatArray {
            val theta = (ring.toFloat() / rings) * Math.PI.toFloat()
            val phi = (segment.toFloat() / segments) * TWO_PI
            val sx = sin(theta) * cos(phi)
            val sy = cos(theta)
            val sz = sin(theta) * sin(phi)
            return floatArrayOf(cx + sx * rx, cy + sy * ry, cz + sz * rz)
        }
        fun direction(ring: Int, segment: Int): FloatArray {
            val theta = (ring.toFloat() / rings) * Math.PI.toFloat()
            val phi = (segment.toFloat() / segments) * TWO_PI
            return floatArrayOf(
                sin(theta) * cos(phi),
                cos(theta),
                sin(theta) * sin(phi),
            )
        }
        fun normal(ring: Int, segment: Int): FloatArray {
            val theta = (ring.toFloat() / rings) * Math.PI.toFloat()
            val phi = (segment.toFloat() / segments) * TWO_PI
            return normalize(
                floatArrayOf(
                    sin(theta) * cos(phi) / rx,
                    cos(theta) / ry,
                    sin(theta) * sin(phi) / rz,
                ),
            )
        }
        for (ring in 0 until rings) {
            for (segment in 0 until segments) {
                val next = (segment + 1) % segments
                val p00 = point(ring, segment)
                val p01 = point(ring, next)
                val p10 = point(ring + 1, segment)
                val p11 = point(ring + 1, next)
                val n00 = normal(ring, segment)
                val n01 = normal(ring, next)
                val n10 = normal(ring + 1, segment)
                val n11 = normal(ring + 1, next)
                val d00 = direction(ring, segment)
                val d01 = direction(ring, next)
                val d10 = direction(ring + 1, segment)
                val d11 = direction(ring + 1, next)
                part.tri(p00, p10, p11, n00, n10, n11, colorFor(d00), colorFor(d10), colorFor(d11))
                part.tri(p00, p11, p01, n00, n11, n01, colorFor(d00), colorFor(d11), colorFor(d01))
            }
        }
        return part
    }

    /**
     * The head with a painted face: hair on the scalp/back, two eyes, brows,
     * nose shading and a mouth. Pure vertex colour — no extra shells, so it can
     * never z-fight with the skull.
     */
    private fun headSphere(
        cy: Float,
        rx: Float, ry: Float, rz: Float,
        segments: Int, rings: Int,
        look: Look,
    ): Part {
        val hairLine = when (look.hairStyle) {
            0 -> 0.42f   // cropped
            2 -> -0.05f  // long: hair down the back
            else -> 0.30f
        }
        return sphere(0f, cy, 0f, rx, ry, rz, segments, rings) { n ->
            val nx = n[0]
            val ny = n[1]
            val nz = n[2]
            val front = nz > 0.45f
            // The FACE always keeps a clear forehead: long hair (hairStyle 2)
            // flows past the sides and the back, never over the eyes.
            val isHair = if (nz > 0.25f) {
                ny > 0.38f
            } else {
                ny > hairLine || (nz < -0.25f && ny > hairLine - 0.62f)
            }
            when {
                isHair -> look.hair
                // Iris before sclera: the iris disc sits inside the eye opening.
                front && kotlin.math.abs(nx) in 0.21f..0.33f && ny in 0.02f..0.12f ->
                    look.eye                        // iris
                front && kotlin.math.abs(nx) in 0.16f..0.44f && ny in -0.04f..0.16f ->
                    rgb(0.97f, 0.96f, 0.94f)      // sclera
                front && kotlin.math.abs(nx) in 0.16f..0.44f && ny in 0.20f..0.29f ->
                    look.hair                       // brows
                front && kotlin.math.abs(nx) < 0.20f && ny in -0.38f..-0.26f ->
                    look.lip                        // mouth
                front && kotlin.math.abs(nx) < 0.09f && ny in -0.20f..0.02f ->
                    rgb(look.skin[0] * 0.86f, look.skin[1] * 0.80f, look.skin[2] * 0.78f) // nose shadow
                else -> look.skin
            }
        }
    }

    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )

    private fun normalize(v: FloatArray): FloatArray {
        val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        if (len < 1e-6f) return floatArrayOf(0f, 1f, 0f)
        return floatArrayOf(v[0] / len, v[1] / len, v[2] / len)
    }

    private fun rgb(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b)

    private const val TWO_PI = 6.2831855f
}
