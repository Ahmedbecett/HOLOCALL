package com.holocall.avatar

import android.opengl.Matrix
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Minimal glTF 2.0 (GLB container) parser for the HOLOCALL hologram renderer.
 *
 * Scope (by design, zero dependencies):
 *  - GLB binary container (magic 'glTF', JSON chunk + BIN chunk)
 *  - POSITION accessors (float32 VEC3), indices (uint32 / uint16 / uint8)
 *  - Node transforms (matrix or translation/rotation(quaternion)/scale)
 *  - Optional NORMAL accessors are intentionally IGNORED: we always compute
 *    flat per-face normals because the hologram material wants faceted
 *    "crystal glass" shading, exactly like the concept renders.
 *
 * Skins, animations, textures and extensions are ignored — the hologram
 * material does not use them. This parses the HOLOCALL default avatar
 * (backend/scripts/generate-default-avatar.cjs: 12 boxes, uint32 indices)
 * and any simple glTF 2.0 GLB.
 */
object GlbParser {

    /** Hard safety cap — avatars are small (the default one is ~10 KB). */
    private const val MAX_VERTICES = 600_000
    private const val MAX_TRIANGLES = 600_000

    private const val GLB_MAGIC = 0x46546C67 // 'glTF'
    private const val CHUNK_JSON = 0x4E4F534A // 'JSON'
    private const val CHUNK_BIN = 0x004E4942 // 'BIN\0'

    class Primitive(val positions: FloatArray, val normals: FloatArray)

    class Bounds(
        val minX: Float, val minY: Float, val minZ: Float,
        val maxX: Float, val maxY: Float, val maxZ: Float,
    )

    class Model(val primitives: List<Primitive>, val bounds: Bounds) {
        val height: Float get() = bounds.maxY - bounds.minY
        val centerX: Float get() = (bounds.maxX + bounds.minX) * 0.5f
        val centerZ: Float get() = (bounds.maxZ + bounds.minZ) * 0.5f
        val minY: Float get() = bounds.minY
    }

