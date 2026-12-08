package xyz.xenondevs.nova.world.vehicle.cart

import xyz.xenondevs.nova.world.vehicle.vessel.VesselGeometry
import xyz.xenondevs.nova.world.vehicle.vessel.VesselGeometry.Box
import xyz.xenondevs.nova.world.vehicle.vessel.VesselGeometry.Element
import xyz.xenondevs.nova.world.vehicle.vessel.VesselGeometry.Part
import org.joml.Matrix4d
import org.joml.Matrix4f

/**
 * The vanilla minecart body (`MinecartModel.createBodyLayer`) as one item model a display can draw.
 *
 * The five parts never move relative to the cart, so `S(-1, -1, 1) · pose` (the renderer's flip and each part's
 * `PartPose`, whose rotations are all multiples of 90°) is baked into the elements, exactly as
 * [VesselGeometry.body] does for a boat hull; the model's own face mapping is taken from the same polygons
 * the game builds, so every texel lands where vanilla puts it.
 */
internal object CartGeometry {

    /** `entity/minecart/minecart.png` is 64x32; any multiple of it works. */
    const val TEX_WIDTH = 64
    const val TEX_HEIGHT = 32

    private const val PI = Math.PI.toFloat()

    /** `MinecartModel`: bottom, front, back, left, right. */
    private val PARTS = listOf(
        Part("bottom", listOf(Box(0, 10, -10f, -8f, -1f, 20f, 16f, 2f)), 0f, 4f, 0f, xRot = PI / 2),
        Part("front", listOf(Box(0, 0, -8f, -9f, -1f, 16f, 8f, 2f)), -9f, 4f, 0f, yRot = PI * 3 / 2),
        Part("back", listOf(Box(0, 0, -8f, -9f, -1f, 16f, 8f, 2f)), 9f, 4f, 0f, yRot = PI / 2),
        Part("left", listOf(Box(0, 0, -8f, -9f, -1f, 16f, 8f, 2f)), 0f, 4f, -7f, yRot = PI),
        Part("right", listOf(Box(0, 0, -8f, -9f, -1f, 16f, 8f, 2f)), 0f, 4f, 7f)
    )

    /** The elements of the body model: every part, posed. */
    fun body(): List<Element> = PARTS.flatMap { part ->
        val pose = Matrix4d().scale(-1.0, -1.0, 1.0).mul(VesselGeometry.partPose(part, exactQuarterTurns = true))
        part.boxes.map { VesselGeometry.element(it, pose, TEX_WIDTH, TEX_HEIGHT, "minecart") }
    }

    /** The parts of the model, as `MinecartModel.createBodyLayer` defines them. */
    internal fun parts(): List<Part> = PARTS

    /**
     * What the renderer reads of a minecart: its rotation, the correction that puts it on the rail (old behaviour
     * only), the hurt wobble, and which of the two render paths it takes.
     */
    class Pose(
        val yaw: Float,
        val pitch: Float,
        val dx: Double = 0.0,
        val dy: Double = 0.0,
        val dz: Double = 0.0,
        val hurtTime: Float = 0f,
        val damageTime: Float = 0f,
        val hurtDir: Int = 1,
        val newRender: Boolean = false
    )

    private const val DEG = (Math.PI / 180.0).toFloat()

    /**
     * The display's transformation of a body posed by [pose] (see [xyz.xenondevs.nova.world.vehicle.cart.Carts]): the
     * renderer's pose `P`, the hurt wobble, and the half turn that undoes the one every item display adds.
     *
     *  - old (`oldRender`): `T(d) · T(0, 0.375, 0) · rotY(180° - yaw) · rotZ(-pitch)`
     *  - new (`newRender`): `rotY(yaw) · rotZ(-pitch) · T(0, 0.375, 0)`
     */
    fun transform(pose: Pose): Matrix4f {
        val m = Matrix4f()
        if (pose.newRender) {
            m.rotateY(pose.yaw * DEG).rotateZ(-pose.pitch * DEG).translate(0f, 0.375f, 0f)
        } else {
            m.translate(pose.dx.toFloat(), pose.dy.toFloat(), pose.dz.toFloat()).translate(0f, 0.375f, 0f)
                .rotateY((180f - pose.yaw) * DEG).rotateZ(-pose.pitch * DEG)
        }
        if (pose.hurtTime > 0f) {
            m.rotateX(VesselGeometry.sinMth(pose.hurtTime) * pose.hurtTime * pose.damageTime / 10.0f * pose.hurtDir * DEG)
        }
        return m.rotateY(-Math.PI.toFloat())
    }
}
