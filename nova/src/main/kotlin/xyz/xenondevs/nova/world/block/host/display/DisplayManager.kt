package xyz.xenondevs.nova.world.block.host.display

import xyz.xenondevs.nova.world.block.host.BlockShape
import xyz.xenondevs.nova.world.block.host.model.VanillaStates
import xyz.xenondevs.nova.world.block.host.store.BlockStore
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.key.Key
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.entity.Display.Brightness
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.world.block.blockType
import java.util.UUID

/**
 * Draws the host blocks.
 *
 * Every host cell in the world is drawn by exactly **one display group**: the custom
 * block that owns the cell, or, for a genuine vanilla block of a host type, a mirror of
 * itself (the pack hides every host's own look, see
 * [xyz.xenondevs.nova.resources.builder.task.EnginePackTask]). Owner and mirror are mutually
 * exclusive because a cell has one [Group] and a redraw replaces it as a whole; a cell
 * can never show two layers at once.
 *
 * A redraw is skipped when the [Group.signature] did not change, so refreshing a cell
 * is cheap and idempotent.
 *
 * Displays are client-side entities the engine sends itself, synchronously and one bundle per
 * cell change ([DisplayPackets]); who sees a group is whoever the server has sent the chunk to
 * ([ViewerListener] keeps that exact). The engine removes a chunk's groups when it unloads.
 *
 * [reconcile] compares every drawn cell with the world's blockstate once per tick, so the
 * drawing cannot stay different from the block for longer than a tick whatever changed it.
 *
 * Main thread only.
 */
object DisplayManager {

    private class Group(
        var signature: String,
        var displays: List<DisplayEntity>,
        var lit: Boolean,
        /** Bitmask of sturdy/occluding faces + occlusion flag: when any bit newly turns on, [Reveal] holds the host update. */
        var sturdyMask: Int,
        /** The vanilla blockstate the group was drawn for; a different instance means "draw again". */
        var state: Any?,
        var entry: BlockStore.Entry?,
        val viewers: HashSet<UUID>
    )

    private val groups = HashMap<UUID, HashMap<Long, HashMap<Long, Group>>>()

    /** True while a chunk is being scanned: those cells were on the client's screen before, see [xyz.xenondevs.nova.world.block.host.world.Reveal]. */
    @JvmStatic
    var scanning = false
    private val stacks = HashMap<Key, ItemStack>()

    private fun chunkKey(cx: Int, cz: Int): Long = (cx.toLong() and 0xFFFFFFFFL) or (cz.toLong() shl 32)

    private fun chunkMap(world: UUID, cx: Int, cz: Int, create: Boolean): HashMap<Long, Group>? {
        val worldMap = if (create) groups.getOrPut(world) { HashMap() } else groups[world] ?: return null
        return if (create) worldMap.getOrPut(chunkKey(cx, cz)) { HashMap() } else worldMap[chunkKey(cx, cz)]
    }

