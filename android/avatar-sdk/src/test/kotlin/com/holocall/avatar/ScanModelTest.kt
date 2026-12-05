package com.holocall.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO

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

        // Guard against accidentally packing the purple tangent-space normal map
        // as baseColorTexture (which turns the human monochrome blue/purple).
        val decoded = ImageIO.read(ByteArrayInputStream(bytes))
        assertNotNull("base-colour texture must decode cleanly", decoded)
        assertTrue("texture must be high resolution (>= 1024px)", decoded.width >= 1024 && decoded.height >= 1024)
        var rSum = 0L; var gSum = 0L; var bSum = 0L; var samples = 0
        var y = 0
        while (y < decoded.height) {
            var x = 0
            while (x < decoded.width) {
                val rgb = decoded.getRGB(x, y)
                rSum += (rgb shr 16) and 0xFF
                gSum += (rgb shr 8) and 0xFF
                bSum += rgb and 0xFF
                samples++
                x += 32
            }
            y += 32
        }
        val meanR = rSum.toDouble() / samples
        val meanB = bSum.toDouble() / samples
        assertTrue(
            "embedded texture looks like a blue/purple normal map (meanR=$meanR, meanB=$meanB)",
            !(meanB > 180.0 && (meanB - meanR) > 60.0),
        )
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
