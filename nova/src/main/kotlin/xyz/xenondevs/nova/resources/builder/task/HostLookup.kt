package xyz.xenondevs.nova.resources.builder.task

import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.model.BlockStateMap
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicReference

/**
 * What the pack build learned that the running server needs.
 *
 * The pack build runs once; later boots reuse Nova's cached pack and skip the pack
 * tasks entirely. The few facts the runtime needs from the build are therefore written to
 * a file next to the addon's other data and read back at startup:
 *
 *  - the vanilla blockstate JSON of every host (so the engine ships no vanilla data),
 *  - the display item definitions that exist (a missing model degrades, it does not crash),
 *  - the number of growth stages found per block.
 */
object HostLookup {

    class Data(
        val blockstates: Map<String, String> = emptyMap(),
        val items: Set<String> = emptySet(),
        val stages: Map<String, Int> = emptyMap(),
        val hosts: Set<String> = emptySet(),
        /** Display items that have a particle item ([xyz.xenondevs.nova.world.block.host.display.DisplayIds.particleItem]). */
        val particles: Set<String> = emptySet()
    )

    private val gson = GsonBuilder().disableHtmlEscaping().create()
    private val current = AtomicReference(Data())

    /** Parsed copy of the last [install]ed or [load]ed data. */
    val data: Data get() = current.get()

    fun hasItem(key: String): Boolean = key in current.get().items

    fun stages(blockId: String): Int? = current.get().stages[blockId]

    fun isHostName(name: String): Boolean = name in current.get().hosts

    fun hasParticle(displayItem: String): Boolean = displayItem in current.get().particles

    private fun encode(data: Data): String = gson.toJson(
        mapOf(
            "blockstates" to data.blockstates,
            "items" to data.items.sorted(),
            "stages" to data.stages,
            "hosts" to data.hosts.sorted(),
            "particles" to data.particles.sorted()
        )
    )

    private fun decode(text: String): Data {
        val root = JsonParser.parseString(text).asJsonObject
        fun obj(key: String): JsonObject = root.getAsJsonObject(key) ?: JsonObject()
        return Data(
            blockstates = obj("blockstates").entrySet().associate { it.key to it.value.asString },
            items = root.getAsJsonArray("items")?.map { it.asString }?.toSet() ?: emptySet(),
            stages = obj("stages").entrySet().associate { it.key to it.value.asInt },
            hosts = root.getAsJsonArray("hosts")?.map { it.asString }?.toSet() ?: emptySet(),
            particles = root.getAsJsonArray("particles")?.map { it.asString }?.toSet() ?: emptySet()
        )
    }

    private fun file(): Path = dataFolder().resolve(".internal/hosts.json")

    private fun dataFolder(): Path =
        if (xyz.xenondevs.nova.PLUGIN_READY) xyz.xenondevs.nova.Nova.dataFolder.toPath() else Path.of("plugins", "Nova")

    /** Called by the pack task: remembers [newData] in memory and on disk. */
    fun install(newData: Data) {
        current.set(newData)
        BlockStateMap.install(newData.blockstates)
        val target = file()
        Files.createDirectories(target.parent)
        val tmp = target.resolveSibling("hosts.json.tmp")
        Files.writeString(tmp, encode(newData))
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
    }

    /** Called at startup when the pack task did not run. Returns false when there is no usable file. */
    fun load(): Boolean {
        val source = file()
        if (!Files.isRegularFile(source)) return false
        return try {
            val loaded = decode(Files.readString(source))
            current.set(loaded)
            BlockStateMap.install(loaded.blockstates)
            true
        } catch (failure: Exception) {
            LOGGER.error("hosts.json is unreadable; rebuild the pack with /nova resourcePack build", failure)
            false
        }
    }
}
