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
 *  - POSITION / COLOR_0, indices, node transforms, a single glTF skin,
 *    JOINTS_0 / WEIGHTS_0, inverse-bind matrices and the first animation clip.
 *  - NORMAL accessors are intentionally replaced by flat per-face normals,
 *    matching the hologram's crystal shading.
 *
 * Textures, morph targets, sparse/external accessors, and additional skin
 * influence sets are not rendered. Skinning and animation are evaluated on
 * the CPU so GLES2 devices do not need a large uniform-bone palette;
 * unsupported or unrigged models remain renderable.
 */
object GlbParser {

    /** Avatar payloads are deliberately small; these caps also bound CPU-skinning cost. */
    private const val MAX_VERTICES = 120_000
    private const val MAX_TRIANGLES = 40_000
    private const val MAX_ACCESSOR_ELEMENTS = 450_000
    /** A photogrammetry scan is bigger than an avatar: allow it, but bounded. */
    /**
     * GLES2 only guarantees UNSIGNED_SHORT indices, so a scan must fit in
     * 16 bits. The old cap of 90 000 let a larger asset through and its
     * indices wrapped silently into a mangled mesh.
     */
    private const val MAX_SCAN_VERTICES = 65_000
    private const val MAX_SCAN_TRIANGLES = 150_000

    private const val GLB_MAGIC = 0x46546C67 // 'glTF'
    private const val CHUNK_JSON = 0x4E4F534A // 'JSON'
    private const val CHUNK_BIN = 0x004E4942 // 'BIN\0'

    class Primitive(
        val positions: FloatArray,
        val normals: FloatArray,
        /** Per-triangle-vertex RGBA from glTF COLOR_0/material, when present. */
        val colors: FloatArray? = null,
        /** Four glTF skin joint indices and weights per expanded triangle vertex. */
        val jointIndices: IntArray? = null,
        val jointWeights: FloatArray? = null,
        val skin: SkinBinding? = null,
    )

    class RigNode(
        val name: String,
        val parentIndex: Int,
        val translation: FloatArray,
        val rotation: FloatArray,
        val scale: FloatArray,
        val matrix: FloatArray?,
    )

    class AnimationTrack(
        val nodeIndex: Int,
        val path: String,
        val times: FloatArray,
        val values: FloatArray,
        val components: Int,
        val interpolation: String,
        val inTangents: FloatArray? = null,
        val outTangents: FloatArray? = null,
    )

    class Rig(val nodes: List<RigNode>, val tracks: List<AnimationTrack>)

    class SkinBinding(
        val jointNodes: IntArray,
        val inverseBindMatrices: FloatArray,
        val inverseMeshWorld: FloatArray,
    )

    class Bounds(
        val minX: Float, val minY: Float, val minZ: Float,
        val maxX: Float, val maxY: Float, val maxZ: Float,
    )

    class Model(val primitives: List<Primitive>, val bounds: Bounds, val rig: Rig? = null) {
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
            if (chunkLength < 0) throw IllegalArgumentException("GLB chunk length exceeds supported range")
            val endLong = start.toLong() + chunkLength
            if (endLong > totalLength) throw IllegalArgumentException("GLB chunk out of bounds")
            val end = endLong.toInt()
            when (chunkType) {
                CHUNK_JSON -> jsonBytes = glb.copyOfRange(start, end)
                CHUNK_BIN -> binBytes = glb.copyOfRange(start, end)
            }
            offset = end
        }
        if (offset != totalLength) throw IllegalArgumentException("GLB has trailing or truncated chunk data")
        val json = jsonBytes ?: throw IllegalArgumentException("GLB has no JSON chunk")

        val gltf = JSONObject(String(json, StandardCharsets.UTF_8))
        val nodes = gltf.optJSONArray("nodes") ?: throw IllegalArgumentException("glTF has no nodes")
        val meshes = gltf.optJSONArray("meshes") ?: throw IllegalArgumentException("glTF has no meshes")
        val scenes = gltf.optJSONArray("scenes")
        val sceneIndex = gltf.optInt("scene", 0)
        val roots: JSONArray = if (scenes != null && sceneIndex >= 0 && sceneIndex < scenes.length()) {
            scenes.getJSONObject(sceneIndex).optJSONArray("nodes") ?: throw IllegalArgumentException("scene has no nodes")
        } else {
            val isChild = BooleanArray(nodes.length())
            for (parentIndex in 0 until nodes.length()) {
                val children = nodes.optJSONObject(parentIndex)?.optJSONArray("children") ?: continue
                for (childIndex in 0 until children.length()) {
                    val child = children.optInt(childIndex, -1)
                    if (child in isChild.indices) isChild[child] = true
                }
            }
            JSONArray().apply { for (i in 0 until nodes.length()) if (!isChild[i]) put(i) }
        }

