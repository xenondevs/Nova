package xyz.xenondevs.nova.world.item.logic

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.Tag
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.world.item.ItemStack
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.network.event.PacketHandler
import xyz.xenondevs.nova.network.event.PacketListener
import xyz.xenondevs.nova.network.event.clientbound.ClientboundBlockEntityDataPacketEvent
import xyz.xenondevs.nova.network.event.clientbound.ClientboundLevelChunkWithLightPacketEvent
import xyz.xenondevs.nova.network.event.registerPacketListener

/**
 * Makes custom items visible in the **vanilla** block entities that draw what they hold: shelves, lecterns,
 * chiseled bookshelves, decorated pots, jukeboxes, campfires, brushable blocks.
 *
 * ## Why it is needed
 *
 * A Nova item is a real registered `Item` (`NovaItem`) that no client knows. Nova rewrites it into a vanilla stack
 * in every packet that carries item stacks (`PacketItems`), but its block entity handler
 * (`PacketItems.handleBlockEntityData`) only *cancels* the packets of block entities of other namespaces and never
 * looks inside a vanilla one, and the chunk packet carries the same update tags untouched. A shelf with a custom
 * item in it therefore reached the client as `{id: "addon:item"}`, which the client cannot decode: the slot came out
 * empty and nothing was drawn, although the server held the item (a click on it still took it out).
 *
 * ## What it does
 *
 * Every update tag that leaves for a client, the single `ClientboundBlockEntityDataPacket` of a live change and the
 * block entity list of a `ClientboundLevelChunkWithLightPacket`, is searched for item compounds (`id` + `count`)
 * of a non-vanilla item; each is decoded, turned into the client-side stack by [PacketItems.getClientSideStack] (the
 * same function Nova uses for inventories: a base item carrying the item's model) and written back. A tag without
 * such an item is not touched. The rewrite is idempotent, so a chunk packet that is sent to several players may be
 * edited in place.
 *
 * Runs on the network threads; it keeps no state.
 */
internal object BlockEntityItems : PacketListener {

    @InternalInit(stage = InternalInitStage.PRE_WORLD)
    private fun init() {
        registerPacketListener()
    }

    @PacketHandler
    private fun blockEntity(event: ClientboundBlockEntityDataPacketEvent) {
        if (BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(event.type)?.namespace != "minecraft") return
        val tag = event.tag
        if (rewrite(event.player, tag)) event.tag = tag
    }

    @PacketHandler
    private fun chunk(event: ClientboundLevelChunkWithLightPacketEvent) {
        val infos = BLOCK_ENTITIES.get(event.chunkData) as? List<*> ?: return
        var changed = false
        for (info in infos) {
            val tag = (INFO_TAG.invoke(info) as java.util.Optional<*>).orElse(null) as? CompoundTag ?: continue
            if (rewrite(event.player, tag)) changed = true
        }
        // edited in place: the packet needs no replacement, but Nova's event wants to know it may have changed
        if (changed) event.chunkData = event.chunkData
    }

    /** Rewrites every custom item inside [tag] in place; true when there was one. */
    private fun rewrite(player: org.bukkit.entity.Player, tag: CompoundTag): Boolean = walk(tag) { item -> fix(player, item) }

    private fun walk(tag: Tag, onItem: (CompoundTag) -> Unit): Boolean = when (tag) {
        is CompoundTag -> {
            if (isCustomItem(tag)) {
                onItem(tag)
                true
            } else {
                var any = false
                for (key in tag.keySet().toList()) if (walk(tag.get(key) ?: continue, onItem)) any = true
                any
            }
        }
        is ListTag -> {
            var any = false
            for (element in tag) if (walk(element, onItem)) any = true
            any
        }
        else -> false
    }

    /** `{id: "<namespace>:<item>", count: n}` of an item that is not vanilla's. */
    private fun isCustomItem(tag: CompoundTag): Boolean {
        val id = tag.getStringOr("id", "")
        if (!id.contains(':') || id.startsWith("minecraft:")) return false
        if (!tag.contains("count") && !tag.contains("Slot") && !tag.contains("components")) return false
        val identifier = Identifier.tryParse(id) ?: return false
        return BuiltInRegistries.ITEM.containsKey(identifier)
    }

    private fun fix(player: org.bukkit.entity.Player, item: CompoundTag) {
        val ops = MinecraftServer.getServer().registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val stack = ItemStack.CODEC.parse(ops, item).result().orElse(null) ?: return
        val client = PacketItems.getClientSideStack(player, stack, false)
        val encoded = ItemStack.CODEC.encodeStart(ops, client).result().orElse(null) as? CompoundTag ?: return
        sanitize(encoded)
        val slot = item.get("Slot")
        for (key in item.keySet().toList()) item.remove(key)
        item.merge(encoded)
        if (slot != null) item.put("Slot", slot)
    }

    /** Components whose values name registry entries (or arbitrary data) the client takes as they are. */
    private val KEEP = setOf(
        "minecraft:item_model", "minecraft:equippable", "minecraft:custom_data", "minecraft:custom_name",
        "minecraft:item_name", "minecraft:lore", "minecraft:attribute_modifiers", "minecraft:custom_model_data", "minecraft:tooltip_style"
    )

    /**
     * Drops what the client cannot decode from a client-side stack's components: an item that names a custom item in a
     * component the client resolves against its registries (`repairable`, `use_remainder`, `tool` of custom tags ...)
     * fails to decode as a whole, and the slot is drawn empty. A custom item's own server behaviour does not need
     * them on the client.
     */
    private fun sanitize(stack: CompoundTag) {
        val components = stack.getCompound("components").orElse(null) ?: return
        for (key in components.keySet().toList()) {
            if (key.startsWith("!") || key in KEEP) continue
            val value = components.get(key) ?: continue
            if (namesCustomId(value)) components.remove(key)
        }
    }

    private fun namesCustomId(tag: Tag): Boolean = when (tag) {
        is net.minecraft.nbt.StringTag -> {
            val text = tag.value()
            text.contains(':') && !text.startsWith("minecraft:") && !text.startsWith("#minecraft:") &&
                Identifier.tryParse(text.removePrefix("#")) != null
        }
        is CompoundTag -> tag.keySet().any { namesCustomId(tag.get(it) ?: return@any false) }
        is ListTag -> tag.any(::namesCustomId)
        else -> false
    }

private val BLOCK_ENTITIES: java.lang.reflect.Field =
        net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData::class.java
            .getDeclaredField("blockEntitiesData").apply { isAccessible = true }

    private val INFO_TAG: java.lang.reflect.Method =
        Class.forName("net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData\$BlockEntityInfo")
            .getDeclaredMethod("tag").apply { isAccessible = true }
}
