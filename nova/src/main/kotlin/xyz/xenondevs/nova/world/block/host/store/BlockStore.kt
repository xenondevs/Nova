package xyz.xenondevs.nova.world.block.host.store

import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.BlockSpec
import xyz.xenondevs.nova.world.block.host.BlockRegistry
import net.kyori.adventure.key.Key
import org.bukkit.Chunk
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataType
import java.util.UUID

/**
 * Which cells of the world are custom blocks, and which one.
 *
 * The world itself holds a plain vanilla host block; this store is the only record that
 * it is "really" a ruby stairs. It lives in each chunk's persistent data container, so it
 * is saved, copied and deleted with the chunk. The format is one string:
 *
 * ```
 * x,y,z|namespace:id#age;x,y,z|namespace:id;...
 * ```
 *
 * with `x`/`z` chunk-local and `y` absolute. Cells whose id is not registered (an addon
 * was removed) are kept verbatim and written back, so removing and re-adding an addon
 * loses nothing.
 *
 * Main thread only.
 */
object BlockStore {

    /** One custom cell. [age] is the growth age of a crop and 0 for everything else. */
    data class Entry(val spec: BlockSpec, val age: Int = 0)

    private val DEBUG = System.getProperty("nova.host.debug") != null

    private val KEY = NamespacedKey("nova", "cells")

    private class ChunkCells(val cells: HashMap<Long, Entry> = HashMap(), val unknown: HashMap<Long, String> = HashMap()) {
        var dirty = false
    }

    private val worlds = HashMap<UUID, HashMap<Long, ChunkCells>>()
    /** Chunks whose cells were read ([load]), whether they held any or not. */
    private val loadedChunks = HashMap<UUID, MutableSet<Long>>()
    private val dirty = LinkedHashSet<Pair<UUID, Long>>()

    // -- key packing --------------------------------------------------------------------

    private fun chunkKey(cx: Int, cz: Int): Long = (cx.toLong() and 0xFFFFFFFFL) or (cz.toLong() shl 32)

    /** `x` and `z` as 26 bits each, `y` as 12 bits, like vanilla's `BlockPos.asLong`. */
    fun pack(x: Int, y: Int, z: Int): Long =
        ((x.toLong() and 0x3FFFFFF) shl 38) or ((z.toLong() and 0x3FFFFFF) shl 12) or (y.toLong() and 0xFFF)

    // -- reads --------------------------------------------------------------------------

    operator fun get(block: Block): Entry? = get(block.world, block.x, block.y, block.z)

    fun get(world: World, x: Int, y: Int, z: Int): Entry? =
        worlds[world.uid]?.get(chunkKey(x shr 4, z shr 4))?.cells?.get(pack(x, y, z))

    fun isCustom(block: Block): Boolean = get(block) != null

    /** True when [chunk]'s cells are loaded (its [org.bukkit.event.world.ChunkLoadEvent] ran, or the engine read it at start). */
    fun isLoaded(chunk: Chunk): Boolean =
        loadedChunks[chunk.world.uid]?.contains(chunkKey(chunk.x, chunk.z)) == true

    /** A custom cell at an absolute position. */
    data class Cell(val x: Int, val y: Int, val z: Int, val entry: Entry)

    /** Every custom cell of a chunk. */
    fun cellsOf(chunk: Chunk): List<Cell> {
        val cells = worlds[chunk.world.uid]?.get(chunkKey(chunk.x, chunk.z)) ?: return emptyList()
        return cells.cells.map { [packed, entry] ->
            val [x, y, z] = unpack(packed)
            Cell(x, y, z, entry)
        }
    }

    private fun unpack(packed: Long): Triple<Int, Int, Int> {
        val x = (packed shr 38).toInt().let { if (it >= (1 shl 25)) it - (1 shl 26) else it }
        val z = ((packed shr 12) and 0x3FFFFFF).toInt().let { if (it >= (1 shl 25)) it - (1 shl 26) else it }
        val y = (packed and 0xFFF).toInt().let { if (it >= 2048) it - 4096 else it }
        return Triple(x, y, z)
    }

    fun count(): Int = worlds.values.sumOf { chunks -> chunks.values.sumOf { it.cells.size } }

    // -- writes -------------------------------------------------------------------------

    fun put(block: Block, entry: Entry) = put(block.world, block.x, block.y, block.z, entry)

    fun put(world: World, x: Int, y: Int, z: Int, entry: Entry) {
        val cells = chunkCells(world, x shr 4, z shr 4)
        val packed = pack(x, y, z)
        if (DEBUG) LOGGER.info("store: put $x,$y,$z ${entry.spec.id.asString()}")
        cells.cells[packed] = entry
        cells.unknown.remove(packed)
        markDirty(world, x shr 4, z shr 4, cells)
    }

    fun remove(block: Block): Entry? = remove(block.world, block.x, block.y, block.z)

    fun remove(world: World, x: Int, y: Int, z: Int): Entry? {
        val cells = worlds[world.uid]?.get(chunkKey(x shr 4, z shr 4)) ?: return null
        val removed = cells.cells.remove(pack(x, y, z))
        if (removed != null && DEBUG) LOGGER.info("store: removed $x,$y,$z", Throwable("trace"))
        if (removed != null) markDirty(world, x shr 4, z shr 4, cells)
        return removed
    }

