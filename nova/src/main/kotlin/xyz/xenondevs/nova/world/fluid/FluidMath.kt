package xyz.xenondevs.nova.world.fluid

import java.awt.image.BufferedImage

/**
 * Pure bitwise/color helpers for the biome-tinted custom fluid engine.
 * Kept separate from Bukkit/NMS singletons so unit tests can exercise them directly.
 */
internal object FluidMath {

    /** Packs chunk-local `(x and 15, y, z and 15)` bijectively into a 64-bit key. */
    fun packBlock(x: Int, y: Int, z: Int): Long {
        val lx = (x and 15).toLong()
        val lz = (z and 15).toLong()
        return (y.toLong() shl 8) or (lx shl 4) or lz
    }

    fun unpackLocalX(packed: Long): Int = ((packed ushr 4) and 15L).toInt()
    fun unpackLocalZ(packed: Long): Int = (packed and 15L).toInt()
    fun unpackY(packed: Long): Int = (packed shr 8).toInt()

    /** Packs a chunk-local `4x4x4` biome quart coordinate `(qx, qy, qz)` into a 64-bit key. */
    fun packQuart(x: Int, y: Int, z: Int): Long {
        val lqx = (x and 15) shr 2
        val lqz = (z and 15) shr 2
        val qy = Math.floorDiv(y, 4)
        return (qy.toLong() shl 4) or ((lqx shl 2) or lqz).toLong()
    }

    fun quartLocalX(packedQuart: Long): Int = ((packedQuart ushr 2) and 3L).toInt()
    fun quartLocalZ(packedQuart: Long): Int = (packedQuart and 3L).toInt()
    fun quartY(packedQuart: Long): Int = (packedQuart shr 4).toInt()

    /** Multiplies each 8-bit RGB channel of [rgb] by [factor] in `0.0..1.0`. */
    fun darkenRgb(rgb: Int, factor: Double): Int {
        val f = factor.coerceIn(0.0, 1.0)
        val r = (((rgb ushr 16) and 0xFF) * f).toInt().coerceIn(0, 255)
        val g = (((rgb ushr 8) and 0xFF) * f).toInt().coerceIn(0, 255)
        val b = ((rgb and 0xFF) * f).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    /** Computes the mean 24-bit RGB of non-transparent pixels (`alpha >= 32`) in [image]. */
    fun averageOpaqueRgb(image: BufferedImage): Int? {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val argb = image.getRGB(x, y)
                val a = (argb ushr 24) and 0xFF
                if (a < 32) continue
                rSum += (argb ushr 16) and 0xFF
                gSum += (argb ushr 8) and 0xFF
                bSum += argb and 0xFF
                count++
            }
        }
        if (count == 0L) return null
        val r = (rSum / count).toInt().coerceIn(0, 255)
        val g = (gSum / count).toInt().coerceIn(0, 255)
        val b = (bSum / count).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    /** Returns fill percentage `1..100` for a `BlockType.WATER` level given horizontal [spread]. */
    fun fillPercent(waterLevel: Int, spread: Int): Int {
        if (waterLevel == 0 || waterLevel >= 8) return 100
        val total = spread + 1
        return ((total - waterLevel).coerceAtLeast(1) * 100) / total
    }

    private const val LCG_MULT = 6364136223846793005L
    private const val LCG_INC = 1442695040888963407L

    private fun lcgNext(seed: Long, salt: Long): Long =
        seed * (seed * LCG_MULT + LCG_INC) + salt

    private fun fiddle(seed: Long): Double =
        (Math.floorMod(seed shr 24, 1024).toDouble() / 1024.0 - 0.5) * 0.9

    private fun fiddledDistance(
        zoomSeed: Long,
        qx: Int, qy: Int, qz: Int,
        dx: Double, dy: Double, dz: Double
    ): Double {
        var s = zoomSeed
        s = lcgNext(s, qx.toLong())
        s = lcgNext(s, qy.toLong())
        s = lcgNext(s, qz.toLong())
        s = lcgNext(s, qx.toLong())
        s = lcgNext(s, qy.toLong())
        s = lcgNext(s, qz.toLong())
        val fx = fiddle(s)
        s = lcgNext(s, zoomSeed)
        val fy = fiddle(s)
        s = lcgNext(s, zoomSeed)
        val fz = fiddle(s)
        val ax = dx + fx
        val ay = dy + fy
        val az = dz + fz
        return az * az + ay * ay + ax * ax
    }

    /**
     * Exact Mojang `BiomeManager.getBiome(x, y, z)` Voronoi quart selection, writing `(qx, qy, qz)` into [out].
     */
    fun voronoiQuart(zoomSeed: Long, x: Int, y: Int, z: Int, out: IntArray) {
        val i = x - 2
        val j = y - 2
        val k = z - 2
        val l = i shr 2
        val m = j shr 2
        val n = k shr 2
        val d = (i and 3) / 4.0
        val e = (j and 3) / 4.0
        val f = (k and 3) / 4.0
        var bestIdx = 0
        var bestDist = Double.POSITIVE_INFINITY
        for (idx in 0 until 8) {
            val bx = (idx and 4) == 0
            val by = (idx and 2) == 0
            val bz = (idx and 1) == 0
            val qx = if (bx) l else l + 1
            val qy = if (by) m else m + 1
            val qz = if (bz) n else n + 1
            val dist = fiddledDistance(
                zoomSeed, qx, qy, qz,
                if (bx) d else d - 1.0,
                if (by) e else e - 1.0,
                if (bz) f else f - 1.0
            )
            if (bestDist > dist) {
                bestIdx = idx
                bestDist = dist
            }
        }
        out[0] = if ((bestIdx and 4) == 0) l else l + 1
        out[1] = if ((bestIdx and 2) == 0) m else m + 1
        out[2] = if ((bestIdx and 1) == 0) n else n + 1
    }
}
