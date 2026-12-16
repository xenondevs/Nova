@file:Suppress("MemberVisibilityCanBePrivate")

package xyz.xenondevs.nova.resources.lookup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.PairSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.serializer
import net.kyori.adventure.key.Key
import net.minecraft.world.level.block.state.BlockState
import org.bukkit.block.data.BlockData
import xyz.xenondevs.commons.provider.MutableProvider
import xyz.xenondevs.commons.provider.mutableProvider
import xyz.xenondevs.nova.config.PermanentStorage
import xyz.xenondevs.nova.registry.ProtoBlockState
import xyz.xenondevs.nova.registry.RegistryEntry
import xyz.xenondevs.nova.resources.ResourceGeneration
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.layout.entity.EntityVariantLayout
import xyz.xenondevs.nova.resources.builder.task.FontChar
import xyz.xenondevs.nova.resources.builder.task.GuiTextureData
import xyz.xenondevs.nova.resources.builder.task.RuntimeEquipmentData
import xyz.xenondevs.nova.serialization.kotlinx.BlockDataSerializer
import xyz.xenondevs.nova.serialization.kotlinx.BlockStateSerializer
import xyz.xenondevs.nova.serialization.kotlinx.EquipmentEntrySerializer
import xyz.xenondevs.nova.serialization.kotlinx.GuiTextureEntrySerializer
import xyz.xenondevs.nova.serialization.kotlinx.KeySerializer
import xyz.xenondevs.nova.ui.overlay.guitexture.GuiTexture
import xyz.xenondevs.nova.world.block.state.model.BlockModelProvider
import xyz.xenondevs.nova.world.block.state.model.DisplayEntityBlockModelProvider
import xyz.xenondevs.nova.world.item.Equipment

/**
 * Resource lookups store data that is generated during resource pack build, but relevant for the game.
 */
internal object ResourceLookups {
    
    private val lookups = HashMap<String, ResourceLookup<*>>()
    
    /**
     * Lookup for getting the relevant [BlockModelProvider] for every [ProtoBlockState].
     */
    val blockModelLookup: MutableProvider<Map<ProtoBlockState, BlockModelProvider>> =
        resourceLookup("block_models", emptyMap())
    
    /**
     * Map of [ProtoBlockState] to the relevant [BlockModelProvider].
     */
    var blockModel: Map<ProtoBlockState, BlockModelProvider>
        by blockModelLookup
    
    /**
     * Display models for vanilla block states whose pack models were hidden.
     */
    val vanillaBlockModelLookup: MutableProvider<Map<ProtoBlockState, DisplayEntityBlockModelProvider>> =
        resourceLookup("vanilla_block_models", emptyMap())
    
    /**
     * Map of vanilla block states to the display models used in place of their pack models.
     */
    var vanillaBlockModel: Map<ProtoBlockState, DisplayEntityBlockModelProvider>
        by vanillaBlockModelLookup
    
    /**
     * Lookup containing texture and camera overlay locations for every [Equipment].
     */
    val equipmentLookup: MutableProvider<Map<RegistryEntry.Nova<Equipment>, RuntimeEquipmentData>> =
        resourceLookup("equipment", MapSerializer(EquipmentEntrySerializer, RuntimeEquipmentData.serializer()), emptyMap())
    
    /**
     * Map of [Equipment] to the relevant [RuntimeEquipmentData].
     */
    var equipment: Map<RegistryEntry.Nova<Equipment>, RuntimeEquipmentData>
        by equipmentLookup
    
    /**
     * Lookup for getting translations.
     *
     * Format: ``Map<Language, Map<TranslationKey, Translation>>``
     */
    val languageLookup: MutableProvider<Map<String, Map<String, String>>> =
        resourceLookup("language_lookup", emptyMap())
    
    /**
     * Map of translations.
     *
     * Format: ``Map<Language, Map<TranslationKey, Translation>>``
     */
    var language: Map<String, Map<String, String>>
        by languageLookup
    
    /**
     * Lookup of generated moved font to origin and offset.
     *
     * Format: `Map<Moved Font, Pair<Source Font, Offset>>`
     */
    val movedFontsLookup: MutableProvider<Map<ResourcePath<ResourceType.Font>, Pair<ResourcePath<ResourceType.Font>, Int>>> =
        resourceLookup("moved_font_lookup", emptyMap())
    
    /**
     * Map of generated moved font to origin and offset.
     *
     * Format: `Map<Moved Font, Pair<Source Font, Offset>>`
     */
    var movedFonts: Map<ResourcePath<ResourceType.Font>, Pair<ResourcePath<ResourceType.Font>, Int>>
        by movedFontsLookup
    
    /**
     * Lookup for getting the [FontChar] for every [GuiTexture].
     */
    val guiTextureLookup: MutableProvider<Map<RegistryEntry.Nova<GuiTexture>, GuiTextureData>> =
        resourceLookup("gui_texture_lookup", MapSerializer(GuiTextureEntrySerializer, GuiTextureData.serializer()), emptyMap())
    
    /**
     * Map of [GuiTexture] to the [FontChar].
     */
    var guiTexture: Map<RegistryEntry.Nova<GuiTexture>, GuiTextureData>
        by guiTextureLookup
    
    /**
     * Lookup for getting the [GuiTexture] by its corresponding [FontChar].
     */
    val guiTextureByFontCharLookup: MutableProvider<Map<FontChar, RegistryEntry.Nova<GuiTexture>>> =
        resourceLookup("gui_texture_by_font_char_lookup", MapSerializer(FontChar.serializer(), GuiTextureEntrySerializer), emptyMap())
    
