package com.holocall.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Parses the REAL asset that ships in the APK
 * (`app/src/main/assets/models/man-in-t-shirt-lite.glb`, derived from the
 * user's `man-in-t-shirt.glb`).
 *
 * This is the offline proof that the file the app loads on a phone is a
 * complete, textured, index-safe human mesh — not a placeholder.
 */
class ScanModelTest {

    private fun assetFile(): File {
        val candidates = listOf(
            "../app/src/main/assets/models/man-in-t-shirt-lite.glb",
            "app/src/main/assets/models/man-in-t-shirt-lite.glb",
            "../../app/src/main/assets/models/man-in-t-shirt-lite.glb",
        )
        for (path in candidates) {
            val file = File(path)
            if (file.exists()) return file
        }
        throw AssertionError("bundled scan asset missing — looked in $candidates")
    }

    @Test
    fun `the shipped scan parses as a real textured person`() {
        val scan = GlbParser.parseScan(assetFile().readBytes())

        assertEquals("indices must be triangles", 0, scan.indices.size % 3)
        assertTrue("too few vertices (${scan.vertexCount})", scan.vertexCount > 20_000)
        assertTrue("too many vertices for a phone (${scan.vertexCount})", scan.vertexCount <= 65_000)
        assertTrue("too few triangles (${scan.triangleCount})", scan.triangleCount > 40_000)

        assertEquals("uv array size", scan.vertexCount * 2, scan.uvs.size)
        assertEquals("normal array size", scan.vertexCount * 3, scan.normals.size)

        // 16-bit indices are what GLES2 guarantees on every device.
        val maxIndex = scan.indices.max()
        assertTrue("max index $maxIndex does not fit in 16 bits", maxIndex < 65_535)
        assertTrue("indices out of range", scan.indices.min() >= 0)

        // A human, standing on the floor, with real proportions.
        assertTrue("height ${scan.height} is not a man", scan.height in 1.6f..1.95f)
        assertTrue("feet not at y=0 (minY=${scan.bounds.minY})", kotlin.math.abs(scan.bounds.minY) < 0.02f)
        assertTrue("non-finite vertex", scan.positions.all { it.isFinite() })

        // The face/clothing textures must be inside the GLB, not a URL.
        val image = scan.baseColorImage
        assertNotNull("scan has no base-colour texture", image)
        val bytes = image!!
        assertTrue("texture too small (${bytes.size} bytes)", bytes.size > 10_000)
        assertTrue(
            "texture is not a JPEG/PNG",
            (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) ||
                (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()),
        )

        // Guard against accidentally packing the flat ~38 KB purple normal map
        // as baseColorTexture: the real photographic skin/clothing albedo is
        // high-resolution (2048x2048 POT for GLES2 mipmaps) and richly detailed.
        val dims = readJpegDimensions(bytes)
        assertNotNull("base-colour JPEG dimensions must parse cleanly", dims)
        val (w, h) = dims!!
        assertTrue("texture must be high resolution (>= 1024px, got ${w}x${h})", w >= 1024 && h >= 1024)
        assertTrue("texture must be power-of-two for GLES2 mipmaps (${w}x${h})", (w and (w - 1)) == 0 && (h and (h - 1)) == 0)
        assertTrue(
            "texture payload too uniform/small for photographic albedo (${bytes.size} bytes — check it is not a normal map)",
            bytes.size > 150_000,
        )
    }

    /** Minimal pure-Kotlin JPEG SOF0/SOF2 dimension reader (no javax.imageio needed on Android classpath). */
    private fun readJpegDimensions(data: ByteArray): Pair<Int, Int>? {
        if (data.size < 4 || data[0] != 0xFF.toByte() || data[1] != 0xD8.toByte()) return null
        var i = 2
        while (i + 4 < data.size) {
            if (data[i] != 0xFF.toByte()) {
                i++
                continue
            }
            while (i < data.size && data[i] == 0xFF.toByte()) i++
            if (i >= data.size) break
            val marker = data[i].toInt() and 0xFF
            i++
            if (marker == 0xD9 || marker == 0xDA) break
            if (i + 2 > data.size) break
            val len = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            if (len < 2 || i + len > data.size) break
            // SOF0 (baseline) or SOF2 (progressive)
            if (marker == 0xC0 || marker == 0xC2) {
                if (i + 7 > data.size) return null
                val height = ((data[i + 3].toInt() and 0xFF) shl 8) or (data[i + 4].toInt() and 0xFF)
                val width = ((data[i + 5].toInt() and 0xFF) shl 8) or (data[i + 6].toInt() and 0xFF)
                return width to height
            }
            i += len
        }
        return null
    }

    @Test
    fun `a broken payload is rejected instead of blanking the stage`() {
        val failures = listOf(
            ByteArray(0),
            ByteArray(64) { 7 },
            ByteArray(4096) { (it * 31).toByte() },
        )
        for (payload in failures) {
            val rejected = runCatching { GlbParser.parseScan(payload) }.isFailure
            assertTrue("corrupt payload was accepted (${payload.size} bytes)", rejected)
        }
    }
}
