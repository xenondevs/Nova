package xyz.xenondevs.nova.world.vehicle.vessel

import org.joml.Matrix4d
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sin

/**
 * The vanilla boat and raft models (`BoatModel`, `RaftModel`, `AbstractBoatModel`, `AbstractBoatRenderer` of 26.3),
 * turned into item models a display can draw, and the per-tick transforms that pose them as the renderer does.
 *
 * ## The models
 *
 * The renderer draws every vertex `v` (model pixels) of a part at
 *
 * ```
 * T(pos) · T(0, 0.375, 0) · rotY(180° - yaw) · wobble · bubble · S(-1, -1, 1) · rotY(90°) · pose · v / 16
 * ```
 *
 * where `pose` is the part's `translate(pivot / 16) · rotationZYX(z, y, x)`. For the parts that never move (hull,
 * chest) `S(-1,-1,1) · rotY(90°) · pose` is a rotation by multiples of 90° plus a translation, so it is baked into
 * the elements of one item model ([body]): every cube stays an axis-aligned cube, and every one of its six faces
 * is matched, vertex by vertex, to the face `FaceBakery` builds from the element: same corners, same texture
 * coordinates ([element] solves the `uv` rectangle and `rotation` that give them). The paddles turn every tick, so
 * their cubes are written as they are ([paddle]) and the pose goes into the display's transformation.
 *
 * The raft's hull is turned by `1.5708` (not exactly π/2) in `RaftModel`; it is baked as 90°, a difference of
 * 0.0002° that no pixel shows.
 *
 * ## The transforms
 *
 * An item display draws its model at `T(pos) · rotY(-yaw) · M · rotY(180°) · (e / 16 - 0.5)` (the display's
 * orientation, its transformation `M`, the half turn every `ItemDisplay` adds and the item model's own centring).
 * The body's elements are `e = 16 · B(v / 16) + 8` with `B = S(-1,-1,1) · rotY(90°) · pose`, so
 *
 * ```
 * M_body   = T(0, 0.375, 0) · rotY(180°) · wobble · bubble · rotY(-180°)
 * M_paddle = T(0, 0.375, 0) · rotY(180°) · wobble · bubble · S(-1,-1,1) · rotY(90°) · pose(t) · rotY(-180°)
 * ```
 *
 * ([bodyTransform], [paddleTransform]). `S(-1,-1,1)` is a half turn about Z, so both are rotations and
 * translations, except for the bubble-column tilt, which vanilla builds from an axis it does not normalise
 * (`setAngleAxis(a, 1, 0, 1)`) and which therefore also stretches the model a little; it is reproduced as it is.
 */
object VesselGeometry {

    /** One `addBox` of a `CubeListBuilder`, in model pixels. */
    class Box(val u: Int, val v: Int, val x: Float, val y: Float, val z: Float, val w: Float, val h: Float, val d: Float)

    /** One `addOrReplaceChild`: its boxes and `PartPose`. */
    class Part(
        val name: String,
        val boxes: List<Box>,
        val px: Float, val py: Float, val pz: Float,
        val xRot: Float = 0f, val yRot: Float = 0f, val zRot: Float = 0f
    )

    private const val PI = Math.PI.toFloat()

    // -- BoatModel -----------------------------------------------------------------------------------------

    private val BOAT_HULL = listOf(
        Part("bottom", listOf(Box(0, 0, -14f, -9f, -3f, 28f, 16f, 3f)), 0f, 3f, 1f, xRot = PI / 2),
        Part("back", listOf(Box(0, 19, -13f, -7f, -1f, 18f, 6f, 2f)), -15f, 4f, 4f, yRot = PI * 3 / 2),
        Part("front", listOf(Box(0, 27, -8f, -7f, -1f, 16f, 6f, 2f)), 15f, 4f, 0f, yRot = PI / 2),
        Part("right", listOf(Box(0, 35, -14f, -7f, -1f, 28f, 6f, 2f)), 0f, 4f, -9f, yRot = PI),
        Part("left", listOf(Box(0, 43, -14f, -7f, -1f, 28f, 6f, 2f)), 0f, 4f, 9f)
    )