    /**
     * Map of [FontChar] to the corresponding [GuiTexture].
     */
    var guiTextureByFontChar: Map<FontChar, RegistryEntry.Nova<GuiTexture>>
        by guiTextureByFontCharLookup
    
    /**
     * The first code-point that is a move character in the minecraft:default font.
     */
    val moveCharactersOffsetLookup: MutableProvider<Int> =
        resourceLookup("move_characters_offset")
    
    /**
     * The first code-point that is a move character in the minecraft:default font.
     */
    var moveCharactersOffset: Int
        by moveCharactersOffsetLookup
    
    /**
     * Lookup for Waila icons.
     */
    val wailaIconLookup: MutableProvider<Map<BlockData, FontChar>> =
        resourceLookup("waila_lookup", MapSerializer(BlockDataSerializer, FontChar.serializer()), emptyMap())
    
    /**
     * Map of Waila icon id to [FontChar].
     */
    var wailaIcon: Map<BlockData, FontChar>
        by wailaIconLookup
    
    /**
     * Lookup for Waila icons of custom item service blocks.
     */
    val customItemServiceWailaIconLookup: MutableProvider<Map<Key, FontChar>> =
        resourceLookup("custom_item_service_waila_lookup", MapSerializer(KeySerializer, FontChar.serializer()), emptyMap())
    
    /**
     * Map of custom item service block id to [FontChar].
     */
    var customItemServiceWailaIcon: Map<Key, FontChar>
        by customItemServiceWailaIconLookup
    
    /**
     * Lookup for texture icons.
     */
    val textureIconLookup: MutableProvider<Map<Key, FontChar>> =
        resourceLookup("texture_icon_lookup", MapSerializer(KeySerializer, FontChar.serializer()), emptyMap())
    
    /**
     * Map of texture icon id to [FontChar].
     */
    var textureIcon: Map<Key, FontChar>
        by textureIconLookup
    
    /**
     * Lookup containing all block states that are in use by base packs.
     */
    val occupiedBlockStatesLookup: MutableProvider<Set<BlockState>> =
        resourceLookup("occupied_block_states", SetSerializer(BlockStateSerializer), emptySet())
    
    /**
     * Set of all block states that are in use by base packs.
     */
    var occupiedBlockStates: Set<BlockState>
        by occupiedBlockStatesLookup
    
    /**
     * Lookup for entity variant layouts.
     */
    val entityVariantAssetsLookup: MutableProvider<Map<Pair<Key, Key>, EntityVariantLayout>> =
        resourceLookup("entity_variant_lookup", MapSerializer(PairSerializer(KeySerializer, KeySerializer), EntityVariantLayout.serializer()), emptyMap())
    
    /**
     * Entity variant layouts.
     */
    val entityVariantAssets: Map<Pair<Key, Key>, EntityVariantLayout>
        by entityVariantAssetsLookup
    
    /**
     * Lookup for resolved asset keys of data-driven registry entries.
     */
    val registryAssetsLookup: MutableProvider<Map<Pair<Key, Key>, Key>> =
        resourceLookup("registry_assets_lookup", MapSerializer(PairSerializer(KeySerializer, KeySerializer), KeySerializer), emptyMap())
    
    /**
     * Resolved asset keys of data-driven registry entries.
     */
    val registryAssets: Map<Pair<Key, Key>, Key>
        by registryAssetsLookup
    
    /**
     * Lookup for sound overrides (ids of sound that were moved to the Nova namespace).
     */
    val soundOverridesLookup: MutableProvider<Set<String>> =
        resourceLookup("sound_overrides", emptySet())
    
    /**
     * Sound overrides (ids of sound that were moved to the Nova namespace).
     */
    var soundOverrides: Set<String>
        by soundOverridesLookup
    
    private fun <T : Any> resourceLookup(key: String, serializer: KSerializer<T>, default: T? = null): MutableProvider<T> {
        val provider = mutableProvider<T> { loadAll(key) }
        lookups[key] = ResourceLookup(key, serializer, provider, default)
        return provider
    }
    
    private inline fun <reified T : Any> resourceLookup(key: String, default: T? = null): MutableProvider<T> =
        resourceLookup(key, serializer<T>(), default)
    
    /**
     * Loads all resource lookups and returns the value of the lookup under [initiator].
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> loadAll(initiator: String): T {
        runBlocking { loadAll() }
        return (lookups[initiator] as ResourceLookup<T>).provider.get()
    }
    
    /**
     * Loads all resource lookups.
     */
    suspend fun loadAll(): Unit = withContext(Dispatchers.Default) {
        val results = lookups.values.map { lookup ->
            async { lookup to runCatching { lookup.load() } }
        }.awaitAll()
        for ([lookup, result] in results) {
            val error = result.exceptionOrNull() ?: continue
            // clear invalid lookups and force pack rebuild on the next startup
            lookups.values.forEach(ResourceLookup<*>::remove)
            PermanentStorage.remove(ResourceGeneration.RESOURCES_HASH)
            throw ResourceLookupException(lookup.key, error)
        }
    }
    
    /**
     * Checks whether there is serialized data for all lookups.
     */
    fun hasAll(): Boolean {
        return lookups.values.all(ResourceLookup<*>::exists)
    }
    
    /**
     * Serializes and writes all lookups to disk.
     */
    fun storeAll() {
        lookups.values.forEach(ResourceLookup<*>::store)
    }
    
}