    /** Redraws [block] from its live state. Safe to call at any time, for any block. */
    fun draw(block: Block) {
        val blockType = block.blockType
        val shape = xyz.xenondevs.nova.world.block.host.BlockRegistry.shapeOfHost(blockType)
        if (shape == null || shape.visibleHost) {
            // not a hidden host (any more): a stale entry is a custom block the world replaced behind our back
            if (shape == null) BlockStore.remove(block)
            clear(block)
            return
        }

        var entry = BlockStore[block]
        if (entry != null && blockType !in entry.spec.hostPlaced) {
            BlockStore.remove(block)
            entry = null
        }

        val nmsState = (block.world as CraftWorld).handle.getBlockState(BlockPos(block.x, block.y, block.z))
        val state = VanillaStates.ofNms(nmsState)
        val pieces = if (entry != null) Pieces.custom(entry.spec, blockType, state, entry.age)
        else Pieces.mirror(blockType, state)

        val lit = nmsState.canOcclude()
        val owner = entry?.spec?.id?.asString() ?: "-"
        val scale = entry?.spec?.displayScale ?: 1f
        val brightness = if (lit) neighbourLight(block) else NO_LIGHT
        val signature = buildString {
            append(owner).append('|').append(scale).append('|').append(brightness).append('|')
            for (p in pieces) append(p.item.asString()).append(':').append(p.xRot).append(':').append(p.yRot).append(',')
        }

        val world = block.world
        val cx = block.x shr 4
        val cz = block.z shr 4
        val key = BlockStore.pack(block.x, block.y, block.z)
        val existing = chunkMap(world.uid, cx, cz, create = false)?.get(key)
        if (existing != null && existing.signature == signature) {
            // nothing to send, but remember which instance of the state this drawing answers to
            existing.state = nmsState
            existing.entry = entry
            return
        }

        if (pieces.isEmpty()) {
            if (existing != null) {
                DisplayPackets.send(existing.viewers, listOf(DisplayPackets.remove(existing.displays.map { it.id }.toIntArray())))
                chunkMap(world.uid, cx, cz, create = false)?.remove(key)
            }
            return
        }

        if (existing == null) flushLingering(world.uid, key)
        // One bundle for the whole change: displays that stay are updated in place, new ones are added,
        // surplus ones removed. The client applies it in one frame, so a cell never shows a half-drawn state.
        val packets = ArrayList<Packet<in ClientGamePacketListener>>()
        val old = existing?.displays ?: emptyList()
        val brightnessValue = if (brightness == NO_LIGHT) null else Brightness(brightness shr 4 and 15, brightness and 15)
        val shown = ArrayList<DisplayEntity>(pieces.size)
        pieces.forEachIndexed { index, piece ->
            val reused = old.getOrNull(index)
            val display = reused ?: DisplayEntity(
                DisplayPackets.nextId(world), UUID.randomUUID(), block.x + 0.5, block.y + 0.5, block.z + 0.5
            )
            val changed = reused == null || reused.item != piece.item || reused.xRot != piece.xRot ||
                reused.yRot != piece.yRot || reused.scale != scale || reused.brightness != brightness
            if (changed) {
                display.item = piece.item
                display.xRot = piece.xRot
                display.yRot = piece.yRot
                display.scale = scale
                display.brightness = brightness
                display.data = DisplayPackets.data(
                    world, stackFor(piece.item), Rotations.displayQuaternion(piece.xRot, piece.yRot), scale, brightnessValue
                )
                if (reused == null) packets += DisplayPackets.add(display) else packets += DisplayPackets.update(display)
            }
            shown += display
        }
        if (old.size > pieces.size) {
            packets += DisplayPackets.remove(old.subList(pieces.size, old.size).map { it.id }.toIntArray())
        }

        val newMask = sturdyMask(block, nmsState)
        val group = existing ?: Group(
            signature, shown, lit, newMask, nmsState, entry,
            world.getPlayersSeeingChunk(cx, cz).mapTo(HashSet()) { it.uniqueId }
        )
        val hadMask = existing?.sturdyMask ?: 0
        val hadLit = existing?.lit ?: false
        group.signature = signature
        group.lit = lit
        group.sturdyMask = newMask
        group.displays = shown
        group.state = nmsState
        group.entry = entry
        chunkMap(world.uid, cx, cz, create = true)!![key] = group
        DisplayPackets.send(group.viewers, packets)
        // A fresh cell or a cell that gained any newly occluding/sturdy face (e.g. a double slab or stair corner):
        // its displays draw nothing until the client's next tick, so the host update waits for them.
        if ((existing == null || (newMask and hadMask.inv()) != 0 || (lit && !hadLit)) && !scanning && group.viewers.isNotEmpty())
            xyz.xenondevs.nova.world.block.host.world.Reveal.hold(block)
    }

    private fun sturdyMask(block: Block, nmsState: net.minecraft.world.level.block.state.BlockState? = null): Int {
        var mask = 0
        val data = block.blockData
        for (i in FACES.indices) {
            if (data.isFaceSturdy(FACES[i], org.bukkit.block.BlockSupport.FULL)) mask = mask or (1 shl i)
        }
        val state = nmsState ?: (block.world as CraftWorld).handle.getBlockState(BlockPos(block.x, block.y, block.z))
        if (state.canOcclude()) mask = mask or (1 shl 6)
        // Half-face / partial-shape hosts (slabs, stairs) also cull touching neighbor faces of the same kind.
        if (data is org.bukkit.block.data.type.Slab || data is org.bukkit.block.data.type.Stairs) mask = mask or (1 shl 7)
        return mask
    }