    /**
     * Parse a GLB byte array into renderable primitives.
     * Throws [IllegalArgumentException] when the payload is not usable —
     * callers are expected to fall back to the procedural humanoid.
     */
    fun parse(glb: ByteArray): Model {
        if (glb.size < 20) throw IllegalArgumentException("GLB too small (${glb.size} bytes)")

        val header = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        val magic = header.int
        if (magic != GLB_MAGIC) throw IllegalArgumentException("Not a GLB file (magic=0x${magic.toString(16)})")
        val version = header.int
        if (version != 2) throw IllegalArgumentException("Unsupported glTF version $version")
        val totalLength = header.int
        if (totalLength <= 0 || totalLength > glb.size) throw IllegalArgumentException("Bad GLB length $totalLength")

        var jsonBytes: ByteArray? = null
        var binBytes: ByteArray = ByteArray(0)
        var offset = 12
        while (offset + 8 <= totalLength) {
            val chunkLength = readU32(glb, offset)
            val chunkType = readU32(glb, offset + 4)
            val start = offset + 8
            val end = start + chunkLength
            if (chunkLength < 0 || end > totalLength) throw IllegalArgumentException("GLB chunk out of bounds")
            when (chunkType) {
                CHUNK_JSON -> jsonBytes = glb.copyOfRange(start, end)
                CHUNK_BIN -> binBytes = glb.copyOfRange(start, end)
            }
            offset = end
        }
        val json = jsonBytes ?: throw IllegalArgumentException("GLB has no JSON chunk")

        val gltf = JSONObject(String(jsonBytes, StandardCharsets.UTF_8))
        val nodes = gltf.optJSONArray("nodes") ?: throw IllegalArgumentException("glTF has no nodes")
        val meshes = gltf.optJSONArray("meshes") ?: throw IllegalArgumentException("glTF has no meshes")
        val scenes = gltf.optJSONArray("scenes")
        val sceneIndex = gltf.optInt("scene", 0)
        val roots: JSONArray = if (scenes != null && sceneIndex >= 0 && sceneIndex < scenes.length()) {
            scenes.getJSONObject(sceneIndex).optJSONArray("nodes") ?: throw IllegalArgumentException("scene has no nodes")
        } else {
            JSONArray().apply { for (i in 0 until nodes.length()) put(i) }
        }

        val bin = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = ArrayList<Primitive>()
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        var triangles = 0

        val local = FloatArray(16)

        fun visitNode(nodeIndex: Int, parentMatrix: FloatArray, visited: MutableSet<Int>) {
            if (nodeIndex < 0 || nodeIndex >= nodes.length()) return
            if (!visited.add(nodeIndex)) return // cycle guard
            val node = nodes.getJSONObject(nodeIndex)
            composeNodeMatrix(node, local)
            // world = parent * local (fresh array per level — multiplyMM must
            // never alias its result with an input).
            val world = FloatArray(16)
            Matrix.multiplyMM(world, 0, parentMatrix, 0, local, 0)

            val meshIndex = node.optInt("mesh", -1)
            if (meshIndex >= 0 && meshIndex < meshes.length()) {
                val mesh = meshes.getJSONObject(meshIndex)
                val primitives = mesh.optJSONArray("primitives")
                if (primitives != null) {
                    for (p in 0 until primitives.length()) {
                        val primitive = primitives.getJSONObject(p)
                        val positionIndex = primitive.optJSONObject("attributes")?.optInt("POSITION", -1) ?: -1
                        if (positionIndex < 0) continue
                        val positions = readVec3(gltf, bin, positionIndex, world) ?: continue
                        val indices = primitive.optInt("indices", -1).takeIf { it >= 0 }
                            ?.let { readIndices(gltf, bin, it) }
                            ?: (0 until positions.size / 3).toList()

                        if (indices.size < 3 || indices.size % 3 != 0) continue
                        triangles += indices.size / 3
                        if (triangles > MAX_TRIANGLES) throw IllegalArgumentException("GLB too complex")

                        // Expand to non-indexed triangles with flat face normals.
                        val vertCount = indices.size
                        val posOut = FloatArray(vertCount * 3)
                        val norOut = FloatArray(vertCount * 3)
                        var i = 0
                        while (i < vertCount) {
                            val a = indices[i] * 3
                            val b = indices[i + 1] * 3
                            val c = indices[i + 2] * 3
                            val ax = positions[a]; val ay = positions[a + 1]; val az = positions[a + 2]
                            val bx = positions[b]; val by = positions[b + 1]; val bz = positions[b + 2]
                            val cx = positions[c]; val cy = positions[c + 1]; val cz = positions[c + 2]
                            // Face normal = normalize(cross(B-A, C-A))
                            var nx = (by - ay) * (cz - az) - (bz - az) * (cy - ay)
                            var ny = (bz - az) * (cx - ax) - (bx - ax) * (cz - az)
                            var nz = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
                            val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                            if (len > 1e-8f) { nx /= len; ny /= len; nz /= len } else { nx = 0f; ny = 1f; nz = 0f }

                            var k = i * 3
                            posOut[k] = ax; posOut[k + 1] = ay; posOut[k + 2] = az
                            norOut[k] = nx; norOut[k + 1] = ny; norOut[k + 2] = nz
                            k += 3
                            posOut[k] = bx; posOut[k + 1] = by; posOut[k + 2] = bz
                            norOut[k] = nx; norOut[k + 1] = ny; norOut[k + 2] = nz
                            k += 3
                            posOut[k] = cx; posOut[k + 1] = cy; posOut[k + 2] = cz
                            norOut[k] = nx; norOut[k + 1] = ny; norOut[k + 2] = nz
                            i += 3
                        }

                        for (v in 0 until vertCount) {
                            val x = posOut[v * 3]; val y = posOut[v * 3 + 1]; val z = posOut[v * 3 + 2]
                            if (x < minX) minX = x; if (y < minY) minY = y; if (z < minZ) minZ = z
                            if (x > maxX) maxX = x; if (y > maxY) maxY = y; if (z > maxZ) maxZ = z
                        }
                        out.add(Primitive(posOut, norOut))
                    }
                }
            }

            val children = node.optJSONArray("children")
            if (children != null) {
                for (c in 0 until children.length()) {
                    visitNode(children.optInt(c, -1), world, visited)
                }
            }
            visited.remove(nodeIndex)
        }

        val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        val visited = HashSet<Int>()
        for (r in 0 until roots.length()) visitNode(roots.optInt(r, -1), identity, visited)

        if (out.isEmpty()) throw IllegalArgumentException("GLB has no usable geometry")

        // Height sanity: a human avatar is ~0.2–3.5 units tall. Degenerate
        // bounds would break camera framing, so reject them here.
        val height = maxY - minY
        if (height <= 0f || height > 50f) throw IllegalArgumentException("GLB has degenerate bounds (h=$height)")

        Timber.d("GlbParser: %d primitives, %d triangles, height=%.2f", out.size, triangles, height)
        return Model(out, Bounds(minX, minY, minZ, maxX, maxY, maxZ))
    }