    private fun paddles(leftU: Int, leftV: Int, rightU: Int, rightV: Int, py: Float) = listOf(
        Part(
            "left_paddle",
            listOf(Box(leftU, leftV, -1f, 0f, -5f, 2f, 2f, 18f), Box(leftU, leftV, -1.001f, -3f, 8f, 1f, 6f, 7f)),
            3f, py, 9f, zRot = PI / 16
        ),
        Part(
            "right_paddle",
            listOf(Box(rightU, rightV, -1f, 0f, -5f, 2f, 2f, 18f), Box(rightU, rightV, 0.001f, -3f, 8f, 1f, 6f, 7f)),
            3f, py, -9f, yRot = PI, zRot = PI / 16
        )
    )

    private val BOAT_PADDLES = paddles(62, 0, 62, 20, -5f)

    private fun chest(y: Float) = listOf(
        Part("chest_bottom", listOf(Box(0, 76, 0f, 0f, 0f, 12f, 8f, 12f)), -2f, y, -6f, yRot = -PI / 2),
        Part("chest_lid", listOf(Box(0, 59, 0f, 0f, 0f, 12f, 4f, 12f)), -2f, y - 4f, -6f, yRot = -PI / 2),
        Part("chest_lock", listOf(Box(0, 59, 0f, 0f, 0f, 2f, 4f, 1f)), -1f, y - 1f, -1f, yRot = -PI / 2)
    )

    // -- RaftModel -----------------------------------------------------------------------------------------

    /** `RaftModel` turns its hull by `1.5708f`; baked as the quarter turn it stands for. */
    private val RAFT_HULL = listOf(
        Part(
            "bottom",
            listOf(Box(0, 0, -14f, -11f, -4f, 28f, 20f, 4f), Box(0, 0, -14f, -9f, -8f, 28f, 16f, 4f)),
            0f, -2.1f, 1f, xRot = PI / 2
        )
    )

    private val RAFT_PADDLES = paddles(0, 24, 40, 24, -4f)

    /** The parts of [kind] that never move, as `BoatModel`/`RaftModel` define them. */
    fun hull(kind: VesselKind): List<Part> = when (kind) {
        VesselKind.BOAT -> BOAT_HULL
        VesselKind.CHEST_BOAT -> BOAT_HULL + chest(-5f)
        VesselKind.RAFT -> RAFT_HULL
        VesselKind.CHEST_RAFT -> RAFT_HULL + chest(-10.1f)
    }

    /** The left (`0`) or right (`1`) paddle of [kind]. */
    fun paddlePart(kind: VesselKind, side: Int): Part = (if (kind.raft) RAFT_PADDLES else BOAT_PADDLES)[side]

    // -- item model elements ---------------------------------------------------------------------------------

    /** A model direction; the names are those of the model format. */
    enum class Face(val axis: Int, val positive: Boolean) {
        DOWN(1, false), UP(1, true), NORTH(2, false), SOUTH(2, true), WEST(0, false), EAST(0, true)
    }

    /** One face of an element: `uv` in the model format's 0..16 units of the texture, and its `rotation`. */
    class FaceUv(val uv: DoubleArray, val rotation: Int)

    /** One element of a generated model, in model units (16 per block). */
    class Element(val from: DoubleArray, val to: DoubleArray, val faces: Map<Face, FaceUv>)

    /** The elements of the body model of [kind]: every hull part, posed. */
    fun body(kind: VesselKind): List<Element> = hull(kind).flatMap { part ->
        val pose = bodyPose(part)
        part.boxes.map { element(it, pose, kind) }
    }

    /** The elements of a paddle model of [kind]: the paddle's cubes as `PaddleModel` defines them. */
    fun paddle(kind: VesselKind, side: Int): List<Element> =
        paddlePart(kind, side).boxes.map { element(it, Matrix4d(), kind) }

    /** `S(-1,-1,1) · rotY(90°) · pose`, in model pixels. */
    internal fun bodyPose(part: Part): Matrix4d =
        Matrix4d().scale(-1.0, -1.0, 1.0).rotateY(Math.PI / 2).mul(partPose(part, exactQuarterTurns = true))

