package xyz.xenondevs.nova.world.vehicle.vessel

import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.abs
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The display-drawn boat against the vanilla renderer, vertex by vertex.
 *
 * Vanilla: `AbstractBoatRenderer.submit` + `ModelPart.translateAndRotate` + `ModelPart.Cube`/`Polygon` (with the
 * models' own angles, the raft's `1.5708f` included). Ours: the item model elements baked as `FaceBakery` does,
 * drawn by an item display (`rotY(-yaw) · transformation · rotY(180°) · translate(-0.5)`).
 */
class VesselGeometryTest {

    private class Quad(val pos: List<Vector3f>, val uv: List<Pair<Float, Float>>)

    private val PI = Math.PI.toFloat()

    /** The vanilla renderer's quads of [part] at [yaw], with the paddle angles of rowing time [time]. */
    private fun vanilla(kind: VesselKind, part: VesselGeometry.Part, paddleSide: Int?, yaw: Float, time: Float, pose: VesselGeometry.Pose): List<Quad> {
        val m = Matrix4f().translate(0f, 0.375f, 0f).rotateY((180f - yaw) * (PI / 180f))
        if (pose.hurtTime > 0f) m.rotateX((VesselGeometry.sinMth(pose.hurtTime) * pose.hurtTime * pose.damageTime / 10f * pose.hurtDir) * (PI / 180f))
        if (!pose.underWater && abs(pose.bubbleAngle) >= 1e-5f) m.rotate(Quaternionf().setAngleAxis(pose.bubbleAngle * (PI / 180f), 1f, 0f, 1f))
        m.scale(-1f, -1f, 1f).rotateY(PI / 2)
        var xRot = part.xRot
        var yRot = part.yRot
        if (paddleSide != null) {
            xRot = lerpClamped((VesselGeometry.sinMth(-time) + 1f) / 2f, -PI / 3, -PI / 12)
            yRot = lerpClamped((VesselGeometry.sinMth(-time + 1f) + 1f) / 2f, -PI / 4, PI / 4)
            if (paddleSide == 1) yRot = PI - yRot
        }
        m.translate(part.px / 16f, part.py / 16f, part.pz / 16f)
        if (xRot != 0f || yRot != 0f || part.zRot != 0f) m.rotate(Quaternionf().rotationZYX(part.zRot, yRot, xRot))
        return part.boxes.flatMap { box ->
            VesselGeometry.polygons(box).map { polygon ->
                Quad(
                    polygon.map { m.transformPosition(Vector3f((it.pos.x / 16).toFloat(), (it.pos.y / 16).toFloat(), (it.pos.z / 16).toFloat())) },
                    polygon.map { Pair((it.u / kind.texWidth).toFloat(), (it.v / kind.texHeight).toFloat()) }
                )
            }
        }
    }

    private fun lerpClamped(f: Float, a: Float, b: Float) = if (f < 0f) a else if (f > 1f) b else a + f * (b - a)

    /** `FaceBakery.bakeQuad` for the generated elements, drawn by an item display with [transformation]. */
    private fun ours(kind: VesselKind, elements: List<VesselGeometry.Element>, yaw: Float, transformation: Matrix4f): List<Quad> {
        val m = Matrix4f().rotateY(-yaw * (PI / 180f)).mul(transformation).rotateY(PI).translate(-0.5f, -0.5f, -0.5f)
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

    /** Every vanilla quad has a quad of ours with the same four (position, uv) pairs, and nothing more. */
    private fun assertSame(what: String, vanilla: List<Quad>, ours: List<Quad>, tolerance: Float) {
        assertTrue(vanilla.size == ours.size, "$what: ${vanilla.size} vanilla quads, ${ours.size} of ours")
        val unused = ours.toMutableList()
        for (quad in vanilla) {
            val match = unused.firstOrNull { candidate -> matches(quad, candidate, tolerance) }
                ?: fail("$what: no quad of ours matches ${quad.pos} ${quad.uv}")
            unused.remove(match)
        }
    }

    private fun matches(a: Quad, b: Quad, tolerance: Float): Boolean = (0..3).all { i ->
        (0..3).any { j ->
            a.pos[i].distance(b.pos[j]) < tolerance && abs(a.uv[i].first - b.uv[j].first) < 1e-6f && abs(a.uv[i].second - b.uv[j].second) < 1e-6f
        }
    }

    private val poses = listOf(
        VesselGeometry.Pose.REST,
        VesselGeometry.Pose(7.3f, -1, 23.5f, 0f, false),
        VesselGeometry.Pose(0f, 1, 0f, 8.2f, false),
        VesselGeometry.Pose(3f, 1, 11f, -6.5f, false),
        VesselGeometry.Pose(0f, 1, 0f, 8.2f, true)
    )

    @Test
    fun `bodies match the vanilla models`() {
        for (kind in VesselKind.entries) for (yaw in listOf(0f, 37.5f, -128f, 270f)) for (pose in poses) {
            val vanilla = VesselGeometry.hull(kind).flatMap { vanilla(kind, it, null, yaw, 0f, pose) }
            val ours = ours(kind, VesselGeometry.body(kind), yaw, VesselGeometry.bodyTransform(pose))
            // the raft's hull is turned by 1.5708f in vanilla, by exactly 90 degrees here
            assertSame("${kind.path} at $yaw", vanilla, ours, if (kind.raft) 2e-5f else 1e-5f)
        }
    }

    @Test
    fun `paddles match the vanilla models while rowing`() {
        for (kind in VesselKind.entries) for (side in 0..1) for (time in listOf(0f, 0.3926991f, 2.7f, 5.1f, 11.4f)) for (pose in poses) {
            val yaw = 61f
            val vanilla = vanilla(kind, VesselGeometry.paddlePart(kind, side), side, yaw, time, pose)
            val ours = ours(kind, VesselGeometry.paddle(kind, side), yaw, VesselGeometry.paddleTransform(kind, side, time, pose))
            assertSame("${kind.path} paddle $side at $time", vanilla, ours, 1e-5f)
        }
    }

    @Test
    fun `elements stay inside the model bounds`() {
        for (kind in VesselKind.entries) {
            val all = VesselGeometry.body(kind) + VesselGeometry.paddle(kind, 0) + VesselGeometry.paddle(kind, 1)
            for (element in all) for (i in 0..2) {
                assertTrue(element.from[i] >= -16.0 && element.to[i] <= 32.0, "${kind.path}: ${element.from.toList()} .. ${element.to.toList()}")
                assertTrue(element.from[i] < element.to[i])
            }
        }
    }

    @Test
    fun `the transformation decomposes into what a display carries`() {
        // translation, rotation, scale, rotation: the bubble tilt is the only part that is not a pure rotation
        val m = VesselGeometry.paddleTransform(VesselKind.BOAT, 1, 3.3f, VesselGeometry.Pose(2f, -1, 9f, 7f, false))
        val decomposed = com.mojang.math.Transformation(m)
        val rebuilt = Matrix4f().translation(decomposed.translation()).rotate(decomposed.leftRotation())
            .scale(decomposed.scale()).rotate(decomposed.rightRotation())
        for (c in 0..3) for (r in 0..3) assertTrue(abs(rebuilt.get(c, r) - m.get(c, r)) < 1e-5f, "($c, $r): ${rebuilt.get(c, r)} != ${m.get(c, r)}")
    }
}
