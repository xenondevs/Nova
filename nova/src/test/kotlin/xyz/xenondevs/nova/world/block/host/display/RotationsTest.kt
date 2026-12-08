package xyz.xenondevs.nova.world.block.host.display

import org.joml.Vector3f
import kotlin.math.abs
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/**
 * Minecraft axes: +X east, +Y up, +Z south, so north is -Z.
 * Vanilla blockstate angles are clockwise seen from the positive end of the axis.
 */
class RotationsTest {

    private val east = Vector3f(1f, 0f, 0f)
    private val south = Vector3f(0f, 0f, 1f)
    private val north = Vector3f(0f, 0f, -1f)
    private val west = Vector3f(-1f, 0f, 0f)
    private val up = Vector3f(0f, 1f, 0f)
    private val down = Vector3f(0f, -1f, 0f)

    private fun turn(v: Vector3f, x: Int, y: Int): Vector3f = Rotations.quaternion(x, y).transform(Vector3f(v))

    private fun assertDirection(expected: Vector3f, actual: Vector3f, what: String) =
        assertTrue(expected.distance(actual) < 1e-4f, "$what: expected $expected but was $actual")

    @Test fun yTurnsClockwiseSeenFromAbove() {
        assertDirection(south, turn(east, 0, 90), "east, y=90")
        assertDirection(west, turn(east, 0, 180), "east, y=180")
        assertDirection(north, turn(east, 0, 270), "east, y=270")
    }

    /** Stairs: the tall back is at +x with no rotation (facing=east) and at north for y=270. */
    @Test fun stairsFacingNorthIsY270() {
        assertDirection(north, turn(east, 0, 270), "stairs back facing north")
        assertDirection(south, turn(east, 0, 90), "stairs back facing south")
    }

    /** A wall button / lever on a wall (`face=wall, facing=north`) is `x=90`: its top goes to the north side. */
    @Test fun x90TakesTheTopToTheNorth() {
        assertDirection(north, turn(up, 90, 0), "top, x=90")
        assertDirection(up, turn(south, 90, 0), "south, x=90")
        assertDirection(down, turn(north, 90, 0), "north, x=90")
    }

    /** A dispenser facing down is `x=90`, facing up is `x=270`: its front (north) goes down / up. */
    @Test fun dispenserFrontFollowsX() {
        assertDirection(down, turn(north, 90, 0), "dispenser down")
        assertDirection(up, turn(north, 270, 0), "dispenser up")
    }

    /** `x=180` flips top and bottom; both signs agree there, so it never showed the old bug. */
    @Test fun x180IsItsOwnMirror() {
        assertDirection(down, turn(up, 180, 0), "top, x=180")
        assertDirection(up, turn(down, 180, 0), "bottom, x=180")
    }

    /** X comes first, then Y: a ceiling-hung wall block (x=90, y=90) ends up on the east. */
    @Test fun xIsAppliedBeforeY() {
        assertDirection(east, turn(up, 90, 90), "top, x=90 then y=90")
        assertDirection(west, turn(up, 90, 270), "top, x=90 then y=270")
    }

    @Test fun matrixAndQuaternionAgree() {
        for (x in listOf(0, 90, 180, 270)) for (y in listOf(0, 90, 180, 270)) {
            val viaMatrix = Rotations.matrix(x, y, 1f).transformDirection(Vector3f(0.3f, 0.5f, 0.8f))
            val viaQuat = turn(Vector3f(0.3f, 0.5f, 0.8f), x, y)
            assertTrue(abs(viaMatrix.x - viaQuat.x) < 1e-4f && abs(viaMatrix.y - viaQuat.y) < 1e-4f && abs(viaMatrix.z - viaQuat.z) < 1e-4f, "x=$x y=$y")
        }
    }

    @Test fun novaAnglesAreTheNegatedBlockstateAngles() {
        assertTrue(Rotations.novaX(90) == -90.0 && Rotations.novaY(270) == -270.0)
    }

    /**
     * What the renderer actually does: its own 180-degree turn about Y first, then the display's
     * transformation. The model must come out exactly as the blockstate rotation says.
     */
    private fun drawn(v: Vector3f, x: Int, y: Int): Vector3f =
        Rotations.displayQuaternion(x, y).transform(Rotations.RENDERER_YAW.transform(Vector3f(v)))

    @Test fun rendererOffsetIsCancelledForEveryBlockstateRotation() {
        val probes = listOf(east, south, north, west, up, down, Vector3f(0.3f, 0.5f, 0.8f))
        for (x in listOf(0, 90, 180, 270)) for (y in listOf(0, 90, 180, 270)) for (v in probes)
            assertDirection(turn(v, x, y), drawn(v, x, y), "x=$x y=$y of $v")
    }

    /** The case that went wrong: a stair facing north (y=270) must have its back on the north side on screen. */
    @Test fun stairsFacingNorthAreDrawnFacingNorth() {
        assertDirection(north, drawn(east, 0, 270), "stairs back, facing north, as drawn")
        assertDirection(east, drawn(east, 0, 0), "stairs back, facing east, as drawn")
    }

    @Test fun bakedModelsKeepOnlyTheConstantOffset() {
        assertDirection(east, drawn(east, 0, 0), "baked model, x=y=0")
    }
}