    // ------------------------------------------------------------------
    // Fallback: procedural stylized humanoid (mirrors the backend default
    // avatar proportions) so the hologram NEVER shows a broken experience,
    // even with no network / no avatar yet.
    // ------------------------------------------------------------------
    fun buildFallbackHumanoid(): Model {
        data class Box(val c: List<Float>, val s: List<Float>)
        val boxes = listOf(
            Box(listOf(0f, 1.62f, 0f), listOf(0.22f, 0.24f, 0.22f)),   // head
            Box(listOf(0f, 1.735f, -0.01f), listOf(0.23f, 0.09f, 0.23f)), // hair
            Box(listOf(0f, 1.22f, 0f), listOf(0.36f, 0.52f, 0.20f)),   // torso
            Box(listOf(0f, 0.90f, 0f), listOf(0.32f, 0.16f, 0.18f)),   // pelvis
            Box(listOf(-0.24f, 1.28f, 0f), listOf(0.10f, 0.30f, 0.11f)), // upperArmL
            Box(listOf(0.24f, 1.28f, 0f), listOf(0.10f, 0.30f, 0.11f)),  // upperArmR
            Box(listOf(-0.24f, 0.97f, 0f), listOf(0.09f, 0.30f, 0.10f)), // lowerArmL
            Box(listOf(0.24f, 0.97f, 0f), listOf(0.09f, 0.30f, 0.10f)),  // lowerArmR
            Box(listOf(-0.10f, 0.48f, 0f), listOf(0.13f, 0.62f, 0.14f)), // legL
            Box(listOf(0.10f, 0.48f, 0f), listOf(0.13f, 0.62f, 0.14f)),  // legR
            Box(listOf(-0.10f, 0.045f, 0.03f), listOf(0.13f, 0.09f, 0.26f)), // shoeL
            Box(listOf(0.10f, 0.045f, 0.03f), listOf(0.13f, 0.09f, 0.26f)),  // shoeR
        )
        val primitives = ArrayList<Primitive>()
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (box in boxes) {
            val (positions, normals) = buildBox(box.c[0], box.c[1], box.c[2], box.s[0], box.s[1], box.s[2])
            primitives.add(Primitive(positions, normals))
            for (v in 0 until positions.size / 3) {
                val x = positions[v * 3]; val y = positions[v * 3 + 1]; val z = positions[v * 3 + 2]
                if (x < minX) minX = x; if (y < minY) minY = y; if (z < minZ) minZ = z
                if (x > maxX) maxX = x; if (y > maxY) maxY = y; if (z > maxZ) maxZ = z
            }
        }
        return Model(primitives, Bounds(minX, minY, minZ, maxX, maxY, maxZ))
    }