    /**
     * True when the host's current state can hide at least one face of a neighbour (a full cube, a slab,
     * the back/bottom of a stair, a closed trapdoor, a carpet...). The pack makes every host invisible, so such a
     * cell is a hole into the neighbours until its displays are drawn ([xyz.xenondevs.nova.world.block.host.world.Reveal])
     * and again after it is gone ([release]).
     */
    fun hidesNeighbours(block: Block): Boolean = sturdyMask(block) != 0

    fun stackFor(model: Key): ItemStack = stacks.getOrPut(model) {
        ItemType.PAPER.createItemStack().also { it.setData(DataComponentTypes.ITEM_MODEL, model) }
    }

    // -- the invariant ------------------------------------------------------------------

    private const val RECONCILE_CAP = 8192

    /**
     * Once per tick: every drawn cell is compared with the world. A cell is stale when its vanilla blockstate
     * is no longer the instance it was drawn for, or when its custom identity changed. Comparing the two
     * instances costs a chunk lookup, so this covers *everything* that can alter a block (commands, other
     * plugins, scheduled ticks such as a button popping out) without an event telling us about it.
     * Beyond [RECONCILE_CAP] cells a stripe of them is checked per tick instead of all.
     *
     * @return how many cells were found stale and redrawn
     */
    fun reconcile(tick: Long): Int {
        var total = 0
        for (chunks in groups.values) for (cells in chunks.values) total += cells.size
        if (total == 0) return 0
        val stripes = ((total + RECONCILE_CAP - 1) / RECONCILE_CAP).toLong()
        var redrawn = 0

        for ([worldId, chunks] in groups.entries.toList()) {
            val world = Bukkit.getWorld(worldId) ?: continue
            val level = (world as CraftWorld).handle
            val pos = BlockPos.MutableBlockPos()
            val stale = ArrayList<Long>()
            for ([chunkKey, cells] in chunks) {
                val cx = chunkKey.toInt()
                val cz = (chunkKey shr 32).toInt()
                val chunk = level.chunkSource.getChunkNow(cx, cz) ?: continue
                for ([packed, group] in cells) {
                    if (stripes > 1 && ((packed * -7046029254386353131L ushr 33) + tick) % stripes != 0L) continue
                    val x = (packed shr 38).toInt()
                    val z = ((packed shr 12) and 0x3FFFFFF).toInt().let { if (it >= (1 shl 25)) it - (1 shl 26) else it }
                    val y = (packed and 0xFFF).toInt().let { if (it >= 2048) it - 4096 else it }
                    pos.set(x, y, z)
                    if (chunk.getBlockState(pos) !== group.state || BlockStore.get(world, x, y, z) != group.entry) stale += packed
                }
            }
            for (packed in stale) {
                val x = (packed shr 38).toInt()
                val z = ((packed shr 12) and 0x3FFFFFF).toInt().let { if (it >= (1 shl 25)) it - (1 shl 26) else it }
                val y = (packed and 0xFFF).toInt().let { if (it >= 2048) it - 4096 else it }
                draw(world.getBlockAt(x, y, z))
                redrawn++
            }
        }
        return redrawn
    }

    /**
     * Cells whose drawn pieces differ from what their live state asks for. Empty when the display mirrors
     * the world, which is the invariant the whole engine exists to keep (see `/nova debug hostBlocks checkSync`).
     */
    fun outOfSync(): List<String> {
        val bad = ArrayList<String>()
        for (ref in cells()) {
            val block = xyz.xenondevs.nova.world.block.host.world.Cells.block(ref.world, ref.packed) ?: continue
            val state = VanillaStates.of(block)
            val entry = BlockStore[block]
            val bt = block.blockType
            val shape = xyz.xenondevs.nova.world.block.host.BlockRegistry.shapeOfHost(bt)
            val expected = if (shape == null || shape.visibleHost) ""
            else (if (entry != null && bt in entry.spec.hostPlaced) Pieces.custom(entry.spec, bt, state, entry.age)
            else Pieces.mirror(bt, state)).joinToString("") { "${it.item.asString()}:${it.xRot}:${it.yRot}," }
            val drawn = drawnPieces(block) ?: ""
            if (expected != drawn) bad += "${block.x},${block.y},${block.z} ${bt.key.value()} expected [$expected] drawn [$drawn]"
        }
        return bad
    }

