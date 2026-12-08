package xyz.xenondevs.nova.world.vehicle.cart

import xyz.xenondevs.nova.world.vehicle.vessel.VesselGeometry
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.abs
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The display-drawn minecart against the vanilla renderer, vertex by vertex.
 *
 * Vanilla: `AbstractMinecartRenderer.submit` (`oldRender` / `newRender`, the hurt wobble, `scale(-1, -1, 1)`) +
 * `ModelPart.translateAndRotate` + `ModelPart.Cube`/`Polygon`. Ours: the item model elements baked as `FaceBakery`
 * does, drawn by an item display (`rotY(-yaw) · transformation · rotY(180°) · translate(-0.5)`).
 */
class CartGeometryTest {

    private class Quad(val pos: List<Vector3f>, val uv: List<Pair<Float, Float>>)

    private val PI = Math.PI.toFloat()
    private val DEG = PI / 180f

    /** The vanilla renderer's quads of [part] for [pose]. */
    private fun vanilla(part: VesselGeometry.Part, pose: CartGeometry.Pose): List<Quad> {
        val m = Matrix4f()
        if (pose.newRender) {
            m.rotateY(pose.yaw * DEG).rotateZ(-pose.pitch * DEG).translate(0f, 0.375f, 0f)
        } else {
            m.translate(pose.dx.toFloat(), pose.dy.toFloat(), pose.dz.toFloat()).translate(0f, 0.375f, 0f)
                .rotateY((180f - pose.yaw) * DEG).rotateZ(-pose.pitch * DEG)
        }
        if (pose.hurtTime > 0f) m.rotateX((VesselGeometry.sinMth(pose.hurtTime) * pose.hurtTime * pose.damageTime / 10f * pose.hurtDir) * DEG)
        m.scale(-1f, -1f, 1f)
        m.translate(part.px / 16f, part.py / 16f, part.pz / 16f)
        if (part.xRot != 0f || part.yRot != 0f || part.zRot != 0f) m.rotate(Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot))
        return part.boxes.flatMap { box ->
            VesselGeometry.polygons(box).map { polygon ->
                Quad(
                    polygon.map { m.transformPosition(Vector3f((it.pos.x / 16).toFloat(), (it.pos.y / 16).toFloat(), (it.pos.z / 16).toFloat())) },
                    polygon.map { Pair((it.u / CartGeometry.TEX_WIDTH).toFloat(), (it.v / CartGeometry.TEX_HEIGHT).toFloat()) }
                )
            }
        }
    }

    /** `FaceBakery.bakeQuad` for the generated elements, drawn by an item display with [transformation]. */
    private fun ours(elements: List<VesselGeometry.Element>, transformation: Matrix4f): List<Quad> {
        val m = Matrix4f().mul(transformation).rotateY(PI).translate(-0.5f, -0.5f, -0.5f)
        return elements.flatMap { element ->
            element.faces.map { [face, uv] ->
                val corners = VesselGeometry.FACE_INFO.getValue(face)
                Quad(
                    corners.map { pick ->
                        m.transformPosition(Vector3f(
                            ((if (pick[0]) element.to[0] else element.from[0]) / 16).toFloat(),
                            ((if (pick[1]) element.to[1] else element.from[1]) / 16).toFloat(),
                            ((if (pick[2]) element.to[2] else element.from[2]) / 16).toFloat()
                        ))
                    },
                    (0..3).map { i ->
                        val [u, v] = VesselGeometry.uvCorner(uv.uv, (i + uv.rotation / 90) % 4)
                        Pair((u / 16).toFloat(), (v / 16).toFloat())
                    }
                )
            }
        }
    }

    private fun matches(a: Quad, b: Quad, tolerance: Float): Boolean = (0..3).all { i ->
        (0..3).any { j ->
            a.pos[i].distance(b.pos[j]) < tolerance && abs(a.uv[i].first - b.uv[j].first) < 1e-6f && abs(a.uv[i].second - b.uv[j].second) < 1e-6f
        }
    }

    private val poses = listOf(
        CartGeometry.Pose(0f, 0f),
        CartGeometry.Pose(37.5f, 0f),
        CartGeometry.Pose(-128f, 20.4f, 0.01, -0.07, -0.02),
        CartGeometry.Pose(270f, -35f, -0.03, 0.12, 0.04, hurtTime = 7.3f, damageTime = 23.5f, hurtDir = -1),
        CartGeometry.Pose(91f, 12f, hurtTime = 3f, damageTime = 11f),
        CartGeometry.Pose(37.5f, 18f, newRender = true),
        CartGeometry.Pose(-128f, -20f, newRender = true, hurtTime = 5f, damageTime = 9f, hurtDir = -1)
    )

    @Test
    fun `the body matches the vanilla model in every pose`() {
        for ([index, pose] in poses.withIndex()) {
            val vanilla = CartGeometry.parts().flatMap { vanilla(it, pose) }
            val ours = ours(CartGeometry.body(), CartGeometry.transform(pose))
            assertEquals(vanilla.size, ours.size, "pose $index: quad count")
            val unused = ours.toMutableList()
            for (quad in vanilla) {
                val match = unused.firstOrNull { matches(quad, it, 1e-5f) } ?: fail("pose $index: no quad of ours matches ${quad.pos} ${quad.uv}")
                unused.remove(match)
            }
        }
    }

    @Test
    fun `the model is five cubes inside the model bounds`() {
        val body = CartGeometry.body()
        assertEquals(5, body.size)
        for (element in body) for (i in 0..2) {
            assertTrue(element.from[i] >= -16.0 && element.to[i] <= 32.0, "${element.from.toList()} .. ${element.to.toList()}")
            assertTrue(element.from[i] < element.to[i])
            assertEquals(6, element.faces.size)
        }
    }

    @Test
    fun `the transformation decomposes into what a display carries`() {
        for (pose in poses) {
            val m = CartGeometry.transform(pose)
            val decomposed = com.mojang.math.Transformation(m)
            val rebuilt = Matrix4f().translation(decomposed.translation()).rotate(decomposed.leftRotation())
                .scale(decomposed.scale()).rotate(decomposed.rightRotation())
            for (c in 0..3) for (r in 0..3) assertTrue(abs(rebuilt.get(c, r) - m.get(c, r)) < 1e-5f, "($c, $r): ${rebuilt.get(c, r)} != ${m.get(c, r)}")
        }
    }
}
