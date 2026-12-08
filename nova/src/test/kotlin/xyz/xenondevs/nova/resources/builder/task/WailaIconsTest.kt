package xyz.xenondevs.nova.resources.builder.task

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import net.kyori.adventure.key.Key
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class WailaIconsTest {

    @Test
    fun fontCharSerializesAndDecodesWithPublicSerializer() {
        val serializer = MapSerializer(String.serializer(), FontChar.serializer())
        val fc = Json.decodeFromString(
            FontChar.serializer(),
            """{"font":"nova:waila_textures_0","codePoint":57344}"""
        )
        assertEquals(Key.key("nova", "waila_textures_0"), fc.font)
        assertEquals(0xE000, fc.codePoint)

        val encoded = Json.encodeToString(serializer, mapOf("example:maple_stairs" to fc))
        val decoded = Json.decodeFromString(serializer, encoded)
        assertEquals(fc, decoded["example:maple_stairs"])
    }
}
