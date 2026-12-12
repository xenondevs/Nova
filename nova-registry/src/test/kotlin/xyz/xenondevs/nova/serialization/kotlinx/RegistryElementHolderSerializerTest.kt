package xyz.xenondevs.nova.serialization.kotlinx

import io.papermc.paper.registry.RegistryKey
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.serializer
import org.bukkit.MusicInstrument
import org.bukkit.Sound
import org.bukkit.inventory.ItemType
import org.bukkit.inventory.meta.trim.TrimMaterial
import org.bukkit.inventory.meta.trim.TrimPattern
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import xyz.xenondevs.nova.registry.InlinedRegistryElement
import xyz.xenondevs.nova.registry.RegistryElementHolder
import xyz.xenondevs.nova.registry.entries.ItemTypeEntries
import xyz.xenondevs.nova.registry.entries.SoundEventEntries
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class RegistryElementHolderSerializerTest {
    
    companion object {
        
        private lateinit var itemSerializer: PaperRegistryElementHolderSerializer<ItemType>
        private lateinit var soundSerializer: PaperRegistryElementHolderSerializer<Sound>
        private lateinit var instrumentSerializer: PaperRegistryElementHolderSerializer<MusicInstrument>
        private lateinit var trimPatternSerializer: PaperRegistryElementHolderSerializer<TrimPattern>
        private lateinit var trimMaterialSerializer: PaperRegistryElementHolderSerializer<TrimMaterial>
        
        @JvmStatic
        @BeforeAll
        fun mockBukkitSetUp() {
            MockBukkit.mock()
            itemSerializer = PaperRegistryElementHolderSerializer(RegistryKey.ITEM)
            soundSerializer = PaperRegistryElementHolderSerializer(RegistryKey.SOUND_EVENT)
            instrumentSerializer = PaperRegistryElementHolderSerializer(RegistryKey.INSTRUMENT)
            trimPatternSerializer = PaperRegistryElementHolderSerializer(RegistryKey.TRIM_PATTERN)
            trimMaterialSerializer = PaperRegistryElementHolderSerializer(RegistryKey.TRIM_MATERIAL)
        }
        
        @JvmStatic
        @AfterAll
        fun mockBukkitTearDown() {
            MockBukkit.unmock()
        }
        
    }
    
    @Test
    fun `serialize reference`() {
        val json = Json.encodeToString(itemSerializer, ItemTypeEntries.DIAMOND)
        assertEquals(""""minecraft:diamond"""", json)
    }
    
    @Test
    fun `deserialize reference`() {
        val holder = Json.decodeFromString(itemSerializer, """"minecraft:diamond"""")
        assertEquals(ItemTypeEntries.DIAMOND, holder)
    }
    
    @Test
    fun `contextual serializer resolves reference`() {
        val json = Json {
            serializersModule = SerializersModule {
                contextualPaperRegistryElementSerializers()
                contextualRegistryElementBasedSerializers()
            }
        }
        val serializer = json.serializersModule.serializer<RegistryElementHolder.Paper<Sound>>()
        assertEquals(SoundEventEntries.ENTITY_GENERIC_EAT, json.decodeFromString(serializer, """"minecraft:entity.generic.eat""""))
    }
    
    @Test
    fun `deserialize inlined sound without range`() {
        val holder = Json.decodeFromString(soundSerializer, """{"sound_id":"nova:test"}""")
        val inlined = assertIs<InlinedRegistryElement.Paper<*>>(holder)
        assertEquals<RegistryKey<*>>(RegistryKey.SOUND_EVENT, inlined.registry)
    }
    
    @Test
    fun `deserialize inlined sound with range`() {
        val holder = Json.decodeFromString(soundSerializer, """{"sound_id":"nova:test","range":16.0}""")
        val inlined = assertIs<InlinedRegistryElement.Paper<*>>(holder)
        assertEquals<RegistryKey<*>>(RegistryKey.SOUND_EVENT, inlined.registry)
    }
    
    @Test
    fun `deserialize inlined instrument`() {
        val holder = Json.decodeFromString(
            instrumentSerializer,
            """{"sound_event":{"sound_id":"nova:horn","range":64.0},"use_duration":7.0,"range":256.0,"durability_damage":2,"description":{"translate":"instrument.nova.horn"}}"""
        )
        val inlined = assertIs<InlinedRegistryElement.Paper<*>>(holder)
        assertEquals<RegistryKey<*>>(RegistryKey.INSTRUMENT, inlined.registry)
    }
    
    @Test
    fun `deserialize inlined trim pattern`() {
        val holder = Json.decodeFromString(
            trimPatternSerializer,
            """{"asset_id":"nova:custom_pattern","description":"Custom Pattern","decal":true}"""
        )
        val inlined = assertIs<InlinedRegistryElement.Paper<*>>(holder)
        assertEquals<RegistryKey<*>>(RegistryKey.TRIM_PATTERN, inlined.registry)
    }
    
    @Test
    fun `deserialize inlined trim material`() {
        val holder = Json.decodeFromString(
            trimMaterialSerializer,
            """{"palette_id":"nova:custom_material","description":{"text":"Custom Material","color":"gold"}}"""
        )
        val inlined = assertIs<InlinedRegistryElement.Paper<*>>(holder)
        assertEquals<RegistryKey<*>>(RegistryKey.TRIM_MATERIAL, inlined.registry)
    }
    
    @Test
    fun `deserialize direct element of unsupported registry fails`() {
        assertFailsWith<SerializationException> {
            Json.decodeFromString(itemSerializer, """{"sound_id":"nova:test"}""")
        }
    }
    
    @Test
    fun `deserialize invalid json type fails`() {
        assertFailsWith<SerializationException> {
            Json.decodeFromString(soundSerializer, "123")
        }
    }
    
}
