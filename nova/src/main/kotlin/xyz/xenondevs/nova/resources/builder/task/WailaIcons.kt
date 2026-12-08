package xyz.xenondevs.nova.resources.builder.task

import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.BlockSpec
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import net.kyori.adventure.key.Key
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * What the WAILA icon of each registered block is drawn from, recorded at registration: the model its item
 * shows, or the flat sprite of a sprite item. [WailaIconTask] renders these into a bitmap font and remembers
 * the resulting [FontChar]s in memory and on disk so restarts that skip the pack build still resolve them.
 */
internal object WailaIcons {

    sealed interface Source {
        /** A model path, `namespace:block/name`. */
        data class ModelPath(val model: Key) : Source
        /** The flat texture `namespace:item/name`. */
        data class Sprite(val texture: Key) : Source
        /** The unturned model of a Nova-backed cube, built from its spec at pack time. */
        data class Cube(val spec: BlockSpec) : Source
        data class Chest(val spec: BlockSpec) : Source
        /** An item inventory icon (`namespace:item_id`), with optional sprite texture fallback. */
        data class Item(val item: Key, val fallbackTexture: Key? = null) : Source
    }

    private val sources = ConcurrentHashMap<Key, Source>()
    private val chars = ConcurrentHashMap<Key, FontChar>()
    private val serializer = MapSerializer(String.serializer(), FontChar.serializer())

    fun register(id: Key, source: Source) {
        sources[id] = source
    }

    fun all(): Map<Key, Source> = sources

    fun charOf(id: Key): FontChar? = chars[id]

    fun installChars(resolved: Map<Key, FontChar>) {
        chars.clear()
        chars.putAll(resolved)
        try {
            val target = file()
            Files.createDirectories(target.parent)
            val tmp = target.resolveSibling("waila-icons.json.tmp")
            val encoded = Json.encodeToString(serializer, resolved.entries.associate { it.key.asString() to it.value })
            Files.writeString(tmp, encoded)
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        } catch (failure: Exception) {
            LOGGER.warn("waila-icons.json could not be written", failure)
        }
    }

    fun loadChars(): Boolean {
        val source = file()
        if (!Files.isRegularFile(source)) return false
        return try {
            val decoded = Json.decodeFromString(serializer, Files.readString(source))
            chars.clear()
            for ([k, v] in decoded) chars[Key.key(k)] = v
            true
        } catch (failure: Exception) {
            LOGGER.warn("waila-icons.json is unreadable; rebuild the pack with /nova resourcePack build", failure)
            false
        }
    }

    /** The WAILA sprite glyph id of the fluid [id]. */
    fun fluidIcon(id: net.kyori.adventure.key.Key): net.kyori.adventure.key.Key =
        net.kyori.adventure.key.Key.key("nova", "fluid_${id.namespace()}_${id.value()}")

    fun hasFile(): Boolean = Files.isRegularFile(file())

    private fun file(): Path = dataFolder().resolve(".internal/waila-icons.json")

    private fun dataFolder(): Path =
        if (xyz.xenondevs.nova.PLUGIN_READY) xyz.xenondevs.nova.Nova.dataFolder.toPath() else Path.of("plugins", "Nova")
}
