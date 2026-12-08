package xyz.xenondevs.nova.world.block.host

import net.kyori.adventure.key.Key
import org.bukkit.block.BlockType
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.registry.RegistryEntry
import java.util.concurrent.ConcurrentHashMap

/**
 * Every [BlockSpec] registered by any addon, by block id and by item id.
 *
 * Registration happens at `PRE_PACK` on every boot (pack or no pack), so the
 * registry is always complete before the pack task and before the first chunk loads.
 */
object BlockRegistry {

    private val byId = ConcurrentHashMap<String, BlockSpec>()
    private val byItem = ConcurrentHashMap<String, BlockSpec>()
    /** The Nova-backed cubes ([BlockShape.isNovaBlock]): real Nova blocks, none of the host machinery applies. */
    private val novaById = ConcurrentHashMap<String, BlockSpec>()
    private val hostShapeKeys = ConcurrentHashMap<Key, BlockShape>()
    private val hiddenHostKeys = ConcurrentHashMap.newKeySet<Key>()

    fun register(spec: BlockSpec, item: RegistryEntry.Paper<ItemType>) {
        val placedKeys = spec.hostPlacedKeys
        require(placedKeys.isNotEmpty() && spec.hostItemKey != null) { "${spec.id.asString()}: shape ${spec.shape} / baseBlock ${spec.baseBlockKey?.asString()} has no host on this server version" }
        require(!spec.shape.isNovaBlock) { "${spec.id.asString()}: ${spec.shape} blocks are Nova blocks, see registerNova" }
        check(!novaById.containsKey(spec.id.asString()) && byId.putIfAbsent(spec.id.asString(), spec) == null) { "block ${spec.id.asString()} is already registered" }
        spec.item = item
        byItem[item.key.asString()] = spec
        for (btKey in placedKeys) {
            hostShapeKeys.putIfAbsent(btKey, spec.shape)
            if (!spec.shape.visibleHost) hiddenHostKeys += btKey
        }
    }

    /** A Nova-backed cube; its item and block are set by the caller. */
    fun registerNova(spec: BlockSpec) {
        require(spec.shape.isNovaBlock) { "${spec.id.asString()}: ${spec.shape} is not a Nova-backed shape" }
        val key = spec.id.asString()
        check(!byId.containsKey(key) && novaById.putIfAbsent(key, spec) == null) { "block ${spec.id.asString()} is already registered" }
    }

    /** A host-backed block (the ones the world records in [xyz.xenondevs.nova.world.block.host.store.BlockStore]). */
    operator fun get(id: Key): BlockSpec? = byId[id.asString()]

    /** A Nova-backed cube by id. */
    fun nova(id: Key): BlockSpec? = novaById[id.asString()]

    /** The Nova-backed cube whose Nova block is [blockKey]; the block shares the spec's id. */
    fun novaByBlock(blockKey: Key): BlockSpec? = novaById[blockKey.asString()]?.takeIf { it.block?.key == blockKey }

    /** Every Nova-backed cube. */
    fun allNova(): Collection<BlockSpec> = novaById.values

    /** The block a Nova item key places, or null if it places none. */
    fun forItem(itemKey: Key): BlockSpec? = byItem[itemKey.asString()]

    /** Every host-backed block. */
    fun all(): Collection<BlockSpec> = byId.values

    fun isEmpty(): Boolean = byId.isEmpty()

    /** Shapes with at least one registered block. */
    fun shapesInUse(): Set<BlockShape> = byId.values.mapTo(java.util.EnumSet.noneOf(BlockShape::class.java)) { it.shape }

    /** Keys of every vanilla block that is a host of a registered block (safe before registries boot). */
    internal fun hostKeys(): Set<Key> = hostShapeKeys.keys.toSet()

    /** Every vanilla block that is a host of a registered block (including custom [BlockSpec.baseBlock] hosts). */
    fun hostMaterials(): Set<BlockType> =
        hostShapeKeys.keys.mapNotNullTo(LinkedHashSet()) { org.bukkit.Registry.BLOCK.get(it) }

    /** True when [blockType] is an active vanilla host for at least one registered block. */
    fun isHost(blockType: BlockType): Boolean =
        hostShapeKeys.containsKey(blockType.key) ||
            (BlockShape.FLOWER_POT in shapesInUse() && blockType.key.value().startsWith("potted_"))

    /** True when [blockType] is a hidden vanilla host whose look is drawn by displays. */
    fun isHiddenHost(blockType: BlockType): Boolean =
        blockType.key in hiddenHostKeys ||
            (BlockShape.FLOWER_POT in shapesInUse() && !BlockShape.FLOWER_POT.visibleHost && blockType.key.value().startsWith("potted_"))

    /** Shape of an active vanilla host type, or null if no registered block uses [blockType] as host. */
    fun shapeOfHost(blockType: BlockType): BlockShape? =
        hostShapeKeys[blockType.key]
            ?: if (BlockShape.FLOWER_POT in shapesInUse() && blockType.key.value().startsWith("potted_")) BlockShape.FLOWER_POT else null

    /**
     * Keys of hidden hosts whose look the pack hides so a display can draw them instead (safe before registries boot).
     */
    internal fun hiddenHostKeys(): Set<Key> = hiddenHostKeys.toSet()

    /**
     * The hosts whose look the pack hides so a display can draw them instead
     * ([BlockShape.visibleHost] hosts — a chest — keep their own look and draw nothing).
     */
    fun hiddenHostMaterials(): Set<BlockType> {
        val reg = org.bukkit.Registry.BLOCK
        val out = hiddenHostKeys.mapNotNullTo(LinkedHashSet()) { reg.get(it) }
        if (BlockShape.FLOWER_POT in shapesInUse()) out += BlockShape.FLOWER_POT.placed
        return out
    }

    /** Every host-backed block of a shape whose host keeps its own look ([BlockShape.visibleHost]). */
    fun visibleHostSpecs(): Collection<BlockSpec> = byId.values.filter { it.shape.visibleHost }
}