    private fun buildBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float): Pair<FloatArray, FloatArray> {
        val hx = sx / 2f; val hy = sy / 2f; val hz = sz / 2f
        // 8 corners (same layout as the backend generator)
        val v = arrayOf(
            floatArrayOf(cx - hx, cy - hy, cz - hz), floatArrayOf(cx + hx, cy - hy, cz - hz),
            floatArrayOf(cx + hx, cy + hy, cz - hz), floatArrayOf(cx - hx, cy + hy, cz - hz),
            floatArrayOf(cx - hx, cy - hy, cz + hz), floatArrayOf(cx + hx, cy - hy, cz + hz),
            floatArrayOf(cx + hx, cy + hy, cz + hz), floatArrayOf(cx - hx, cy + hy, cz + hz),
        )
        // 12 triangles, CCW winding when viewed from outside
        val tris = arrayOf(
            intArrayOf(4, 5, 6), intArrayOf(4, 6, 7), // front (+z)
            intArrayOf(1, 0, 3), intArrayOf(1, 3, 2), // back (-z)
            intArrayOf(0, 4, 7), intArrayOf(0, 7, 3), // left (-x)
            intArrayOf(5, 1, 2), intArrayOf(5, 2, 6), // right (+x)
            intArrayOf(3, 7, 6), intArrayOf(3, 6, 2), // top (+y)
            intArrayOf(0, 1, 5), intArrayOf(0, 5, 4), // bottom (-y)
        )
        val positions = FloatArray(36 * 3)
        val normals = FloatArray(36 * 3)
        var k = 0
        for (tri in tris) {
            val a = v[tri[0]]; val b = v[tri[1]]; val c = v[tri[2]]
            var nx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1])
            var ny = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2])
            var nz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
            val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-8f) { nx /= len; ny /= len; nz /= len } else { nx = 0f; ny = 1f; nz = 0f }
            for (corner in listOf(a, b, c)) {
                positions[k] = corner[0]; positions[k + 1] = corner[1]; positions[k + 2] = corner[2]
                normals[k] = nx; normals[k + 1] = ny; normals[k + 2] = nz
                k += 3
            }
        }
        return Pair(positions, normals)
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private fun readU32(data: ByteArray, offset: Int): Int {
        require(offset + 4 <= data.size) { "GLB truncated" }
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
    }

    /** Compose the node's local transform (matrix OR translation/rotation/scale). */
    private fun composeNodeMatrix(node: JSONObject, out: FloatArray) {
        Matrix.setIdentityM(out, 0)
        val rawMatrix = node.optJSONArray("matrix")
        if (rawMatrix != null && rawMatrix.length() == 16) {
            for (i in 0 until 16) out[i] = rawMatrix.optDouble(i, 0.0).toFloat()
            return
        }
        // TRS: column-major compose = T * R * S
        val t = node.optJSONArray("translation")
        val q = node.optJSONArray("rotation")
        val s = node.optJSONArray("scale")

        val rotation = FloatArray(16)
        Matrix.setIdentityM(rotation, 0)
        if (q != null && q.length() == 4) {
            quaternionToMatrix(
                q.optDouble(0, 0.0).toFloat(),
                q.optDouble(1, 0.0).toFloat(),
                q.optDouble(2, 0.0).toFloat(),
                q.optDouble(3, 1.0).toFloat(),
                rotation,
            )
        }
        Matrix.multiplyMM(out, 0, out, 0, rotation, 0) // out = R

        if (s != null && s.length() == 3) {
            val scale = FloatArray(16)
            Matrix.setIdentityM(scale, 0)
            scale[0] = s.optDouble(0, 1.0).toFloat()
            scale[5] = s.optDouble(1, 1.0).toFloat()
            scale[10] = s.optDouble(2, 1.0).toFloat()
            val tmp = FloatArray(16)
            Matrix.multiplyMM(tmp, 0, out, 0, scale, 0) // tmp = R * S
            System.arraycopy(tmp, 0, out, 0, 16)
        }
        if (t != null && t.length() == 3) {
            val tmp = FloatArray(16)
            Matrix.setIdentityM(tmp, 0)
            tmp[12] = t.optDouble(0, 0.0).toFloat()
            tmp[13] = t.optDouble(1, 0.0).toFloat()
            tmp[14] = t.optDouble(2, 0.0).toFloat()
            val result = FloatArray(16)
            Matrix.multiplyMM(result, 0, tmp, 0, out, 0) // result = T * R * S
            System.arraycopy(result, 0, out, 0, 16)
        }
    }

    private fun quaternionToMatrix(x: Float, y: Float, z: Float, w: Float, out: FloatArray) {
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z
        out[0] = 1f - 2f * (yy + zz); out[1] = 2f * (xy + wz); out[2] = 2f * (xz - wy); out[3] = 0f
        out[4] = 2f * (xy - wz); out[5] = 1f - 2f * (xx + zz); out[6] = 2f * (yz + wx); out[7] = 0f
        out[8] = 2f * (xz + wy); out[9] = 2f * (yz - wx); out[10] = 1f - 2f * (xx + yy); out[11] = 0f
        out[12] = 0f; out[13] = 0f; out[14] = 0f; out[15] = 1f
    }

    private class AccessorInfo(
        val count: Int,
        val components: Int,
        val bytesPerComponent: Int,
        val byteStride: Int,
        val baseOffset: Int,
    )

    private fun readAccessorInfo(gltf: JSONObject, accessorIndex: Int): AccessorInfo {
        val accessors = gltf.optJSONArray("accessors") ?: throw IllegalArgumentException("glTF has no accessors")
        val bufferViews = gltf.optJSONArray("bufferViews") ?: throw IllegalArgumentException("glTF has no bufferViews")
        if (accessorIndex < 0 || accessorIndex >= accessors.length()) throw IllegalArgumentException("bad accessor index")
        val accessor = accessors.getJSONObject(accessorIndex)
        val count = accessor.optInt("count", 0)
        if (count <= 0) throw IllegalArgumentException("empty accessor")

        val componentType = accessor.optInt("componentType", -1)
        val bytesPer = when (componentType) {
            5126 -> 4  // FLOAT
            5125 -> 4  // UNSIGNED_INT
            5123 -> 2  // UNSIGNED_SHORT
            5121 -> 1  // UNSIGNED_BYTE
            else -> throw IllegalArgumentException("unsupported componentType $componentType")
        }
        val type = accessor.optString("type", "SCALAR")
        val components = when (type) {
            "SCALAR" -> 1
            "VEC2" -> 2
            "VEC3" -> 3
            "VEC4" -> 4
            else -> throw IllegalArgumentException("unsupported accessor type $type")
        }

        val viewIndex = accessor.optInt("bufferView", -1)
        if (viewIndex < 0 || viewIndex >= bufferViews.length()) throw IllegalArgumentException("bad bufferView index")
        val view = bufferViews.getJSONObject(viewIndex)
        val viewOffset = view.optInt("byteOffset", 0)
        val stride = view.optInt("byteStride", 0).takeIf { it > 0 } ?: (bytesPer * components)
        val base = viewOffset + accessor.optInt("byteOffset", 0)
        return AccessorInfo(count, components, bytesPer, stride, base)
    }

    /** Read a VEC3 float accessor and transform every element by [matrix]. */
    private fun readVec3(gltf: JSONObject, bin: ByteBuffer, accessorIndex: Int, matrix: FloatArray): FloatArray? {
        val info = readAccessorInfo(gltf, accessorIndex)
        if (info.components != 3 || info.bytesPerComponent != 4) return null
        val result = FloatArray(info.count * 3)
        for (i in 0 until info.count) {
            val base = info.baseOffset + i * info.byteStride
            if (base + 12 > bin.capacity()) return null
            val x = bin.getFloat(base)
            val y = bin.getFloat(base + 4)
            val z = bin.getFloat(base + 8)
            // Apply the (affine) world transform.
            result[i * 3] = matrix[0] * x + matrix[4] * y + matrix[8] * z + matrix[12]
            result[i * 3 + 1] = matrix[1] * x + matrix[5] * y + matrix[9] * z + matrix[13]
            result[i * 3 + 2] = matrix[2] * x + matrix[6] * y + matrix[10] * z + matrix[14]
        }
        return result
    }

    /** Read an index accessor (uint32/uint16/uint8) into an IntArray. */
    private fun readIndices(gltf: JSONObject, bin: ByteBuffer, accessorIndex: Int): List<Int> {
        val info = readAccessorInfo(gltf, accessorIndex)
        val indices = ArrayList<Int>(info.count)
        for (i in 0 until info.count) {
            val base = info.baseOffset + i * info.byteStride
            if (base + info.bytesPerComponent > bin.capacity()) throw IllegalArgumentException("indices out of bounds")
            val v = when (info.bytesPerComponent) {
                4 -> bin.getInt(base)
                2 -> bin.getShort(base).toInt() and 0xFFFF
                1 -> bin.get(base).toInt() and 0xFF
                else -> throw IllegalArgumentException("bad index component size")
            }
            indices.add(v)
        }
        return indices
    }
}

/**
 * Downloads avatar GLB payloads over HTTPS/HTTP (the backend hands out
 * pre-signed storage URLs). Zero dependencies: HttpURLConnection only.
 */
object GlbFetcher {

    /** Refuse to buffer anything bigger than 24 MB (avatars are ~10 KB). */
    private const val MAX_MODEL_BYTES = 24 * 1024 * 1024

    fun fetch(url: String): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "HOLOCALL-Hologram/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code for model")
            DataInputStream(BufferedInputStream(conn.inputStream, 16_384)).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16_384)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_MODEL_BYTES) throw IOException("model payload too large")
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }
}