    /**
     * Drops the unknown record of [id] at a position (see [xyz.xenondevs.nova.world.block.host.nova.NovaMigration]).
     * Returns false when there is no such record any more.
     */
    fun removeUnknown(world: World, x: Int, y: Int, z: Int, id: Key): Boolean {
        val cells = worlds[world.uid]?.get(chunkKey(x shr 4, z shr 4)) ?: return false
        val packed = pack(x, y, z)
        val record = cells.unknown[packed] ?: return false
        val bar = record.indexOf('|')
        val idText = record.substring(bar + 1).substringBefore('#')
        if (idText != id.asString()) return false
        cells.unknown.remove(packed)
        markDirty(world, x shr 4, z shr 4, cells)
        return true
    }

    private fun chunkCells(world: World, cx: Int, cz: Int): ChunkCells =
        worlds.getOrPut(world.uid) { HashMap() }.getOrPut(chunkKey(cx, cz)) { ChunkCells() }

    private fun markDirty(world: World, cx: Int, cz: Int, cells: ChunkCells) {
        cells.dirty = true
        dirty += world.uid to chunkKey(cx, cz)
    }

    // -- persistence --------------------------------------------------------------------

    /** Reads a chunk's cells from its container. Call on chunk load. */
    fun load(chunk: Chunk) {
        val raw = chunk.persistentDataContainer.get(KEY, PersistentDataType.STRING)
        val chunks = worlds.getOrPut(chunk.world.uid) { HashMap() }
        val key = chunkKey(chunk.x, chunk.z)
        // a chunk is loaded from here on, whether it holds cells or not ([isLoaded])
        loadedChunks.getOrPut(chunk.world.uid) { HashSet() }.add(key)
        if (DEBUG) LOGGER.info("store: load chunk ${chunk.x},${chunk.z} raw=$raw had=${chunks[key]?.cells?.size}")
        if (raw.isNullOrEmpty()) {
            chunks.remove(key)
            return
        }
        val cells = ChunkCells()
        val baseX = chunk.x shl 4
        val baseZ = chunk.z shl 4
        for (record in raw.split(';')) {
            if (record.isEmpty()) continue
            val parsed = parse(record, baseX, baseZ)
            if (parsed == null) {
                LOGGER.warn("dropping unreadable cell record '$record' in chunk ${chunk.x},${chunk.z}")
                continue
            }
            val [packed, id, age] = parsed
            val spec = BlockRegistry[id]
            if (spec == null) {
                cells.unknown[packed] = record
            } else cells.cells[packed] = Entry(spec, age)
        }
        chunks[key] = cells
    }

    private fun parse(record: String, baseX: Int, baseZ: Int): Triple<Long, Key, Int>? {
        val bar = record.indexOf('|')
        if (bar <= 0) return null
        val coords = record.substring(0, bar).split(',')
        if (coords.size != 3) return null
        val lx = coords[0].toIntOrNull() ?: return null
        val y = coords[1].toIntOrNull() ?: return null
        val lz = coords[2].toIntOrNull() ?: return null
        if (lx !in 0..15 || lz !in 0..15) return null
        val rest = record.substring(bar + 1)
        val hash = rest.indexOf('#')
        val idText = if (hash < 0) rest else rest.substring(0, hash)
        val age = if (hash < 0) 0 else rest.substring(hash + 1).toIntOrNull() ?: return null
        val id = runCatching { Key.key(idText) }.getOrNull() ?: return null
        return Triple(pack(baseX + lx, y, baseZ + lz), id, age)
    }

    private fun serialize(cells: ChunkCells): String = buildString {
        for ([packed, entry] in cells.cells) {
            val [x, y, z] = unpack(packed)
            if (isNotEmpty()) append(';')
            append(x and 15).append(',').append(y).append(',').append(z and 15).append('|').append(entry.spec.id.asString())
            if (entry.age != 0) append('#').append(entry.age)
        }
        for (record in cells.unknown.values) {
            if (isNotEmpty()) append(';')
            append(record)
        }
    }

    /** Writes every changed chunk back to its container. */
    fun flush(world: World? = null) {
        val iterator = dirty.iterator()
        while (iterator.hasNext()) {
            val [worldId, key] = iterator.next()
            if (world != null && world.uid != worldId) continue
            iterator.remove()
            val owner = org.bukkit.Bukkit.getWorld(worldId) ?: continue
            val cx = key.toInt()
            val cz = (key shr 32).toInt()
            if (!owner.isChunkLoaded(cx, cz)) continue
            writeChunk(owner.getChunkAt(cx, cz, false), worlds[worldId]?.get(key))
        }
    }

    private fun writeChunk(chunk: Chunk, cells: ChunkCells?) {
        val container = chunk.persistentDataContainer
        if (cells == null || (cells.cells.isEmpty() && cells.unknown.isEmpty())) {
            container.remove(KEY)
        } else {
            container.set(KEY, PersistentDataType.STRING, serialize(cells))
        }
        cells?.dirty = false
    }

    /** Writes and forgets a chunk. Call on chunk unload. */
    fun unload(chunk: Chunk) {
        val chunks = worlds[chunk.world.uid] ?: return
        val key = chunkKey(chunk.x, chunk.z)
        if (DEBUG) LOGGER.info("store: unload chunk ${chunk.x},${chunk.z}")
        val cells = chunks[key]
        if (cells != null && cells.dirty) writeChunk(chunk, cells)
        dirty.remove(chunk.world.uid to key)
        loadedChunks[chunk.world.uid]?.remove(key)
        chunks.remove(key)
    }

    fun clear() {
        if (DEBUG) LOGGER.info("store: clear", Throwable("trace"))
        worlds.clear()
        loadedChunks.clear()
        dirty.clear()
    }
}
