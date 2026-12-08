package xyz.xenondevs.nova.resources.builder.task

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import kotlin.math.abs

/**
 * Reads a PNG's alpha channel without `ImageIO` and answers one question: is
 * **every** pixel fully opaque?
 *
 * The answer is deliberately one-sided: anything that cannot be read with
 * certainty (corrupt file, interlaced, `tRNS`, odd bit depth, > 4096²) returns
 * [Verdict.UNKNOWN] so the caller keeps whatever depends on the texture.
 */
object PngAlpha {

    enum class Verdict { OPAQUE, TRANSLUCENT, UNKNOWN }

    private const val MAX_PIXELS = 4096L * 4096L

    fun verdict(png: ByteArray?): Verdict {
        if (png == null || png.size < 33) return Verdict.UNKNOWN
        if (png[0] != 137.toByte() || png[1] != 80.toByte() || png[2] != 78.toByte() || png[3] != 71.toByte())
            return Verdict.UNKNOWN

        var width = 0
        var height = 0
        var depth = 0
        var colorType = -1
        var hasTransparency = false
        val idat = ByteArrayOutputStream()
        var offset = 8
        try {
            while (offset + 8 <= png.size) {
                val length = readInt(png, offset)
                val type = String(png, offset + 4, 4, StandardCharsets.US_ASCII)
                val dataStart = offset + 8
                if (length < 0 || dataStart.toLong() + length + 4 > png.size) return Verdict.UNKNOWN
                when (type) {
                    "IHDR" -> {
                        width = readInt(png, dataStart)
                        height = readInt(png, dataStart + 4)
                        depth = png[dataStart + 8].toInt() and 0xFF
                        colorType = png[dataStart + 9].toInt() and 0xFF
                        if ((png[dataStart + 12].toInt() and 0xFF) != 0) return Verdict.UNKNOWN // interlaced
                    }
                    "tRNS" -> hasTransparency = true
                    "IDAT" -> idat.write(png, dataStart, length)
                    "IEND" -> offset = png.size
                }
                if (type == "IEND") continue
                offset = dataStart + length + 4
            }
        } catch (malformed: RuntimeException) {
            return Verdict.UNKNOWN
        }

        if (colorType == -1 || width <= 0 || height <= 0) return Verdict.UNKNOWN
        if (width.toLong() * height > MAX_PIXELS) return Verdict.UNKNOWN
        if (depth != 8 && depth != 16) return Verdict.UNKNOWN
        // Color types without an alpha channel: every pixel is opaque by definition.
        // (Type 0/2 with a tRNS chunk would carry a color key; treat it as unknown.)
        if (colorType == 0 || colorType == 2) return if (hasTransparency) Verdict.UNKNOWN else Verdict.OPAQUE
        if (colorType == 3) return if (hasTransparency) Verdict.UNKNOWN else Verdict.OPAQUE
        if (colorType != 4 && colorType != 6) return Verdict.UNKNOWN

        val channels = if (colorType == 4) 2 else 4
        val sampleBytes = depth / 8
        val bpp = channels * sampleBytes
        val rowBytes = width.toLong() * bpp
        val raw = try {
            inflate(idat.toByteArray(), minOf(Int.MAX_VALUE.toLong(), (rowBytes + 1) * height).toInt())
        } catch (broken: DataFormatException) {
            return Verdict.UNKNOWN
        }
        val stride = rowBytes.toInt() + 1
        if (raw.size.toLong() < stride.toLong() * height) return Verdict.UNKNOWN

        val alphaIndex = channels - 1
        var previous = IntArray(rowBytes.toInt())
        var current = IntArray(rowBytes.toInt())
        for (row in 0 until height) {
            val filter = raw[row * stride].toInt() and 0xFF
            val base = row * stride + 1
            for (i in 0 until rowBytes.toInt()) {
                val left = if (i >= bpp) current[i - bpp] else 0
                val up = previous[i]
                val upLeft = if (i >= bpp) previous[i - bpp] else 0
                val value = raw[base + i].toInt() and 0xFF
                val decoded = when (filter) {
                    0 -> value
                    1 -> value + left
                    2 -> value + up
                    3 -> value + ((left + up) shr 1)
                    4 -> value + paeth(left, up, upLeft)
                    else -> return Verdict.UNKNOWN
                }
                current[i] = decoded and 0xFF
            }
            for (pixel in 0 until width) {
                // For 16-bit samples the most significant byte comes first.
                if (current[pixel * bpp + alphaIndex * sampleBytes] != 255) return Verdict.TRANSLUCENT
                if (sampleBytes == 2 && current[pixel * bpp + alphaIndex * sampleBytes + 1] != 255) return Verdict.TRANSLUCENT
            }
            val swap = previous
            previous = current
            current = swap
        }
        return Verdict.OPAQUE
    }

    private fun paeth(left: Int, up: Int, upLeft: Int): Int {
        val estimate = left + up - upLeft
        val dLeft = abs(estimate - left)
        val dUp = abs(estimate - up)
        val dUpLeft = abs(estimate - upLeft)
        if (dLeft <= dUp && dLeft <= dUpLeft) return left
        return if (dUp <= dUpLeft) up else upLeft
    }

    private fun readInt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or (data[offset + 3].toInt() and 0xFF)

    private fun inflate(data: ByteArray, expected: Int): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data)
        val out = ByteArrayOutputStream(maxOf(64, minOf(expected, 1 shl 20)))
        val buffer = ByteArray(8192)
        try {
            while (!inflater.finished()) {
                val read = inflater.inflate(buffer)
                if (read == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buffer, 0, read)
                }
            }
        } finally {
            inflater.end()
        }
        return out.toByteArray()
    }
}