    private fun groupAt(world: UUID, x: Int, y: Int, z: Int): Group? =
        chunkMap(world, x shr 4, z shr 4, create = false)?.get(BlockStore.pack(x, y, z))

    /** True when a display group is currently drawn for [block]'s cell. */
    fun isDrawn(block: Block): Boolean = groupAt(block.world.uid, block.x, block.y, block.z) != null

    fun isDrawn(world: World, x: Int, y: Int, z: Int): Boolean = groupAt(world.uid, x, y, z) != null

    /** What the cell shows *right now*, as `item:x:y,…` (for diagnostics), or null when nothing is drawn. */
    fun drawnPieces(block: Block): String? =
        groupAt(block.world.uid, block.x, block.y, block.z)?.signature?.split('|', limit = 4)?.getOrNull(3)

    /** Removes the group of a cell, if any. */
    fun clear(block: Block) = clear(block.world, block.x, block.y, block.z)

    fun clear(world: World, x: Int, y: Int, z: Int) {
        val cells = chunkMap(world.uid, x shr 4, z shr 4, create = false) ?: return
        val removed = cells.remove(BlockStore.pack(x, y, z)) ?: return
        DisplayPackets.send(removed.viewers, listOf(DisplayPackets.remove(removed.displays.map { it.id }.toIntArray())))
    }

    /**
     * A broken block's displays that stay up for a moment, see [release].
     */
    private class Lingering(val ids: IntArray, val viewers: Set<UUID>, val until: Long)

    private val lingering = HashMap<Pair<UUID, Long>, Lingering>()
    private var lingerClock = 0L

    /**
     * Removes the group of a cell the way a *break* needs it.
     *
     * The host of a full block is invisible, but it still hides the faces of its neighbours. When it turns to air
     * the client has to rebuild the chunk section, and it does that on another thread: for a few frames the
     * old mesh is still in use, the neighbours' faces that the host used to hide are *missing*, and the hole shows the
     * inside of the ground (ores, caves). That is the x-ray. Placing has the same trouble the other way round
     * ([xyz.xenondevs.nova.world.block.host.world.Reveal]).
     *
     * So for an occluding host the displays are not removed with the block but [lingerTicks] later, long enough for
     * the rebuild to finish. [except] is the player who broke it: their client has already rebuilt the section
     * itself when it predicted the break, so they get the removal at once and the block never seems to hang.
     * [always] lingers whatever the host is: a block that starts falling keeps its cell drawn until the falling
     * entity and its model, which are only sent at the end of the tick, have reached the clients.
     */
    fun release(block: Block, lingerTicks: Int = XRAY_COVER_TICKS, except: UUID? = null, always: Boolean = false) {
        val cells = chunkMap(block.world.uid, block.x shr 4, block.z shr 4, create = false) ?: return
        val key = BlockStore.pack(block.x, block.y, block.z)
        val removed = cells.remove(key) ?: return
        val ids = removed.displays.map { it.id }.toIntArray()
        val cover = lingerTicks > 0 && (always || removed.sturdyMask != 0 || hidesNeighbours(block))
        if (!cover) {
            DisplayPackets.send(removed.viewers, listOf(DisplayPackets.remove(ids)))
            return
        }
        except?.takeIf { it in removed.viewers }?.let { who ->
            Bukkit.getPlayer(who)?.let { DisplayPackets.sendTo(it, listOf(DisplayPackets.remove(ids))) }
        }
        val rest = removed.viewers.filter { it != except }.toSet()
        if (rest.isEmpty()) return
        flushLingering(block.world.uid, key)
        lingering[block.world.uid to key] = Lingering(ids, rest, lingerClock + lingerTicks)
    }

    private fun flushLingering(world: UUID, key: Long) {
        val l = lingering.remove(world to key) ?: return
        DisplayPackets.send(l.viewers, listOf(DisplayPackets.remove(l.ids)))
    }