    /** `translate(pivot) · rotationZYX(z, y, x)`, in model pixels. */
    internal fun partPose(part: Part, exactQuarterTurns: Boolean = false): Matrix4d {
        fun angle(a: Float): Double = if (exactQuarterTurns) Math.round(a / (Math.PI / 2)) * (Math.PI / 2) else a.toDouble()
        val m = Matrix4d().translate(part.px.toDouble(), part.py.toDouble(), part.pz.toDouble())
        if (part.xRot != 0f || part.yRot != 0f || part.zRot != 0f) m.rotateZYX(angle(part.zRot), angle(part.yRot), angle(part.xRot))
        return m
    }

    /** A textured vertex of `ModelPart.Polygon`: position (model pixels) and texture coordinate (texture pixels). */
    class Vertex(val pos: Vector3d, val u: Double, val v: Double)

    /** The six polygons `ModelPart.Cube` builds for [box] (no growth, not mirrored), with texture-pixel UVs. */
    fun polygons(box: Box): List<List<Vertex>> {
        val x0 = box.x.toDouble(); val y0 = box.y.toDouble(); val z0 = box.z.toDouble()
        val x1 = x0 + box.w; val y1 = y0 + box.h; val z1 = z0 + box.d
        fun p(x: Double, y: Double, z: Double) = Vector3d(x, y, z)
        val t0 = p(x0, y0, z0); val t1 = p(x1, y0, z0); val t2 = p(x1, y1, z0); val t3 = p(x0, y1, z0)
        val l0 = p(x0, y0, z1); val l1 = p(x1, y0, z1); val l2 = p(x1, y1, z1); val l3 = p(x0, y1, z1)
        val w = box.w.toDouble(); val h = box.h.toDouble(); val d = box.d.toDouble()
        val u0 = box.u.toDouble(); val u1 = u0 + d; val u2 = u0 + d + w; val u22 = u0 + d + w + w
        val u3 = u0 + d + w + d; val u4 = u0 + d + w + d + w
        val v0 = box.v.toDouble(); val v1 = v0 + d; val v2 = v0 + d + h
        // ModelPart.Polygon: vertex 0 gets (u1, v0), 1 (u0, v0), 2 (u0, v1), 3 (u1, v1) of its own rectangle
        fun poly(a: Vector3d, b: Vector3d, c: Vector3d, e: Vector3d, pu0: Double, pv0: Double, pu1: Double, pv1: Double) =
            listOf(Vertex(a, pu1, pv0), Vertex(b, pu0, pv0), Vertex(c, pu0, pv1), Vertex(e, pu1, pv1))
        return listOf(
            poly(l1, l0, t0, t1, u1, v0, u2, v1),   // DOWN
            poly(t2, t3, l3, l2, u2, v1, u22, v0),  // UP
            poly(t0, l0, l3, t3, u0, v1, u1, v2),   // WEST
            poly(t1, t0, t3, t2, u1, v1, u2, v2),   // NORTH
            poly(l1, t1, t2, l2, u2, v1, u3, v2),   // EAST
            poly(l0, l1, l2, l3, u3, v1, u4, v2)    // SOUTH
        )
    }

    /**
     * `FaceInfo`: the corners `FaceBakery` gives vertex 0..3 of a face, as (x, y, z) picks of min (false) or
     * max (true).
     */
    internal val FACE_INFO: Map<Face, List<BooleanArray>> = mapOf(
        Face.DOWN to listOf(b(false, false, true), b(false, false, false), b(true, false, false), b(true, false, true)),
        Face.UP to listOf(b(false, true, false), b(false, true, true), b(true, true, true), b(true, true, false)),
        Face.NORTH to listOf(b(true, true, false), b(true, false, false), b(false, false, false), b(false, true, false)),
        Face.SOUTH to listOf(b(false, true, true), b(false, false, true), b(true, false, true), b(true, true, true)),
        Face.WEST to listOf(b(false, true, false), b(false, false, false), b(false, false, true), b(false, true, true)),
        Face.EAST to listOf(b(true, true, true), b(true, false, true), b(true, false, false), b(true, true, false))
    )

