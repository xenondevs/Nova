package xyz.xenondevs.nova.serialization.cbf

import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import org.bukkit.Sound
import org.bukkit.inventory.ItemType
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import xyz.xenondevs.cbf.io.ByteWriter
import xyz.xenondevs.cbf.serializer.read
import xyz.xenondevs.cbf.serializer.write
import xyz.xenondevs.nova.registry.InlinedRegistryElement
import xyz.xenondevs.nova.registry.entries.ItemTypeEntries
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class RegistryElementHolderBinarySerializerTest {
    
    companion object {
        
        private lateinit var itemSerializer: PaperRegistryElementHolderBinarySerializer<ItemType>
        private lateinit var soundSerializer: PaperRegistryElementHolderBinarySerializer<Sound>
        
        @JvmStatic
        @BeforeAll
        fun mockBukkitSetUp() {
            MockBukkit.mock()
            itemSerializer = PaperRegistryElementHolderBinarySerializer(RegistryKey.ITEM, RegistryAccess.registryAccess())
            soundSerializer = PaperRegistryElementHolderBinarySerializer(RegistryKey.SOUND_EVENT, RegistryAccess.registryAccess())
        }
        
        @JvmStatic
        @AfterAll
        fun mockBukkitTearDown() {
            MockBukkit.unmock()
        }
        
    }
    
    @Test
    fun `round-trip reference`() {
        val bytes = itemSerializer.write(ItemTypeEntries.DIAMOND)
        assertEquals(ItemTypeEntries.DIAMOND, itemSerializer.read(bytes))
    }
    
    @Test
    fun `read inlined sound without range`() {
        val bytes = encodeInlinedSound(null)
        val holder = soundSerializer.read(bytes)
        val inlined = assertIs<InlinedRegistryElement.Paper<*>>(holder)
        assertEquals<RegistryKey<*>>(RegistryKey.SOUND_EVENT, inlined.registry)
    }
    
    @Test
    fun `read inlined sound with range`() {
        val bytes = encodeInlinedSound(16.0f)
        val holder = soundSerializer.read(bytes)
        val inlined = assertIs<InlinedRegistryElement.Paper<*>>(holder)
        assertEquals<RegistryKey<*>>(RegistryKey.SOUND_EVENT, inlined.registry)
    }
    
    @Test
    fun `read inlined element of unsupported registry fails`() {
        val bytes = encodeInlinedSound(null)
        assertFailsWith<IllegalArgumentException> {
            itemSerializer.read(bytes)
        }
    }
    
    private fun encodeInlinedSound(range: Float?): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = ByteWriter.fromStream(out)
        writer.writeUnsignedByte(1u) // UnversionedBinarySerializer non-null
        writer.writeUnsignedByte(1u) // TYPE_INLINED
        writer.writeUnsignedByte(1u) // InlinedSoundBinarySerializer non-null
        writer.writeString("nova:test")
        writer.writeBoolean(range != null)
        if (range != null)
            writer.writeFloat(range)
        return out.toByteArray()
    }
    
}