    /** Once per server tick: takes down the displays whose cover time is over. */
    fun tickLinger() {
        lingerClock++
        if (lingering.isEmpty()) return
        val due = lingering.entries.filter { it.value.until <= lingerClock }
        for (e in due) {
            lingering.remove(e.key)
            DisplayPackets.send(e.value.viewers, listOf(DisplayPackets.remove(e.value.ids)))
        }
    }

    /** Removes every group of a chunk. Call when it unloads. */
    fun clearChunk(chunk: Chunk) {
        val chunks = groups[chunk.world.uid] ?: return
        val cells = chunks.remove(chunkKey(chunk.x, chunk.z)) ?: return
        for (group in cells.values) {
            DisplayPackets.send(group.viewers, listOf(DisplayPackets.remove(group.displays.map { it.id }.toIntArray())))
        }
    }

    /** A drawn cell, for the sweep. */
    data class CellRef(val world: UUID, val packed: Long)

    /** Every cell that currently has a display group. */
    fun cells(): List<CellRef> {
        val out = ArrayList<CellRef>()
        for ([world, chunks] in groups) for (cells in chunks.values) for (key in cells.keys) out += CellRef(world, key)
        return out
    }

    fun groupCount(): Int = groups.values.sumOf { chunks -> chunks.values.sumOf { it.size } }

    /** Despawns everything. Call on disable. */
    fun clearAll() {
        for (l in lingering.values) DisplayPackets.send(l.viewers, listOf(DisplayPackets.remove(l.ids)))
        lingering.clear()
        for (chunks in groups.values) for (cells in chunks.values) for (group in cells.values) {
            DisplayPackets.send(group.viewers, listOf(DisplayPackets.remove(group.displays.map { it.id }.toIntArray())))
        }
        groups.clear()
        stacks.clear()
        DisplayPackets.clear()
    }

    // -- viewers --------------------------------------------------------------------------

    /** The server has just sent [player] the chunk: show them every group in it. */
    fun show(player: Player, cx: Int, cz: Int) {
        val cells = chunkMap(player.world.uid, cx, cz, create = false) ?: return
        val packets = ArrayList<Packet<in ClientGamePacketListener>>()
        for (group in cells.values) {
            if (!group.viewers.add(player.uniqueId)) continue
            for (display in group.displays) packets += DisplayPackets.add(display)
        }
        DisplayPackets.sendTo(player, packets)
    }

    /** The server is dropping the chunk for [player]: take its groups away from them. */
    fun hide(player: Player, cx: Int, cz: Int) {
        val cells = chunkMap(player.world.uid, cx, cz, create = false) ?: return
        val ids = ArrayList<Int>()
        for (group in cells.values) {
            if (group.viewers.remove(player.uniqueId)) group.displays.forEach { ids += it.id }
        }
        if (ids.isNotEmpty()) DisplayPackets.sendTo(player, listOf(DisplayPackets.remove(ids.toIntArray())))
    }

    /** [player] left a world or the server: the client forgot every entity of it. */
    fun forget(player: UUID, world: UUID?) {
        for ([id, chunks] in groups) {
            if (world != null && id != world) continue
            for (cells in chunks.values) for (group in cells.values) group.viewers.remove(player)
        }
    }

    // -- light --------------------------------------------------------------------------

    /**
     * A display inside an opaque block would be drawn at that block's light, which is zero.
     * It takes the brightest light of the six neighbours instead, packed as `block shl 4 or sky`.
     */
    private fun neighbourLight(block: Block): Int {
        var blockLight = 0
        var skyLight = 0
        for (face in FACES) {
            val neighbour = block.getRelative(face)
            blockLight = maxOf(blockLight, neighbour.lightFromBlocks.toInt())
            skyLight = maxOf(skyLight, neighbour.lightFromSky.toInt())
        }
        return (blockLight shl 4) or skyLight
    }

    /** How long a broken occluding block's displays stay up for the other players, see [release]. */
    const val XRAY_COVER_TICKS = 5

    private const val NO_LIGHT = -1
    private val FACES = arrayOf(BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)
}