    private fun b(x: Boolean, y: Boolean, z: Boolean) = booleanArrayOf(x, y, z)

    /** `CuboidFace.UVs.getVertexU/V`: which of (min, max) vertex `k` of the uv rectangle takes. */
    internal fun uvCorner(uvs: DoubleArray, k: Int): Pair<Double, Double> = Pair(
        if (k == 0 || k == 1) uvs[0] else uvs[2],
        if (k == 0 || k == 3) uvs[1] else uvs[3]
    )

    private fun snap(value: Double): Double {
        val r = round(value * 10_000.0) / 10_000.0
        return if (r == 0.0) 0.0 else r // no -0.0 in the output
    }

    /**
     * The element for [box] posed by [pose] (model pixels; the element is `pose(v) + 8`), with every face solved
     * so that `FaceBakery` produces exactly the vertices and texture coordinates of the vanilla polygon.
     */
    internal fun element(box: Box, pose: Matrix4d, kind: VesselKind): Element =
        element(box, pose, kind.texWidth, kind.texHeight, kind.name)

    /** [element] for any model: a texture of [texWidth] x [texHeight] pixels, [label] names it in errors. */
    internal fun element(box: Box, pose: Matrix4d, texWidth: Int, texHeight: Int, label: String): Element {
        val polygons = polygons(box).map { polygon ->
            polygon.map { vertex ->
                val p = pose.transformPosition(Vector3d(vertex.pos))
                Vertex(Vector3d(snap(p.x + 8), snap(p.y + 8), snap(p.z + 8)), vertex.u * 16.0 / texWidth, vertex.v * 16.0 / texHeight)
            }
        }
        val all = polygons.flatten().map { it.pos }
        val from = doubleArrayOf(all.minOf { it.x }, all.minOf { it.y }, all.minOf { it.z })
        val to = doubleArrayOf(all.maxOf { it.x }, all.maxOf { it.y }, all.maxOf { it.z })
        for (i in 0..2) check(from[i] >= -16.0 && to[i] <= 32.0) { "element of $label outside the model bounds" }

        val faces = LinkedHashMap<Face, FaceUv>()
        for (polygon in polygons) {
            val face = faceOf(polygon, from, to)
            check(face !in faces) { "two polygons on the ${face.name} face of one cube" }
            faces[face] = solve(face, polygon, from, to)
        }
        check(faces.size == 6) { "a cube of $label has ${faces.size} faces" }
        return Element(from, to, faces)
    }

    private fun coord(v: Vector3d, axis: Int) = when (axis) { 0 -> v.x; 1 -> v.y; else -> v.z }

    private fun faceOf(polygon: List<Vertex>, from: DoubleArray, to: DoubleArray): Face {
        for (face in Face.entries) {
            val plane = if (face.positive) to[face.axis] else from[face.axis]
            if (polygon.all { abs(coord(it.pos, face.axis) - plane) < 1e-6 }) {
                // a flat cube would have two faces on one plane; the boats have none
                check(to[face.axis] - from[face.axis] > 1e-6) { "flat cube" }
                return face
            }
        }
        error("polygon is not on a face of its cube")
    }

    /** The `uv` and `rotation` that make vertex `i` of [face] (`FACE_INFO`) carry the vanilla texture coordinate. */
    private fun solve(face: Face, polygon: List<Vertex>, from: DoubleArray, to: DoubleArray): FaceUv {
        val wanted = FACE_INFO.getValue(face).map { pick ->
            val corner = Vector3d(if (pick[0]) to[0] else from[0], if (pick[1]) to[1] else from[1], if (pick[2]) to[2] else from[2])
            polygon.single { it.pos.distance(corner) < 1e-6 }
        }
        for (shift in 0..3) {
            // vertex i shows uv corner (i + shift) % 4: 0 = (minU, minV), 1 = (minU, maxV), 2 = (maxU, maxV), 3 = (maxU, minV)
            val byCorner = arrayOfNulls<Vertex>(4)
            for (i in 0..3) byCorner[(i + shift) % 4] = wanted[i]
            val minU = byCorner[0]!!.u; val minV = byCorner[0]!!.v
            val maxU = byCorner[2]!!.u; val maxV = byCorner[2]!!.v
            if (same(byCorner[1]!!.u, minU) && same(byCorner[1]!!.v, maxV) && same(byCorner[3]!!.u, maxU) && same(byCorner[3]!!.v, minV)) {
                return FaceUv(doubleArrayOf(snap(minU), snap(minV), snap(maxU), snap(maxV)), shift * 90)
            }
        }
        error("no uv rectangle maps the ${face.name} face")
    }

