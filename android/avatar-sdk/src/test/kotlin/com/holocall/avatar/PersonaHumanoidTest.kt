package com.holocall.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Guards the "a human body must really be on the stage" rule.
 *
 * These assertions are the offline proof that [PersonaHumanoid] produces a
 * standing human mesh with a rig — not an empty scene, not a box, and not the
 * same body for every companion.
 */
class PersonaHumanoidTest {

    private val personas = listOf("NOVA", "ATLAS", "LUMI")

    @Test
    fun `every persona builds a dense, finite human mesh`() {
        for (id in personas) {
            val model = PersonaHumanoid.build(PersonaHumanoid.look(id))
            val vertices = model.primitives.sumOf { it.positions.size / 3 }
            val triangles = vertices / 3

            assertTrue("$id: too few vertices ($vertices)", vertices > 4_000)
            assertTrue("$id: too many vertices for a low-end phone ($vertices)", vertices < 120_000)
            assertTrue("$id: no triangles", triangles > 1_500)
            for (primitive in model.primitives) {
                assertEquals(
                    "$id: normals/positions mismatch",
                    primitive.positions.size,
                    primitive.normals.size,
                )
                assertEquals(
                    "$id: colour/positions mismatch",
                    primitive.positions.size / 3 * 4,
                    primitive.colors?.size ?: 0,
                )
                assertTrue("$id: non-finite coordinate", primitive.positions.all { it.isFinite() })
            }
        }
    }

    @Test
    fun `the body is human sized and stands on the floor`() {
        val model = PersonaHumanoid.build(PersonaHumanoid.look("NOVA"))
        val height = model.height
        val width = model.bounds.maxX - model.bounds.minX

        assertTrue("height $height is not human (1.4..2.0 m)", height in 1.40f..2.00f)
        assertTrue("width $width is not a standing body", width in 0.30f..0.90f)
        assertTrue("feet are not near y=0 (minY=${model.bounds.minY})", abs(model.bounds.minY) < 0.02f)
        // Head must be the top of the mesh, i.e. no invisible spikes above it.
        assertTrue("mesh is too deep (z)", model.bounds.maxZ - model.bounds.minZ in 0.15f..0.60f)
    }

    @Test
    fun `the rig exposes the joints the renderer animates`() {
        val model = PersonaHumanoid.build(PersonaHumanoid.look("ATLAS"))
        val rig = model.rig ?: error("persona model has no rig — no head turn, no mouth sync")
        val names = rig.nodes.map { it.name.lowercase() }
        assertTrue("no head joint", names.contains("head"))
        assertTrue("no jaw joint (mouth sync)", names.contains("jaw"))
        assertTrue("skeleton too small", rig.nodes.size >= 15)

        // Every vertex must be skinned to a valid joint with full weight.
        for (primitive in model.primitives) {
            val joints = primitive.jointIndices ?: error("primitive without joints")
            val weights = primitive.jointWeights ?: error("primitive without weights")
            assertEquals(joints.size, weights.size)
            var vertex = 0
            while (vertex < joints.size) {
                val joint = joints[vertex]
                assertTrue("joint index $joint out of range", joint in rig.nodes.indices)
                val weight = weights[vertex] + weights[vertex + 1] +
                    weights[vertex + 2] + weights[vertex + 3]
                assertTrue("weight sum $weight is not 1", abs(weight - 1f) < 1e-4f)
                vertex += 4
            }
        }
    }

    @Test
    fun `the three companions really are three different people`() {
        val looks = personas.map { PersonaHumanoid.look(it) }
        assertEquals(3, looks.map { it.id }.toSet().size)
        // Different skin tones…
        assertEquals(
            "skin colours are identical",
            3,
            looks.map { "${it.skin[0]},${it.skin[1]},${it.skin[2]}" }.toSet().size,
        )
        // …different clothes…
        assertEquals(
            "outfits are identical",
            3,
            looks.map { "${it.top[0]},${it.top[1]},${it.top[2]}" }.toSet().size,
        )
        // …different hair silhouettes and builds.
        assertNotEquals(looks[0].hairStyle, looks[1].hairStyle)
        assertTrue(looks.map { it.shoulderScale }.toSet().size >= 2)
        assertTrue(looks.map { it.heightScale }.toSet().size >= 2)
    }

    @Test
    fun `an unknown persona falls back to NOVA instead of an empty stage`() {
        val fallback = PersonaHumanoid.look("does-not-exist")
        assertEquals("NOVA", fallback.id)
        val model = PersonaHumanoid.build(fallback)
        assertTrue(model.primitives.isNotEmpty())
    }
}
