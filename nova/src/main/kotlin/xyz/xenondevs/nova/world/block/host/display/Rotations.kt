package xyz.xenondevs.nova.world.block.host.display

import org.joml.Matrix4f
import org.joml.Quaternionf

/**
 * The one place that turns a blockstate rotation (`"x": 90, "y": 270`) into a transform.
 *
 * Vanilla builds it in `BlockModelRotation` as `rotateYXZ(-y, -x, 0)`: the model is turned about X
 * first, then about Y, **both negated** because blockstate angles are clockwise while JOML (and
 * Nova's `ModelBuilder`) turn counter-clockwise. Two consequences worth remembering:
 *
 *  - `x = 90` takes the model's top (+Y) to the north side (-Z) and its north face down, which is
 *    what a wall button (`face=wall`) or a dispenser facing down needs.
 *  - `y = 90` takes east (+X) to south (+Z) (clockwise seen from above).
 *
 * An earlier version negated only Y, which put every X-rotated part (wall buttons, levers,
 * ceiling-hung blocks) on the opposite side.
 */
object Rotations {

    fun quaternion(xRot: Int, yRot: Int): Quaternionf =
        Quaternionf()
            .rotateY(Math.toRadians(-yRot.toDouble()).toFloat())
            .rotateX(Math.toRadians(-xRot.toDouble()).toFloat())

    /**
     * The `leftRotation` a display needs so that its model ends up turned exactly like the blockstate asks.
     *
     * **An `ItemDisplay` draws its model turned 180 degrees about Y** (`ItemDisplayRenderer` applies
     * `Axis.YP.rotation(PI)` before the entity's own transformation; Nova's `ModelBuilder.buildDisplayEntity`
     * starts every display matrix with `rotateY(PI)` for the same reason). The renderer's turn comes first,
     * so the transformation has to carry its inverse: `L = Ry(-y) * Rx(-x) * Ry(-180)`.
     *
     * Leaving it out turns every direction-bearing model around: stairs, doors, trapdoors, signs, shelves
     * and buttons all face the opposite way, while symmetric blocks (cubes, a fence post) look right and
     * hide the mistake. The 0.5.0 engine had this term; the 0.7.0 rewrite lost it.
     *
     * Models baked for `uvlock` already carry the blockstate rotation, so they are drawn with `x = y = 0`
     * and only this constant offset is left.
     */
    fun displayQuaternion(xRot: Int, yRot: Int): Quaternionf =
        quaternion(xRot, yRot).rotateY(-Math.PI.toFloat())

    /** The renderer's own turn about Y that [displayQuaternion] cancels. */
    val RENDERER_YAW: Quaternionf get() = Quaternionf().rotateY(Math.PI.toFloat())

    fun matrix(xRot: Int, yRot: Int, scale: Float): Matrix4f =
        Matrix4f()
            .rotateY(Math.toRadians(-yRot.toDouble()).toFloat())
            .rotateX(Math.toRadians(-xRot.toDouble()).toFloat())
            .scale(scale)

    /** The angle to hand to Nova's `ModelBuilder.rotateX` for a blockstate `x`. */
    fun novaX(xRot: Int): Double = -xRot.toDouble()

    /** The angle to hand to Nova's `ModelBuilder.rotateY` for a blockstate `y`. */
    fun novaY(yRot: Int): Double = -yRot.toDouble()
}
