package xyz.xenondevs.nova.resources.builder.task

import org.joml.Vector3d
import xyz.xenondevs.nova.resources.builder.model.Model
import xyz.xenondevs.nova.resources.builder.model.Model.Direction
import xyz.xenondevs.nova.resources.builder.model.Model.Element
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelFaceCullingTest {

    private fun face(texture: String = "#t", rotation: Int = 0) = Element.Face(texture = texture, rotation = rotation)
    private fun all(texture: String = "#t") = Direction.entries.associateWith { face(texture) }
    private fun box(from: Triple<Double, Double, Double>, to: Triple<Double, Double, Double>, faces: Map<Direction, Element.Face> = all(), rot: Element.Rotation? = null) =
        Element(Vector3d(from.first, from.second, from.third), Vector3d(to.first, to.second, to.third), rot, faces)
    private fun p(x: Double, y: Double, z: Double) = Triple(x, y, z)
    private fun model(vararg elements: Element) =
        Model(textures = mapOf("t" to Model.Texture("ns:block/t")), elements = elements.toList())

    private val opaque: (String) -> PngAlpha.Verdict = { PngAlpha.Verdict.OPAQUE }
    private val translucent: (String) -> PngAlpha.Verdict = { PngAlpha.Verdict.TRANSLUCENT }
    private val unknown: (String) -> PngAlpha.Verdict = { PngAlpha.Verdict.UNKNOWN }

    @Test fun flatElementKeepsItsVisibleFacesAndLosesTheEdgeOnes() {
        // a 16x16 plane at y=8 (carpet / pane): UP and DOWN are the visible faces
        val stats = ModelFaceCulling.Stats()
        val out = assertNotNull(ModelFaceCulling.cull(model(box(p(0.0, 8.0, 0.0), p(16.0, 8.0, 16.0))), stats, unknown))
        assertEquals(setOf(Direction.UP, Direction.DOWN), out.elements!![0].faces.keys)
        assertEquals(4, stats.degenerate)
    }

    @Test fun planeFacingNorthSouthKeepsNorthAndSouth() {
        val out = assertNotNull(ModelFaceCulling.cull(model(box(p(0.0, 0.0, 8.0), p(16.0, 16.0, 8.0))), ModelFaceCulling.Stats(), unknown))
        assertEquals(setOf(Direction.NORTH, Direction.SOUTH), out.elements!![0].faces.keys)
    }

    @Test fun solidBoxLosesNothing() {
        assertNull(ModelFaceCulling.cull(model(box(p(0.0, 0.0, 0.0), p(16.0, 16.0, 16.0))), ModelFaceCulling.Stats(), unknown))
    }

    @Test fun exactDuplicateKeepsOne() {
        val stats = ModelFaceCulling.Stats()
        val a = box(p(0.0, 0.0, 0.0), p(8.0, 8.0, 8.0), mapOf(Direction.NORTH to face()))
        val b = box(p(0.0, 0.0, 0.0), p(8.0, 8.0, 8.0), mapOf(Direction.NORTH to face()))
        val out = assertNotNull(ModelFaceCulling.cull(model(a, b), stats, unknown))
        assertEquals(1, stats.duplicates)
        assertEquals(0, out.elements!![0].faces.size)
        assertEquals(1, out.elements[1].faces.size)
    }

    @Test fun differentRotationIsNotADuplicate() {
        val a = box(p(0.0, 0.0, 0.0), p(8.0, 8.0, 8.0), mapOf(Direction.NORTH to face(rotation = 0)))
        val b = box(p(0.0, 0.0, 0.0), p(8.0, 8.0, 8.0), mapOf(Direction.NORTH to face(rotation = 90)))
        assertNull(ModelFaceCulling.cull(model(a, b), ModelFaceCulling.Stats(), unknown))
    }

    private fun buriedModel() = model(
        box(p(4.0, 4.0, 4.0), p(8.0, 8.0, 8.0), mapOf(Direction.UP to face())),  // inside the cover
        box(p(0.0, 0.0, 0.0), p(16.0, 16.0, 16.0))                                  // full opaque cover
    )

    @Test fun buriedFaceInOpaqueShellIsRemoved() {
        val stats = ModelFaceCulling.Stats()
        val out = assertNotNull(ModelFaceCulling.cull(buriedModel(), stats, opaque))
        assertEquals(1, stats.buried)
        assertTrue(out.elements!![0].faces.isEmpty())
        assertEquals(6, out.elements[1].faces.size)
    }

    @Test fun translucentOrUnknownCoverKeepsTheFace() {
        assertNull(ModelFaceCulling.cull(buriedModel(), ModelFaceCulling.Stats(), translucent))
        val stats = ModelFaceCulling.Stats()
        assertNull(ModelFaceCulling.cull(buriedModel(), stats, unknown))
        assertTrue(stats.unknownTextures > 0)
    }

    @Test fun adjacentBoxDoesNotBuryAFace() {
        // the UP face lies exactly on the neighbour's top plane (not inside it)
        val m = model(
            box(p(0.0, 0.0, 0.0), p(8.0, 8.0, 8.0), mapOf(Direction.UP to face())),
            box(p(0.0, 0.0, 0.0), p(16.0, 8.0, 16.0))
        )
        assertNull(ModelFaceCulling.cull(m, ModelFaceCulling.Stats(), opaque))
    }

    @Test fun rotatedCoverIsIgnored() {
        val rotated = Element.Rotation(x = 0.0, y = 45.0, z = 0.0, origin = Vector3d(8.0, 8.0, 8.0))
        val m = model(
            box(p(4.0, 4.0, 4.0), p(8.0, 8.0, 8.0), mapOf(Direction.UP to face())),
            box(p(0.0, 0.0, 0.0), p(16.0, 16.0, 16.0), rot = rotated)
        )
        assertNull(ModelFaceCulling.cull(m, ModelFaceCulling.Stats(), opaque))
    }

    @Test fun unresolvedSlotKeepsEverything() {
        val m = Model(
            textures = emptyMap(),
            elements = buriedModel().elements
        )
        assertNull(ModelFaceCulling.cull(m, ModelFaceCulling.Stats(), opaque))
    }
}