    private fun same(a: Double, b: Double) = abs(a - b) < 1e-9

    // -- transforms --------------------------------------------------------------------------------------------

    /** What the renderer reads of a boat besides its yaw (`BoatRenderState`). */
    class Pose(
        val hurtTime: Float,
        val hurtDir: Int,
        val damageTime: Float,
        val bubbleAngle: Float,
        val underWater: Boolean
    ) {
        companion object {
            val REST = Pose(0f, 1, 0f, 0f, false)
        }
    }

    /** `T(0, 0.375, 0) · rotY(180°) · wobble · bubble` of `AbstractBoatRenderer.submit`. */
    private fun base(pose: Pose): Matrix4f {
        val m = Matrix4f().translate(0f, 0.375f, 0f).rotateY(PI)
        if (pose.hurtTime > 0f) {
            m.rotateX(Math.toRadians((sinMth(pose.hurtTime) * pose.hurtTime * pose.damageTime / 10.0f * pose.hurtDir).toDouble()).toFloat())
        }
        if (!pose.underWater && abs(pose.bubbleAngle) >= 1.0E-5f) {
            m.rotate(Quaternionf().setAngleAxis(pose.bubbleAngle * (PI / 180f), 1.0f, 0.0f, 1.0f))
        }
        return m
    }

    /** The body display's transformation (see the class documentation). */
    fun bodyTransform(pose: Pose): Matrix4f = base(pose).rotateY(-PI)

    /** The transformation of paddle [side] of [kind] at rowing time [time] (`BoatRenderState.rowingTime*`). */
    fun paddleTransform(kind: VesselKind, side: Int, time: Float, pose: Pose): Matrix4f {
        val part = paddlePart(kind, side)
        // AbstractBoatModel.animatePaddle
        var xRot = clampedLerp((sinMth(-time) + 1.0f) / 2.0f, -PI / 3, -PI / 12)
        var yRot = clampedLerp((sinMth(-time + 1.0f) + 1.0f) / 2.0f, -PI / 4, PI / 4)
        if (side == 1) yRot = PI - yRot
        val m = base(pose).scale(-1f, -1f, 1f).rotateY(PI / 2)
            .translate(part.px / 16f, part.py / 16f, part.pz / 16f)
            .rotate(Quaternionf().rotationZYX(part.zRot, yRot, xRot))
        return m.rotateY(-PI)
    }

    private fun clampedLerp(factor: Float, min: Float, max: Float): Float = when {
        factor < 0f -> min
        factor > 1f -> max
        else -> min + factor * (max - min)
    }

    /** `Mth.sin`: the game's table sine, which the renderer uses. */
    fun sinMth(value: Float): Float = SIN[((value.toDouble() * 10430.378350470453).toLong() and 65535L).toInt()]

    private val SIN = FloatArray(65536) { sin(it / 10430.378350470453).toFloat() }
}

/** The four vanilla vessel models, with the size of their textures. */
enum class VesselKind(val raft: Boolean, val chest: Boolean, val texWidth: Int, val texHeight: Int) {
    BOAT(false, false, 128, 64),
    CHEST_BOAT(false, true, 128, 128),
    RAFT(true, false, 128, 64),
    CHEST_RAFT(true, true, 128, 128);

    /** `boat`, `chest_boat`, `raft`, `chest_raft`. */
    val path: String = name.lowercase()

    companion object {
        fun of(raft: Boolean, chest: Boolean): VesselKind = entries.single { it.raft == raft && it.chest == chest }
    }
}