        val bin = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)
        val skins = gltf.optJSONArray("skins")
        val rig = skins?.takeIf { it.length() > 0 }?.let {
            Rig(readRigNodes(nodes), readAnimationTracks(gltf, bin))
        }
        val out = ArrayList<Primitive>()
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        var triangles = 0

        fun visitNode(nodeIndex: Int, parentMatrix: FloatArray, visited: MutableSet<Int>) {
            if (nodeIndex < 0 || nodeIndex >= nodes.length()) return
            if (!visited.add(nodeIndex)) return // cycle guard
            val node = nodes.getJSONObject(nodeIndex)
            val local = FloatArray(16)
            composeNodeMatrix(node, local)
            val world = FloatArray(16)
            Matrix.multiplyMM(world, 0, parentMatrix, 0, local, 0)

            val meshIndex = node.optInt("mesh", -1)
            if (meshIndex >= 0 && meshIndex < meshes.length()) {
                val mesh = meshes.getJSONObject(meshIndex)
                val primitives = mesh.optJSONArray("primitives")
                if (primitives != null) {
                    for (p in 0 until primitives.length()) {
                        val primitive = primitives.getJSONObject(p)
                        val mode = primitive.optInt("mode", 4)
                        if (mode !in 4..6) continue
                        val attributes = primitive.optJSONObject("attributes") ?: continue
                        val positionIndex = attributes.optInt("POSITION", -1)
                        if (positionIndex < 0) continue
                        val positions = readVec3(gltf, bin, positionIndex, world) ?: continue
                        val sourceVertexCount = positions.size / 3
                        val sourceIndices = primitive.optInt("indices", -1).takeIf { it >= 0 }
                            ?.let { readIndices(gltf, bin, it) }
                            ?: (0 until sourceVertexCount).toList()
                        val maxSourceIndices = if (mode == 4) MAX_TRIANGLES * 3 else MAX_TRIANGLES + 2
                        if (sourceIndices.size > maxSourceIndices) throw IllegalArgumentException("GLB primitive too complex")
                        val indices = triangulateIndices(sourceIndices, mode) ?: continue

                        if (indices.size < 3 || indices.size % 3 != 0) continue
                        if (indices.any { it < 0 || it >= sourceVertexCount }) {
                            throw IllegalArgumentException("GLB index is outside POSITION accessor")
                        }
                        triangles += indices.size / 3
                        if (triangles > MAX_TRIANGLES || triangles * 3 > MAX_VERTICES) {
                            throw IllegalArgumentException("GLB too complex")
                        }

                        val colorAccessorIndex = attributes.optInt("COLOR_0", -1)
                        val sourceColors = if (colorAccessorIndex >= 0) {
                            readColorAccessor(gltf, bin, colorAccessorIndex, sourceVertexCount)
                        } else {
                            val materialIndex = primitive.optInt("material", -1)
                            readMaterialColor(gltf, materialIndex)
                                ?.let { materialColor -> FloatArray(sourceVertexCount * 4) { i -> materialColor[i % 4] } }
                        }
                        val skinIndex = node.optInt("skin", -1)
                        val skinBinding = if (skins != null && skinIndex in 0 until skins.length()) {
                            readSkinBinding(gltf, bin, skins.getJSONObject(skinIndex), world)
                        } else {
                            null
                        }
                        val sourceJoints = if (skinBinding != null) {
                            attributes.optInt("JOINTS_0", -1).takeIf { it >= 0 }
                                ?.let { readJointAccessor(gltf, bin, it, sourceVertexCount) }
                        } else {
                            null
                        }
                        val sourceWeights = if (skinBinding != null) {
                            attributes.optInt("WEIGHTS_0", -1).takeIf { it >= 0 }
                                ?.let { readWeightAccessor(gltf, bin, it, sourceVertexCount) }
                        } else {
                            null
                        }
                        val hasSkin = skinBinding != null && sourceJoints != null && sourceWeights != null

                        // Expand indexed geometry to triangle vertices. Per-vertex
                        // colors and bone influences are copied with each index.
                        val vertexCount = indices.size
                        val posOut = FloatArray(vertexCount * 3)
                        val norOut = FloatArray(vertexCount * 3)
                        val colorOut = sourceColors?.let { FloatArray(vertexCount * 4) }
                        val jointOut = if (hasSkin) IntArray(vertexCount * 4) else null
                        val weightOut = if (hasSkin) FloatArray(vertexCount * 4) else null
                        var i = 0
                        while (i < vertexCount) {
                            val sourceA = indices[i]
                            val sourceB = indices[i + 1]
                            val sourceC = indices[i + 2]
                            val a = sourceA * 3
                            val b = sourceB * 3
                            val c = sourceC * 3
                            val ax = positions[a]; val ay = positions[a + 1]; val az = positions[a + 2]
                            val bx = positions[b]; val by = positions[b + 1]; val bz = positions[b + 2]
                            val cx = positions[c]; val cy = positions[c + 1]; val cz = positions[c + 2]
                            var nx = (by - ay) * (cz - az) - (bz - az) * (cy - ay)
                            var ny = (bz - az) * (cx - ax) - (bx - ax) * (cz - az)
                            var nz = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
                            val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                            if (len > 1e-8f) { nx /= len; ny /= len; nz /= len } else { nx = 0f; ny = 1f; nz = 0f }

                            val sourceVertices = intArrayOf(sourceA, sourceB, sourceC)
                            for (corner in 0..2) {
                                val sourceVertex = sourceVertices[corner]
                                val sourceOffset = sourceVertex * 3
                                val outputOffset = (i + corner) * 3
                                posOut[outputOffset] = positions[sourceOffset]
                                posOut[outputOffset + 1] = positions[sourceOffset + 1]
                                posOut[outputOffset + 2] = positions[sourceOffset + 2]
                                norOut[outputOffset] = nx
                                norOut[outputOffset + 1] = ny
                                norOut[outputOffset + 2] = nz

                                if (sourceColors != null && colorOut != null) {
                                    System.arraycopy(sourceColors, sourceVertex * 4, colorOut, (i + corner) * 4, 4)
                                }
                                if (hasSkin && sourceJoints != null && sourceWeights != null && jointOut != null && weightOut != null) {
                                    System.arraycopy(sourceJoints, sourceVertex * 4, jointOut, (i + corner) * 4, 4)
                                    System.arraycopy(sourceWeights, sourceVertex * 4, weightOut, (i + corner) * 4, 4)
                                }
                            }
                            i += 3
                        }

                        for (v in 0 until vertexCount) {
                            val x = posOut[v * 3]; val y = posOut[v * 3 + 1]; val z = posOut[v * 3 + 2]
                            if (x < minX) minX = x; if (y < minY) minY = y; if (z < minZ) minZ = z
                            if (x > maxX) maxX = x; if (y > maxY) maxY = y; if (z > maxZ) maxZ = z
                        }
                        out.add(
                            Primitive(
                                positions = posOut,
                                normals = norOut,
                                colors = colorOut,
                                jointIndices = jointOut,
                                jointWeights = weightOut,
                                skin = if (hasSkin) skinBinding else null,
                            ),
                        )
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

        val height = maxY - minY
        if (height <= 0f || height > 50f) throw IllegalArgumentException("GLB has degenerate bounds (h=$height)")

        Timber.d("GlbParser: %d primitives, %d triangles, height=%.2f", out.size, triangles, height)
        val activeRig = rig?.takeIf { out.any { primitive -> primitive.skin != null } }
        return Model(out, Bounds(minX, minY, minZ, maxX, maxY, maxZ), activeRig)
    }

    /**
     * A photogrammetry scan: one indexed, TEXTURED mesh (no skeleton).
     *
     * The avatars above are expanded to triangle soup with baked vertex
     * colours because they are tiny. A real scanned person is 40k+ vertices,
     * so it is kept INDEXED and drawn with its own base-colour texture: the
     * original face, shirt and jeans are preserved instead of being replaced by
     * flat colours.
     */
    class ScanMesh(
        val positions: FloatArray,
        val normals: FloatArray,
        val uvs: FloatArray,
        val indices: IntArray,
        val baseColorImage: ByteArray?,
        val bounds: Bounds,
    ) {
        val height: Float get() = bounds.maxY - bounds.minY
        val minY: Float get() = bounds.minY
        val vertexCount: Int get() = positions.size / 3
        val triangleCount: Int get() = indices.size / 3
    }

    /**
     * Parse the first textured primitive of a GLB as a [ScanMesh].
     *
     * Throws [IllegalArgumentException] for anything unusable so the caller can
     * fall back to the procedural body and log the real reason.
     */
    fun parseScan(glb: ByteArray): ScanMesh {
        if (glb.size < 20) throw IllegalArgumentException("GLB too small (${glb.size} bytes)")
        val header = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        if (header.int != GLB_MAGIC) throw IllegalArgumentException("Not a GLB file")
        if (header.int != 2) throw IllegalArgumentException("Unsupported glTF version")
        val totalLength = header.int
        if (totalLength <= 0 || totalLength > glb.size) throw IllegalArgumentException("Bad GLB length")

        var jsonBytes: ByteArray? = null
        var binBytes = ByteArray(0)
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
        val gltf = JSONObject(String(json, StandardCharsets.UTF_8))
        val bin = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)
        val meshes = gltf.optJSONArray("meshes") ?: throw IllegalArgumentException("glTF has no meshes")

        var chosen: JSONObject? = null
        for (m in 0 until meshes.length()) {
            val primitives = meshes.getJSONObject(m).optJSONArray("primitives") ?: continue
            for (p in 0 until primitives.length()) {
                val primitive = primitives.getJSONObject(p)
                if (primitive.optInt("mode", 4) == 4) {
                    chosen = primitive
                    break
                }
            }
            if (chosen != null) break
        }
        val primitive = chosen ?: throw IllegalArgumentException("GLB has no triangle primitive")
        val attributes = primitive.optJSONObject("attributes")
            ?: throw IllegalArgumentException("primitive has no attributes")
        val positionIndex = attributes.optInt("POSITION", -1)
        if (positionIndex < 0) throw IllegalArgumentException("primitive has no POSITION")
        // Parse in the mesh's own space: no node transform, and no android.opengl
        // call, so the same code is verifiable in a plain JVM unit test.
        val positions = readVec3(gltf, bin, positionIndex, IDENTITY)
            ?: throw IllegalArgumentException("unsupported POSITION accessor")

        val vertexCount = positions.size / 3
        if (vertexCount > MAX_SCAN_VERTICES) {
            throw IllegalArgumentException("scan too dense ($vertexCount vertices)")
        }

        val indexList = primitive.optInt("indices", -1).takeIf { it >= 0 }
            ?.let { readIndices(gltf, bin, it) }
            ?: (0 until vertexCount).toList()
        if (indexList.size < 3 || indexList.size % 3 != 0) throw IllegalArgumentException("bad indices")
        if (indexList.any { it < 0 || it >= vertexCount }) throw IllegalArgumentException("index out of range")
        if (indexList.size / 3 > MAX_SCAN_TRIANGLES) {
            throw IllegalArgumentException("scan too complex (${indexList.size / 3} triangles)")
        }

        val uvs = readUv(gltf, bin, attributes.optInt("TEXCOORD_0", -1), vertexCount)
            ?: FloatArray(vertexCount * 2)

        // Prefer welded smooth normals embedded in the GLB (eliminates lighting
        // creases across UV island seams); fall back to area-weighted normals.
        val embeddedNormals = attributes.optInt("NORMAL", -1)
            .takeIf { it >= 0 }
            ?.let { runCatching { readVec3(gltf, bin, it, IDENTITY) }.getOrNull() }
            ?.takeIf { it.size == vertexCount * 3 }

        val normals = embeddedNormals ?: FloatArray(vertexCount * 3).also { computed ->
            var t = 0
            while (t < indexList.size) {
                val a = indexList[t] * 3
                val b = indexList[t + 1] * 3
                val c = indexList[t + 2] * 3
                val ax = positions[a]; val ay = positions[a + 1]; val az = positions[a + 2]
                val e1x = positions[b] - ax; val e1y = positions[b + 1] - ay; val e1z = positions[b + 2] - az
                val e2x = positions[c] - ax; val e2y = positions[c + 1] - ay; val e2z = positions[c + 2] - az
                val nx = e1y * e2z - e1z * e2y
                val ny = e1z * e2x - e1x * e2z
                val nz = e1x * e2y - e1y * e2x
                for (vertex in intArrayOf(indexList[t], indexList[t + 1], indexList[t + 2])) {
                    computed[vertex * 3] += nx
                    computed[vertex * 3 + 1] += ny
                    computed[vertex * 3 + 2] += nz
                }
                t += 3
            }
        }
        var v = 0
        while (v < vertexCount) {
            val nx = normals[v * 3]; val ny = normals[v * 3 + 1]; val nz = normals[v * 3 + 2]
            val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-8f) {
                normals[v * 3] = nx / len; normals[v * 3 + 1] = ny / len; normals[v * 3 + 2] = nz / len
            } else {
                normals[v * 3] = 0f; normals[v * 3 + 1] = 1f; normals[v * 3 + 2] = 0f
            }
            v++
        }

        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        v = 0
        while (v < vertexCount) {
            val x = positions[v * 3]; val y = positions[v * 3 + 1]; val z = positions[v * 3 + 2]
            if (x < minX) minX = x; if (y < minY) minY = y; if (z < minZ) minZ = z
            if (x > maxX) maxX = x; if (y > maxY) maxY = y; if (z > maxZ) maxZ = z
            v++
        }
        val height = maxY - minY
        if (height <= 0f || height > 50f) throw IllegalArgumentException("degenerate scan bounds ($height m)")

        val image = readBaseColorImage(gltf, bin, primitive.optInt("material", -1))
        Timber.d(
            "GlbParser.scan: %d vertices, %d triangles, texture=%s, height=%.2f",
            vertexCount, indexList.size / 3, image != null, height,
        )
        return ScanMesh(
            positions = positions,
            normals = normals,
            uvs = uvs,
            indices = indexList.toIntArray(),
            baseColorImage = image,
            bounds = Bounds(minX, minY, minZ, maxX, maxY, maxZ),
        )
    }

    /** TEXCOORD_0 as float pairs (normalised ubyte/ushort are respected). */
    private fun readUv(
        gltf: JSONObject,
        bin: ByteBuffer,
        accessorIndex: Int,
        expectedCount: Int,
    ): FloatArray? {
        if (accessorIndex < 0) return null
        val info = readAccessorInfo(gltf, accessorIndex)
        if (info.components != 2) return null
        if (info.count != expectedCount) return null
        if (info.viewEnd > bin.capacity()) return null
        val out = FloatArray(info.count * 2)
        val maxValue = when (info.componentType) {
            5121 -> 255f
            5123 -> 65535f
            else -> 1f
        }
        for (i in 0 until info.count) {
            val base = info.baseOffset + i * info.byteStride
            for (c in 0..1) {
                val offset = base + c * info.bytesPerComponent
                val raw = when (info.componentType) {
                    5126 -> bin.getFloat(offset)
                    5123 -> (bin.getShort(offset).toInt() and 0xFFFF).toFloat() / maxValue
                    5121 -> (bin.get(offset).toInt() and 0xFF).toFloat() / maxValue
                    else -> 0f
                }
                out[i * 2 + c] = if (info.normalized || info.componentType != 5126) raw else raw
            }
        }
        return out
    }

    /** baseColorTexture of the primitive's material → raw JPEG/PNG bytes. */
    private fun readBaseColorImage(
        gltf: JSONObject,
        bin: ByteBuffer,
        materialIndex: Int,
    ): ByteArray? {
        if (materialIndex < 0) return null
        return runCatching {
            val materials = gltf.optJSONArray("materials") ?: return null
            if (materialIndex >= materials.length()) return null
            val pbr = materials.getJSONObject(materialIndex).optJSONObject("pbrMetallicRoughness")
                ?: return null
            val textureRef = pbr.optJSONObject("baseColorTexture") ?: return null
            val textures = gltf.optJSONArray("textures") ?: return null
            val images = gltf.optJSONArray("images") ?: return null
            val textureIndex = textureRef.optInt("index", -1)
            if (textureIndex < 0 || textureIndex >= textures.length()) return null
            val imageIndex = textures.getJSONObject(textureIndex).optInt("source", -1)
            if (imageIndex < 0 || imageIndex >= images.length()) return null
            val image = images.getJSONObject(imageIndex)
            if (image.has("uri")) return null // external images are not bundled
            val viewIndex = image.optInt("bufferView", -1)
            val views = gltf.optJSONArray("bufferViews") ?: return null
            if (viewIndex < 0 || viewIndex >= views.length()) return null
            val view = views.getJSONObject(viewIndex)
            val start = view.optInt("byteOffset", 0)
            val length = view.optInt("byteLength", 0)
            if (length <= 0 || start + length > bin.capacity()) return null
            val bytes = ByteArray(length)
            for (i in 0 until length) bytes[i] = bin.get(start + i)
            bytes
        }.getOrNull()
    }

    /**
     * Writes position/normal/RGBA interleaved vertices, evaluating the first
     * glTF animation and skin on the CPU. GLES2 devices do not have enough
     * guaranteed vertex uniforms for a full bone palette, so CPU skinning is
     * the portable path for these deliberately small avatar meshes.
     */
    fun writePoseInterleaved(
        model: Model,
        timeSeconds: Float,
        speakingLevel: Float,
        headYawDegrees: Float,
        headRollDegrees: Float,
        output: FloatArray,
        /**
         * Extra rotation per joint name (quaternion xyzw), produced by the
         * motion-tracking retargeter. Applied ON TOP of the procedural pose, so
         * breathing/idle animation keeps running while the peer's real arms,
         * legs and head drive the body.
         */
        jointRotations: Map<String, FloatArray>? = null,
        headPitchDegrees: Float = 0f,
        leftEyeOpen: Float = 1f,
        rightEyeOpen: Float = 1f,
    ): Int {
        val vertexCount = model.primitives.sumOf { it.positions.size / 3 }
        require(output.size >= vertexCount * 10) { "Pose buffer is too small" }
        val rig = model.rig
        var outputVertex = 0

        for (primitive in model.primitives) {
            val skinMatrices = if (rig != null && primitive.skin != null &&
                primitive.jointIndices != null && primitive.jointWeights != null
            ) {
                computeSkinMatrices(
                    rig,
                    primitive.skin,
                    timeSeconds,
                    speakingLevel,
                    headYawDegrees,
                    headRollDegrees,
                    jointRotations,
                    headPitchDegrees,
                    leftEyeOpen,
                    rightEyeOpen,
                )
            } else {
                null
            }
            val positions = primitive.positions
            val normals = primitive.normals
            val colors = primitive.colors
            val joints = primitive.jointIndices
            val weights = primitive.jointWeights

            for (vertex in 0 until positions.size / 3) {
                val source = vertex * 3
                var px = positions[source]
                var py = positions[source + 1]
                var pz = positions[source + 2]
                var nx = normals[source]
                var ny = normals[source + 1]
                var nz = normals[source + 2]

                if (skinMatrices != null && joints != null && weights != null) {
                    var totalWeight = 0f
                    var posedX = 0f; var posedY = 0f; var posedZ = 0f
                    var posedNx = 0f; var posedNy = 0f; var posedNz = 0f
                    val influence = vertex * 4
                    for (slot in 0..3) {
                        val joint = joints[influence + slot]
                        val weight = weights[influence + slot]
                        val matrixOffset = joint * 16
                        if (weight <= 0f || matrixOffset + 15 >= skinMatrices.size) continue
                        val matrix = matrixOffset
                        posedX += weight * (skinMatrices[matrix] * px + skinMatrices[matrix + 4] * py + skinMatrices[matrix + 8] * pz + skinMatrices[matrix + 12])
                        posedY += weight * (skinMatrices[matrix + 1] * px + skinMatrices[matrix + 5] * py + skinMatrices[matrix + 9] * pz + skinMatrices[matrix + 13])
                        posedZ += weight * (skinMatrices[matrix + 2] * px + skinMatrices[matrix + 6] * py + skinMatrices[matrix + 10] * pz + skinMatrices[matrix + 14])
                        posedNx += weight * (skinMatrices[matrix] * nx + skinMatrices[matrix + 4] * ny + skinMatrices[matrix + 8] * nz)
                        posedNy += weight * (skinMatrices[matrix + 1] * nx + skinMatrices[matrix + 5] * ny + skinMatrices[matrix + 9] * nz)
                        posedNz += weight * (skinMatrices[matrix + 2] * nx + skinMatrices[matrix + 6] * ny + skinMatrices[matrix + 10] * nz)
                        totalWeight += weight
                    }
                    if (totalWeight > 1e-5f) {
                        px = posedX / totalWeight
                        py = posedY / totalWeight
                        pz = posedZ / totalWeight
                        nx = posedNx / totalWeight
                        ny = posedNy / totalWeight
                        nz = posedNz / totalWeight
                        val normalLength = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                        if (normalLength > 1e-6f) {
                            nx /= normalLength; ny /= normalLength; nz /= normalLength
                        }
                    }
                }

                val destination = outputVertex * 10
                output[destination] = px
                output[destination + 1] = py
                output[destination + 2] = pz
                output[destination + 3] = nx
                output[destination + 4] = ny
                output[destination + 5] = nz
                if (colors != null && colors.size >= vertex * 4 + 4) {
                    output[destination + 6] = colors[vertex * 4]
                    output[destination + 7] = colors[vertex * 4 + 1]
                    output[destination + 8] = colors[vertex * 4 + 2]
                    output[destination + 9] = colors[vertex * 4 + 3]
                } else {
                    output[destination + 6] = 1f
                    output[destination + 7] = 1f
                    output[destination + 8] = 1f
                    output[destination + 9] = 1f
                }
                outputVertex += 1
            }
        }
        return outputVertex
    }

    private fun computeSkinMatrices(
        rig: Rig,
        skin: SkinBinding,
        timeSeconds: Float,
        speakingLevel: Float,
        headYawDegrees: Float,
        headRollDegrees: Float,
        jointRotations: Map<String, FloatArray>? = null,
        headPitchDegrees: Float = 0f,
        leftEyeOpen: Float = 1f,
        rightEyeOpen: Float = 1f,
    ): FloatArray {
        val nodeCount = rig.nodes.size
        val translations = Array(nodeCount) { rig.nodes[it].translation.copyOf() }
        val rotations = Array(nodeCount) { rig.nodes[it].rotation.copyOf() }
        val scales = Array(nodeCount) { rig.nodes[it].scale.copyOf() }

        for (track in rig.tracks) {
            if (track.nodeIndex !in 0 until nodeCount) continue
            val sampled = sampleTrack(track, timeSeconds)
            when (track.path) {
                "translation" -> System.arraycopy(sampled, 0, translations[track.nodeIndex], 0, minOf(3, sampled.size))
                "rotation" -> System.arraycopy(sampled, 0, rotations[track.nodeIndex], 0, minOf(4, sampled.size))
                "scale" -> System.arraycopy(sampled, 0, scales[track.nodeIndex], 0, minOf(3, sampled.size))
            }
        }

        // Tracked body motion first: the head block below stays authoritative
        // for yaw/roll so the two never fight over the same joint.
        if (jointRotations != null) {
            for (nodeIndex in rig.nodes.indices) {
                val name = rig.nodes[nodeIndex].name
                val extra = jointRotations[name] ?: jointRotations[name.lowercase()] ?: continue
                if (extra.size >= 4) rotations[nodeIndex] = multiplyQuaternions(rotations[nodeIndex], extra)
            }
        }

        val yaw = Math.toRadians(headYawDegrees.toDouble()).toFloat()
        val roll = Math.toRadians(headRollDegrees.toDouble()).toFloat()
        val pitch = Math.toRadians(headPitchDegrees.coerceIn(-25f, 25f).toDouble()).toFloat()
        val leftBlink = (1f - leftEyeOpen.coerceIn(0f, 1f))
        val rightBlink = (1f - rightEyeOpen.coerceIn(0f, 1f))
        val jawAngle = speakingLevel.coerceIn(0f, 1f) *
            (0.06f + 0.15f * (0.5f + 0.5f * kotlin.math.sin(timeSeconds * 17f)))
        for (nodeIndex in rig.nodes.indices) {
            when (rig.nodes[nodeIndex].name.lowercase()) {
                "head", "head_joint" -> {
                    val yawRotation = axisAngleQuaternion(0f, 1f, 0f, yaw)
                    val rollRotation = axisAngleQuaternion(0f, 0f, 1f, roll)
                    rotations[nodeIndex] = multiplyQuaternions(
                        rotations[nodeIndex],
                        multiplyQuaternions(
                            yawRotation,
                            multiplyQuaternions(
                                rollRotation,
                                axisAngleQuaternion(1f, 0f, 0f, pitch),
                            ),
                        ),
                    )
                }
                "jaw", "jaw_joint" -> {
                    rotations[nodeIndex] = multiplyQuaternions(
                        rotations[nodeIndex],
                        axisAngleQuaternion(1f, 0f, 0f, jawAngle),
                    )
                }
                else -> {
                    val name = rig.nodes[nodeIndex].name.lowercase().replace("_", "").replace("-", "")
                    val hasLidOrBlink = name.contains("eyelid") || name.contains("eyeblink") || name.contains("blink")
                    val blink = when {
                        name.contains("left") && hasLidOrBlink -> leftBlink
                        name.contains("right") && hasLidOrBlink -> rightBlink
                        else -> 0f
                    }
                    if (blink > 0f) {
                        rotations[nodeIndex] = multiplyQuaternions(
                            rotations[nodeIndex],
                            axisAngleQuaternion(1f, 0f, 0f, blink * 0.35f),
                        )
                    }
                }
            }
        }

        val worldMatrices = Array(nodeCount) { FloatArray(16) }
        val visitState = IntArray(nodeCount)
        fun buildWorld(index: Int) {
            if (index !in 0 until nodeCount || visitState[index] == 2) return
            if (visitState[index] == 1) return
            visitState[index] = 1
            val node = rig.nodes[index]
            val local = FloatArray(16)
            if (node.matrix != null && rig.tracks.none { it.nodeIndex == index }) {
                System.arraycopy(node.matrix, 0, local, 0, 16)
            } else {
                composeTrsMatrix(translations[index], rotations[index], scales[index], local)
            }
            if (node.parentIndex in 0 until nodeCount) {
                buildWorld(node.parentIndex)
                Matrix.multiplyMM(worldMatrices[index], 0, worldMatrices[node.parentIndex], 0, local, 0)
            } else {
                System.arraycopy(local, 0, worldMatrices[index], 0, 16)
            }
            visitState[index] = 2
        }
        for (index in 0 until nodeCount) buildWorld(index)

        val jointCount = minOf(skin.jointNodes.size, skin.inverseBindMatrices.size / 16)
        val output = FloatArray(jointCount * 16)
        val temporary = FloatArray(16)
        for (jointIndex in 0 until jointCount) {
            val nodeIndex = skin.jointNodes[jointIndex]
            if (nodeIndex !in 0 until nodeCount) {
                Matrix.setIdentityM(output, jointIndex * 16)
                continue
            }
            Matrix.multiplyMM(
                temporary,
                0,
                worldMatrices[nodeIndex],
                0,
                skin.inverseBindMatrices,
                jointIndex * 16,
            )
            Matrix.multiplyMM(output, jointIndex * 16, temporary, 0, skin.inverseMeshWorld, 0)
        }
        return output
    }

    private fun sampleTrack(track: AnimationTrack, timeSeconds: Float): FloatArray {
        val keyCount = track.times.size
        if (keyCount <= 1 || track.components <= 0) {
            return track.values.copyOfRange(0, minOf(track.components, track.values.size))
        }
        val firstTime = track.times.first()
        val lastTime = track.times.last()
        val duration = lastTime - firstTime
        val time = if (duration > 1e-6f && timeSeconds.isFinite()) {
            firstTime + (((timeSeconds % duration) + duration) % duration)
        } else {
            firstTime
        }
        var left = 0
        while (left < keyCount - 2 && track.times[left + 1] < time) left += 1
        val right = minOf(left + 1, keyCount - 1)
        val leftOffset = left * track.components
        val rightOffset = right * track.components
        val output = FloatArray(track.components)
        val interval = if (right != left) (track.times[right] - track.times[left]).coerceAtLeast(1e-6f) else 0f
        val amount = if (track.interpolation == "STEP" || right == left) {
            0f
        } else {
            ((time - track.times[left]) / interval).coerceIn(0f, 1f)
        }

        if (track.interpolation == "CUBICSPLINE" && right != left) {
            val inTangents = track.inTangents
            val outTangents = track.outTangents
            if (inTangents != null && outTangents != null) {
                val t2 = amount * amount
                val t3 = t2 * amount
                val h00 = 2f * t3 - 3f * t2 + 1f
                val h10 = t3 - 2f * t2 + amount
                val h01 = -2f * t3 + 3f * t2
                val h11 = t3 - t2
                for (component in 0 until track.components) {
                    output[component] = h00 * track.values[leftOffset + component] +
                        h10 * interval * outTangents[leftOffset + component] +
                        h01 * track.values[rightOffset + component] +
                        h11 * interval * inTangents[rightOffset + component]
                }
            }
        } else if (track.path == "rotation" && track.interpolation == "LINEAR" && right != left) {
            val a = FloatArray(4) { track.values[leftOffset + it] }
            val b = FloatArray(4) { track.values[rightOffset + it] }
            var dot = 0f
            for (component in 0..3) dot += a[component] * b[component]
            if (dot < 0f) {
                dot = -dot
                for (component in 0..3) b[component] = -b[component]
            }
            if (dot > 0.9995f) {
                for (component in 0..3) output[component] = a[component] + amount * (b[component] - a[component])
            } else {
                val angle = kotlin.math.acos(dot.coerceIn(-1f, 1f))
                val sine = kotlin.math.sin(angle)
                val weightA = kotlin.math.sin((1f - amount) * angle) / sine
                val weightB = kotlin.math.sin(amount * angle) / sine
                for (component in 0..3) output[component] = weightA * a[component] + weightB * b[component]
            }
        } else {
            for (component in 0 until track.components) {
                val a = track.values[leftOffset + component]
                val b = track.values[rightOffset + component]
                output[component] = a + (b - a) * amount
            }
        }

        if (track.path == "rotation" && output.size == 4) {
            val length = kotlin.math.sqrt(output.sumOf { (it * it).toDouble() }).toFloat()
            if (length > 1e-6f) for (component in 0..3) output[component] /= length
            else {
                output[0] = 0f; output[1] = 0f; output[2] = 0f; output[3] = 1f
            }
        }
        return output
    }

    private fun composeTrsMatrix(translation: FloatArray, rotation: FloatArray, scale: FloatArray, output: FloatArray) {
        val translationMatrix = FloatArray(16)
        val rotationMatrix = FloatArray(16)
        val scaleMatrix = FloatArray(16)
        val temporary = FloatArray(16)
        Matrix.setIdentityM(translationMatrix, 0)
        translationMatrix[12] = translation.getOrElse(0) { 0f }
        translationMatrix[13] = translation.getOrElse(1) { 0f }
        translationMatrix[14] = translation.getOrElse(2) { 0f }
        quaternionToMatrix(
            rotation.getOrElse(0) { 0f },
            rotation.getOrElse(1) { 0f },
            rotation.getOrElse(2) { 0f },
            rotation.getOrElse(3) { 1f },
            rotationMatrix,
        )
        Matrix.setIdentityM(scaleMatrix, 0)
        scaleMatrix[0] = scale.getOrElse(0) { 1f }
        scaleMatrix[5] = scale.getOrElse(1) { 1f }
        scaleMatrix[10] = scale.getOrElse(2) { 1f }
        Matrix.multiplyMM(temporary, 0, translationMatrix, 0, rotationMatrix, 0)
        Matrix.multiplyMM(output, 0, temporary, 0, scaleMatrix, 0)
    }

    private fun axisAngleQuaternion(x: Float, y: Float, z: Float, angle: Float): FloatArray {
        val half = angle * 0.5f
        val sine = kotlin.math.sin(half)
        return floatArrayOf(x * sine, y * sine, z * sine, kotlin.math.cos(half))
    }

    private fun multiplyQuaternions(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2],
    )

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
        val rawMatrix = node.optJSONArray("matrix")
        if (rawMatrix != null && rawMatrix.length() == 16) {
            val matrix = jsonFloatArray(rawMatrix, 16, identityMatrix())
            System.arraycopy(matrix, 0, out, 0, 16)
            return
        }
        composeTrsMatrix(
            jsonFloatArray(node.optJSONArray("translation"), 3, floatArrayOf(0f, 0f, 0f)),
            jsonFloatArray(node.optJSONArray("rotation"), 4, floatArrayOf(0f, 0f, 0f, 1f)),
            jsonFloatArray(node.optJSONArray("scale"), 3, floatArrayOf(1f, 1f, 1f)),
            out,
        )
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

    private fun readRigNodes(nodes: JSONArray): List<RigNode> {
        val parents = IntArray(nodes.length()) { -1 }
        for (parentIndex in 0 until nodes.length()) {
            val children = nodes.optJSONObject(parentIndex)?.optJSONArray("children") ?: continue
            for (childIndex in 0 until children.length()) {
                val child = children.optInt(childIndex, -1)
                if (child in parents.indices) parents[child] = parentIndex
            }
        }
        return List(nodes.length()) { index ->
            val node = nodes.getJSONObject(index)
            RigNode(
                name = node.optString("name", "node-$index"),
                parentIndex = parents[index],
                translation = jsonFloatArray(node.optJSONArray("translation"), 3, floatArrayOf(0f, 0f, 0f)),
                rotation = jsonFloatArray(node.optJSONArray("rotation"), 4, floatArrayOf(0f, 0f, 0f, 1f)),
                scale = jsonFloatArray(node.optJSONArray("scale"), 3, floatArrayOf(1f, 1f, 1f)),
                matrix = node.optJSONArray("matrix")?.takeIf { it.length() == 16 }
                    ?.let { jsonFloatArray(it, 16, identityMatrix()) },
            )
        }
    }

    private fun readAnimationTracks(gltf: JSONObject, bin: ByteBuffer): List<AnimationTrack> {
        val animations = gltf.optJSONArray("animations") ?: return emptyList()
        val animation = animations.optJSONObject(0) ?: return emptyList()
        val samplers = animation.optJSONArray("samplers") ?: return emptyList()
        val channels = animation.optJSONArray("channels") ?: return emptyList()
        val tracks = ArrayList<AnimationTrack>()
        for (channelIndex in 0 until channels.length()) {
            val channel = channels.optJSONObject(channelIndex) ?: continue
            val samplerIndex = channel.optInt("sampler", -1)
            if (samplerIndex !in 0 until samplers.length()) continue
            val sampler = samplers.getJSONObject(samplerIndex)
            val target = channel.optJSONObject("target") ?: continue
            val nodeIndex = target.optInt("node", -1)
            val path = target.optString("path", "")
            if (nodeIndex < 0 || path !in setOf("translation", "rotation", "scale")) continue

            val inputIndex = sampler.optInt("input", -1)
            val outputIndex = sampler.optInt("output", -1)
            if (inputIndex < 0 || outputIndex < 0) continue
            val inputInfo = readAccessorInfo(gltf, inputIndex)
            val outputInfo = readAccessorInfo(gltf, outputIndex)
            if (inputInfo.components != 1 || inputInfo.componentType != 5126) continue
            val components = if (path == "rotation") 4 else 3
            if (outputInfo.components != components || outputInfo.componentType != 5126) continue
            val interpolation = sampler.optString("interpolation", "LINEAR").uppercase()
            if (interpolation !in setOf("LINEAR", "STEP", "CUBICSPLINE")) continue
            val cubic = interpolation == "CUBICSPLINE"
            val times = readAccessorFloats(gltf, bin, inputIndex)
            val rawValues = readAccessorFloats(gltf, bin, outputIndex)
            if (times.isEmpty() || times.any { !it.isFinite() } || rawValues.any { !it.isFinite() }) continue
            if ((1 until times.size).any { times[it] <= times[it - 1] }) continue
            val valuesPerKey = if (cubic) 3 else 1
            if (outputInfo.count != times.size * valuesPerKey) continue

            val values = FloatArray(times.size * components)
            val inTangents = if (cubic) FloatArray(values.size) else null
            val outTangents = if (cubic) FloatArray(values.size) else null
            for (key in times.indices) {
                val sourceOffset = key * valuesPerKey * components
                val targetOffset = key * components
                if (cubic) {
                    System.arraycopy(rawValues, sourceOffset, inTangents!!, targetOffset, components)
                    System.arraycopy(rawValues, sourceOffset + components, values, targetOffset, components)
                    System.arraycopy(rawValues, sourceOffset + components * 2, outTangents!!, targetOffset, components)
                } else {
                    System.arraycopy(rawValues, sourceOffset, values, targetOffset, components)
                }
            }
            tracks.add(
                AnimationTrack(
                    nodeIndex = nodeIndex,
                    path = path,
                    times = times,
                    values = values,
                    components = components,
                    interpolation = interpolation,
                    inTangents = inTangents,
                    outTangents = outTangents,
                ),
            )
        }
        return tracks
    }

    private fun readSkinBinding(
        gltf: JSONObject,
        bin: ByteBuffer,
        skin: JSONObject,
        meshWorld: FloatArray,
    ): SkinBinding? {
        val jointsJson = skin.optJSONArray("joints") ?: return null
        if (jointsJson.length() == 0 || jointsJson.length() > 96) return null
        val joints = IntArray(jointsJson.length()) { jointsJson.optInt(it, -1) }
        if (joints.any { it < 0 }) return null

        val inverseBind = FloatArray(joints.size * 16)
        val accessorIndex = skin.optInt("inverseBindMatrices", -1)
        if (accessorIndex >= 0) {
            val info = readAccessorInfo(gltf, accessorIndex)
            if (info.components != 16 || info.componentType != 5126 || info.count != joints.size) return null
            val values = readAccessorFloats(gltf, bin, accessorIndex)
            if (values.size != inverseBind.size || values.any { !it.isFinite() }) return null
            System.arraycopy(values, 0, inverseBind, 0, inverseBind.size)
        } else {
            for (joint in joints.indices) Matrix.setIdentityM(inverseBind, joint * 16)
        }

        val inverseMeshWorld = FloatArray(16)
        if (!Matrix.invertM(inverseMeshWorld, 0, meshWorld, 0)) Matrix.setIdentityM(inverseMeshWorld, 0)
        return SkinBinding(joints, inverseBind, inverseMeshWorld)
    }

    private fun readColorAccessor(
        gltf: JSONObject,
        bin: ByteBuffer,
        accessorIndex: Int,
        expectedCount: Int,
    ): FloatArray? {
        val info = readAccessorInfo(gltf, accessorIndex)
        if (info.count != expectedCount || info.components !in 3..4) return null
        val raw = readAccessorFloats(gltf, bin, accessorIndex)
        val output = FloatArray(expectedCount * 4)
        for (vertex in 0 until expectedCount) {
            val source = vertex * info.components
            val destination = vertex * 4
            output[destination] = colorChannel(raw[source])
            output[destination + 1] = colorChannel(raw[source + 1])
            output[destination + 2] = colorChannel(raw[source + 2])
            output[destination + 3] = if (info.components == 4) colorChannel(raw[source + 3]) else 1f
        }
        return output
    }

    private fun colorChannel(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 1f

    private fun readMaterialColor(gltf: JSONObject, materialIndex: Int): FloatArray? {
        val materials = gltf.optJSONArray("materials") ?: return null
        if (materialIndex !in 0 until materials.length()) return null
        val pbr = materials.optJSONObject(materialIndex)?.optJSONObject("pbrMetallicRoughness") ?: return null
        val factor = pbr.optJSONArray("baseColorFactor") ?: return null
        if (factor.length() < 4) return null
        return FloatArray(4) { colorChannel(factor.optDouble(it, 1.0).toFloat()) }
    }

    private fun readJointAccessor(
        gltf: JSONObject,
        bin: ByteBuffer,
        accessorIndex: Int,
        expectedCount: Int,
    ): IntArray? {
        val info = readAccessorInfo(gltf, accessorIndex)
        if (info.count != expectedCount || info.components != 4 || info.componentType !in setOf(5121, 5123)) return null
        if (info.viewEnd > bin.capacity()) return null
        val output = IntArray(expectedCount * 4)
        for (vertex in 0 until expectedCount) {
            for (component in 0 until 4) {
                val offset = info.baseOffset + vertex * info.byteStride + component * info.bytesPerComponent
                if (offset < info.baseOffset || offset + info.bytesPerComponent > info.viewEnd) return null
                output[vertex * 4 + component] = when (info.componentType) {
                    5121 -> bin.get(offset).toInt() and 0xFF
                    5123 -> bin.getShort(offset).toInt() and 0xFFFF
                    else -> 0
                }
            }
        }
        return output
    }

    private fun readWeightAccessor(
        gltf: JSONObject,
        bin: ByteBuffer,
        accessorIndex: Int,
        expectedCount: Int,
    ): FloatArray? {
        val info = readAccessorInfo(gltf, accessorIndex)
        if (info.count != expectedCount || info.components != 4) return null
        val output = readAccessorFloats(gltf, bin, accessorIndex)
        for (vertex in 0 until expectedCount) {
            val offset = vertex * 4
            for (component in 0 until 4) {
                val weight = output[offset + component]
                output[offset + component] = if (weight.isFinite()) weight.coerceAtLeast(0f) else 0f
            }
            val sum = output[offset] + output[offset + 1] + output[offset + 2] + output[offset + 3]
            if (sum > 1e-6f) {
                for (component in 0 until 4) output[offset + component] /= sum
            } else {
                output[offset] = 1f
            }
        }
        return output
    }

    private fun readAccessorFloats(gltf: JSONObject, bin: ByteBuffer, accessorIndex: Int): FloatArray {
        val info = readAccessorInfo(gltf, accessorIndex)
        if (info.viewEnd > bin.capacity()) throw IllegalArgumentException("accessor bufferView out of bounds")
        val output = FloatArray(info.count * info.components)
        for (element in 0 until info.count) {
            val elementBase = info.baseOffset + element * info.byteStride
            for (component in 0 until info.components) {
                val offset = elementBase + component * info.bytesPerComponent
                if (offset < info.baseOffset || offset + info.bytesPerComponent > info.viewEnd) {
                    throw IllegalArgumentException("accessor out of bounds")
                }
                output[element * info.components + component] = readComponentAsFloat(bin, offset, info)
            }
        }
        return output
    }

    private fun readComponentAsFloat(bin: ByteBuffer, offset: Int, info: AccessorInfo): Float {
        return when (info.componentType) {
            5126 -> bin.getFloat(offset)
            5125 -> {
                val value = bin.getInt(offset).toLong() and 0xFFFFFFFFL
                if (info.normalized) (value.toDouble() / 4294967295.0).toFloat() else value.toFloat()
            }
            5123 -> {
                val value = bin.getShort(offset).toInt() and 0xFFFF
                if (info.normalized) value / 65535f else value.toFloat()
            }
            5121 -> {
                val value = bin.get(offset).toInt() and 0xFF
                if (info.normalized) value / 255f else value.toFloat()
            }
            5122 -> {
                val value = bin.getShort(offset).toInt()
                if (info.normalized) (value / 32767f).coerceAtLeast(-1f) else value.toFloat()
            }
            5120 -> {
                val value = bin.get(offset).toInt()
                if (info.normalized) (value / 127f).coerceAtLeast(-1f) else value.toFloat()
            }
            else -> throw IllegalArgumentException("unsupported accessor component ${info.componentType}")
        }
    }

    private fun identityMatrix(): FloatArray = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private fun jsonFloatArray(array: JSONArray?, size: Int, defaults: FloatArray): FloatArray {
        if (array == null || array.length() != size) return defaults.copyOf()
        return FloatArray(size) { index ->
            val value = array.optDouble(index, defaults[index].toDouble()).toFloat()
            if (value.isFinite()) value else defaults[index]
        }
    }

    private class AccessorInfo(
        val count: Int,
        val components: Int,
        val bytesPerComponent: Int,
        val byteStride: Int,
        val baseOffset: Int,
        val viewEnd: Int,
        val componentType: Int,
        val normalized: Boolean,
    )

    private fun readAccessorInfo(gltf: JSONObject, accessorIndex: Int): AccessorInfo {
        val accessors = gltf.optJSONArray("accessors") ?: throw IllegalArgumentException("glTF has no accessors")
        val bufferViews = gltf.optJSONArray("bufferViews") ?: throw IllegalArgumentException("glTF has no bufferViews")
        if (accessorIndex < 0 || accessorIndex >= accessors.length()) throw IllegalArgumentException("bad accessor index")
        val accessor = accessors.getJSONObject(accessorIndex)
        val count = accessor.optInt("count", 0)
        if (count <= 0 || count > MAX_ACCESSOR_ELEMENTS) throw IllegalArgumentException("invalid accessor count $count")

        val componentType = accessor.optInt("componentType", -1)
        val bytesPer = when (componentType) {
            5126 -> 4  // FLOAT
            5125 -> 4  // UNSIGNED_INT
            5123 -> 2  // UNSIGNED_SHORT
            5121 -> 1  // UNSIGNED_BYTE
            5122 -> 2  // SHORT
            5120 -> 1  // BYTE
            else -> throw IllegalArgumentException("unsupported componentType $componentType")
        }
        val type = accessor.optString("type", "SCALAR")
        val components = when (type) {
            "SCALAR" -> 1
            "VEC2" -> 2
            "VEC3" -> 3
            "VEC4" -> 4
            "MAT4" -> 16
            else -> throw IllegalArgumentException("unsupported accessor type $type")
        }

        // Sparse accessors and external buffers are intentionally unsupported.
        val viewIndex = accessor.optInt("bufferView", -1)
        if (viewIndex < 0 || viewIndex >= bufferViews.length()) throw IllegalArgumentException("bad bufferView index")
        val view = bufferViews.getJSONObject(viewIndex)
        val viewOffset = view.optInt("byteOffset", 0)
        val viewLength = view.optInt("byteLength", -1)
        val accessorOffset = accessor.optInt("byteOffset", 0)
        val elementBytes = bytesPer * components
        val stride = view.optInt("byteStride", 0).takeIf { it > 0 } ?: elementBytes
        if (viewOffset < 0 || viewLength <= 0 || accessorOffset < 0 || stride < elementBytes || stride % bytesPer != 0) {
            throw IllegalArgumentException("invalid bufferView/accessor layout")
        }
        val relativeEnd = accessorOffset.toLong() + (count.toLong() - 1L) * stride.toLong() + elementBytes.toLong()
        val viewEndLong = viewOffset.toLong() + viewLength.toLong()
        if (relativeEnd > viewLength.toLong() || viewEndLong > Int.MAX_VALUE.toLong()) {
            throw IllegalArgumentException("accessor exceeds its bufferView")
        }
        return AccessorInfo(
            count = count,
            components = components,
            bytesPerComponent = bytesPer,
            byteStride = stride,
            baseOffset = viewOffset + accessorOffset,
            viewEnd = viewEndLong.toInt(),
            componentType = componentType,
            normalized = accessor.optBoolean("normalized", false),
        )
    }

    /** Read a VEC3 float accessor and transform every element by [matrix]. */
    private val IDENTITY = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    private fun readVec3(gltf: JSONObject, bin: ByteBuffer, accessorIndex: Int, matrix: FloatArray): FloatArray? {
        val info = readAccessorInfo(gltf, accessorIndex)
        if (info.components != 3 || info.componentType != 5126 || info.count > MAX_VERTICES) return null
        if (info.viewEnd > bin.capacity()) return null
        val result = FloatArray(info.count * 3)
        for (i in 0 until info.count) {
            val base = info.baseOffset + i * info.byteStride
            if (base < info.baseOffset || base + 12 > info.viewEnd) return null
            val x = bin.getFloat(base)
            val y = bin.getFloat(base + 4)
            val z = bin.getFloat(base + 8)
            // Apply the (affine) world transform.
            val worldX = matrix[0] * x + matrix[4] * y + matrix[8] * z + matrix[12]
            val worldY = matrix[1] * x + matrix[5] * y + matrix[9] * z + matrix[13]
            val worldZ = matrix[2] * x + matrix[6] * y + matrix[10] * z + matrix[14]
            if (!worldX.isFinite() || !worldY.isFinite() || !worldZ.isFinite()) return null
            result[i * 3] = worldX
            result[i * 3 + 1] = worldY
            result[i * 3 + 2] = worldZ
        }
        return result
    }

    /** Convert the three glTF triangle primitive modes to a triangle list. */
    private fun triangulateIndices(source: List<Int>, mode: Int): List<Int>? {
        if (source.size < 3) return null
        return when (mode) {
            4 -> source.takeIf { it.size % 3 == 0 } // TRIANGLES
            5 -> { // TRIANGLE_STRIP
                val result = ArrayList<Int>((source.size - 2) * 3)
                for (triangle in 0 until source.size - 2) {
                    if (triangle % 2 == 0) {
                        result.add(source[triangle]); result.add(source[triangle + 1]); result.add(source[triangle + 2])
                    } else {
                        result.add(source[triangle + 1]); result.add(source[triangle]); result.add(source[triangle + 2])
                    }
                }
                result
            }
            6 -> { // TRIANGLE_FAN
                val result = ArrayList<Int>((source.size - 2) * 3)
                for (index in 1 until source.size - 1) {
                    result.add(source[0]); result.add(source[index]); result.add(source[index + 1])
                }
                result
            }
            else -> null // points, lines and line strips are not avatar surfaces
        }
    }

    /** Read an unsigned scalar index accessor into a list of vertex indices. */
    private fun readIndices(gltf: JSONObject, bin: ByteBuffer, accessorIndex: Int): List<Int> {
        val info = readAccessorInfo(gltf, accessorIndex)
        if (info.components != 1 || info.componentType !in setOf(5121, 5123, 5125)) {
            throw IllegalArgumentException("invalid index accessor")
        }
        if (info.viewEnd > bin.capacity()) throw IllegalArgumentException("indices bufferView out of bounds")
        val indices = ArrayList<Int>(info.count)
        for (i in 0 until info.count) {
            val base = info.baseOffset + i * info.byteStride
            if (base < info.baseOffset || base + info.bytesPerComponent > info.viewEnd) throw IllegalArgumentException("indices out of bounds")
            val v = when (info.componentType) {
                5125 -> bin.getInt(base)
                5123 -> bin.getShort(base).toInt() and 0xFFFF
                5121 -> bin.get(base).toInt() and 0xFF
                else -> throw IllegalArgumentException("bad index component type")
            }
            if (v < 0) throw IllegalArgumentException("unsigned index exceeds supported range")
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
