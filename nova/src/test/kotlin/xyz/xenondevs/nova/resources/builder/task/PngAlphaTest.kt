package xyz.xenondevs.nova.resources.builder.task

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PngAlphaTest {

    private fun png(type: Int, alphaAt: Int? = null): ByteArray {
        val image = BufferedImage(4, 4, type)
        for (x in 0 until 4) for (y in 0 until 4) image.setRGB(x, y, 0xFF336699.toInt())
        if (alphaAt != null) image.setRGB(alphaAt, alphaAt, 0x80336699.toInt())
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    @Test fun rgbHasNoAlpha() = assertEquals(PngAlpha.Verdict.OPAQUE, PngAlpha.verdict(png(BufferedImage.TYPE_INT_RGB)))
    @Test fun argbAllOpaque() = assertEquals(PngAlpha.Verdict.OPAQUE, PngAlpha.verdict(png(BufferedImage.TYPE_INT_ARGB)))
    @Test fun oneTranslucentPixel() = assertEquals(PngAlpha.Verdict.TRANSLUCENT, PngAlpha.verdict(png(BufferedImage.TYPE_INT_ARGB, 2)))
    @Test fun garbageIsUnknown() {
        assertEquals(PngAlpha.Verdict.UNKNOWN, PngAlpha.verdict(null))
        assertEquals(PngAlpha.Verdict.UNKNOWN, PngAlpha.verdict(ByteArray(64)))
        assertEquals(PngAlpha.Verdict.UNKNOWN, PngAlpha.verdict(png(BufferedImage.TYPE_INT_ARGB).copyOf(40)))
    }
}
