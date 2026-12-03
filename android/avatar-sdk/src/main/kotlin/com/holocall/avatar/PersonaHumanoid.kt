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
        val rigPoints = listOf(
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
        val parts = ArrayList<GlbParser.Primitive>(48)
        fun add(points: Mesh, joint: String) {
            val j = jointIndex[joint] ?: 0
            val vertexCount = points.positions.size / 3
            parts.add(
                GlbParser.Primitive(
                    positions = points.positions,
                    normals = points.normals,
                    colors = points.colors,
                    jointIndices = IntArray(vertexCount * 4) { slot -> if (slot % 4 == 0) j else 0 },
                    jointWeights = FloatArray(vertexCount * 4) { slot -> if (slot % 4 == 0) 1f else 0f },
                    skin = skin,
                ),
            )
        }

        // Torso: hips -> chest, flattened front-to-back like a real body.
        add(
            lathe(
                profile = listOf(
                    0.90f * h to 0.150f * w,
                    1.00f * h to 0.138f * w,
                    1.10f * h to 0.145f * w,
                    1.22f * h to 0.163f * s,
                    1.33f * h to 0.178f * s,
                    1.41f * h to 0.170f * s,
                ),
                depth = 0.72f,
                segments = 24,
                color = look.top,
            ),
            "spine",
        )
        add(
            lathe(
                profile = listOf(1.41f * h to 0.170f * s, 1.455f * h to 0.120f * s),
                depth = 0.74f,
                segments = 20,
                color = look.top,
            ),
            "chest",
        )
        // Neck + head.
        add(capsule(0f, 1.43f * h, 0f, 0f, 1.55f * h, 0f, 0.050f, 0.047f, 16, look.skin), "neck")
        add(ellipsoid(0f, 1.655f * h, 0f, 0.098f, 0.118f, 0.104f, 22, 16, look.skin), "head")
        // Jaw + chin close the mouth opening when the model speaks.
        add(ellipsoid(0f, 1.585f * h, 0.014f, 0.074f, 0.055f, 0.088f, 18, 12, look.skin), "jaw")
        add(ellipsoid(0f, 1.588f * h, 0.086f, 0.031f, 0.013f, 0.012f, 14, 8, look.lip), "jaw")
        // Eyes: white sclera + coloured iris, set into the face.
        for (side in intArrayOf(-1, 1)) {
            add(
                ellipsoid(
                    side * 0.037f, 1.668f * h, 0.086f,
                    0.019f, 0.014f, 0.010f, 12, 8, rgb(0.95f, 0.95f, 0.93f),
                ),
                "head",
            )
            add(
                ellipsoid(
                    side * 0.037f, 1.668f * h, 0.093f,
                    0.009f, 0.009f, 0.006f, 10, 6, look.eye,
                ),
                "head",
            )
            // Brows
            add(
                ellipsoid(
                    side * 0.038f, 1.696f * h, 0.088f,
                    0.026f, 0.006f, 0.008f, 10, 6, look.hair,
                ),
                "head",
            )
            // Ears
            add(
                ellipsoid(
                    side * 0.098f, 1.652f * h, -0.004f,
                    0.012f, 0.027f, 0.019f, 10, 6, look.skin,
                ),
                "head",
            )
        }
        // Nose
        add(ellipsoid(0f, 1.632f * h, 0.098f, 0.014f, 0.023f, 0.018f, 12, 8, look.skin), "head")

        // Hair, three silhouettes so the companions look different at a glance.
        add(hairCap(1.678f * h, 0.106f, 0.104f, 0.112f, look.hair), "head")
        when (look.hairStyle) {
            1 -> add(ellipsoid(0f, 1.735f * h, -0.098f, 0.062f, 0.062f, 0.062f, 14, 10, look.hair), "head")
            2 -> {
                for (side in intArrayOf(-1, 1)) {
                    add(
                        capsule(
                            side * 0.092f, 1.70f * h, -0.045f,
                            side * 0.098f, 1.44f * h, -0.055f,
                            0.034f, 0.028f, 10, look.hair,
                        ),
                        "head",
                    )
                }
            }
        }

        // Arms: shoulder ball, upper arm, forearm, hand.
        for (side in intArrayOf(-1, 1)) {
            val sx = side * 0.175f * s
            val ex = side * 0.220f * s
            val shoulderJoint = if (side < 0) "shoulderL" else "shoulderR"
            val elbowJoint = if (side < 0) "elbowL" else "elbowR"
            val handJoint = if (side < 0) "handL" else "handR"
            add(ellipsoid(sx, 1.425f * h, 0f, 0.072f, 0.070f, 0.070f, 14, 10, look.top), shoulderJoint)
            add(capsule(sx, 1.41f * h, 0f, ex, 1.16f * h, 0f, 0.055f, 0.046f, 14, look.top), shoulderJoint)
            add(ellipsoid(ex, 1.16f * h, 0f, 0.048f, 0.048f, 0.048f, 12, 8, look.top), elbowJoint)
            add(capsule(ex, 1.15f * h, 0f, ex + side * 0.012f, 0.92f * h, 0f, 0.045f, 0.038f, 12, look.skin), elbowJoint)
            add(ellipsoid(ex + side * 0.014f, 0.885f * h, 0.004f, 0.042f, 0.055f, 0.030f, 12, 8, look.skin), handJoint)
        }

        // Legs: hip, thigh, knee, shin, foot.
        for (side in intArrayOf(-1, 1)) {
            val hx = side * 0.095f * w
            val kx = side * 0.100f * w
            val hipJoint = if (side < 0) "hipL" else "hipR"
            val kneeJoint = if (side < 0) "kneeL" else "kneeR"
            val footJoint = if (side < 0) "footL" else "footR"
            add(capsule(hx, 0.93f * h, 0f, kx, 0.47f * h, 0f, 0.088f, 0.062f, 14, look.bottom), hipJoint)
            add(ellipsoid(kx, 0.47f * h, 0f, 0.058f, 0.056f, 0.058f, 12, 8, look.bottom), kneeJoint)
            add(capsule(kx, 0.46f * h, 0f, kx, 0.10f * h, 0f, 0.056f, 0.042f, 12, look.bottom), kneeJoint)
            add(ellipsoid(kx, 0.045f * h, 0.035f, 0.055f, 0.045f, 0.115f, 12, 8, look.shoe), footJoint)
        }

        // Bounds over everything.
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (part in parts) {
            val p = part.positions
            var i = 0
            while (i < p.size) {
                val x = p[i]; val y = p[i + 1]; val z = p[i + 2]
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
                if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
                i += 3
            }
        }
        return GlbParser.Model(
            primitives = parts,
            bounds = GlbParser.Bounds(minX, minY, minZ, maxX, maxY, maxZ),
            rig = rig,
        )
    }

    // ------------------------------------------------------------------
    // Mesh builders (triangle soup, flat arrays: positions/normals/colors)
    // ------------------------------------------------------------------

    private class Mesh(
        val positions: FloatArray,
        val normals: FloatArray,
        val colors: FloatArray,
    )

    private class Builder {
        private val positions = ArrayList<Float>(4096)
        private val normals = ArrayList<Float>(4096)
        private val colors = ArrayList<Float>(4096)

        fun vertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, color: FloatArray) {
            positions.add(x); positions.add(y); positions.add(z)
            normals.add(nx); normals.add(ny); normals.add(nz)
            colors.add(color[0]); colors.add(color[1]); colors.add(color[2]); colors.add(1f)
        }

        fun triangle(a: Int, b: Int, c: Int) {
            // a/b/c are vertex indices already emitted; emit them again in order
            // (triangle soup keeps the renderer's expanded-vertex contract).
            copy(a); copy(b); copy(c)
        }

        private fun copy(index: Int) {
            positions.add(positions[index * 3])
            positions.add(positions[index * 3 + 1])
            positions.add(positions[index * 3 + 2])
            normals.add(normals[index * 3])
            normals.add(normals[index * 3 + 1])
            normals.add(normals[index * 3 + 2])
            colors.add(colors[index * 4])
            colors.add(colors[index * 4 + 1])
            colors.add(colors[index * 4 + 2])
            colors.add(colors[index * 4 + 3])
        }

        /**
         * Emits a quad as two triangles. Indices point into the emitted vertex
         * list, so callers must add the four corners first and pass them here.
         */
        fun quad(a: Int, b: Int, c: Int, d: Int) {
            triangle(a, b, c)
            triangle(a, c, d)
        }

        fun vertexCount(): Int = positions.size / 3

        fun build(): Mesh = Mesh(
            positions = positions.toFloatArray(),
            normals = normals.toFloatArray(),
            colors = colors.toFloatArray(),
        )
    }

    /** Surface of revolution around Y with a per-ring radius and depth squash. */
    private fun lathe(
        profile: List<Pair<Float, Float>>,
        depth: Float,
        segments: Int,
        color: FloatArray,
    ): Mesh {
        val b = Builder()
        val rings = profile.size
        for (ring in 0 until rings - 1) {
            val (y0, r0) = profile[ring]
            val (y1, r1) = profile[ring + 1]
            val dr = if (abs(y1 - y0) > 1e-5f) (r1 - r0) / (y1 - y0) else 0f
            for (seg in 0 until segments) {
                val a0 = (seg.toFloat() / segments) * Math.PI.toFloat() * 2f
                val a1 = ((seg + 1).toFloat() / segments) * Math.PI.toFloat() * 2f
                val base = b.vertexCount()
                // Corner order matters: the stage draws with GL_CULL_FACE/BACK,
                // so these four vertices must wind counter-clockwise seen from
                // outside the body (bottom-left, top-left, top-right, bottom-right).
                for ((angle, y, r) in listOf(
                    Quad(a0, y0, r0), Quad(a0, y1, r1), Quad(a1, y1, r1), Quad(a1, y0, r0),
                )) {
                    val cx = cos(angle); val cz = sin(angle)
                    val nx = cx
                    val nz = cz * depth
                    val ny = -dr
                    val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                    b.vertex(
                        cx * r, y, cz * r * depth,
                        nx / len, ny / len, nz / len,
                        color,
                    )
                }
                b.quad(base, base + 1, base + 2, base + 3)
            }
        }
        return b.build()
    }

    private data class Quad(val angle: Float, val y: Float, val r: Float)

    /** Ellipsoid with analytic normals. */
    private fun ellipsoid(
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        segments: Int, rings: Int,
        color: FloatArray,
    ): Mesh {
        val b = Builder()
        val grid = Array(rings + 1) { IntArray(segments + 1) }
        for (ring in 0..rings) {
            val phi = (ring.toFloat() / rings) * Math.PI.toFloat() // 0..pi
            val sy = cos(phi)
            val sr = sin(phi)
            val y = cy + ry * sy
            for (seg in 0..segments) {
                val theta = (seg.toFloat() / segments) * Math.PI.toFloat() * 2f
                val x = cx + rx * sr * cos(theta)
                val z = cz + rz * sr * sin(theta)
                var nx = (x - cx) / (rx * rx)
                var ny = (y - cy) / (ry * ry)
                var nz = (z - cz) / (rz * rz)
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
                nx /= len; ny /= len; nz /= len
                grid[ring][seg] = b.vertexCount()
                // Winding: the +/- poles degenerate, but the quads below still
                // produce valid triangles for the body of the surface.
                b.vertex(x, y, z, nx, ny, nz, color)
            }
        }
        for (ring in 0 until rings) {
            for (seg in 0 until segments) {
                val a = grid[ring][seg]
                val bb = grid[ring][seg + 1]
                val c = grid[ring + 1][seg + 1]
                val d = grid[ring + 1][seg]
                b.quad(a, bb, c, d)
            }
        }
        return b.build()
    }

    /** Upper part of an ellipsoid only — hair that does not cover the face. */
    private fun hairCap(cy: Float, rx: Float, ry: Float, rz: Float, color: FloatArray): Mesh {
        val b = Builder()
        val segments = 24
        val rings = 8
        val maxPhi = 1.22f // ~70°: stops above the brow
        val grid = Array(rings + 1) { IntArray(segments + 1) }
        for (ring in 0..rings) {
            val phi = (ring.toFloat() / rings) * maxPhi
            val sy = cos(phi)
            val sr = sin(phi)
            val y = cy + ry * sy
            for (seg in 0..segments) {
                val theta = (seg.toFloat() / segments) * Math.PI.toFloat() * 2f
                val x = rx * sr * cos(theta)
                val z = rz * sr * sin(theta)
                var nx = x / (rx * rx)
                var ny = (y - cy) / (ry * ry)
                var nz = z / (rz * rz)
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
                nx /= len; ny /= len; nz /= len
                grid[ring][seg] = b.vertexCount()
                b.vertex(x, y, z, nx, ny, nz, color)
            }
        }
        for (ring in 0 until rings) {
            for (seg in 0 until segments) {
                b.quad(
                    grid[ring][seg],
                    grid[ring][seg + 1],
                    grid[ring + 1][seg + 1],
                    grid[ring + 1][seg],
                )
            }
        }
        return b.build()
    }

    /** Tapered capsule between two points, with rounded ends. */
    private fun capsule(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        r0: Float, r1: Float,
        segments: Int,
        color: FloatArray,
    ): Mesh {
        val b = Builder()
        var ax = x1 - x0; var ay = y1 - y0; var az = z1 - z0
        val axisLen = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-5f)
        ax /= axisLen; ay /= axisLen; az /= axisLen
        // Orthonormal basis around the axis.
        val helper = if (abs(ay) > 0.9f) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)
        var ux = helper[1] * az - helper[2] * ay
        var uy = helper[2] * ax - helper[0] * az
        var uz = helper[0] * ay - helper[1] * ax
        val ulen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-5f)
        ux /= ulen; uy /= ulen; uz /= ulen
        val vx = ay * uz - az * uy
        val vy = az * ux - ax * uz
        val vz = ax * uy - ay * ux

        val rings = 6
        val grid = Array(rings + 1) { IntArray(segments + 1) }
        for (ring in 0..rings) {
            val t = ring.toFloat() / rings
            val cx = x0 + (x1 - x0) * t
            val cy = y0 + (y1 - y0) * t
            val cz = z0 + (z1 - z0) * t
            val r = r0 + (r1 - r0) * t
            for (seg in 0..segments) {
                val angle = (seg.toFloat() / segments) * Math.PI.toFloat() * 2f
                val ca = cos(angle)
                val sa = sin(angle)
                val nx = ux * ca + vx * sa
                val ny = uy * ca + vy * sa
                val nz = uz * ca + vz * sa
                grid[ring][seg] = b.vertexCount()
                b.vertex(cx + nx * r, cy + ny * r, cz + nz * r, nx, ny, nz, color)
            }
        }
        for (ring in 0 until rings) {
            for (seg in 0 until segments) {
                b.quad(
                    grid[ring][seg],
                    grid[ring][seg + 1],
                    grid[ring + 1][seg + 1],
                    grid[ring + 1][seg],
                )
            }
        }
        // Rounded ends (small dome per cap) so joints never look cut open.
        addDome(b, x0, y0, z0, -ax, -ay, -az, ux, uy, uz, vx, vy, vz, r0, segments, color)
        addDome(b, x1, y1, z1, ax, ay, az, ux, uy, uz, vx, vy, vz, r1, segments, color)
        return b.build()
    }

    private fun addDome(
        b: Builder,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        ux: Float, uy: Float, uz: Float,
        vx: Float, vy: Float, vz: Float,
        radius: Float,
        segments: Int,
        color: FloatArray,
    ) {
        val rings = 3
        val center = b.vertexCount()
        b.vertex(cx + dx * radius, cy + dy * radius, cz + dz * radius, dx, dy, dz, color)
        val grid = Array(rings + 1) { IntArray(segments + 1) }
        for (ring in 1..rings) {
            val phi = (ring.toFloat() / rings) * (Math.PI.toFloat() / 2f)
            val sr = sin(phi)
            val sd = cos(phi)
            for (seg in 0..segments) {
                val angle = (seg.toFloat() / segments) * Math.PI.toFloat() * 2f
                val ca = cos(angle)
                val sa = sin(angle)
                val nx = ux * ca + vx * sa
                val ny = uy * ca + vy * sa
                val nz = uz * ca + vz * sa
                val px = cx + dx * radius * sd + nx * radius * sr
                val py = cy + dy * radius * sd + ny * radius * sr
                val pz = cz + dz * radius * sd + nz * radius * sr
                grid[ring][seg] = b.vertexCount()
                b.vertex(px, py, pz, nx * sr + dx * sd, ny * sr + dy * sd, nz * sr + dz * sd, color)
            }
        }
        // Fan from the pole to the first ring, then quads between rings.
        for (seg in 0 until segments) {
            b.triangle(center, grid[1][seg], grid[1][seg + 1])
        }
        for (ring in 1 until rings) {
            for (seg in 0 until segments) {
                b.quad(
                    grid[ring][seg],
                    grid[ring][seg + 1],
                    grid[ring + 1][seg + 1],
                    grid[ring + 1][seg],
                )
            }
        }
    }

    private fun rgb(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b)
}
